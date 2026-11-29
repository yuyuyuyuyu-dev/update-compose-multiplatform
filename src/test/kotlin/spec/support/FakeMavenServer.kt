package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

import java.util.concurrent.ConcurrentHashMap

class FakeMavenServer private constructor() : AutoCloseable {
    private val metadata = ConcurrentHashMap<String, String>()
    private val server = unstartedServer { it.respond(body = metadata[it.requestURI.path.removePrefix("/")]) }

    val urls: List<String> = listOf("central", "google", "plugins").map { "${server.url}/$it" }

    fun publish(
        coordinates: String,
        vararg versions: String,
        repository: String = "central",
    ) {
        val (group, name) = coordinates.split(":")
        put(repository = repository, group = group, name = name, versions = versions.toList())
    }

    fun publishPlugin(
        id: String,
        vararg versions: String,
        repository: String = "plugins",
    ) {
        put(repository = repository, group = id, name = "$id.gradle.plugin", versions = versions.toList())
    }

    override fun close() {
        server.stop(0)
    }

    companion object {
        fun start(): FakeMavenServer = FakeMavenServer().apply { server.start() }
    }

    private fun put(
        repository: String,
        group: String,
        name: String,
        versions: List<String>,
    ) {
        metadata["$repository/${group.replace('.', '/')}/$name/maven-metadata.xml"] =
            buildString {
                appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
                appendLine("<metadata>")
                appendLine("  <groupId>$group</groupId>")
                appendLine("  <artifactId>$name</artifactId>")
                appendLine("  <versioning>")
                appendLine("    <versions>")
                versions.forEach { appendLine("      <version>$it</version>") }
                appendLine("    </versions>")
                appendLine("  </versioning>")
                appendLine("</metadata>")
            }
    }
}
