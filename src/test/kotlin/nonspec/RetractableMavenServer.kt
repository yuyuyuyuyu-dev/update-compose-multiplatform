package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeMavenServer

class RetractableMavenServer private constructor() : FakeMavenServer() {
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

    companion object {
        fun start(): RetractableMavenServer = RetractableMavenServer().apply { server.start() }
    }
}
