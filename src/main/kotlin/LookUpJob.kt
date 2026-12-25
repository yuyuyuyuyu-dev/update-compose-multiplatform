package dev.yuyuyuyuyu.updatecomposemultiplatform

class LookUpJob(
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
            val changelog = fetch(url = versionSources.changelogUrl, logDestination = logDestination)
            val slots =
                CatalogSlots(
                    projects = settings.projects,
                    groups = Changelog(text = changelog).libraryGroups(),
                    workspace = workspace,
                )
            AvailableVersions(
                baseCommit = workspace.git("rev-parse", "HEAD"),
                changelog = changelog,
                ofModules =
                    MavenRepositories(urls = versionSources.mavenRepositoryUrls, logDestination = logDestination)
                        .versions(modules = slots.notPairedWithCompose.values.flatten().flatMap { it.modules }.distinct()),
            )
                .writeTo(file = runnerPaths.temp.resolve(AVAILABLE_VERSIONS_FILE))
        }
}
