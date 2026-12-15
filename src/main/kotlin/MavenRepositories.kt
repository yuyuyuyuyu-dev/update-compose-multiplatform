package dev.yuyuyuyuyu.updatecomposemultiplatform

import java.net.HttpURLConnection
import java.net.http.HttpClient
import java.net.http.HttpResponse
import java.util.concurrent.Executors

private const val MOST_REQUESTS_AT_ONCE = 4
private val redirections = HttpURLConnection.HTTP_MULT_CHOICE until HttpURLConnection.HTTP_BAD_REQUEST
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
                        requestSenders.submit<HttpResponse<String>?> {
                            answerUnlessForwardedToAnother(repositoryUrl = url, path = module.metadataPath)
                        }
                    }
                }
            return responses.mapValues { (module, futures) ->
                futures
                    .mapNotNull { it.get() }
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
                answerUnlessForwardedToAnother(repositoryUrl = url, path = module.pomPath(version = version))
                    ?: return@firstNotNullOfOrNull null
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

    private fun answerUnlessForwardedToAnother(
        repositoryUrl: String,
        path: String,
    ): HttpResponse<String>? {
        val response =
            sendRetryingWhenThrottled(
                request = get(url = "$repositoryUrl/$path"),
                logDestination = logDestination,
                redirects = HttpClient.Redirect.NEVER,
            )
        val location = response.headers().firstValue("Location").orElse(null)
        if (response.statusCode() !in redirections || location == null) {
            return response
        }
        val target = response.uri().resolve(location).toString()
        val askedAnyway = urls.any { it != repositoryUrl && target == "$it/$path" }
        return if (askedAnyway) {
            null
        } else {
            sendRetryingWhenThrottled(request = get(url = target), logDestination = logDestination)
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
