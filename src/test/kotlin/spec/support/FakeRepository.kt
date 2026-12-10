package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

import java.io.File
import java.nio.file.Files

const val MANUAL_MERGE_BRANCH = "chore/update-dependencies"
const val AUTO_MERGE_BRANCH = "chore/update-dependencies-auto-merge"
const val CATALOG = "gradle/libs.versions.toml"

class GitEntry(
    val path: String,
    val body: String,
    val executable: Boolean = false,
)

class FakeRepository private constructor() : AutoCloseable {
    private val root: File = Files.createTempDirectory("repository").toFile()
    private val origin: File = root.resolve("origin.git")
    private val staging: File = root.resolve("staging")
    private var firstCommit: String? = null

    fun add(vararg entries: GitEntry): FakeRepository {
        entries.forEach { entry ->
            staging
                .resolve(entry.path)
                .apply {
                    parentFile.mkdirs()
                    writeText(entry.body)
                    setExecutable(entry.executable)
                }
            git(directory = staging, "add", "--", entry.path)
        }
        return this
    }

    fun commit(message: String) {
        git(
            directory = staging,
            "-c",
            "user.name=Octocat",
            "-c",
            "user.email=octocat@example.com",
            "commit",
            "--quiet",
            "--message",
            message,
        )
        git(directory = staging, "push", "--quiet", "origin", "main")
        if (firstCommit == null) {
            firstCommit = git(directory = staging, "rev-parse", "HEAD")
        }
    }

    fun squashMerge(
        branch: String,
        message: String,
    ) {
        git(directory = staging, "fetch", "--quiet", "origin", "refs/heads/$branch")
        git(directory = staging, "merge", "--quiet", "--squash", "FETCH_HEAD")
        commit(message = message)
    }

    fun pushCommit(
        branch: String,
        message: String,
        vararg entries: GitEntry,
    ) {
        git(directory = staging, "fetch", "--quiet", "origin", "refs/heads/$branch")
        git(directory = staging, "checkout", "--quiet", "--detach", "FETCH_HEAD")
        add(*entries)
        git(
            directory = staging,
            "-c",
            "user.name=Octocat",
            "-c",
            "user.email=octocat@example.com",
            "commit",
            "--quiet",
            "--message",
            message,
        )
        git(directory = staging, "push", "--quiet", "origin", "HEAD:refs/heads/$branch")
        git(directory = staging, "checkout", "--quiet", "main")
    }

    fun amendCommit(
        branch: String,
        vararg entries: GitEntry,
    ) {
        git(directory = staging, "fetch", "--quiet", "origin", "refs/heads/$branch")
        git(directory = staging, "checkout", "--quiet", "--detach", "FETCH_HEAD")
        add(*entries)
        git(
            directory = staging,
            "-c",
            "user.name=Octocat",
            "-c",
            "user.email=octocat@example.com",
            "commit",
            "--quiet",
            "--amend",
            "--no-edit",
        )
        git(directory = staging, "push", "--quiet", "--force", "origin", "HEAD:refs/heads/$branch")
        git(directory = staging, "checkout", "--quiet", "main")
    }

    fun clone(destination: File) {
        git(directory = root, "clone", "--quiet", "--depth=1", "--branch", "main", "file://${origin.path}", destination.path)
    }

    fun file(
        branch: String,
        path: String,
    ): String = git(directory = origin, "show", "$branch:$path", trim = false)

    fun commits(branch: String): List<String> = git(directory = origin, "log", "--format=%an <%ae> %s", "$firstCommit..$branch").lines()

    fun changedFiles(): Map<String, Set<String>> =
        git(directory = origin, "for-each-ref", "--format=%(refname)")
            .lines()
            .filter(String::isNotEmpty)
            .associate { ref ->
                ref.removePrefix("refs/heads/") to
                    git(
                        directory = origin,
                        "diff",
                        "--name-only",
                        checkNotNull(firstCommit),
                        ref,
                    )
                        .lines()
                        .filter(String::isNotEmpty)
                        .toSet()
            }

    override fun close() {
        root.deleteRecursively()
    }

    companion object {
        fun initBare(): FakeRepository =
            FakeRepository()
                .apply {
                    git(directory = root, "init", "--quiet", "--bare", "--initial-branch=main", origin.path)
                    git(directory = root, "init", "--quiet", "--initial-branch=main", staging.path)
                    git(directory = staging, "remote", "add", "origin", origin.path)
                }
    }
}

fun git(
    directory: File,
    vararg arguments: String,
    trim: Boolean = true,
): String {
    val process =
        ProcessBuilder(listOf("git") + arguments)
            .directory(directory)
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
    val output = process.inputStream.bufferedReader().readText()
    check(process.waitFor() == 0) { "git ${arguments.joinToString(" ")} failed." }
    return if (trim) output.trim() else output
}
