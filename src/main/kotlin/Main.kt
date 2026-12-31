package dev.yuyuyuyuyu.updatecomposemultiplatform

import java.io.File
import kotlin.system.exitProcess

private val versionSources =
    VersionSources(
        changelogUrl = "https://raw.githubusercontent.com/JetBrains/compose-multiplatform/master/CHANGELOG.md",
        mavenRepositoryUrls =
            listOf(
                "https://repo.maven.apache.org/maven2",
                "https://dl.google.com/dl/android/maven2",
                "https://plugins.gradle.org/m2",
            ),
    )

fun main(arguments: Array<String>) {
    val environment = System.getenv()
    val temp = File(environment.getValue("RUNNER_TEMP"))
    val runnerPaths =
        RunnerPaths(
            workspace = File(environment.getValue("GITHUB_WORKSPACE")),
            event = File(environment.getValue("GITHUB_EVENT_PATH")),
            versionCatalogUpdates = temp.resolve("version-catalog-updates.json"),
            lockFiles = temp.resolve("lock-files.json"),
        )
    val gitHubEndpoint =
        GitHubEndpoint(
            apiUrl = environment.getValue("GITHUB_API_URL"),
            graphqlUrl = environment.getValue("GITHUB_GRAPHQL_URL"),
            repository = environment.getValue("GITHUB_REPOSITORY"),
        )
    val result =
        when (arguments.single()) {
            "update-version-catalog" -> {
                UpdateVersionCatalogJob(
                    runnerPaths = runnerPaths,
                    versionSources = versionSources,
                    gitHubEndpoint = gitHubEndpoint,
                    logDestination = System.out,
                )
                    .run(
                        gitHubToken = environment.getValue("GITHUB_TOKEN"),
                        projectDirectoriesToUpdate =
                            environment["PROJECT_DIRECTORIES_TO_UPDATE"].orEmpty().lines().map(String::trim).filter(String::isNotEmpty),
                        dependenciesAllowingPrereleases = environment["DEPENDENCIES_ALLOWING_PRERELEASES"],
                        autoMerge = environment["AUTO_MERGE"],
                        autoMergeUpdateTypes = environment["AUTO_MERGE_UPDATE_TYPES"],
                    )
                    .onSuccess { updates ->
                        File(environment.getValue("GITHUB_OUTPUT")).appendText("updates-lock-files=${updates.updatesLockFiles}\n")
                    }
            }

            "update-lock-files" -> {
                UpdateLockFilesJob(runnerPaths = runnerPaths).run()
            }

            "publish" -> {
                PublishJob(runnerPaths = runnerPaths, gitHubEndpoint = gitHubEndpoint, logDestination = System.out)
                    .run(appToken = environment["APP_TOKEN"], appSlug = environment["APP_SLUG"])
            }

            "move-major-tag" -> {
                MoveMajorTagJob(runnerPaths = runnerPaths).run()
            }

            else -> {
                error("Pass update-version-catalog, update-lock-files, publish or move-major-tag.")
            }
        }
    result.onFailure { println(it.message) }
    exitProcess(if (result.isSuccess) 0 else 1)
}
