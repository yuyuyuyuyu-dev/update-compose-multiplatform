package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

import java.util.concurrent.ConcurrentHashMap

class FakeMavenServer private constructor() : AutoCloseable {
    private val files = ConcurrentHashMap<String, String>()
    private val releasedVersions = mutableMapOf<String, MutableList<String>>()
    private val server = unstartedServer { it.respond(body = files[it.requestURI.path.removePrefix("/")]) }

    val urls: List<String> = listOf("central", "google", "plugins").map { "${server.url}/$it" }

    fun publish(
        coordinates: String,
        version: String,
        sourceUrl: String? = null,
        repository: String = "central",
    ) {
        val (group, name) = coordinates.split(":")
        val pom =
            buildString {
                appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
                appendLine("<project>")
                appendLine("  <groupId>$group</groupId>")
                appendLine("  <artifactId>$name</artifactId>")
                appendLine("  <version>$version</version>")
                appendLine("  <url>https://example.com/$name</url>")
                sourceUrl?.let {
                    appendLine("  <scm>")
                    appendLine("    <url>$it</url>")
                    appendLine("  </scm>")
                }
                appendLine("</project>")
            }
        release(repository = repository, group = group, name = name, version = version, pom = pom)
    }

    fun publishPlugin(
        id: String,
        version: String,
        implementation: String,
        sourceUrl: String? = null,
        repository: String = "plugins",
    ) {
        publish(coordinates = implementation, version = version, sourceUrl = sourceUrl, repository = repository)
        val (implementationGroup, implementationName) = implementation.split(":")
        val markerPom =
            buildString {
                appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
                appendLine("<project>")
                appendLine("  <groupId>$id</groupId>")
                appendLine("  <artifactId>$id.gradle.plugin</artifactId>")
                appendLine("  <version>$version</version>")
                appendLine("  <dependencies>")
                appendLine("    <dependency>")
                appendLine("      <groupId>$implementationGroup</groupId>")
                appendLine("      <artifactId>$implementationName</artifactId>")
                appendLine("      <version>$version</version>")
                appendLine("    </dependency>")
                appendLine("  </dependencies>")
                appendLine("</project>")
            }
        release(repository = repository, group = id, name = "$id.gradle.plugin", version = version, pom = markerPom)
    }

    @Synchronized
    fun unpublish(
        coordinates: String,
        version: String,
        repository: String = "central",
    ) {
        val (group, name) = coordinates.split(":")
        val directory = "$repository/${group.replace('.', '/')}/$name"
        files.remove("$directory/$version/$name-$version.pom")
        releasedVersions.getValue(directory).remove(version)
        writeMetadata(directory = directory, group = group, name = name)
    }

    override fun close() {
        server.stop(0)
    }

    companion object {
        fun start(): FakeMavenServer = FakeMavenServer().apply { server.start() }
    }

    @Synchronized
    private fun release(
        repository: String,
        group: String,
        name: String,
        version: String,
        pom: String,
    ) {
        val directory = "$repository/${group.replace('.', '/')}/$name"
        files["$directory/$version/$name-$version.pom"] = pom
        releasedVersions.getOrPut(directory) { mutableListOf() }.add(version)
        writeMetadata(directory = directory, group = group, name = name)
    }

    private fun writeMetadata(
        directory: String,
        group: String,
        name: String,
    ) {
        files["$directory/maven-metadata.xml"] =
            buildString {
                appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
                appendLine("<metadata>")
                appendLine("  <groupId>$group</groupId>")
                appendLine("  <artifactId>$name</artifactId>")
                appendLine("  <versioning>")
                appendLine("    <versions>")
                releasedVersions.getValue(directory).forEach { appendLine("      <version>$it</version>") }
                appendLine("    </versions>")
                appendLine("  </versioning>")
                appendLine("</metadata>")
            }
    }
}
