package dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support

import java.io.File
import java.nio.file.Files

class FakeGradlew : AutoCloseable {
    private val log: File = Files.createTempFile("gradlew", ".log").toFile()

    val script: String =
        """
        #!/usr/bin/env python3
        import sys
        from pathlib import Path

        log = Path('${log.path}')
        tasks = sys.argv[1:]
        lock_files = {
            "kotlinUpgradeYarnLock": "kotlin-js-store/yarn.lock",
            "kotlinWasmUpgradeYarnLock": "kotlin-js-store/wasm/yarn.lock",
            "kotlinUpgradePackageLock": "kotlin-js-store/package-lock.json",
            "kotlinWasmUpgradePackageLock": "kotlin-js-store/wasm/package-lock.json",
        }

        with log.open("a") as calls:
            calls.write(" ".join(tasks) + "\n")
        unsupported_tasks = [task for task in tasks if task not in lock_files]
        if unsupported_tasks:
            sys.exit(f"The fake gradlew does not support {', '.join(unsupported_tasks)}.")
        for task in tasks:
            catalog = Path("$CATALOG").read_text()
            Path(lock_files[task]).write_text(f"Resolved by {task} for:\n{catalog}")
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
