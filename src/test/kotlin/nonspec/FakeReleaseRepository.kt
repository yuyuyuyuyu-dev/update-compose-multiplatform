package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.git
import java.io.File
import java.nio.file.Files

class FakeReleaseRepository private constructor() : AutoCloseable {
    private val root: File = Files.createTempDirectory("release-repository").toFile()
    private val origin = root.resolve("origin.git")
    private lateinit var releaseTag: String

    fun release(tag: String) {
        releaseTag = tag
        val fixture = root.resolve("fixture")
        git(directory = root, "init", "--quiet", "--initial-branch=main", fixture.path)
        commit(directory = fixture, message = "Earlier release")
        git(directory = fixture, "tag", "v1.9.0")
        git(directory = fixture, "tag", "v1")
        commit(directory = fixture, message = "Prerelease")
        git(directory = fixture, "tag", "v1.9.1-rc.1")
        commit(directory = fixture, message = "New release")
        git(directory = fixture, "tag", tag)
        git(directory = fixture, "push", "--quiet", origin.path, "main", "--tags")
    }

    fun clone(destination: File) {
        git(directory = destination, "init", "--quiet", "--initial-branch=main")
        git(directory = destination, "remote", "add", "origin", origin.path)
        git(directory = destination, "fetch", "--quiet", "--depth=1", "origin", "+refs/tags/$releaseTag:refs/tags/$releaseTag")
        git(directory = destination, "checkout", "--quiet", "--force", "refs/tags/$releaseTag")
    }

    fun tags(): List<String> = git(directory = origin, "for-each-ref", "--format=%(refname:short) %(subject)", "refs/tags").lines()

    override fun close() {
        root.deleteRecursively()
    }

    companion object {
        fun initBare(): FakeReleaseRepository =
            FakeReleaseRepository().apply { git(directory = root, "init", "--quiet", "--bare", "--initial-branch=main", origin.path) }
    }

    private fun commit(
        directory: File,
        message: String,
    ) {
        git(
            directory = directory,
            "-c",
            "user.name=Octocat",
            "-c",
            "user.email=octocat@example.com",
            "commit",
            "--quiet",
            "--allow-empty",
            "--message",
            message,
        )
    }
}
