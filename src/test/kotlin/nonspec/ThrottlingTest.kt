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

class ThrottlingTest {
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

    @Test
    fun `should update the catalog and open a pull request when every server refuses the first requests as too many`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        ThrottlingProxy.start(targetUrl = mavenServer.urls.first(), refusalsOfEachRequest = 1).use { mavenProxy ->
            ThrottlingProxy.start(targetUrl = changelogServer.url, refusalsOfEachRequest = 1).use { changelogProxy ->
                ThrottlingProxy.start(targetUrl = gitHubServer.apiUrl, refusalsOfEachRequest = 1).use { gitHubProxy ->
                    val versionSources =
                        VersionSources(
                            changelogUrl = changelogProxy.proxied(url = changelogServer.url),
                            mavenRepositoryUrls = mavenServer.urls.map { mavenProxy.proxied(url = it) },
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
                            gitHubEndpoint =
                                GitHubEndpoint(
                                    apiUrl = gitHubProxy.proxied(url = gitHubServer.apiUrl),
                                    graphqlUrl = gitHubProxy.proxied(url = gitHubServer.graphqlUrl),
                                    repository = REPOSITORY,
                                ),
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
                        expected = catalog(ktor = "3.3.0"),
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
            }
        }
    }

    @Test
    fun `should send no more than four requests at once to the Maven repositories`() {
        // Arrange
        val libraries = (1..10).map { "com.example:library$it" }
        repository
            .add(
                GitEntry(
                    path = CATALOG,
                    body =
                        buildString {
                            appendLine("[libraries]")
                            libraries.forEachIndexed { index, coordinates -> appendLine("library$index = \"$coordinates:1.0.0\"") }
                            appendLine()
                            appendLine("[plugins]")
                            appendLine("composeMultiplatform = \"org.jetbrains.compose:1.10.1\"")
                        },
                ),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        libraries.forEach { mavenServer.publish(coordinates = it, version = "1.0.0") }
        ThrottlingProxy.start(targetUrl = mavenServer.urls.first(), refusalsOfEachRequest = 0).use { mavenProxy ->
            val lookUpWorkspace = runner.newWorkspace()
            repository.clone(destination = lookUpWorkspace)
            val lookUp =
                LookUpJob(
                    runnerPaths = runner.paths(workspace = lookUpWorkspace),
                    versionSources =
                        VersionSources(
                            changelogUrl = changelogServer.url,
                            mavenRepositoryUrls = mavenServer.urls.map { mavenProxy.proxied(url = it) },
                        ),
                    logDestination = runner.log,
                )

            // Act
            val lookedUp = lookUp.run()

            // Assert
            assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
            assertEquals(expected = 4, actual = mavenProxy.mostRequestsAtOnce)
        }
    }

    @Test
    fun `should send one request at a time to a Maven repository after it refuses a request as too many`() {
        // Arrange
        val libraries = (1..10).map { "com.example:library$it" }
        repository
            .add(
                GitEntry(
                    path = CATALOG,
                    body =
                        buildString {
                            appendLine("[libraries]")
                            libraries.forEachIndexed { index, coordinates -> appendLine("library$index = \"$coordinates:1.0.0\"") }
                            appendLine()
                            appendLine("[plugins]")
                            appendLine("composeMultiplatform = \"org.jetbrains.compose:1.10.1\"")
                        },
                ),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        libraries.forEach { mavenServer.publish(coordinates = it, version = "1.0.0") }
        ThrottlingProxy.start(targetUrl = mavenServer.urls.first(), refusalsInAll = 8).use { mavenProxy ->
            val lookUp = lookUpJob(mavenRepositoryUrls = mavenServer.urls.map { mavenProxy.proxied(url = it) })

            // Act
            val lookedUp = lookUp.run()

            // Assert
            assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
            assertEquals(expected = 1, actual = mavenProxy.mostRequestsAtOnceRefusedAfterFirstRefusal)
        }
    }

    @Test
    fun `should fail after ten attempts when a Maven repository keeps refusing requests as too many`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        ThrottlingProxy.start(targetUrl = mavenServer.urls.first(), refusalsOfEachRequest = Int.MAX_VALUE).use { mavenProxy ->
            val metadataUrl = "${mavenServer.urls.first()}/io/ktor/ktor-client-core/maven-metadata.xml"
            val proxiedMetadataUrl = mavenProxy.proxied(url = metadataUrl)
            val lookUp = lookUpJob(mavenRepositoryUrls = mavenServer.urls.map { mavenProxy.proxied(url = it) })

            // Act
            val lookedUp = lookUp.run()

            // Assert
            assertEquals(
                expected = "::error::GET $proxiedMetadataUrl for io.ktor:ktor-client-core answered with HTTP 429.",
                actual = lookedUp.exceptionOrNull()?.message,
            )
            assertEquals(expected = 10, actual = mavenProxy.requestCount(method = "GET", url = metadataUrl))
            assertEquals(
                expected =
                    List(size = 9) { "GET $proxiedMetadataUrl answered with HTTP 429, so it is sent again in 0 seconds." } +
                        "GET $proxiedMetadataUrl answered with HTTP 429 10 times, so it is not sent again.",
                actual = runner.log.lines().filter { it.startsWith(prefix = "GET $proxiedMetadataUrl") },
            )
            assertEquals(expected = Outcome(changedFiles = mapOf("main" to emptySet())), actual = outcome())
        }
    }

    @Test
    fun `should fail at once when a Maven repository asks to wait more than five minutes`() {
        // Arrange
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
        ThrottlingProxy
            .start(targetUrl = mavenServer.urls.first(), refusalsOfEachRequest = Int.MAX_VALUE, retryAfterSeconds = 301)
            .use { mavenProxy ->
                val metadataUrl = "${mavenServer.urls.first()}/io/ktor/ktor-client-core/maven-metadata.xml"
                val proxiedMetadataUrl = mavenProxy.proxied(url = metadataUrl)
                val lookUp = lookUpJob(mavenRepositoryUrls = mavenServer.urls.map { mavenProxy.proxied(url = it) })

                // Act
                val lookedUp = lookUp.run()

                // Assert
                assertEquals(
                    expected = "::error::GET $proxiedMetadataUrl for io.ktor:ktor-client-core answered with HTTP 429.",
                    actual = lookedUp.exceptionOrNull()?.message,
                )
                assertEquals(expected = 1, actual = mavenProxy.requestCount(method = "GET", url = metadataUrl))
                assertEquals(
                    expected =
                        listOf(
                            "GET $proxiedMetadataUrl answered with HTTP 429 and asked to wait 301 seconds, " +
                                "which would make more than 5 minutes of waiting, so it is not sent again.",
                        ),
                    actual = runner.log.lines().filter { it.startsWith(prefix = "GET $proxiedMetadataUrl") },
                )
                assertEquals(expected = Outcome(changedFiles = mapOf("main" to emptySet())), actual = outcome())
            }
    }

    private fun lookUpJob(mavenRepositoryUrls: List<String>): LookUpJob {
        val lookUpWorkspace = runner.newWorkspace()
        repository.clone(destination = lookUpWorkspace)
        return LookUpJob(
            runnerPaths = runner.paths(workspace = lookUpWorkspace),
            versionSources = VersionSources(changelogUrl = changelogServer.url, mavenRepositoryUrls = mavenRepositoryUrls),
            logDestination = runner.log,
        )
    }

    private fun outcome(): Outcome =
        Outcome(
            changedFiles = repository.changedFiles(),
            gitHubWrites = gitHubServer.writes.toList(),
            gradleCalls = gradlew.calls(),
        )
}
