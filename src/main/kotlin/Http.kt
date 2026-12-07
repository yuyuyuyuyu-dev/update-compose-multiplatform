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
private const val MAX_ATTEMPTS = 10
private const val LONGEST_WAIT_FOR_ONE_REQUEST_MINUTES = 5L
private val longestWaitWithoutRetryAfter: Duration = Duration.ofMinutes(1)
private val longestWaitForOneRequest: Duration = Duration.ofMinutes(LONGEST_WAIT_FOR_ONE_REQUEST_MINUTES)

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

fun fetch(
    url: String,
    logDestination: Appendable,
): String {
    val response = sendRetryingWhenThrottled(request = get(url = url), logDestination = logDestination)
    check(response.statusCode() == HttpURLConnection.HTTP_OK) { "GET $url answered with HTTP ${response.statusCode()}." }
    return response.body()
}

fun sendRetryingWhenThrottled(
    request: HttpRequest,
    logDestination: Appendable,
): HttpResponse<String> = send(request = request, logDestination = logDestination, attempt = 1, waited = Duration.ZERO)

private tailrec fun send(
    request: HttpRequest,
    logDestination: Appendable,
    attempt: Int,
    waited: Duration,
): HttpResponse<String> {
    val response = client.send(request, HttpResponse.BodyHandlers.ofString())
    val wait =
        if (isThrottled(response = response)) {
            waitBeforeRetry(response = response, logDestination = logDestination, attempt = attempt, waited = waited)
        } else {
            null
        }
    if (wait == null) {
        return response
    }
    Thread.sleep(wait.toMillis())
    return send(request = request, logDestination = logDestination, attempt = attempt + 1, waited = waited + wait)
}

private fun waitBeforeRetry(
    response: HttpResponse<String>,
    logDestination: Appendable,
    attempt: Int,
    waited: Duration,
): Duration? {
    val retryAfter = retryAfter(response = response)
    val wait = retryAfter ?: Duration.ofSeconds(1L shl (attempt - 1)).coerceAtMost(longestWaitWithoutRetryAfter)
    val refusal = "${response.request().method()} ${response.request().uri()} answered with HTTP ${response.statusCode()}"
    val giveUp =
        when {
            attempt == MAX_ATTEMPTS -> {
                "$refusal $attempt times, so it is not sent again."
            }

            waited + wait > longestWaitForOneRequest -> {
                if (retryAfter == null) {
                    "$refusal after ${waited.seconds} seconds of retries, so it is not sent again."
                } else {
                    "$refusal and asked to wait ${retryAfter.seconds} seconds, " +
                        "which would make more than ${longestWaitForOneRequest.toMinutes()} minutes of waiting, so it is not sent again."
                }
            }

            else -> {
                null
            }
        }
    synchronized(logDestination) {
        logDestination.appendLine(giveUp ?: "$refusal, so it is sent again in ${wait.seconds} seconds.")
    }
    return wait.takeIf { giveUp == null }
}

private fun isThrottled(response: HttpResponse<String>): Boolean =
    when (response.statusCode()) {
        HTTP_TOO_MANY_REQUESTS, HttpURLConnection.HTTP_UNAVAILABLE -> true
        HttpURLConnection.HTTP_FORBIDDEN -> retryAfter(response = response) != null
        else -> false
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
