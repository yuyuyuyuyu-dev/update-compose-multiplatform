package dev.yuyuyuyuyu.updatecomposemultiplatform.spec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateVersionCatalogJob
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
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PrereleaseSpec {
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
    fun `should update a prerelease to a later prerelease`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.3.0-alpha01")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0-alpha01")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0-beta01")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0-alpha01")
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
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = catalog(ktor = "3.3.0-beta01"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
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
    fun `should not update a stable release to a prerelease`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.1")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0-rc01")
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
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = catalog(ktor = "3.2.1"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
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
    fun `should update a prerelease to its stable release`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.3.0-rc01")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0-rc01")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0-alpha01")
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
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = catalog(ktor = "3.3.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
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
    fun `should update a listed dependency to its latest version even if it is a prerelease`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalogWithPwaPlugin(ktor = "3.2.0", pwa = "0.7.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.1")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0-rc01")
        mavenServer.publishPlugin(id = "com.example.pwa", version = "0.7.0", implementation = "com.example:pwa")
        mavenServer.publishPlugin(id = "com.example.pwa", version = "0.8.0-alpha01", implementation = "com.example:pwa")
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
                dependenciesAllowingPrereleases = "io.ktor:ktor-client-core\ncom.example.pwa",
            )
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected = catalogWithPwaPlugin(ktor = "3.3.0-rc01", pwa = "0.8.0-alpha01"),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG),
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

    private fun catalogWithPwaPlugin(
        ktor: String,
        pwa: String,
    ): String = catalog(ktor = ktor) + """pwa = { id = "com.example.pwa", version = "$pwa" }""" + "\n"

    private fun outcome(): Outcome =
        Outcome(
            changedFiles = repository.changedFiles(),
            gitHubWrites = gitHubServer.writes.toList(),
            gradleCalls = gradlew.calls(),
        )
}
