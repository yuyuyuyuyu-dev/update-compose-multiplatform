package dev.yuyuyuyuyu.updatecomposemultiplatform.spec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.LookUpJob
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
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoMergeSpec {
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
    fun `should enable auto-merge`() {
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
        val lookedUp = lookUp.run(autoMerge = "squash", autoMergeUpdateTypes = "major,minor,patch")
        val updated = update.run(autoMerge = "squash", autoMergeUpdateTypes = "major,minor,patch")
        val published =
            publish.run(
                token = "fake-app-token",
                appSlug = "fake-app",
                autoMerge = "squash",
                autoMergeUpdateTypes = "major,minor,patch",
            )

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = "squash", actual = gitHubServer.pullRequest(head = AUTO_MERGE_BRANCH).autoMerge)
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), AUTO_MERGE_BRANCH to setOf(CATALOG)),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls", "POST /graphql enablePullRequestAutoMerge"),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should enable auto-merge only for the chosen update types`() {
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
        val lookedUp = lookUp.run(autoMerge = "squash", autoMergeUpdateTypes = "patch")
        val updated = update.run(autoMerge = "squash", autoMergeUpdateTypes = "patch")
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app", autoMerge = "squash", autoMergeUpdateTypes = "patch")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertNull(actual = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH).autoMerge)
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
    fun `should split the updates into a pull request with auto-merge and one without`() {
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
        val lookedUp = lookUp.run(autoMerge = "squash", autoMergeUpdateTypes = "minor,patch")
        val updated = update.run(autoMerge = "squash", autoMergeUpdateTypes = "minor,patch")
        val published =
            publish.run(
                token = "fake-app-token",
                appSlug = "fake-app",
                autoMerge = "squash",
                autoMergeUpdateTypes = "minor,patch",
            )

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected = catalog(ktor = "3.2.0", okio = "3.16.0"),
            actual = repository.file(branch = AUTO_MERGE_BRANCH, path = CATALOG),
        )
        assertEquals(
            expected = catalog(ktor = "4.0.0", okio = "3.15.0"),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG),
        )
        assertEquals(expected = "squash", actual = gitHubServer.pullRequest(head = AUTO_MERGE_BRANCH).autoMerge)
        assertNull(actual = gitHubServer.pullRequest(head = MANUAL_MERGE_BRANCH).autoMerge)
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), AUTO_MERGE_BRANCH to setOf(CATALOG), MANUAL_MERGE_BRANCH to setOf(CATALOG)),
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
