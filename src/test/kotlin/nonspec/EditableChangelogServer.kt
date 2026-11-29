package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.respond
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.unstartedServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.url

class EditableChangelogServer private constructor() : AutoCloseable {
    var text: String = checkNotNull(EditableChangelogServer::class.java.getResource("/spec/changelog/paired.md")).readText()
    private val server = unstartedServer { it.respond(body = text) }

    val url: String = "${server.url}/CHANGELOG.md"

    override fun close() {
        server.stop(0)
    }

    companion object {
        fun start(): EditableChangelogServer = EditableChangelogServer().apply { server.start() }
    }
}
