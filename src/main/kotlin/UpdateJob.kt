package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

class UpdateJob(
    private val runnerPaths: RunnerPaths,
    private val logDestination: Appendable,
) {
    private val workspace = Workspace(root = runnerPaths.workspace)

    fun run(
        projectDirectoriesToUpdate: List<String> = emptyList(),
        autoMerge: String? = null,
        autoMergeUpdateTypes: String? = null,
    ): Result<Unit> =
        runningJob {
            val settings =
                Settings(
                    projectDirectoriesToUpdate = projectDirectoriesToUpdate,
                    autoMerge = autoMerge,
                    autoMergeUpdateTypes = autoMergeUpdateTypes,
                    workspace = workspace,
                )
            val availableVersions = AvailableVersions.readFrom(file = runnerPaths.temp.resolve(AVAILABLE_VERSIONS_FILE))
            val planner =
                Planner(
                    settings = settings,
                    availableVersions = availableVersions,
                    workspace = workspace,
                    logDestination = logDestination,
                )
            val branches = planner.branchUpdates().filter { it.isPlanned }
            val handover =
                buildJsonObject {
                    branches.forEach { branch ->
                        put(
                            branch.name,
                            updateBranch(
                                settings = settings,
                                planner = planner,
                                baseCommit = availableVersions.baseCommit,
                                update = branch,
                            ),
                        )
                    }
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
        val catalogs = planner.catalogs(update = update)
        catalogs.forEach { (path, text) -> workspace.file(path = path).writeText(text) }
        val lockFiles =
            settings.projects.flatMap { project ->
                val tasks = projectLockFiles(project = project, workspace = workspace)
                if (tasks.isNotEmpty()) {
                    workspace.gradlew(directory = project.directory, tasks = tasks.values.toList())
                }
                tasks.keys
            }
        val files = catalogs.keys + lockFiles
        return buildJsonObject { files.forEach { put(it, workspace.file(path = it).readText()) } }
    }
}
