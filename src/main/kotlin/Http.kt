package dev.yuyuyuyuyu.updatecomposemultiplatform

import java.net.HttpURLConnection
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private const val CONNECT_TIMEOUT_SECONDS = 30L
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val MAX_ATTEMPTS = 5
private val longestWaitBeforeRetry: Duration = Duration.ofMinutes(1)

val client: HttpClient =
    HttpClient
        .newBuilder()
        .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

fun get(url: String): HttpRequest =
    HttpRequest
        .newBuilder(URI(url))
        .timeout(Duration.ofMinutes(1))
        .header("User-Agent", "update-compose-multiplatform")
        .GET()
        .build()

fun fetch(url: String): String {
    val response = sendRetryingWhenThrottled(request = get(url = url))
    check(response.statusCode() == HttpURLConnection.HTTP_OK) { "GET $url answered with HTTP ${response.statusCode()}." }
    return response.body()
}

fun sendRetryingWhenThrottled(request: HttpRequest): HttpResponse<String> = send(request = request, attempt = 1)

private tailrec fun send(
    request: HttpRequest,
    attempt: Int,
): HttpResponse<String> {
    val response = client.send(request, HttpResponse.BodyHandlers.ofString())
    val wait = waitBeforeRetry(response = response, attempt = attempt)
    if (wait == null || attempt == MAX_ATTEMPTS) {
        return response
    }
    Thread.sleep(wait.toMillis())
    return send(request = request, attempt = attempt + 1)
}

private fun waitBeforeRetry(
    response: HttpResponse<String>,
    attempt: Int,
): Duration? {
    val retryAfter = retryAfter(response = response)
    val throttled =
        when (response.statusCode()) {
            HTTP_TOO_MANY_REQUESTS, HttpURLConnection.HTTP_UNAVAILABLE -> true
            HttpURLConnection.HTTP_FORBIDDEN -> retryAfter != null
            else -> false
        }
    val wait = retryAfter ?: Duration.ofSeconds(1L shl (attempt - 1))
    return wait.takeIf { throttled && it <= longestWaitBeforeRetry }
}

private fun retryAfter(response: HttpResponse<String>): Duration? {
    val value =
        response
            .headers()
            .firstValue("Retry-After")
            .orElse(null)
            ?.trim()
            ?: return null
    val wait =
        value.toLongOrNull()?.let(Duration::ofSeconds)
            ?: runCatching { Duration.between(Instant.now(), ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)) }.getOrNull()
    return wait?.coerceAtLeast(Duration.ZERO)
}
