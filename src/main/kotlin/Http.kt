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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.random.Random

private const val CONNECT_TIMEOUT_SECONDS = 30L
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val MAX_ATTEMPTS = 10
private const val LONGEST_WAIT_FOR_ONE_REQUEST_MINUTES = 5L
private const val MILLIS_IN_TENTH_OF_SECOND = 100L
private const val TENTHS_IN_SECOND = 10L
private const val SHORTEST_SPREAD_OF_WAIT = 0.5
private const val LONGEST_SPREAD_OF_WAIT = 1.5
private val longestWaitWithoutRetryAfter: Duration = Duration.ofMinutes(1)
private val longestWaitForOneRequest: Duration = Duration.ofMinutes(LONGEST_WAIT_FOR_ONE_REQUEST_MINUTES)
private val clients = ConcurrentHashMap<HttpClient.Redirect, HttpClient>()
private val hosts = ConcurrentHashMap<String, Host>()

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
    redirects: HttpClient.Redirect = HttpClient.Redirect.NORMAL,
): HttpResponse<String> {
    val client = clients.computeIfAbsent(redirects, ::client)
    val host = hosts.computeIfAbsent(request.uri().authority) { Host() }
    val firstSentAt = Instant.now()
    var attempt = 1
    while (true) {
        val exchange =
            host.exchange {
                val response = client.send(request, HttpResponse.BodyHandlers.ofString())
                val throttled = isThrottled(response = response)
                Exchange(
                    response = response,
                    throttled = throttled,
                    wait =
                        if (throttled) {
                            waitBeforeRetry(
                                response = response,
                                logDestination = logDestination,
                                attempt = attempt,
                                elapsed = Duration.between(firstSentAt, Instant.now()),
                            )
                        } else {
                            null
                        },
                )
            }
        if (exchange.wait == null) {
            return exchange.response
        }
        attempt++
    }
}

private fun client(redirects: HttpClient.Redirect): HttpClient =
    HttpClient
        .newBuilder()
        .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
        .followRedirects(redirects)
        .build()

private class Exchange(
    val response: HttpResponse<String>,
    val throttled: Boolean,
    val wait: Duration?,
)

private class Host {
    private val probe = ReentrantLock()

    @Volatile
    private var refusingUntil: Instant? = null

    fun exchange(send: () -> Exchange): Exchange {
        while (true) {
            if (refusingUntil == null) {
                return recorded(exchange = send())
            }
            probe.withLock {
                if (refusingUntil != null) {
                    waitWhileRefusing()
                    return recorded(exchange = send())
                }
            }
        }
    }

    private fun waitWhileRefusing() {
        while (true) {
            val wait = refusingUntil?.let { Duration.between(Instant.now(), it) } ?: return
            if (wait <= Duration.ZERO) {
                return
            }
            Thread.sleep(wait.toMillis())
        }
    }

    @Synchronized
    private fun recorded(exchange: Exchange): Exchange {
        when {
            !exchange.throttled -> {
                refusingUntil = null
            }

            exchange.wait != null -> {
                val resumable = Instant.now() + exchange.wait
                refusingUntil = maxOf(refusingUntil ?: resumable, resumable)
            }
        }
        return exchange
    }
}

private fun waitBeforeRetry(
    response: HttpResponse<String>,
    logDestination: Appendable,
    attempt: Int,
    elapsed: Duration,
): Duration? {
    val retryAfter = retryAfter(response = response)
    val wait = retryAfter ?: spread(wait = Duration.ofSeconds(1L shl (attempt - 1)).coerceAtMost(longestWaitWithoutRetryAfter))
    val refusal = "${response.request().method()} ${response.request().uri()} answered with HTTP ${response.statusCode()}"
    val giveUp =
        when {
            attempt == MAX_ATTEMPTS -> {
                "$refusal $attempt times, so it is not sent again."
            }

            elapsed + wait > longestWaitForOneRequest -> {
                if (retryAfter == null) {
                    "$refusal after ${elapsed.seconds} seconds of retries, so it is not sent again."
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
        logDestination.appendLine(giveUp ?: "$refusal, so it is sent again in ${seconds(duration = wait)} seconds.")
    }
    return wait.takeIf { giveUp == null }
}

private fun spread(wait: Duration): Duration {
    val tenths =
        wait.toMillis() * Random.nextDouble(from = SHORTEST_SPREAD_OF_WAIT, until = LONGEST_SPREAD_OF_WAIT) / MILLIS_IN_TENTH_OF_SECOND
    return Duration.ofMillis(Math.round(tenths) * MILLIS_IN_TENTH_OF_SECOND)
}

private fun seconds(duration: Duration): String {
    val tenths = duration.toMillis() / MILLIS_IN_TENTH_OF_SECOND
    return if (tenths % TENTHS_IN_SECOND == 0L) {
        "${tenths / TENTHS_IN_SECOND}"
    } else {
        "${tenths / TENTHS_IN_SECOND}.${tenths % TENTHS_IN_SECOND}"
    }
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
