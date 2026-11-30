package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.VersionSources
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.CATALOG
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeChangelogServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeGitHubServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeGradlew
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeMavenServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRepository
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRunner
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.GitEntry
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.MANUAL_MERGE_BRANCH
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.Outcome
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.REPOSITORY
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.catalog
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.resolvedLockFile
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MultipleProjectsTest {
    @AutoClose
    private val repository = FakeRepository.initBare()

    @AutoClose
    private val gradlew = FakeGradlew()

    @AutoClose
    private val mavenServer = FakeMavenServer.start()

    @AutoClose
    private val changelogServer = FakeChangelogServer.start()

    @AutoClose
    private val gitHubServer = FakeGitHubServer.start()

    @AutoClose
    private val runner = FakeRunner()

    private val versionSources = VersionSources(changelogUrl = changelogServer.url, mavenRepositoryUrls = mavenServer.urls)

    private val gitHubEndpoint =
        GitHubEndpoint(apiUrl = gitHubServer.apiUrl, graphqlUrl = gitHubServer.graphqlUrl, repository = REPOSITORY)

    @Test
    fun `should update every listed project in one pull request`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
                GitEntry(path = "example/$CATALOG", body = catalog(ktor = "3.2.0", okio = "3.15.0")),
                GitEntry(path = "example/kotlin-js-store/wasm/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "example/gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", "3.2.0", "3.3.0")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", "3.15.0", "3.16.0")

        // Act
        val updated = runUpdateJob(projectDirectoriesToUpdate = ".\nexample\n")
        val published = runPublishJob(projectDirectoriesToUpdate = ".\nexample\n")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = catalog(ktor = "3.3.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
        assertEquals(
            expected = catalog(ktor = "3.3.0", okio = "3.16.0"),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "example/$CATALOG"),
        )
        assertEquals(
            expected = resolvedLockFile(task = "kotlinUpgradeYarnLock", catalog = catalog(ktor = "3.3.0")),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "kotlin-js-store/yarn.lock"),
        )
        assertEquals(
            expected = resolvedLockFile(task = "kotlinWasmUpgradeYarnLock", catalog = catalog(ktor = "3.3.0", okio = "3.16.0")),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "example/kotlin-js-store/wasm/yarn.lock"),
        )
        val pullRequest = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH)
        assertEquals(expected = "build(deps): update io.ktor:ktor-client-core and 1 other dependency", actual = pullRequest.title)
        assertEquals(
            expected =
                """
                Updates the dependencies in `$CATALOG`.

                | Dependency | Version | From | To |
                | --- | --- | --- | --- |
                | `io.ktor:ktor-client-core` | `versions.ktor` | `3.2.0` | `3.3.0` |

                Updates the dependencies in `example/$CATALOG`.

                | Dependency | Version | From | To |
                | --- | --- | --- | --- |
                | `io.ktor:ktor-client-core` | `versions.ktor` | `3.2.0` | `3.3.0` |
                | `com.squareup.okio:okio` | `libraries.okio` | `3.15.0` | `3.16.0` |

                - The other dependencies are the latest versions in Maven Central, the Google Maven repository and the Gradle Plugin Portal.
                - A stable version moves only to stable versions. A prerelease moves to a later prerelease of the same version, or to a stable version.
                - The lock file `kotlin-js-store/yarn.lock` was updated with `./gradlew kotlinUpgradeYarnLock`.
                - The lock file `example/kotlin-js-store/wasm/yarn.lock` was updated with `./gradlew kotlinWasmUpgradeYarnLock` in `example`.
                """.trimIndent() + "\n",
            actual = pullRequest.body,
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles =
                        mapOf(
                            "main" to emptySet(),
                            MANUAL_MERGE_BRANCH to
                                setOf(CATALOG, "kotlin-js-store/yarn.lock", "example/$CATALOG", "example/kotlin-js-store/wasm/yarn.lock"),
                        ),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                    gradleCalls = listOf("kotlinUpgradeYarnLock", "kotlinWasmUpgradeYarnLock"),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should update only the lock files of every listed project when no dependency has an update`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.3.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
                GitEntry(path = "example/$CATALOG", body = catalog(ktor = "3.3.0")),
                GitEntry(path = "example/kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "example/gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", "3.2.0", "3.3.0")

        // Act
        val updated = runUpdateJob(projectDirectoriesToUpdate = ".\nexample")
        val published = runPublishJob(projectDirectoriesToUpdate = ".\nexample")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        val pullRequest = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH)
        assertEquals(expected = "build(deps): update the lock files", actual = pullRequest.title)
        assertEquals(
            expected =
                """
                Updates the lock files. The dependencies in `$CATALOG` and `example/$CATALOG` are already up to date.

                - The lock file `kotlin-js-store/yarn.lock` was updated with `./gradlew kotlinUpgradeYarnLock`.
                - The lock file `example/kotlin-js-store/yarn.lock` was updated with `./gradlew kotlinUpgradeYarnLock` in `example`.
                """.trimIndent() + "\n",
            actual = pullRequest.body,
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles =
                        mapOf(
                            "main" to emptySet(),
                            MANUAL_MERGE_BRANCH to setOf("kotlin-js-store/yarn.lock", "example/kotlin-js-store/yarn.lock"),
                        ),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                    gradleCalls = listOf("kotlinUpgradeYarnLock", "kotlinUpgradeYarnLock"),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should fail without changing anything when a listed project has no version catalog`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", "3.2.0", "3.3.0")

        // Act
        val updated = runUpdateJob(projectDirectoriesToUpdate = ".\nexample")

        // Assert
        assertEquals(
            expected =
                "::error::example/$CATALOG does not exist. " +
                    "Pass the directories of the Compose Multiplatform projects as project-directories-to-update.",
            actual = updated.exceptionOrNull()?.message,
        )
        assertEquals(expected = Outcome(changedFiles = mapOf("main" to emptySet())), actual = outcome())
    }

    private fun runUpdateJob(projectDirectoriesToUpdate: String): Result<Unit> {
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        return UpdateJob(
            runnerPaths = runner.paths(workspace = workspace),
            versionSources = versionSources,
            logDestination = runner.log,
        ).run(projectDirectoriesToUpdate = projectDirectoriesToUpdate)
    }

    private fun runPublishJob(projectDirectoriesToUpdate: String): Result<Unit> {
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        return PublishJob(
            runnerPaths = runner.paths(workspace = workspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        ).run(token = "fake-app-token", appSlug = "fake-app", projectDirectoriesToUpdate = projectDirectoriesToUpdate)
    }

    private fun outcome(): Outcome =
        Outcome(
            changedFiles = repository.changedFiles(),
            gitHubWrites = gitHubServer.writes.toList(),
            gradleCalls = gradlew.calls(),
        )
}
