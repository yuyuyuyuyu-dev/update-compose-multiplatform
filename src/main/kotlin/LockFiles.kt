package dev.yuyuyuyuyu.updatecomposemultiplatform

const val LOCK_FILES_FILE = "lock-files.json"

private val lockFileTasks =
    mapOf(
        "kotlin-js-store/yarn.lock" to "kotlinUpgradeYarnLock",
        "kotlin-js-store/wasm/yarn.lock" to "kotlinWasmUpgradeYarnLock",
        "kotlin-js-store/package-lock.json" to "kotlinUpgradePackageLock",
        "kotlin-js-store/wasm/package-lock.json" to "kotlinWasmUpgradePackageLock",
    )

class LockFiles(
    val project: Project,
    val command: String,
    val changed: List<String>,
)

fun projectLockFiles(
    project: Project,
    workspace: Workspace,
): Map<String, String> {
    val tracked =
        workspace
            .git("ls-files", "-z", "--", project.path(path = "kotlin-js-store"))
            .split("\u0000")
            .toSet()
    return lockFileTasks.mapKeys { project.path(path = it.key) }.filterKeys { it in tracked }
}

fun lockFileCommand(lockFiles: Map<String, String>): String = (listOf("./gradlew") + lockFiles.values).joinToString(" ")
