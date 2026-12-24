package dev.yuyuyuyuyu.updatecomposemultiplatform.spec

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
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.everyLibraryGroup
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.resolvedLockFile
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VersionCatalogSpec {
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
    fun `should update the version catalog`() {
        // Arrange
        repository
            .add(
                GitEntry(
                    path = CATALOG,
                    body =
                        """
                        [versions]
                        composeMultiplatform = "1.10.1"
                        kotlin = "2.3.0"

                        [libraries]
                        okio = "com.squareup.okio:okio:3.15.0"
                        coil-compose = { group = "io.coil-kt.coil3", name = "coil-compose", version = "3.2.0" }
                        kotlin-test = { module = "org.jetbrains.kotlin:kotlin-test", version.ref = "kotlin" }

                        [plugins]
                        composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "composeMultiplatform" }
                        kotlinMultiplatform = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
                        androidApplication = "com.android.application:8.13.0"
                        """.trimIndent() + "\n",
                ),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.15.0")
        mavenServer.publish(coordinates = "com.squareup.okio:okio", version = "3.16.0")
        mavenServer.publish(coordinates = "io.coil-kt.coil3:coil-compose", version = "3.2.0")
        mavenServer.publish(coordinates = "io.coil-kt.coil3:coil-compose", version = "3.3.0")
        mavenServer.publish(coordinates = "org.jetbrains.kotlin:kotlin-test", version = "2.3.0")
        mavenServer.publish(coordinates = "org.jetbrains.kotlin:kotlin-test", version = "2.3.20")
        mavenServer.publishPlugin(
            id = "org.jetbrains.kotlin.multiplatform",
            version = "2.3.0",
            implementation = "org.jetbrains.kotlin:kotlin-gradle-plugin",
        )
        mavenServer.publishPlugin(
            id = "org.jetbrains.kotlin.multiplatform",
            version = "2.3.20",
            implementation = "org.jetbrains.kotlin:kotlin-gradle-plugin",
        )
        mavenServer.publishPlugin(
            id = "com.android.application",
            version = "8.13.0",
            implementation = "com.android.tools.build:gradle",
            repository = "google",
        )
        mavenServer.publishPlugin(
            id = "com.android.application",
            version = "8.13.1",
            implementation = "com.android.tools.build:gradle",
            repository = "google",
        )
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
                composeMultiplatform = "1.10.1"
                kotlin = "2.3.20"

                [libraries]
                okio = "com.squareup.okio:okio:3.16.0"
                coil-compose = { group = "io.coil-kt.coil3", name = "coil-compose", version = "3.3.0" }
                kotlin-test = { module = "org.jetbrains.kotlin:kotlin-test", version.ref = "kotlin" }

                [plugins]
                composeMultiplatform = { id = "org.jetbrains.compose", version.ref = "composeMultiplatform" }
                kotlinMultiplatform = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
                androidApplication = "com.android.application:8.13.1"
                """.trimIndent() + "\n",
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

    @Test
    fun `should choose the versions of the libraries paired with Compose Multiplatform from its version`() {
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
        mavenServer.publish(coordinates = "org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose", version = "2.9.6")
        mavenServer.publish(coordinates = "org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose", version = "2.10.0")
        mavenServer.publish(coordinates = "org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose", version = "2.11.0")
        mavenServer.publish(coordinates = "org.jetbrains.androidx.navigation:navigation-compose", version = "2.9.0")
        mavenServer.publish(coordinates = "org.jetbrains.androidx.navigation:navigation-compose", version = "2.9.2")
        mavenServer.publish(coordinates = "org.jetbrains.androidx.navigation:navigation-compose", version = "2.10.0")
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
                everyLibraryGroup(
                    compose = "1.10.1",
                    material3 = "1.10.0-alpha06",
                    adaptive = "1.2.0",
                    lifecycle = "2.10.0-alpha06",
                    navigation = "2.9.2",
                ),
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

    @Test
    fun `should update projects in subdirectories too`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
                GitEntry(path = "example/$CATALOG", body = catalog(ktor = "3.2.0")),
                GitEntry(path = "example/kotlin-js-store/yarn.lock", body = "Resolved before\n"),
                GitEntry(path = "example/gradlew", body = gradlew.script, executable = true),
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
        val lookedUp = lookUp.run(projectDirectoriesToUpdate = listOf(".", "example"))
        val updated = update.run(projectDirectoriesToUpdate = listOf(".", "example"))
        val published = publish.run(token = "fake-app-token", appSlug = "fake-app", projectDirectoriesToUpdate = listOf(".", "example"))

        // Assert
        assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
        assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
        assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
        assertEquals(expected = catalog(ktor = "3.3.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
        assertEquals(expected = catalog(ktor = "3.3.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "example/$CATALOG"))
        assertEquals(
            expected = resolvedLockFile(task = "kotlinUpgradeYarnLock", catalog = catalog(ktor = "3.3.0")),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "kotlin-js-store/yarn.lock"),
        )
        assertEquals(
            expected = resolvedLockFile(task = "kotlinUpgradeYarnLock", catalog = catalog(ktor = "3.3.0")),
            actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = "example/kotlin-js-store/yarn.lock"),
        )
        assertEquals(
            expected =
                Outcome(
                    changedFiles =
                        mapOf(
                            "main" to emptySet(),
                            MANUAL_MERGE_BRANCH to
                                setOf(CATALOG, "kotlin-js-store/yarn.lock", "example/$CATALOG", "example/kotlin-js-store/yarn.lock"),
                        ),
                    gitHubWrites = listOf("POST /repos/$REPOSITORY/pulls"),
                    gradleCalls = listOf("kotlinUpgradeYarnLock", "kotlinUpgradeYarnLock"),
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
