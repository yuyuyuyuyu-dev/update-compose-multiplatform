package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateVersionCatalogJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.VersionSources
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.CATALOG
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeGitHubServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeGradlew
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeMavenServer
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRepository
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRunner
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.GitEntry
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.Outcome
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.REPOSITORY
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.catalog
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.everyLibraryGroup
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FailureTest {
    @AutoClose
    private val repository = FakeRepository.initBare()

    @AutoClose
    private val gradlew = FakeGradlew()

    @AutoClose
    private val mavenServer = FakeMavenServer.start()

    @AutoClose
    private val changelogServer = EditableChangelogServer.start()

    @AutoClose
    private val gitHubServer = FakeGitHubServer.start()

    @AutoClose
    private val runner = FakeRunner()

    private val versionSources = VersionSources(changelogUrl = changelogServer.url, mavenRepositoryUrls = mavenServer.urls)

    private val gitHubEndpoint =
        GitHubEndpoint(apiUrl = gitHubServer.apiUrl, graphqlUrl = gitHubServer.graphqlUrl, repository = REPOSITORY)

    private val nothingChanged = Outcome(changedFiles = mapOf("main" to emptySet()))

    @Test
    fun `should fail without changing anything when no token of the GitHub App is passed`() {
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
        val published = publish.run(appToken = "", appSlug = "")

        // Assert
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        assertEquals(
            expected =
                "::error::Pass the app-client-id input and the app-private-key secret, " +
                    "so that the workflow can create a token for the GitHub App.",
            actual = published.exceptionOrNull()?.message,
        )
        assertEquals(expected = nothingChanged, actual = outcome())
    }

    @Test
    fun `should fail without changing anything when auto-merge is not a merge method`() {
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
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog =
            updateCatalog.run(
                gitHubToken = "fake-github-token",
                autoMerge = "fast-forward",
                autoMergeUpdateTypes = "minor",
            )

        // Assert
        assertEquals(
            expected = "::error::auto-merge must be disable, squash, merge or rebase.",
            actual = updatedCatalog.exceptionOrNull()?.message,
        )
        assertEquals(expected = nothingChanged, actual = outcome())
    }

    @Test
    fun `should fail without changing anything when auto-merge has no valid update types`() {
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
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog =
            updateCatalog.run(
                gitHubToken = "fake-github-token",
                autoMerge = "squash",
                autoMergeUpdateTypes = "minor,prerelease",
            )

        // Assert
        assertEquals(
            expected =
                "::error::auto-merge-update-types must list the update types to merge automatically, " +
                    "such as minor,patch, unless auto-merge is disable.",
            actual = updatedCatalog.exceptionOrNull()?.message,
        )
        assertEquals(expected = nothingChanged, actual = outcome())
    }

    @Test
    fun `should fail without changing anything when the project directory has no version catalog`() {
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
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token", projectDirectoriesToUpdate = listOf("example"))

        // Assert
        assertEquals(
            expected =
                "::error::example/gradle/libs.versions.toml does not exist. " +
                    "Pass the directories of the Compose Multiplatform projects as project-directories-to-update.",
            actual = updatedCatalog.exceptionOrNull()?.message,
        )
        assertEquals(expected = nothingChanged, actual = outcome())
    }

    @Test
    fun `should fail without changing anything when the catalog has no Compose Multiplatform`() {
        // Arrange
        repository
            .add(
                GitEntry(
                    path = CATALOG,
                    body =
                        """
                        [libraries]
                        okio = "com.squareup.okio:okio:3.15.0"
                        """.trimIndent() + "\n",
                ),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.15.0")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.16.0")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")

        // Assert
        assertEquals(
            expected =
                "::error::gradle/libs.versions.toml has no org.jetbrains.compose plugin " +
                    "or compose-gradle-plugin library with a version. " +
                    "This workflow is only for projects that take Compose Multiplatform from the version catalog.",
            actual = updatedCatalog.exceptionOrNull()?.message,
        )
        assertEquals(expected = nothingChanged, actual = outcome())
    }

    @Test
    fun `should fail without changing anything when the CHANGELOG lists no stable release`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        changelogServer.text = changelogNamed(name = "no-stable-release.md")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")

        // Assert
        assertEquals(
            expected = "::error::The Compose Multiplatform CHANGELOG lists no stable release.",
            actual = updatedCatalog.exceptionOrNull()?.message,
        )
        assertEquals(expected = nothingChanged, actual = outcome())
    }

    @Test
    fun `should fail without changing anything when the CHANGELOG has no version of a paired library`() {
        // Arrange
        repository
            .add(
                GitEntry(
                    path = CATALOG,
                    body =
                        everyLibraryGroup(
                            compose = "1.9.0",
                            material3 = "1.9.0-beta06",
                            adaptive = "1.2.0-alpha06",
                            lifecycle = "2.9.6",
                            navigation = "2.9.0",
                        ),
                ),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        changelogServer.text = changelogNamed(name = "no-material3.md")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")

        // Assert
        assertEquals(
            expected = "::error::The Compose Multiplatform CHANGELOG section for 1.10.1 has no Material3 version that can be read.",
            actual = updatedCatalog.exceptionOrNull()?.message,
        )
        assertEquals(expected = nothingChanged, actual = outcome())
    }

    @Test
    fun `should fail without changing anything when a version key is paired with different versions`() {
        // Arrange
        repository
            .add(
                GitEntry(
                    path = CATALOG,
                    body =
                        """
                        [versions]
                        composeMultiplatform = "1.9.0"

                        [libraries]
                        compose-material3 = { module = "org.jetbrains.compose.material3:material3", version.ref = "composeMultiplatform" }

                        [plugins]
                        composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "composeMultiplatform" }
                        """.trimIndent() + "\n",
                ),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        val updateCatalog =
            UpdateVersionCatalogJob(
                runnerPaths = runner.paths(workspace = catalogWorkspace),
                versionSources = versionSources,
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )

        // Act
        val updatedCatalog = updateCatalog.run(gitHubToken = "fake-github-token")

        // Assert
        assertEquals(
            expected =
                "::error::Material3 and Compose Multiplatform share versions.composeMultiplatform in $CATALOG, " +
                    "but the Compose Multiplatform CHANGELOG gives them different versions: 1.10.0-alpha06 and 1.10.1.",
            actual = updatedCatalog.exceptionOrNull()?.message,
        )
        assertEquals(expected = nothingChanged, actual = outcome())
    }

    private fun outcome(): Outcome =
        Outcome(
            changedFiles = repository.changedFiles(),
            gitHubWrites = gitHubServer.writes.toList(),
            gradleCalls = gradlew.calls(),
        )
}
