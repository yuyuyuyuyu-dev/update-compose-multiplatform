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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChangedFilesTest {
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
    fun `should keep the formatting of the catalog`() {
        // Arrange
        repository
            .add(
                GitEntry(
                    path = CATALOG,
                    body =
                        """
                        [versions]
                        composeMultiplatform="1.10.1"
                        ktor   =   "3.2.0"

                        [libraries]
                        ktor-client-core = {module="io.ktor:ktor-client-core",version.ref="ktor"}
                        okio={ module = "com.squareup.okio:okio", version = "3.15.0" }

                        [plugins]
                        composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "composeMultiplatform" }
                        """.trimIndent() + "\n",
                ),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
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
                [versions]
                composeMultiplatform="1.10.1"
                ktor   =   "3.3.0"

                [libraries]
                ktor-client-core = {module="io.ktor:ktor-client-core",version.ref="ktor"}
                okio={ module = "com.squareup.okio:okio", version = "3.16.0" }

                [plugins]
                composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "composeMultiplatform" }
                """.trimIndent() + "\n",
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG),
        )
    }

    @Test
    fun `should commit nothing but the catalog and the lock files`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "README.md", body = "An app\n"),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(
                    path = "gradlew",
                    body = gradlew.script + """Path("README.md").write_text("Written by gradlew\n")""" + "\n",
                    executable = true,
                ),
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
    fun `should run only the Gradle tasks of the lock files that the project has`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "kotlin-js-store/wasm/yarn.lock", body = "Resolved before\n"),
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
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), MANUAL_MERGE_BRANCH to setOf(CATALOG, "kotlin-js-store/wasm/yarn.lock")),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                    gradleCalls = listOf("kotlinWasmUpgradeYarnLock"),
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
