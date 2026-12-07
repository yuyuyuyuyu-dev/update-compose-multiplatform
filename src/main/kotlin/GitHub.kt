package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class PullRequest(
    val number: Int,
    val nodeId: String,
    val url: String,
    val title: String,
    val body: String,
    val autoMerge: String?,
)

class GitHubEndpoint(
    val apiUrl: String,
    val graphqlUrl: String,
    val repository: String,
)

class GitHub(
    endpoint: GitHubEndpoint,
    private val token: String,
    private val logDestination: Appendable,
) {
    private val apiUrl = endpoint.apiUrl
    private val graphqlUrl = endpoint.graphqlUrl
    private val repository = endpoint.repository
    private val repositoryPath = "/repos/$repository"

    fun user(appSlug: String): Pair<String, String> {
        val user = call(method = "GET", path = "/users/${encode(text = "$appSlug[bot]")}")
        val login = user.jsonObject["login"]?.jsonPrimitive?.contentOrNull
        val id = user.jsonObject["id"]?.jsonPrimitive?.contentOrNull
        check(login != null && id != null) { "GitHub did not answer who $appSlug[bot] is." }
        return login to id
    }

    fun openPullRequest(
        branch: String,
        base: String,
    ): PullRequest? {
        val owner = repository.substringBefore("/")
        val query = "state=open&head=${encode(text = "$owner:$branch")}&base=${encode(text = base)}"
        return call(method = "GET", path = "$repositoryPath/pulls?$query").jsonArray.firstOrNull()?.let(::pullRequest)
    }

    fun createPullRequest(
        branch: String,
        base: String,
        title: String,
        body: String,
    ): PullRequest {
        val content =
            buildJsonObject {
                put("title", title)
                put("head", branch)
                put("base", base)
                put("body", body)
            }
        return pullRequest(element = call(method = "POST", path = "$repositoryPath/pulls", body = content))
    }

    fun editPullRequest(
        pullRequest: PullRequest,
        title: String,
        body: String,
    ) {
        val content =
            buildJsonObject {
                put("title", title)
                put("body", body)
            }
        call(method = "PATCH", path = "$repositoryPath/pulls/${pullRequest.number}", body = content)
    }

    fun comment(
        pullRequest: PullRequest,
        body: String,
    ) {
        call(
            method = "POST",
            path = "$repositoryPath/issues/${pullRequest.number}/comments",
            body = buildJsonObject { put("body", body) },
        )
    }

    fun closePullRequest(pullRequest: PullRequest) {
        call(
            method = "PATCH",
            path = "$repositoryPath/pulls/${pullRequest.number}",
            body = buildJsonObject { put("state", "closed") },
        )
    }

    fun setAutoMerge(
        pullRequest: PullRequest,
        method: String?,
    ) {
        val mutation =
            if (method == null) {
                "disablePullRequestAutoMerge(input: {pullRequestId: \$id})"
            } else {
                "enablePullRequestAutoMerge(input: {pullRequestId: \$id, mergeMethod: ${method.uppercase()}})"
            }
        val content =
            buildJsonObject {
                put("query", "mutation(\$id: ID!) { $mutation { clientMutationId } }")
                put("variables", buildJsonObject { put("id", pullRequest.nodeId) })
            }
        val errors = (send(method = "POST", url = graphqlUrl, body = content).jsonObject["errors"] as? JsonArray).orEmpty()
        check(errors.isEmpty()) {
            "GitHub refused to ${if (method == null) "disable" else "enable"} auto-merge on ${pullRequest.url}: " +
                errors.joinToString("; ") {
                    it.jsonObject["message"]
                        ?.jsonPrimitive
                        ?.contentOrNull
                        .orEmpty()
                }
        }
    }

    fun releaseUrl(
        sourceRepository: String,
        tag: String,
    ): String? {
        val release =
            send(
                method = "GET",
                url = apiUrl.removeSuffix("/") + "/repos/$sourceRepository/releases/tags/${encode(text = tag)}",
                body = null,
                missingAllowed = true,
            )
        return (release as? JsonObject)?.get("html_url")?.jsonPrimitive?.contentOrNull
    }

    private fun call(
        method: String,
        path: String,
        body: JsonObject? = null,
    ): JsonElement = send(method = method, url = apiUrl.removeSuffix("/") + path, body = body)

    private fun send(
        method: String,
        url: String,
        body: JsonObject?,
        missingAllowed: Boolean = false,
    ): JsonElement {
        val publisher =
            body?.let { HttpRequest.BodyPublishers.ofString(it.toString()) } ?: HttpRequest.BodyPublishers.noBody()
        val request =
            HttpRequest
                .newBuilder(URI(url))
                .timeout(Duration.ofMinutes(1))
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer $token")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "update-compose-multiplatform")
                .method(method, publisher)
                .build()
        val response = sendRetryingWhenThrottled(request = request, logDestination = logDestination)
        if (missingAllowed && response.statusCode() == HttpURLConnection.HTTP_NOT_FOUND) {
            return JsonNull
        }
        check(response.statusCode() in HttpURLConnection.HTTP_OK until HttpURLConnection.HTTP_MULT_CHOICE) {
            "$method $url answered with HTTP ${response.statusCode()}: ${response.body()}"
        }
        return if (response.body().isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(response.body())
    }
}

private fun pullRequest(element: JsonElement): PullRequest {
    val json = element.jsonObject
    return PullRequest(
        number =
            json
                .getValue("number")
                .jsonPrimitive
                .content
                .toInt(),
        nodeId = json.getValue("node_id").jsonPrimitive.content,
        url = json.getValue("html_url").jsonPrimitive.content,
        title = json["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        body = json["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        autoMerge = (json["auto_merge"] as? JsonObject)?.get("merge_method")?.jsonPrimitive?.contentOrNull,
    )
}

private fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8)
