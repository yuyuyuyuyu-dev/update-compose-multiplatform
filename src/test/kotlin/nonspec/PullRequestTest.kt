package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.VersionSources
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.AUTO_MERGE_BRANCH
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PullRequestTest {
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

    private val nothingChanged = Outcome(changedFiles = mapOf("main" to emptySet()))

    @Test
    fun `should do nothing when neither a dependency nor a lock file has an update`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.3.0")),
                GitEntry(
                    path = "kotlin-js-store/yarn.lock",
                    body = resolvedLockFile(task = "kotlinUpgradeYarnLock", catalog = catalog(ktor = "3.3.0")),
                ),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = nothingChanged.copy(gradleCalls = listOf("kotlinUpgradeYarnLock")), actual = outcome())
    }

    @Test
    fun `should title and describe a pull request that updates only the lock files`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.3.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "kotlin-js-store/wasm/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        val pullRequest = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH)
        assertEquals(expected = "build(deps): update the lock files", actual = pullRequest.title)
        assertEquals(
            expected =
                """
                Updates the lock files. The dependencies in `$CATALOG` are already up to date.

                - The lock files `kotlin-js-store/wasm/yarn.lock` and `kotlin-js-store/yarn.lock` were updated with `./gradlew kotlinUpgradeYarnLock kotlinWasmUpgradeYarnLock`.
                """.trimIndent() + "\n",
            actual = pullRequest.body,
        )
    }

    @Test
    fun `should put an update of only the lock files into the pull request with auto-merge`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.3.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run(autoMerge = "squash", autoMergeUpdateTypes = "patch")
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app", autoMerge = "squash", autoMergeUpdateTypes = "patch")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = "squash", actual = gitHubServer.pullRequest(head = AUTO_MERGE_BRANCH).autoMerge)
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), AUTO_MERGE_BRANCH to setOf("kotlin-js-store/yarn.lock")),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls", "POST /graphql enablePullRequestAutoMerge"),
                    gradleCalls = listOf("kotlinUpgradeYarnLock"),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should leave the open pull request and its branch alone when they already have the update`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val earlierUpdateWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierUpdateWorkspace)
        UpdateJob(
            runnerPaths = runner.paths(workspace = earlierUpdateWorkspace),
            versionSources = versionSources,
            logDestination = runner.log,
        )
            .run()
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(token = "fake-app-token", appSlug = "fake-app")
        val commits = repository.commits(branch = MANUAL_MERGE_BRANCH)
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = commits, actual = repository.commits(branch = MANUAL_MERGE_BRANCH))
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
    fun `should close the pull request and delete its branch when no update is left`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val earlierUpdateWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierUpdateWorkspace)
        UpdateJob(
            runnerPaths = runner.paths(workspace = earlierUpdateWorkspace),
            versionSources = versionSources,
            logDestination = runner.log,
        )
            .run()
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(token = "fake-app-token", appSlug = "fake-app")
        mavenServer.unpublish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        val pullRequest = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH)
        assertEquals(expected = "closed", actual = pullRequest.state)
        assertEquals(expected = listOf("Closing because main needs none of these updates any more."), actual = pullRequest.comments)
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet()),
                    gitHubWrites =
                        listOf(
                            "POST /repos/$REPOSITORY/pulls",
                            "POST /repos/$REPOSITORY/issues/1/comments",
                            "PATCH /repos/$REPOSITORY/pulls/1",
                        ),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should leave the pull request open when no update is left once someone else pushes a commit to it`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val earlierUpdateWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierUpdateWorkspace)
        UpdateJob(
            runnerPaths = runner.paths(workspace = earlierUpdateWorkspace),
            versionSources = versionSources,
            logDestination = runner.log,
        )
            .run()
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(token = "fake-app-token", appSlug = "fake-app")
        repository.pushCommit(
            branch = MANUAL_MERGE_BRANCH,
            message = "fix: follow the API change of Ktor 3.3.0",
            GitEntry(path = "src/Client.kt", body = "Fixed for Ktor 3.3.0\n"),
        )
        mavenServer.unpublish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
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

    @Test
    fun `should leave the pull request alone once someone else amends the commit of the app`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val earlierUpdateWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierUpdateWorkspace)
        UpdateJob(
            runnerPaths = runner.paths(workspace = earlierUpdateWorkspace),
            versionSources = versionSources,
            logDestination = runner.log,
        )
            .run()
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(token = "fake-app-token", appSlug = "fake-app")
        repository.amendCommit(
            branch = MANUAL_MERGE_BRANCH,
            GitEntry(path = "src/Client.kt", body = "Fixed for Ktor 3.3.0\n"),
        )
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0")
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected = catalog(ktor = "3.3.0"),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG),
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

    @Test
    fun `should turn off auto-merge on a pull request without auto-merge when its updates change`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val earlierUpdateWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierUpdateWorkspace)
        UpdateJob(
            runnerPaths = runner.paths(workspace = earlierUpdateWorkspace),
            versionSources = versionSources,
            logDestination = runner.log,
        )
            .run()
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(token = "fake-app-token", appSlug = "fake-app")
        gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH).autoMerge = "squash"
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0")
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run()
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertNull(actual = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH).autoMerge)
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), MANUAL_MERGE_BRANCH to setOf(CATALOG)),
                    gitHubWrites =
                        listOf(
                            "POST /repos/$REPOSITORY/pulls",
                            "PATCH /repos/$REPOSITORY/pulls/1",
                            "POST /graphql disablePullRequestAutoMerge",
                        ),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should rebuild the pull request without auto-merge on the default branch after the one with auto-merge is merged`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0", okio = "3.15.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "4.0.0")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.15.0")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.16.0")
        val earlierUpdateWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierUpdateWorkspace)
        UpdateJob(
            runnerPaths = runner.paths(workspace = earlierUpdateWorkspace),
            versionSources = versionSources,
            logDestination = runner.log,
        )
            .run(autoMerge = "squash", autoMergeUpdateTypes = "minor,patch")
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(token = "fake-app-token", appSlug = "fake-app", autoMerge = "squash", autoMergeUpdateTypes = "minor,patch")
        repository.squashMerge(branch = AUTO_MERGE_BRANCH, message = "build(deps): update com.squareup.okio:okio to 3.16.0 (#1)")
        gitHubServer.pullRequest(head = AUTO_MERGE_BRANCH).state = "closed"
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val update =
            UpdateJob(
                runnerPaths = runner.paths(workspace = updateWorkspace),
                versionSources = versionSources,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updated = update.run(autoMerge = "squash", autoMergeUpdateTypes = "minor,patch")
        val published =
            publish.run(
                token = "fake-app-token",
                appSlug = "fake-app",
                autoMerge = "squash",
                autoMergeUpdateTypes = "minor,patch",
            )

        // Assert
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected = catalog(ktor = "4.0.0", okio = "3.16.0"),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG),
        )
        assertEquals(
            expected =
                listOf(
                    "fake-app[bot] <41898282+fake-app[bot]@users.noreply.github.com> " +
                        "build(deps): update io.ktor:ktor-client-core to 4.0.0",
                    "Octocat <octocat@example.com> build(deps): update com.squareup.okio:okio to 3.16.0 (#1)",
                ),
            actual = repository.commits(branch = MANUAL_MERGE_BRANCH),
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to setOf(CATALOG), MANUAL_MERGE_BRANCH to setOf(CATALOG)),
                    gitHubWrites =
                        listOf(
                            "POST /repos/$REPOSITORY/pulls",
                            "POST /graphql enablePullRequestAutoMerge",
                            "POST /repos/$REPOSITORY/pulls",
                        ),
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
