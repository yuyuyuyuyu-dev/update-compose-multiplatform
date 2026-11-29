package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

import java.io.File
import java.nio.file.Files
import kotlin.system.exitProcess

class FakeGradlew : AutoCloseable {
    private val log: File = Files.createTempFile("gradlew", ".log").toFile()

    val script: String =
        """
        #!/bin/bash
        set -eu
        log='${log.path}'
        tasks=("${'$'}@")
        '$java' -cp '$classpath' '${FakeGradlew::class.java.name}' "${'$'}log" "${'$'}{tasks[@]}"
        """.trimIndent() + "\n"

    fun calls(): List<String> = log.readLines()

    override fun close() {
        log.delete()
    }

    companion object {
        private val java: String = File(System.getProperty("java.home")).resolve("bin/java").path
        private val classpath: String = System.getProperty("java.class.path")

        private val lockFiles =
            mapOf(
                "kotlinUpgradeYarnLock" to "kotlin-js-store/yarn.lock",
                "kotlinWasmUpgradeYarnLock" to "kotlin-js-store/wasm/yarn.lock",
                "kotlinUpgradePackageLock" to "kotlin-js-store/package-lock.json",
                "kotlinWasmUpgradePackageLock" to "kotlin-js-store/wasm/package-lock.json",
            )

        @JvmStatic
        fun main(arguments: Array<String>) {
            val log = File(arguments.first())
            val tasks = arguments.drop(1)
            log.appendText(tasks.joinToString(" ") + "\n")
            tasks.forEach { task ->
                val lockFile = lockFiles[task]
                if (lockFile == null) {
                    System.err.println("The fake gradlew does not support $task.")
                    exitProcess(1)
                }
                File(lockFile).writeText(resolvedLockFile(task = task, catalog = File(CATALOG).readText()))
            }
        }
    }
}

fun resolvedLockFile(
    task: String,
    catalog: String,
): String = "Resolved by $task for:\n$catalog"
