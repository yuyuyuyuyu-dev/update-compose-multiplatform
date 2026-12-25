package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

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
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.REPOSITORY
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.catalog
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdateTypeTest {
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
    fun `should treat an update from a prerelease to the stable release of its version as a patch`() {
        // Arrange
        publishKtor(from = "3.3.0-beta01", to = "3.3.0")

        // Act
        updateAndPublishWithAutoMerge(autoMergeUpdateTypes = "patch")

        // Assert
        assertEquals(expected = catalog(ktor = "3.3.0"), actual = repository.file(branch = AUTO_MERGE_BRANCH, path = CATALOG))
    }

    @Test
    fun `should treat an update between prereleases of the same version as a patch`() {
        // Arrange
        publishKtor(from = "3.3.0-alpha01", to = "3.3.0-beta01")

        // Act
        updateAndPublishWithAutoMerge(autoMergeUpdateTypes = "patch")

        // Assert
        assertEquals(expected = catalog(ktor = "3.3.0-beta01"), actual = repository.file(branch = AUTO_MERGE_BRANCH, path = CATALOG))
    }

    @Test
    fun `should treat an update of a number after the patch number as a patch`() {
        // Arrange
        publishKtor(from = "3.2.0", to = "3.2.0.1")

        // Act
        updateAndPublishWithAutoMerge(autoMergeUpdateTypes = "patch")

        // Assert
        assertEquals(expected = catalog(ktor = "3.2.0.1"), actual = repository.file(branch = AUTO_MERGE_BRANCH, path = CATALOG))
    }

    @Test
    fun `should treat an update of the minor number of a version below 1 as a minor`() {
        // Arrange
        publishKtor(from = "0.1.0", to = "0.2.0")

        // Act
        updateAndPublishWithAutoMerge(autoMergeUpdateTypes = "patch")

        // Assert
        assertEquals(expected = catalog(ktor = "0.2.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
    }

    @Test
    fun `should treat an update from a prerelease to the next major version as a major`() {
        // Arrange
        publishKtor(from = "3.3.0-beta01", to = "4.0.0")

        // Act
        updateAndPublishWithAutoMerge(autoMergeUpdateTypes = "minor,patch")

        // Assert
        assertEquals(expected = catalog(ktor = "4.0.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
    }

    private fun publishKtor(
        from: String,
        to: String,
    ) {
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = from)),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = from)
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = to)
    }

    private fun updateAndPublishWithAutoMerge(autoMergeUpdateTypes: String) {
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
        val lookedUp = lookUp.run(autoMerge = "squash", autoMergeUpdateTypes = autoMergeUpdateTypes)
        val updated = update.run(autoMerge = "squash", autoMergeUpdateTypes = autoMergeUpdateTypes)
        val published =
            publish.run(
                token = "fake-app-token",
                appSlug = "fake-app",
                autoMerge = "squash",
                autoMergeUpdateTypes = autoMergeUpdateTypes,
            )
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
    }
}
