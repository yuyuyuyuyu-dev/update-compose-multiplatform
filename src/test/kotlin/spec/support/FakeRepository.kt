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
            git(staging, "add", "--", entry.path)
        }
        return this
    }

    fun commit(message: String) {
        git(
            staging,
            "-c",
            "user.name=Octocat",
            "-c",
            "user.email=octocat@example.com",
            "commit",
            "--quiet",
            "--message",
            message,
        )
        git(staging, "push", "--quiet", "origin", "main")
        if (firstCommit == null) {
            firstCommit = git(staging, "rev-parse", "HEAD")
        }
    }

    fun squashMerge(
        branch: String,
        message: String,
    ) {
        git(staging, "fetch", "--quiet", "origin", "refs/heads/$branch")
        git(staging, "merge", "--quiet", "--squash", "FETCH_HEAD")
        commit(message = message)
    }

    fun clone(destination: File) {
        git(root, "clone", "--quiet", "--depth=1", "--branch", "main", "file://${origin.path}", destination.path)
    }

    fun file(
        branch: String,
        path: String,
    ): String = git(origin, "show", "$branch:$path", trim = false)

    fun commits(branch: String): List<String> = git(origin, "log", "--format=%an <%ae> %s", "$firstCommit..$branch").lines()

    fun changedFiles(): Map<String, Set<String>> =
        git(origin, "for-each-ref", "--format=%(refname)")
            .lines()
            .filter(String::isNotEmpty)
            .associate { ref ->
                ref.removePrefix("refs/heads/") to
                    git(origin, "diff", "--name-only", checkNotNull(firstCommit), ref).lines().filter(String::isNotEmpty).toSet()
            }

    override fun close() {
        root.deleteRecursively()
    }

    companion object {
        fun initBare(): FakeRepository =
            FakeRepository()
                .apply {
                    git(root, "init", "--quiet", "--bare", "--initial-branch=main", origin.path)
                    git(root, "init", "--quiet", "--initial-branch=main", staging.path)
                    git(staging, "remote", "add", "origin", origin.path)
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
