package dev.yuyuyuyuyu.updatecomposemultiplatform

import java.net.HttpURLConnection
import java.net.http.HttpResponse
import java.util.concurrent.Executors

private const val MOST_REQUESTS_AT_ONCE = 4
private val metadataVersion = Regex("""<version>\s*([^<\s]+)\s*</version>""")

class MavenRepositories(
    private val urls: List<String>,
    private val logDestination: Appendable,
) {
    fun versions(modules: List<Module>): Map<Module, Set<Version>> {
        val requestSenders = Executors.newFixedThreadPool(MOST_REQUESTS_AT_ONCE)
        try {
            val responses =
                modules.associateWith { module ->
                    urls.map { url ->
                        requestSenders.submit<HttpResponse<String>> {
                            sendRetryingWhenThrottled(request = get(url = "$url/${module.metadataPath}"), logDestination = logDestination)
                        }
                    }
                }
            return responses.mapValues { (module, futures) ->
                futures
                    .map { it.get() }
                    .flatMap { response -> versions(module = module, response = response) }
                    .toSet()
            }
        } finally {
            requestSenders.shutdownNow()
        }
    }

    fun pom(
        module: Module,
        version: Version,
    ): String? =
        urls.firstNotNullOfOrNull { url ->
            val response =
                sendRetryingWhenThrottled(
                    request = get(url = "$url/${module.pomPath(version = version)}"),
                    logDestination = logDestination,
                )
            when (response.statusCode()) {
                HttpURLConnection.HTTP_OK -> {
                    response.body()
                }

                HttpURLConnection.HTTP_FORBIDDEN, HttpURLConnection.HTTP_NOT_FOUND -> {
                    null
                }

                else -> {
                    error("GET ${response.uri()} for ${module.coordinates} $version answered with HTTP ${response.statusCode()}.")
                }
            }
        }

    private fun versions(
        module: Module,
        response: HttpResponse<String>,
    ): List<Version> =
        when (response.statusCode()) {
            HttpURLConnection.HTTP_OK -> {
                metadataVersion.findAll(response.body()).map { Version(text = it.groupValues[1]) }.toList()
            }

            HttpURLConnection.HTTP_FORBIDDEN, HttpURLConnection.HTTP_NOT_FOUND -> {
                emptyList()
            }

            else -> {
                error(
                    "GET ${response.uri()} for ${module.coordinates} answered with HTTP ${response.statusCode()}.",
                )
            }
        }
}
