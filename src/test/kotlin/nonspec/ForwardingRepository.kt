package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.unstartedServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.url
import java.net.HttpURLConnection

class ForwardingRepository private constructor(
    forwardTo: String,
) : AutoCloseable {
    private val server =
        unstartedServer { exchange ->
            exchange.responseHeaders.add("Location", forwardTo + exchange.requestURI.path)
            exchange.sendResponseHeaders(HttpURLConnection.HTTP_SEE_OTHER, -1)
            exchange.close()
        }

    val url: String get() = server.url

    override fun close() {
        server.stop(0)
    }

    companion object {
        fun start(forwardTo: String): ForwardingRepository = ForwardingRepository(forwardTo = forwardTo).apply { server.start() }
    }
}
