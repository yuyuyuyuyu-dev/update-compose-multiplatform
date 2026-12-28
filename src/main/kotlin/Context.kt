package dev.yuyuyuyuyu.updatecomposemultiplatform

import java.io.File

class RunnerPaths(
    val workspace: File,
    val event: File,
    val versionCatalogUpdates: File,
    val lockFiles: File,
)

class VersionSources(
    val changelogUrl: String,
    val mavenRepositoryUrls: List<String>,
)

class JobFailure(
    message: String,
) : Exception(message)

fun <T> runningJob(job: () -> T): Result<T> =
    try {
        Result.success(job())
    } catch (failure: IllegalStateException) {
        val errors =
            failure.message
                .orEmpty()
                .lines()
                .joinToString("\n") { "::error::$it" }
        Result.failure(JobFailure(message = errors))
    }
