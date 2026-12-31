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
        dependenciesAllowingPrereleases: String? = null,
        autoMerge: String? = null,
        autoMergeUpdateTypes: String? = null,
    ): Result<VersionCatalogUpdates> =
        runningJob {
            val settings =
                Settings(
                    projectDirectoriesToUpdate = projectDirectoriesToUpdate,
                    dependenciesAllowingPrereleases = dependenciesAllowingPrereleases,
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
            runnerPaths.versionCatalogUpdates.writeText(Json.encodeToString(updates))
            updates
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
