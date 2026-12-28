package dev.yuyuyuyuyu.updatecomposemultiplatform.spec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateLockFilesJob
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
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.resolvedLockFile
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class LockFileSpec {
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
    fun `should update the Yarn lock files`() {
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
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        val updatedLockFiles =
            if (updatedCatalog.getOrThrow().updatesLockFiles) {
                updateLockFiles.run()
            } else {
                fail(message = "The workflow would skip the job that updates the lock files.")
            }
        assertTrue(actual = updatedLockFiles.isSuccess, message = updatedLockFiles.exceptionOrNull()?.message)
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected = resolvedLockFile(task = "kotlinUpgradeYarnLock", catalog = catalog(ktor = "3.3.0")),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "kotlin-js-store/yarn.lock"),
        )
        assertEquals(
            expected = resolvedLockFile(task = "kotlinWasmUpgradeYarnLock", catalog = catalog(ktor = "3.3.0")),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "kotlin-js-store/wasm/yarn.lock"),
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles =
                        mapOf(
                            "main" to emptySet(),
                            MANUAL_MERGE_BRANCH to setOf("kotlin-js-store/yarn.lock", "kotlin-js-store/wasm/yarn.lock"),
                        ),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                    gradleCalls = listOf("kotlinUpgradeYarnLock kotlinWasmUpgradeYarnLock"),
                ),
            actual = outcome(),
        )
    }

    @Test
    fun `should update the npm lock files`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.3.0")),
                GitEntry(path = "kotlin-js-store/package-lock.json", body = "{}\n"),
                GitEntry(path = "kotlin-js-store/wasm/package-lock.json", body = "{}\n"),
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
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        val updatedLockFiles =
            if (updatedCatalog.getOrThrow().updatesLockFiles) {
                updateLockFiles.run()
            } else {
                fail(message = "The workflow would skip the job that updates the lock files.")
            }
        assertTrue(actual = updatedLockFiles.isSuccess, message = updatedLockFiles.exceptionOrNull()?.message)
        val published = publish.run(appToken = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(
            expected = resolvedLockFile(task = "kotlinUpgradePackageLock", catalog = catalog(ktor = "3.3.0")),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "kotlin-js-store/package-lock.json"),
        )
        assertEquals(
            expected = resolvedLockFile(task = "kotlinWasmUpgradePackageLock", catalog = catalog(ktor = "3.3.0")),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "kotlin-js-store/wasm/package-lock.json"),
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles =
                        mapOf(
                            "main" to emptySet(),
                            MANUAL_MERGE_BRANCH to
                                setOf("kotlin-js-store/package-lock.json", "kotlin-js-store/wasm/package-lock.json"),
                        ),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                    gradleCalls = listOf("kotlinUpgradePackageLock kotlinWasmUpgradePackageLock"),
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
