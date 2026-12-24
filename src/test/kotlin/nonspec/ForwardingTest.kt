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
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.REPOSITORY
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.catalog
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ForwardingTest {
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

    private val centralUrl = mavenServer.urls.first()

    @Test
    fun `should ask a Maven repository once for a library that another repository forwards to it`() {
        // Arrange
        commitCatalogWithKtor320()
        ThrottlingProxy.start(targetUrl = centralUrl).use { centralProxy ->
            ForwardingRepository.start(forwardTo = centralProxy.proxied(url = centralUrl)).use { pluginPortal ->

                // Act
                val (lookedUp, updated, published) =
                    runJobs(mavenRepositoryUrls = listOf(centralProxy.proxied(url = centralUrl), pluginPortal.url))

                // Assert
                assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
                assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
                assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
                assertEquals(expected = catalog(ktor = "3.3.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
                assertEquals(
                    expected = 1,
                    actual = centralProxy.requestCount(method = "GET", url = "$centralUrl/io/ktor/ktor-client-core/maven-metadata.xml"),
                )
            }
        }
    }

    @Test
    fun `should follow a repository that forwards a library to a Maven repository that is not asked`() {
        // Arrange
        commitCatalogWithKtor320()
        ForwardingRepository.start(forwardTo = centralUrl).use { pluginPortal ->

            // Act
            val (lookedUp, updated, published) = runJobs(mavenRepositoryUrls = listOf(pluginPortal.url))

            // Assert
            assertTrue(actual = lookedUp.isSuccess, message = lookedUp.exceptionOrNull()?.message)
            assertTrue(actual = updated.isSuccess, message = updated.exceptionOrNull()?.message)
            assertTrue(actual = published.isSuccess, message = published.exceptionOrNull()?.message)
            assertEquals(expected = catalog(ktor = "3.3.0"), actual = repository.file(branch = MANUAL_MERGE_BRANCH, path = CATALOG))
        }
    }

    private fun commitCatalogWithKtor320() {
        repository
            .add(
                GitEntry(path = CATALOG, body = catalog(ktor = "3.2.0")),
                GitEntry(path = "gradlew", body = gradlew.script, executable = true),
            )
            .commit(message = "Initial commit")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.2.0")
        mavenServer.publish(coordinates = "io.ktor:ktor-client-core", version = "3.3.0")
    }

    private fun runJobs(mavenRepositoryUrls: List<String>): Triple<Result<Unit>, Result<Unit>, Result<Unit>> {
        val versionSources = VersionSources(changelogUrl = changelogServer.url, mavenRepositoryUrls = mavenRepositoryUrls)
        val lookUpWorkspace = runner.newWorkspace()
        repository.clone(destination = lookUpWorkspace)
        val lookedUp =
            LookUpJob(runnerPaths = runner.paths(workspace = lookUpWorkspace), versionSources = versionSources, logDestination = runner.log)
                .run()
        val updateWorkspace = runner.newWorkspace()
        repository.clone(destination = updateWorkspace)
        val updated = UpdateJob(runnerPaths = runner.paths(workspace = updateWorkspace), logDestination = runner.log).run()
        val publishWorkspace = runner.newWorkspace()
        repository.clone(destination = publishWorkspace)
        val published =
            PublishJob(
                runnerPaths = runner.paths(workspace = publishWorkspace),
                mavenRepositoryUrls = versionSources.mavenRepositoryUrls,
                gitHubEndpoint =
                    GitHubEndpoint(apiUrl = gitHubServer.apiUrl, graphqlUrl = gitHubServer.graphqlUrl, repository = REPOSITORY),
                logDestination = runner.log,
            ).run(token = "fake-app-token", appSlug = "fake-app")
        return Triple(first = lookedUp, second = updated, third = published)
    }
}
