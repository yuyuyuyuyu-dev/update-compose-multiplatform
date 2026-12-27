package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

import dev.yuyuyuyuyu.updatecomposemultiplatform.RunnerPaths
import java.io.File
import java.nio.file.Files

class FakeRunner : AutoCloseable {
    private val root: File = Files.createTempDirectory("runner").toFile()
    private val temp: File = root.resolve("temp").apply { mkdirs() }
    private val event: File = temp.resolve("event.json").apply { writeText("""{"repository":{"default_branch":"main"}}""") }
    private val output: File = temp.resolve("output").apply { createNewFile() }
    private var workspaceCount = 0
    val log = StringBuilder()

    fun newWorkspace(): File {
        workspaceCount += 1
        return root.resolve("workspace-$workspaceCount").apply { mkdirs() }
    }

    fun paths(workspace: File): RunnerPaths = RunnerPaths(workspace = workspace, temp = temp, event = event, output = output)

    override fun close() {
        root.deleteRecursively()
    }
}
