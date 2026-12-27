package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateLockFilesJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateVersionCatalogJob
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
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HandoverTest {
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
    fun `should ask for the lock files to be updated when the project has one`() {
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
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val catalogPaths = runner.paths(workspace = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = catalogPaths,
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        assertEquals(expected = "updates-lock-files=true\n", actual = catalogPaths.output.readText())
    }

    @Test
    fun `should not ask for the lock files to be updated when the project has none`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val catalogPaths = runner.paths(workspace = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = catalogPaths,
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        assertEquals(expected = "updates-lock-files=false\n", actual = catalogPaths.output.readText())
    }

    @Test
    fun `should publish nothing when the default branch moves during the run`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val lockFilesWorkspace = runner.newWorkspace()
        repository.clone(destination = lockFilesWorkspace)
        val updateLockFiles = UpdateLockFilesJob(runnerPaths = runner.paths(workspace = lockFilesWorkspace))

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        val updatedLockFiles = updateLockFiles.run()
        repository.add(GitEntry(path = "README.md", body = "An app\n")).commit(message = "Change the project")
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        assertTrue(actual = updatedLockFiles.isSuccess, message = updatedLockFiles.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertContains(
            iterable = runner.log.lines(),
            element = "::warning::The default branch moved during the run, so nothing is published. The next run updates it.",
        )
        assertEquals(
            expected = Outcome(changedFiles = mapOf("main" to setOf("README.md")), gradleCalls = listOf("kotlinUpgradeYarnLock")),
            actual = outcome(),
        )
    }

    @Test
    fun `should fail without publishing when it is handed lock files for a branch that needs none`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val lockFilesWorkspace = runner.newWorkspace()
        repository.clone(destination = lockFilesWorkspace)
        val updateLockFiles = UpdateLockFilesJob(runnerPaths = runner.paths(workspace = lockFilesWorkspace))
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publishPaths = runner.paths(workspace = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = publishPaths,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        val updatedLockFiles = updateLockFiles.run()
        publishPaths.editLockFiles {
            it.replace(
                """{"$MANUAL_MERGE_BRANCH":""",
                """{"$AUTO_MERGE_BRANCH":{"kotlin-js-store/yarn.lock":"Planted"},"$MANUAL_MERGE_BRANCH":""",
            )
        }
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        assertTrue(actual = updatedLockFiles.isSuccess, message = updatedLockFiles.exceptionOrNull()?.message)
        assertEquals(
            expected = "::error::The job that updates the lock files did not hand over just the lock files for $AUTO_MERGE_BRANCH.",
            actual = published.exceptionOrNull()?.message,
        )
        assertEquals(
            expected = Outcome(changedFiles = mapOf("main" to emptySet()), gradleCalls = listOf("kotlinUpgradeYarnLock")),
            actual = outcome(),
        )
    }

    @Test
    fun `should fail without publishing when it is handed a file other than the lock files`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val lockFilesWorkspace = runner.newWorkspace()
        repository.clone(destination = lockFilesWorkspace)
        val updateLockFiles = UpdateLockFilesJob(runnerPaths = runner.paths(workspace = lockFilesWorkspace))
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publishPaths = runner.paths(workspace = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = publishPaths,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        val updatedLockFiles = updateLockFiles.run()
        publishPaths.editLockFiles {
            it.replace("""{"kotlin-js-store/yarn.lock":""", """{".github/workflows/ci.yml":"Planted","kotlin-js-store/yarn.lock":""")
        }
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        assertTrue(actual = updatedLockFiles.isSuccess, message = updatedLockFiles.exceptionOrNull()?.message)
        assertEquals(
            expected = "::error::The job that updates the lock files did not hand over just the lock files for $MANUAL_MERGE_BRANCH.",
            actual = published.exceptionOrNull()?.message,
        )
        assertEquals(
            expected = Outcome(changedFiles = mapOf("main" to emptySet()), gradleCalls = listOf("kotlinUpgradeYarnLock")),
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
