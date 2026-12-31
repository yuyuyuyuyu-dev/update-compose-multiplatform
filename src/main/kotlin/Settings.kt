package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File

private val autoMergeMethods = listOf("disable", "squash", "merge", "rebase")

class Settings(
    projectDirectoriesToUpdate: List<String>,
    dependenciesAllowingPrereleases: String?,
    autoMerge: String?,
    autoMergeUpdateTypes: String?,
    workspace: Workspace,
) {
    private val autoMergeUpdateTypes = commaSeparated(text = autoMergeUpdateTypes)

    val projects: List<Project> =
        projectDirectoriesToUpdate
            .ifEmpty { listOf(".") }
            .map { Project(directoryAsPassed = it) }
            .distinctBy { it.catalogPath }
    val dependenciesAllowingPrereleases: Set<String> = onePerLine(text = dependenciesAllowingPrereleases).toSet()
    val autoMerge: String = autoMerge.orEmpty().ifEmpty { "disable" }
    val enablesAutoMerge: Boolean = this.autoMerge != "disable"

    init {
        val problems =
            buildList {
                if (this@Settings.autoMerge !in autoMergeMethods) {
                    add("auto-merge must be disable, squash, merge or rebase.")
                }
                if (enablesAutoMerge &&
                    !updateTypes.containsAll(this@Settings.autoMergeUpdateTypes.ifEmpty { listOf("") })
                ) {
                    add(
                        "auto-merge-update-types must list the update types to merge automatically, " +
                            "such as minor,patch, unless auto-merge is disable.",
                    )
                }
                projects.filterNot { workspace.file(path = it.catalogPath).isFile }.forEach {
                    add(
                        "${it.catalogPath} does not exist. " +
                            "Pass the directories of the Compose Multiplatform projects as project-directories-to-update.",
                    )
                }
            }
        check(problems.isEmpty()) { problems.joinToString("\n") }
    }

    fun autoMerges(type: String): Boolean = enablesAutoMerge && type in autoMergeUpdateTypes

    fun allowsPrereleases(modules: List<Module>): Boolean = modules.any { it.coordinates in dependenciesAllowingPrereleases }
}

fun eventField(
    event: File,
    vararg path: String,
): String {
    val root: JsonElement = Json.parseToJsonElement(event.readText())
    val value = path.fold<String, JsonElement?>(root) { element, name -> (element as? JsonObject)?.get(name) }
    return (value as? JsonPrimitive)?.contentOrNull
        ?: error("The event of this run has no ${path.joinToString(".")}.")
}

private fun onePerLine(text: String?): List<String> =
    text
        .orEmpty()
        .lines()
        .map(String::trim)
        .filter(String::isNotEmpty)

private fun commaSeparated(text: String?): List<String> =
    text
        .orEmpty()
        .split(",")
        .map(String::trim)
        .filter(String::isNotEmpty)
