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
            val planner =
                Planner(settings = settings, versionSources = versionSources, workspace = workspace, logDestination = logDestination)
            val baseCommit = workspace.git("rev-parse", "HEAD")
            val branches = planner.branchUpdates().filter { it.isPlanned }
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
