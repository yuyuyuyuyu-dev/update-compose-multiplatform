package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import com.sun.net.httpserver.HttpExchange
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.unstartedServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.url
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private const val HTTP_TOO_MANY_REQUESTS = 429
private const val HANDLING_MILLIS = 50L

class ThrottlingProxy private constructor(
    targetUrl: String,
    private val refusalsOfEachRequest: Int,
    private val refusalsInAll: Int,
    private val retryAfterSeconds: Long,
) : AutoCloseable {
    private val targetOrigin = URI(targetUrl).resolve("/").toString().removeSuffix("/")
    private val forwarder = HttpClient.newHttpClient()
    private val handlers = Executors.newCachedThreadPool()
    private val server = unstartedServer(handle = ::handle).apply { executor = handlers }
    private val requestCounts = ConcurrentHashMap<String, Int>()
    private val requestsInFlight = AtomicInteger()
    private val mostRequestsInFlight = AtomicInteger()
    private val refusalsGiven = AtomicInteger()
    private val refusalAnswered = AtomicBoolean()
    private val laterRefusedRequestsInFlight = AtomicInteger()
    private val mostLaterRefusedRequestsInFlight = AtomicInteger()

    val mostRequestsAtOnce: Int get() = mostRequestsInFlight.get()

    val mostRequestsAtOnceRefusedAfterFirstRefusal: Int get() = mostLaterRefusedRequestsInFlight.get()

    fun proxied(url: String): String = server.url + url.removePrefix(targetOrigin)

    fun requestCount(
        method: String,
        url: String,
    ): Int = requestCounts["$method ${url.removePrefix(targetOrigin)}"] ?: 0

    override fun close() {
        server.stop(0)
        handlers.shutdownNow()
    }

    companion object {
        fun start(
            targetUrl: String,
            refusalsOfEachRequest: Int = 0,
            refusalsInAll: Int = 0,
            retryAfterSeconds: Long = 0,
        ): ThrottlingProxy =
            ThrottlingProxy(
                targetUrl = targetUrl,
                refusalsOfEachRequest = refusalsOfEachRequest,
                refusalsInAll = refusalsInAll,
                retryAfterSeconds = retryAfterSeconds,
            ).apply { server.start() }
    }

    private fun handle(exchange: HttpExchange) {
        val count = requestCounts.merge("${exchange.requestMethod} ${exchange.requestURI}", 1, Int::plus) ?: 1
        val refused = count <= refusalsOfEachRequest || refusalsGiven.incrementAndGet() <= refusalsInAll
        val laterRefused = refused && refusalAnswered.get()
        mostRequestsInFlight.accumulateAndGet(requestsInFlight.incrementAndGet(), ::maxOf)
        if (laterRefused) {
            mostLaterRefusedRequestsInFlight.accumulateAndGet(laterRefusedRequestsInFlight.incrementAndGet(), ::maxOf)
        }
        val response =
            try {
                Thread.sleep(HANDLING_MILLIS)
                if (refused) null else forward(exchange = exchange)
            } finally {
                requestsInFlight.decrementAndGet()
                if (laterRefused) {
                    laterRefusedRequestsInFlight.decrementAndGet()
                }
            }
        if (response == null) {
            refusalAnswered.set(true)
            exchange.responseHeaders.add("Retry-After", retryAfterSeconds.toString())
            exchange.sendResponseHeaders(HTTP_TOO_MANY_REQUESTS, -1)
        } else {
            val body = response.body()
            exchange.sendResponseHeaders(response.statusCode(), if (body.isEmpty()) -1 else body.size.toLong())
            exchange.responseBody.write(body)
        }
        exchange.close()
    }

    private fun forward(exchange: HttpExchange): HttpResponse<ByteArray> {
        val body = exchange.requestBody.readBytes()
        val publisher = if (body.isEmpty()) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofByteArray(body)
        val request =
            HttpRequest
                .newBuilder(URI(targetOrigin + exchange.requestURI))
                .method(exchange.requestMethod, publisher)
                .apply { exchange.requestHeaders.getFirst("Authorization")?.let { header("Authorization", it) } }
                .build()
        return forwarder.send(request, HttpResponse.BodyHandlers.ofByteArray())
    }
}
