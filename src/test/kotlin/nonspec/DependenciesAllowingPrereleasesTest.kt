package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.GitHubEndpoint
import dev.yuyuyuyuyu.updatecomposemultiplatform.PublishJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.UpdateVersionCatalogJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.VersionCatalogUpdates
import dev.yuyuyuyuyu.updatecomposemultiplatform.VersionSources
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.CATALOG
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
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.everyLibraryGroup
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DependenciesAllowingPrereleasesTest {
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

    @Test
    fun `should update only the listed libraries from a stable release to a prerelease`() {
        // Arrange
        commitCatalog(body = catalog(ktor = "3.2.0", okio = "3.15.0"))
        publishKtor("3.2.0", "3.2.1", "3.3.0-alpha01")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.15.0")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.15.1")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.16.0-alpha01")

        // Act
        updateAndPublish(dependenciesAllowingPrereleases = "io.ktor:ktor-client-core")

        // Assert
        assertUpdatedCatalog(expected = catalog(ktor = "3.3.0-alpha01", okio = "3.15.1"))
    }

    @Test
    fun `should update every listed dependency to a prerelease when the list has blank lines and spaces`() {
        // Arrange
        commitCatalog(body = catalog(ktor = "3.2.0", okio = "3.15.0"))
        publishKtor("3.2.0", "3.3.0-alpha01")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.15.0")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.16.0-alpha01")

        // Act
        updateAndPublish(
            dependenciesAllowingPrereleases =
                listOf("", "  io.ktor:ktor-client-core ", "", " com.squareup.okio:okio", "").joinToString("\n"),
        )

        // Assert
        assertUpdatedCatalog(expected = catalog(ktor = "3.3.0-alpha01", okio = "3.16.0-alpha01"))
    }

    @Test
    fun `should update a listed plugin from a stable release to a prerelease`() {
        // Arrange
        commitCatalog(body = catalogWithPlugin(version = "0.7.0"))
        listOf("0.7.0-alpha03", "0.7.0", "0.8.0-alpha01").forEach {
            mavenServer.publishPlugin(id = "com.example.pwa", version = it, implementation = "com.example:pwa")
        }

        // Act
        updateAndPublish(dependenciesAllowingPrereleases = "com.example.pwa")

        // Assert
        assertUpdatedCatalog(expected = catalogWithPlugin(version = "0.8.0-alpha01"))
    }

    @Test
    fun `should update a listed dependency from a prerelease to a prerelease of a later version`() {
        // Arrange
        commitCatalog(body = catalog(ktor = "3.3.0-alpha01"))
        publishKtor("3.3.0-alpha01", "3.3.0", "3.4.0-alpha01")

        // Act
        updateAndPublish(dependenciesAllowingPrereleases = "io.ktor:ktor-client-core")

        // Assert
        assertUpdatedCatalog(expected = catalog(ktor = "3.4.0-alpha01"))
    }

    @Test
    fun `should update a listed dependency to a stable release that is newer than every prerelease`() {
        // Arrange
        commitCatalog(body = catalog(ktor = "3.3.0-alpha01"))
        publishKtor("3.3.0-alpha01", "3.4.0-rc01", "3.4.0")

        // Act
        updateAndPublish(dependenciesAllowingPrereleases = "io.ktor:ktor-client-core")

        // Assert
        assertUpdatedCatalog(expected = catalog(ktor = "3.4.0"))
    }

    @Test
    fun `should update a version key to a prerelease when only one of its modules is listed`() {
        // Arrange
        commitCatalog(body = catalogWithSharedKey(ktor = "3.2.0"))
        publishKtor("3.2.0", "3.3.0-alpha01", "3.3.0-alpha02")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-cio", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-cio", version = "3.3.0-alpha01")

        // Act
        updateAndPublish(dependenciesAllowingPrereleases = "io.ktor:ktor-client-core")

        // Assert
        assertUpdatedCatalog(expected = catalogWithSharedKey(ktor = "3.3.0-alpha01"))
    }

    @Test
    fun `should update Compose Multiplatform and its paired libraries to a prerelease when Compose Multiplatform is listed`() {
        // Arrange
        commitCatalog(
            body =
                everyLibraryGroup(
                    compose = "1.10.3",
                    material3 = "1.10.0-alpha08",
                    adaptive = "1.2.1",
                    lifecycle = "2.10.0",
                    navigation = "2.9.3",
                ),
        )
        changelogServer.text = changelogNamed(name = "second-beta.md")

        // Act
        updateAndPublish(dependenciesAllowingPrereleases = "org.jetbrains.compose")

        // Assert
        assertUpdatedCatalog(
            expected =
                everyLibraryGroup(
                    compose = "1.11.0-beta02",
                    material3 = "1.11.0-beta02",
                    adaptive = "1.3.0-beta02",
                    lifecycle = "2.11.0-beta02",
                    navigation = "2.10.0-beta02",
                ),
        )
    }

    @Test
    fun `should fail without changing anything when listed dependencies cannot be updated on their own`() {
        // Arrange
        commitCatalog(
            body =
                everyLibraryGroup(
                    compose = "1.10.1",
                    material3 = "1.10.0-alpha06",
                    adaptive = "1.2.0",
                    lifecycle = "2.9.6",
                    navigation = "2.9.2",
                ),
        )
        changelogServer.text = changelogNamed(name = "second-beta.md")

        // Act
        val updatedCatalog =
            updateCatalog(
                dependenciesAllowingPrereleases = "com.example:missing\norg.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose",
            )

        // Assert
        assertEquals(
            expected =
                listOf(
                    "::error::com.example:missing in dependencies-allowing-prereleases has no version to update in the version catalog. " +
                        "Correct its name, or remove it from the list.",
                    "::error::org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose in dependencies-allowing-prereleases " +
                        "always follows the version of Compose Multiplatform. " +
                        "Remove it from the list, or list org.jetbrains.compose instead to update both to prereleases.",
                ),
            actual = updatedCatalog.exceptionOrNull()?.message?.lines(),
        )
        assertEquals(expected = Outcome(changedFiles = mapOf("main" to emptySet())), actual = outcome())
    }

    @Test
    fun `should suggest listing the Compose Multiplatform library when the catalog has no Compose Multiplatform plugin`() {
        // Arrange
        commitCatalog(
            body =
                """
                [libraries]
                compose-gradle-plugin = "org.jetbrains.compose:compose-gradle-plugin:1.10.1"
                compose-ui = "org.jetbrains.compose.ui:ui:1.10.1"
                """.trimIndent() + "\n",
        )

        // Act
        val updatedCatalog = updateCatalog(dependenciesAllowingPrereleases = "org.jetbrains.compose.ui:ui")

        // Assert
        assertEquals(
            expected =
                "::error::org.jetbrains.compose.ui:ui in dependencies-allowing-prereleases " +
                    "always follows the version of Compose Multiplatform. " +
                    "Remove it from the list, or list org.jetbrains.compose:compose-gradle-plugin instead to update both to prereleases.",
            actual = updatedCatalog.exceptionOrNull()?.message,
        )
        assertEquals(expected = Outcome(changedFiles = mapOf("main" to emptySet())), actual = outcome())
    }

    private fun catalogWithPlugin(version: String): String =
        """
        [plugins]
        composeMultiplatform = { id = "org.jetbrains.compose", version = "1.10.1" }
        pwa = { id = "com.example.pwa", version = "$version" }
        """.trimIndent() + "\n"

    private fun catalogWithSharedKey(ktor: String): String =
        """
        [versions]
        ktor = "$ktor"

        [libraries]
        ktor-client-core = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
        ktor-client-cio = { module = "io.ktor:ktor-client-cio", version.ref = "ktor" }

        [plugins]
        composeMultiplatform = { id = "org.jetbrains.compose", version = "1.10.1" }
        """.trimIndent() + "\n"

    private fun commitCatalog(body: String) {
        repository
            .add(
                GitEntry(path = CATALOG, body = body),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
    }

    private fun publishKtor(vararg versions: String) {
        versions.forEach { mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = it) }
    }

    private fun updateCatalog(dependenciesAllowingPrereleases: String): Result<VersionCatalogUpdates> {
        val catalogWorkspace = runner.newWorkspace()
        repository.clone(destination = catalogWorkspace)
        return UpdateVersionCatalogJob(
            runnerPaths = runner.paths(workspace = catalogWorkspace),
            versionSources = versionSources,
            gitHubEndpoint = gitHubEndpoint,
            logDestination = runner.log,
        )
            .run(
                gitHubToken = "fake-github-token",
                dependenciesAllowingPrereleases = dependenciesAllowingPrereleases,
            )
    }

    private fun updateAndPublish(dependenciesAllowingPrereleases: String) {
        val updatedCatalog = updateCatalog(dependenciesAllowingPrereleases = dependenciesAllowingPrereleases)
        assertTrue(actual = updatedCatalog.isSuccess, message = updatedCatalog.exceptionOrNull()?.message)
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val published =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                gitHubEndpoint = gitHubEndpoint,
                logDestination = runner.log,
            )
                .run(appToken = "fake-app-token", appSlug = "fake-app")
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
    }

    private fun assertUpdatedCatalog(expected: String) {
        assertEquals(expected = expected, actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
        assertEquals(
            expected =
                Outcome(
                    changedFiles = mapOf("main" to emptySet(), MANUAL_MERGE_BRANCH to setOf(CATALOG)),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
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
