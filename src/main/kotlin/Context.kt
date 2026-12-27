package dev.yuyuyuyuyu.updatecomposemultiplatform

import java.io.File

class RunnerPaths(
    val workspace: File,
    val temp: File,
    val event: File,
    val output: File,
)

class VersionSources(
    val changelogUrl: String,
    val mavenRepositoryUrls: List<String>,
)

class JobFailure(
    message: String,
) : Exception(message)

fun runningJob(job: () -> Unit): Result<Unit> =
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
