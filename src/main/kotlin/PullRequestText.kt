package dev.yuyuyuyuyu.updatecomposemultiplatform

fun title(units: List<UpdateUnit>): String {
    val first = units.firstOrNull() ?: return "build(deps): update the lock files"
    return when (val others = units.size - 1) {
        0 -> "build(deps): update ${first.name} to ${first.to}"
        1 -> "build(deps): update ${first.name} and 1 other dependency"
        else -> "build(deps): update ${first.name} and $others other dependencies"
    }
}

fun body(
    catalogs: List<String>,
    units: List<UpdateUnit>,
    releaseUrls: Map<Change, String>,
    lockFiles: List<LockFiles>,
): String =
    buildString {
        if (units.isEmpty()) {
            appendLine("Updates the lock files. The dependencies in ${listed(items = catalogs.map { "`$it`" })} are already up to date.")
            appendLine()
        } else {
            appendDependencies(catalogs = catalogs, units = units, releaseUrls = releaseUrls)
        }
        lockFiles.forEach { appendLine(lockFileLine(lockFiles = it)) }
    }

private fun StringBuilder.appendDependencies(
    catalogs: List<String>,
    units: List<UpdateUnit>,
    releaseUrls: Map<Change, String>,
) {
    val changes = units.flatMap { it.changes }
    catalogs.forEach { catalog ->
        val changesInCatalog = changes.filter { it.catalogPath == catalog }
        if (changesInCatalog.isNotEmpty()) {
            appendLine("Updates the dependencies in `$catalog`.")
            appendLine()
            appendLine("| Dependency | Version | From | To |")
            appendLine("| --- | --- | --- | --- |")
            changesInCatalog.forEach { appendLine(row(change = it, releaseUrl = releaseUrls[it])) }
            appendLine()
        }
    }
    if (units.any { it.name == COMPOSE_NAME }) {
        append("- Compose Multiplatform is the latest release in the Compose Multiplatform CHANGELOG ")
        append("that it can move to, and the libraries paired with it are the versions ")
        appendLine("that the CHANGELOG lists for that release.")
    }
    if (units.any { it.name != COMPOSE_NAME }) {
        append("- The other dependencies are the latest versions in Maven Central, ")
        appendLine("the Google Maven repository and the Gradle Plugin Portal.")
    }
    append("- A stable version moves only to stable versions. ")
    appendLine("A prerelease moves to a later prerelease of the same version, or to a stable version.")
}

private fun row(
    change: Change,
    releaseUrl: String?,
): String {
    val dependents = change.slot.modules.joinToString(", ") { "`${it.coordinates}`" }
    val to = releaseUrl?.let { "[`${change.to}`]($it)" } ?: "`${change.to}`"
    return "| $dependents | `${change.slot.label}` | `${change.slot.current}` | $to |"
}

private fun lockFileLine(lockFiles: LockFiles): String {
    val command = if (lockFiles.project.isAtRoot) "`${lockFiles.command}`" else "`${lockFiles.command}` in `${lockFiles.project.directory}`"
    val files = listed(items = lockFiles.changed.map { "`$it`" })
    return when (lockFiles.changed.size) {
        0 -> "- $command changed no lock file."
        1 -> "- The lock file $files was updated with $command."
        else -> "- The lock files $files were updated with $command."
    }
}

fun listed(items: List<String>): String =
    if (items.size < 2) items.joinToString() else "${items.dropLast(1).joinToString(", ")} and ${items.last()}"
