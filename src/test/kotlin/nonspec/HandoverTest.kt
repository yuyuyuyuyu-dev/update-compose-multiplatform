package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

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
    fun `should publish nothing when the default branch moves while the lock files are updated`() {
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

        // Act
        val lookedUp = lookUp.run()
        val updated = update.run()
        repository.add(GitEntry(path = "README.md", body = "An app\n")).commit(message = "Change the project")
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertContains(
            iterable = runner.log.lines(),
            element =
                "::warning::The default branch moved while the lock files were being updated, " +
                    "so nothing is published. The next run updates it.",
        )
        assertEquals(
            expected = Outcome(changedFiles = mapOf("main" to setOf("README.md")), gradleCalls = listOf("kotlinUpgradeYarnLock")),
            actual = outcome(),
        )
    }

    @Test
    fun `should publish the versions looked up first when a newer version is released while the lock files are updated`() {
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
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.4.0")
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = catalog(ktor = "3.3.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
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
    fun `should fail without publishing when the update job hands over a version catalog that was not planned`() {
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
        val publishPaths = runner.paths(workspace = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = publishPaths,
                mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val lookedUp = lookUp.run()
        val updated = update.run()
        publishPaths.editHandover { it.replace("3.3.0", "3.3.1") }
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertEquals(
            expected = "::error::The update job handed over something other than the planned updates for $MANUAL_MERGE_BRANCH.",
            actual = published.exceptionOrNull()?.message,
        )
        assertEquals(
            expected = Outcome(changedFiles = mapOf("main" to emptySet()), gradleCalls = listOf("kotlinUpgradeYarnLock")),
            actual = outcome(),
        )
    }

    @Test
    fun `should fail without publishing when the update job hands over a file other than the lock files`() {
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
        val publishPaths = runner.paths(workspace = publishWorkspace)
        val publish =
            PublishJob(
                runnerPaths = publishPaths,
                mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val lookedUp = lookUp.run()
        val updated = update.run()
        publishPaths.editHandover {
            it.replace("""{"$CATALOG":""", """{".github/workflows/ci.yml":"Planted","$CATALOG":""")
        }
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app")

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertEquals(
            expected = "::error::The update job did not hand over just the version catalogs and the lock files for $MANUAL_MERGE_BRANCH.",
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
