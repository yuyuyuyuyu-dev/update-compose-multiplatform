package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.json.Json

class UpdateLockFilesJob(
    private val runnerPaths: RunnerPaths,
) {
    private val workspace = Workspace(root = runnerPaths.workspace)

    fun run(): Result<Unit> =
        runningJob {
            val updates =
                Json.decodeFromString<VersionCatalogUpdates>(runnerPaths.temp.resolve(VERSION_CATALOG_UPDATES_FILE).readText())
            val projects = updates.projectDirectories.map { Project(directoryAsPassed = it) }
            val lockFiles =
                updates.branches.filter { it.updatesLockFiles }.associate { branch ->
                    branch.name to updatedLockFiles(projects = projects, baseCommit = updates.baseCommit, branch = branch)
                }
            runnerPaths.temp.resolve(LOCK_FILES_FILE).writeText(Json.encodeToString(lockFiles))
        }

    private fun updatedLockFiles(
        projects: List<Project>,
        baseCommit: String,
        branch: BranchUpdate,
    ): Map<String, String> {
        workspace.git("checkout", "--quiet", "--force", "--detach", baseCommit)
        branch.catalogs.forEach { (path, text) -> workspace.file(path = path).writeText(text) }
        return projects
            .flatMap { project ->
                val tasks = projectLockFiles(project = project, workspace = workspace)
                if (tasks.isNotEmpty()) {
                    workspace.gradlew(directory = project.directory, tasks = tasks.values.toList())
                }
                tasks.keys
            }
            .associateWith { workspace.file(path = it).readText() }
    }
}
