package dev.yuyuyuyuyu.updatecomposemultiplatform.spec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.LookUpJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.VersionSources
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.CATALOG
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeChangelogServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeGitHubServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeGradlew
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeMavenServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakePullRequest
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRepository
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRunner
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.GitEntry
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.MANUAL_MERGE_BRANCH
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.Outcome
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.REPOSITORY
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.catalog
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PullRequestSpec {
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
    fun `should open a pull request`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val lookUpWorkspace = runner.newWorkspace()
        repository.clone(destination = lookUpWorkspace)
        val lookUp =
            LookUpJob(
                runnerPaths = runner.paths(workspace = lookUpWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val lookedUp = lookUp.run()
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        val pullRequest = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH)
        assertEquals(
            expected =
                FakePullRequest(
                    number = 1,
                    head = MANUAL_MERGE_BRANCH,
                    base = "main",
                    title = "build(deps): update io.ktor:ktor-client-core to 3.3.0",
                    body = pullRequest.body,
                ),
            actual = pullRequest,
        )
        assertEquals(
            expected =
                listOf(
                    "fake-app[bot] <41898282+fake-app[bot]@users.noreply.github.com> " +
                        "build(deps): update io.ktor:ktor-client-core to 3.3.0",
                ),
            actual = repository.commits(branch = MANUAL_MERGE_BRANCH),
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), MANUAL_MERGE_BRANCH to setOf(CATALOG)),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should describe the updates and link their GitHub releases in the pull request body`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(compose = "1.10.0", ktor = "3.2.0", okio = "3.15.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(
            coordinates = "io.ktor:ktor-client-core",
            version = "3.3.0",
            sourceUrl = "https://github.com/ktorio/ktor.git",
        )
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.15.0")
        mavenServer.publish(
            coordinates = "com.squareup.okio:okio",
            version = "3.16.0",
            sourceUrl = "https://github.com/square/okio/",
        )
        mavenServer.publishPlugin(
            id = "org.jetbrains.compose",
            version = "1.10.1",
            implementation = "org.jetbrains.compose:compose-gradle-plugin",
            sourceUrl = "https://github.com/JetBrains/compose-multiplatform",
        )
        gitHubServer.publishRelease(repository = "JetBrains/compose-multiplatform", tag = "v1.10.1")
        gitHubServer.publishRelease(repository = "ktorio/ktor", tag = "3.3.0")
        gitHubServer.publishRelease(repository = "square/okio", tag = "parent-3.16.0")
        val lookUpWorkspace = runner.newWorkspace()
        repository.clone(destination = lookUpWorkspace)
        val lookUp =
            LookUpJob(
                runnerPaths = runner.paths(workspace = lookUpWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val lookedUp = lookUp.run()
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected =
                """
                Updates the dependencies in `gradle/libs.versions.toml`.

                | Dependency | Version | From | To |
                | --- | --- | --- | --- |
                | `org.jetbrains.compose` | `versions.composeMultiplatform` | `1.10.0` | [`1.10.1`](https://github.com/JetBrains/compose-multiplatform/releases/tag/v1.10.1) |
                | `io.ktor:ktor-client-core` | `versions.ktor` | `3.2.0` | [`3.3.0`](https://github.com/ktorio/ktor/releases/tag/3.3.0) |
                | `com.squareup.okio:okio` | `libraries.okio` | `3.15.0` | `3.16.0` |

                - Compose Multiplatform is the latest release in the Compose Multiplatform CHANGELOG that it can move to, and the libraries paired with it are the versions that the CHANGELOG lists for that release.
                - The other dependencies are the latest versions in Maven Central, the Google Maven repository and the Gradle Plugin Portal.
                - A stable version moves only to stable versions. A prerelease moves to a later prerelease of the same version, or to a stable version.
                - The lock file `kotlin-js-store/yarn.lock` was updated with `./gradlew kotlinUpgradeYarnLock`.
                """.trimIndent() + "\n",
            actual = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH).body,
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), MANUAL_MERGE_BRANCH to setOf(CATALOG, "kotlin-js-store/yarn.lock")),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                    gradleCalls = listOf("kotlinUpgradeYarnLock"),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should update the open pull request when a newer version is released`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val earlierLookUpWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierLookUpWorkspace)
        LookUpJob(
            runnerPaths = runner.paths(workspace = earlierLookUpWorkspace),
            versionSources = versionSources,
            logDestination = runner.log,
        )
            .run()
        val earlierUpdateWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierUpdateWorkspace)
        UpdateJob(
            runnerPaths = runner.paths(workspace = earlierUpdateWorkspace),
            logDestination = runner.log,
        )
            .run()
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(token = "fake-app-token", appSlug = "fake-app")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0")
        val lookUpWorkspace = runner.newWorkspace()
        repository.clone(destination = lookUpWorkspace)
        val lookUp =
            LookUpJob(
                runnerPaths = runner.paths(workspace = lookUpWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val lookedUp = lookUp.run()
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected =
                FakePullRequest(
                    number = 1,
                    head = MANUAL_MERGE_BRANCH,
                    base = "main",
                    title = "build(deps): update io.ktor:ktor-client-core to 3.4.0",
                    body =
                        """
                        Updates the dependencies in `gradle/libs.versions.toml`.

                        | Dependency | Version | From | To |
                        | --- | --- | --- | --- |
                        | `io.ktor:ktor-client-core` | `versions.ktor` | `3.2.0` | `3.4.0` |

                        - The other dependencies are the latest versions in Maven Central, the Google Maven repository and the Gradle Plugin Portal.
                        - A stable version moves only to stable versions. A prerelease moves to a later prerelease of the same version, or to a stable version.
                        """.trimIndent() + "\n",
                ),
            actual = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH),
        )
        assertEquals(
            expected = catalog(ktor = "3.4.0"),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG),
        )
        assertEquals(
            expected =
                listOf(
                    "fake-app[bot] <41898282+fake-app[bot]@users.noreply.github.com> " +
                        "build(deps): update io.ktor:ktor-client-core to 3.4.0",
                ),
            actual = repository.commits(branch = MANUAL_MERGE_BRANCH),
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), MANUAL_MERGE_BRANCH to setOf(CATALOG)),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls", "PATCH /repos/$REPOSITORY/pulls/1"),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should leave the open pull request as it is once someone else pushes a commit to it`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val earlierLookUpWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierLookUpWorkspace)
        LookUpJob(
            runnerPaths = runner.paths(workspace = earlierLookUpWorkspace),
            versionSources = versionSources,
            logDestination = runner.log,
        )
            .run()
        val earlierUpdateWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierUpdateWorkspace)
        UpdateJob(
            runnerPaths = runner.paths(workspace = earlierUpdateWorkspace),
            logDestination = runner.log,
        )
            .run()
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(token = "fake-app-token", appSlug = "fake-app")
        repository.pushCommit(
            branch = MANUAL_MERGE_BRANCH,
            message = "fix: follow the API change of Ktor 3.3.0",
            GitEntry(path = "src/Client.kt", body = "Fixed for Ktor 3.3.0\n"),
        )
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0")
        val lookUpWorkspace = runner.newWorkspace()
        repository.clone(destination = lookUpWorkspace)
        val lookUp =
            LookUpJob(
                runnerPaths = runner.paths(workspace = lookUpWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val lookedUp = lookUp.run()
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected =
                listOf(
                    "Octocat <octocat@example.com> fix: follow the API change of Ktor 3.3.0",
                    "fake-app[bot] <41898282+fake-app[bot]@users.noreply.github.com> " +
                        "build(deps): update io.ktor:ktor-client-core to 3.3.0",
                ),
            actual = repository.commits(branch = MANUAL_MERGE_BRANCH),
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), MANUAL_MERGE_BRANCH to setOf(CATALOG, "src/Client.kt")),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                ),
            actual = outcome(),
        )
    }

    private fun outcome(): Outcome =
        Outcome(
            changedFiles = repository.changedFiles(),
            gitHubWrites = gitHubServer.writes.toList(),
            gradleCalls = gradlew.calls(),
        )
}
