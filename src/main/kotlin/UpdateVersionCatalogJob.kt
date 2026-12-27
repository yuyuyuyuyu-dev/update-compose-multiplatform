package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.json.Json

class UpdateVersionCatalogJob(
    private val runnerPaths: RunnerPaths,
    private val versionSources: VersionSources,
    private val gitHubEndpoint: GitHubEndpoint,
    private val logDestination: Appendable,
) {
    private val workspace = Workspace(root = runnerPaths.workspace)

    fun run(
        gitHubToken: String,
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
            val releaseNotes =
                ReleaseNotes(
                    mavenRepositories = MavenRepositories(urls = versionSources.mavenRepositoryUrls, logDestination = logDestination),
                    github = GitHub(endpoint = gitHubEndpoint, token = gitHubToken, logDestination = logDestination),
                )
            val updates =
                VersionCatalogUpdates(
                    baseCommit = workspace.git("rev-parse", "HEAD"),
                    projectDirectories = settings.projects.map { it.directory },
                    branches =
                        planner.plannedBranches().map { branch ->
                            BranchUpdate(
                                name = branch.name,
                                autoMerge = branch.autoMerge,
                                dependencies = dependencyUpdates(units = branch.units, releaseNotes = releaseNotes),
                                catalogs = planner.updatedCatalogs(branch = branch),
                                updatesLockFiles = branch.updatesLockFiles,
                            )
                        },
                )
            runnerPaths.temp.resolve(VERSION_CATALOG_UPDATES_FILE).writeText(Json.encodeToString(updates))
            runnerPaths.output.appendText("updates-lock-files=${updates.branches.any { it.updatesLockFiles }}\n")
        }

    private fun dependencyUpdates(
        units: List<UpdateUnit>,
        releaseNotes: ReleaseNotes,
    ): List<DependencyUpdate> {
        val releaseUrls = releaseNotes.urls(changes = units.flatMap { it.changes })
        return units.map { unit ->
            DependencyUpdate(
                name = unit.name,
                to = unit.to.toString(),
                changes =
                    unit.changes.map { change ->
                        VersionChange(
                            catalogPath = change.catalogPath,
                            label = change.slot.label,
                            dependents = change.slot.modules.map { it.coordinates },
                            from = change.slot.current.toString(),
                            to = change.to.toString(),
                            releaseUrl = releaseUrls[change],
                        )
                    },
            )
        }
    }
}
