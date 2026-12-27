package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateVersionCatalogJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.VersionSources
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.AUTO_MERGE_BRANCH
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.CATALOG
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeChangelogServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeGitHubServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeGradlew
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRunner
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.GitEntry
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.MANUAL_MERGE_BRANCH
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.Outcome
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.REPOSITORY
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.catalog
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenPullRequestTest {
    @AutoClose
    private val repository = MaintainedRepository.initBare()

    @AutoClose
    private val gradlew = FakeGradlew()

    @AutoClose
    private val mavenServer = RetractableMavenServer.start()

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
        val earlierCatalogWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierCatalogWorkspace)
        UpdateVersionCatalogJob(
            runnerPaths = runner.paths(workspace = earlierCatalogWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(gitHubToken = "fake-github-token")
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(appToken = "fake-app-token", appSlug = "fake-app")
        val commits = repository.commits(branch = MANUAL_MERGE_BRANCH)
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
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
        val earlierCatalogWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierCatalogWorkspace)
        UpdateVersionCatalogJob(
            runnerPaths = runner.paths(workspace = earlierCatalogWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(gitHubToken = "fake-github-token")
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(appToken = "fake-app-token", appSlug = "fake-app")
        mavenServer.unpublish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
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
        val earlierCatalogWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierCatalogWorkspace)
        UpdateVersionCatalogJob(
            runnerPaths = runner.paths(workspace = earlierCatalogWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(gitHubToken = "fake-github-token")
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(appToken = "fake-app-token", appSlug = "fake-app")
        repository.pushCommit(
            branch = MANUAL_MERGE_BRANCH,
            message = "fix: follow the API change of Ktor 3.3.0",
            GitEntry(path = "src/Client.kt", body = "Fixed for Ktor 3.3.0\n"),
        )
        mavenServer.unpublish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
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
        val earlierCatalogWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierCatalogWorkspace)
        UpdateVersionCatalogJob(
            runnerPaths = runner.paths(workspace = earlierCatalogWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(gitHubToken = "fake-github-token")
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(appToken = "fake-app-token", appSlug = "fake-app")
        repository.amendCommit(
            branch = MANUAL_MERGE_BRANCH,
            GitEntry(path = "src/Client.kt", body = "Fixed for Ktor 3.3.0\n"),
        )
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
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
        val earlierCatalogWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierCatalogWorkspace)
        UpdateVersionCatalogJob(
            runnerPaths = runner.paths(workspace = earlierCatalogWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(gitHubToken = "fake-github-token")
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(appToken = "fake-app-token", appSlug = "fake-app")
        gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH).autoMerge = "squash"
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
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
        val earlierCatalogWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierCatalogWorkspace)
        UpdateVersionCatalogJob(
            runnerPaths = runner.paths(workspace = earlierCatalogWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(gitHubToken = "fake-github-token", autoMerge = "squash", autoMergeUpdateTypes = "minor,patch")
        val earlierPublishWorkspace = runner.newWorkspace()
        repository.clone(destination = earlierPublishWorkspace)
        PublishJob(
            runnerPaths = runner.paths(workspace = earlierPublishWorkspace),
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(appToken = "fake-app-token", appSlug = "fake-app")
        repository.squashMerge(branch = AUTO_MERGE_BRANCH, message = "build(deps): update com.squareup.okio:okio to 3.16.0 (#1)")
        gitHubServer.pullRequest(head = AUTO_MERGE_BRANCH).state = "closed"
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog =
            updateCatalog.run(
                gitHubToken = "fake-github-token",
                autoMerge = "squash",
                autoMergeUpdateTypes = "minor,patch",
            )
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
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
