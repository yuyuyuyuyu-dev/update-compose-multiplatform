package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

class UpdateJob(
    private val runnerPaths: RunnerPaths,
    private val versionSources: VersionSources,
    private val logDestination: Appendable,
) {
    private val workspace = Workspace(root = runnerPaths.workspace)

    fun run(
        projectDirectoryToUpdate: String? = null,
        autoMerge: String? = null,
        autoMergeUpdateTypes: String? = null,
    ): Result<Unit> =
        runningJob {
            val settings =
                Settings(
                    projectDirectoryToUpdate = projectDirectoryToUpdate,
                    autoMerge = autoMerge,
                    autoMergeUpdateTypes = autoMergeUpdateTypes,
                    workspace = workspace,
                )
            val planner =
                Planner(settings = settings, versionSources = versionSources, workspace = workspace, logDestination = logDestination)
            val baseCommit = workspace.git("rev-parse", "HEAD")
            val branches = planner.branchUpdates().filter { it.units.isNotEmpty() }
            val handover =
                buildJsonObject {
                    put("base", baseCommit)
                    put(
                        "branches",
                        buildJsonObject {
                            branches.forEach { branch ->
                                put(
                                    branch.name,
                                    updateBranch(settings = settings, planner = planner, baseCommit = baseCommit, update = branch),
                                )
                            }
                        },
                    )
                }
            File(runnerPaths.temp, HANDOVER_FILE).writeText(handover.toString())
        }

    private fun updateBranch(
        settings: Settings,
        planner: Planner,
        baseCommit: String,
        update: BranchUpdate,
    ): JsonObject {
        workspace.git("checkout", "--quiet", "--force", "--detach", baseCommit)
        workspace.file(path = settings.projectPath(path = CATALOG_PATH)).writeText(planner.catalog(update = update))
        val lockFiles = projectLockFiles(settings = settings, workspace = workspace)
        if (lockFiles.isNotEmpty()) {
            workspace.gradlew(directory = settings.directory, tasks = lockFiles.values.toList())
        }
        val files = listOf(settings.projectPath(path = CATALOG_PATH)) + lockFiles.keys
        return buildJsonObject { files.forEach { put(it, workspace.file(path = it).readText()) } }
    }
}
