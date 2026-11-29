package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

import java.io.File
import java.nio.file.Files

class FakeGradlew : AutoCloseable {
    private val log: File = Files.createTempFile("gradlew", ".log").toFile()

    val script: String =
        """
        #!/bin/sh
        set -eu
        echo "${'$'}*" >> '${log.path}'
        for task in "${'$'}@"; do
          case "${'$'}task" in
            kotlinUpgradeYarnLock) lock=kotlin-js-store/yarn.lock ;;
            kotlinWasmUpgradeYarnLock) lock=kotlin-js-store/wasm/yarn.lock ;;
            kotlinUpgradePackageLock) lock=kotlin-js-store/package-lock.json ;;
            kotlinWasmUpgradePackageLock) lock=kotlin-js-store/wasm/package-lock.json ;;
            *) echo "The fake gradlew does not support ${'$'}task." >&2; exit 1 ;;
          esac
          { echo "Resolved by ${'$'}task for:"; cat gradle/libs.versions.toml; } > "${'$'}lock"
        done
        """.trimIndent() + "\n"

    fun calls(): List<String> = log.readLines()

    override fun close() {
        log.delete()
    }
}

fun resolvedLockFile(
    task: String,
    catalog: String,
): String = "Resolved by $task for:\n$catalog"
