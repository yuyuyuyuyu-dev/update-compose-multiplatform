package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URLDecoder
import java.util.Collections

const val REPOSITORY = "octo-org/octo-app"

data class FakePullRequest(
    val number: Int,
    val head: String,
    val base: String,
    var title: String,
    var body: String,
    var state: String = "open",
    var autoMerge: String? = null,
    val comments: MutableList<String> = mutableListOf(),
)

class FakeGitHubServer private constructor() : AutoCloseable {
    private val server = unstartedServer(handle = ::handle)
    private val pullRequestPath = Regex("/repos/$REPOSITORY/pulls/(\\d+)")
    private val commentPath = Regex("/repos/$REPOSITORY/issues/(\\d+)/comments")
    private val releasePath = Regex("/repos/([^/]+/[^/]+)/releases/tags/([^/]+)")

    private val recordedWrites: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val pullRequests: MutableList<FakePullRequest> = Collections.synchronizedList(mutableListOf())
    private val releases: MutableSet<Pair<String, String>> = Collections.synchronizedSet(mutableSetOf())

    val writes: List<String> get() = recordedWrites.toList()

    val apiUrl: String = "${server.url}/api"
    val graphqlUrl: String = "${server.url}/api/graphql"

    fun pullRequest(head: String): FakePullRequest = pullRequests.single { it.head == head }

    fun publishRelease(
        repository: String,
        tag: String,
    ) {
        releases += repository to tag
    }

    override fun close() {
        server.stop(0)
    }

    companion object {
        fun start(): FakeGitHubServer = FakeGitHubServer().apply { server.start() }
    }

    private fun handle(exchange: HttpExchange) {
        val method = exchange.requestMethod
        val path = exchange.requestURI.rawPath.removePrefix("/api")
        val body = exchange.requestBody.bufferedReader().readText()
        val json = if (body.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(body).jsonObject
        if (method != "GET") {
            recordedWrites += if (path == "/graphql") "$method $path ${mutationName(json = json)}" else "$method $path"
        }
        val authorized =
            exchange.requestHeaders
                .getFirst("Authorization")
                .orEmpty()
                .removePrefix("Bearer ")
                .isNotBlank()
        val response =
            if (authorized) {
                route(
                    method = method,
                    path = path,
                    query = exchange.requestURI.rawQuery.orEmpty(),
                    json = json,
                )
            } else {
                null
            }
        exchange.respond(body = response?.toString())
    }

    private fun route(
        method: String,
        path: String,
        query: String,
        json: JsonObject,
    ): JsonElement? =
        if (method == "GET") {
            read(path = path, query = query)
        } else {
            write(method = method, path = path, json = json)
        }

    private fun read(
        path: String,
        query: String,
    ): JsonElement? =
        when {
            path.startsWith("/users/") -> user(path = path)
            path == "/repos/$REPOSITORY/pulls" -> listPullRequests(query = query)
            releasePath.matches(path) -> release(path = path)
            else -> null
        }

    private fun write(
        method: String,
        path: String,
        json: JsonObject,
    ): JsonElement? =
        when {
            method == "POST" && path == "/repos/$REPOSITORY/pulls" -> createPullRequest(json = json)
            method == "PATCH" && pullRequestPath.matches(path) -> editPullRequest(path = path, json = json)
            method == "POST" && commentPath.matches(path) -> comment(path = path, json = json)
            method == "POST" && path == "/graphql" -> setAutoMerge(json = json)
            else -> null
        }

    private fun user(path: String): JsonObject =
        buildJsonObject {
            put("login", decode(text = path.removePrefix("/users/")))
            put("id", 41898282)
        }

    private fun release(path: String): JsonObject? {
        val (repository, tag) = releasePath.matchEntire(path)!!.destructured
        val decodedTag = decode(text = tag)
        return if (repository to decodedTag in releases) {
            buildJsonObject { put("html_url", "https://github.com/$repository/releases/tag/$decodedTag") }
        } else {
            null
        }
    }

    private fun listPullRequests(query: String): JsonArray {
        val parameters =
            query
                .split("&")
                .associate { decode(text = it.substringBefore("=")) to decode(text = it.substringAfter("=")) }
        val matching =
            pullRequests.filter {
                it.state == parameters["state"] && "octo-org:${it.head}" == parameters["head"] &&
                    it.base == parameters["base"]
            }
        return JsonArray(matching.map(::json))
    }

    private fun createPullRequest(json: JsonObject): JsonObject {
        val created =
            FakePullRequest(
                number = pullRequests.size + 1,
                head = json.text(name = "head"),
                base = json.text(name = "base"),
                title = json.text(name = "title"),
                body = json.text(name = "body"),
            )
        pullRequests += created
        return json(pullRequest = created)
    }

    private fun editPullRequest(
        path: String,
        json: JsonObject,
    ): JsonObject {
        val pullRequest = numbered(number = pullRequestPath.matchEntire(path)!!.groupValues[1])
        json["title"]?.let { pullRequest.title = it.jsonPrimitive.content }
        json["body"]?.let { pullRequest.body = it.jsonPrimitive.content }
        json["state"]?.let { pullRequest.state = it.jsonPrimitive.content }
        return json(pullRequest = pullRequest)
    }

    private fun comment(
        path: String,
        json: JsonObject,
    ): JsonObject {
        numbered(number = commentPath.matchEntire(path)!!.groupValues[1]).comments += json.text(name = "body")
        return JsonObject(emptyMap())
    }

    private fun setAutoMerge(json: JsonObject): JsonObject {
        val pullRequest =
            numbered(
                number =
                    json
                        .getValue("variables")
                        .jsonObject
                        .text(name = "id")
                        .removePrefix("PR_"),
            )
        pullRequest.autoMerge =
            Regex("mergeMethod: (\\w+)")
                .find(json.text(name = "query"))
                ?.groupValues
                ?.get(1)
                ?.lowercase()
        return buildJsonObject { put("data", JsonObject(emptyMap())) }
    }

    private fun numbered(number: String): FakePullRequest = pullRequests.single { it.number == number.toInt() }

    private fun json(pullRequest: FakePullRequest): JsonObject =
        buildJsonObject {
            put("number", pullRequest.number)
            put("node_id", "PR_${pullRequest.number}")
            put("html_url", "https://github.com/$REPOSITORY/pull/${pullRequest.number}")
            put("title", pullRequest.title)
            put("body", pullRequest.body)
            put("auto_merge", pullRequest.autoMerge?.let { buildJsonObject { put("merge_method", it) } } ?: JsonNull)
        }

    private fun mutationName(json: JsonObject): String =
        Regex("\\{\\s*(\\w+)\\(")
            .find(json.text(name = "query"))
            ?.groupValues
            ?.get(1)
            .orEmpty()

    private fun decode(text: String): String = URLDecoder.decode(text, Charsets.UTF_8)

    private fun JsonObject.text(name: String): String = getValue(name).jsonPrimitive.content
}
