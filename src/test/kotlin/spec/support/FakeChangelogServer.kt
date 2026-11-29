package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

class FakeChangelogServer private constructor() : AutoCloseable {
    private val text: String = checkNotNull(FakeChangelogServer::class.java.getResource("/spec/changelog/paired.md")).readText()
    private val server = unstartedServer { it.respond(body = text) }

    val url: String = "${server.url}/CHANGELOG.md"

    override fun close() {
        server.stop(0)
    }

    companion object {
        fun start(): FakeChangelogServer = FakeChangelogServer().apply { server.start() }
    }
}
