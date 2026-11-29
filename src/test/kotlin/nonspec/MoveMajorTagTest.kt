package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.MoveMajorTagJob
import dev.yuyuyuyuyu.updatecomposemultiplatform.spec.support.FakeRunner
import org.junit.jupiter.api.AutoClose
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MoveMajorTagTest {
    @AutoClose
    private val repository = FakeReleaseRepository.initBare()

    @AutoClose
    private val runner = FakeRunner()

    @Test
    fun `should move the major tag to a new release of the same major version`() {
        // Arrange
        repository.release(tag = "v1.9.2")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "v1.9.2")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertTrue(actual = moved.isSuccess, message = moved.exceptionOrNull()?.message)
        assertEquals(
            expected =
                listOf(
                    "v1 New release",
                    "v1.9.0 Earlier release",
                    "v1.9.1-rc.1 Prerelease",
                    "v1.9.2 New release",
                ),
            actual = repository.tags(),
        )
    }

    @Test
    fun `should ignore prereleases when it looks for a newer release`() {
        // Arrange
        repository.release(tag = "v1.9.1")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "v1.9.1")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertTrue(actual = moved.isSuccess, message = moved.exceptionOrNull()?.message)
        assertEquals(
            expected =
                listOf(
                    "v1 New release",
                    "v1.9.0 Earlier release",
                    "v1.9.1 New release",
                    "v1.9.1-rc.1 Prerelease",
                ),
            actual = repository.tags(),
        )
    }

    @Test
    fun `should treat minor version 10 as newer than minor version 9`() {
        // Arrange
        repository.release(tag = "v1.10.0")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "v1.10.0")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertTrue(actual = moved.isSuccess, message = moved.exceptionOrNull()?.message)
        assertEquals(
            expected =
                listOf(
                    "v1 New release",
                    "v1.10.0 New release",
                    "v1.9.0 Earlier release",
                    "v1.9.1-rc.1 Prerelease",
                ),
            actual = repository.tags(),
        )
    }

    @Test
    fun `should create the major tag for the first release of a major version`() {
        // Arrange
        repository.release(tag = "v2.0.0")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "v2.0.0")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertTrue(actual = moved.isSuccess, message = moved.exceptionOrNull()?.message)
        assertEquals(
            expected =
                listOf(
                    "v1 Earlier release",
                    "v1.9.0 Earlier release",
                    "v1.9.1-rc.1 Prerelease",
                    "v2 New release",
                    "v2.0.0 New release",
                ),
            actual = repository.tags(),
        )
    }

    @Test
    fun `should ignore other major versions when it looks for a newer release`() {
        // Arrange
        repository.release(tag = "v0.9.1")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "v0.9.1")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertTrue(actual = moved.isSuccess, message = moved.exceptionOrNull()?.message)
        assertEquals(
            expected =
                listOf(
                    "v0 New release",
                    "v0.9.1 New release",
                    "v1 Earlier release",
                    "v1.9.0 Earlier release",
                    "v1.9.1-rc.1 Prerelease",
                ),
            actual = repository.tags(),
        )
    }

    @Test
    fun `should fail without moving any tag when the same major version has a newer release`() {
        // Arrange
        repository.release(tag = "v1.8.0")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "v1.8.0")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertEquals(
            expected = "::error::v1.8.0 is older than v1.9.0, so v1 is not moved.",
            actual = moved.exceptionOrNull()?.message,
        )
        assertEquals(
            expected =
                listOf(
                    "v1 Earlier release",
                    "v1.8.0 New release",
                    "v1.9.0 Earlier release",
                    "v1.9.1-rc.1 Prerelease",
                ),
            actual = repository.tags(),
        )
    }

    @Test
    fun `should fail without moving any tag when the release tag is a prerelease version`() {
        // Arrange
        repository.release(tag = "v1.10.0-rc.1")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "v1.10.0-rc.1")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertEquals(
            expected = "::error::v1.10.0-rc.1 is not a version such as v1.2.3, so no major tag is moved.",
            actual = moved.exceptionOrNull()?.message,
        )
        assertEquals(
            expected =
                listOf(
                    "v1 Earlier release",
                    "v1.10.0-rc.1 New release",
                    "v1.9.0 Earlier release",
                    "v1.9.1-rc.1 Prerelease",
                ),
            actual = repository.tags(),
        )
    }

    @Test
    fun `should fail without moving any tag when the release tag has no v prefix`() {
        // Arrange
        repository.release(tag = "1.9.2")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "1.9.2")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertEquals(
            expected = "::error::1.9.2 is not a version such as v1.2.3, so no major tag is moved.",
            actual = moved.exceptionOrNull()?.message,
        )
        assertEquals(
            expected =
                listOf(
                    "1.9.2 New release",
                    "v1 Earlier release",
                    "v1.9.0 Earlier release",
                    "v1.9.1-rc.1 Prerelease",
                ),
            actual = repository.tags(),
        )
    }

    @Test
    fun `should fail without moving any tag when the release tag has no patch version`() {
        // Arrange
        repository.release(tag = "v1.10")
        val workspace = runner.newWorkspace()
        repository.clone(destination = workspace)
        val runnerPaths = runner.paths(workspace = workspace)
        runnerPaths.release(tag = "v1.10")
        val moveMajorTag = MoveMajorTagJob(runnerPaths = runnerPaths)

        // Act
        val moved = moveMajorTag.run()

        // Assert
        assertEquals(
            expected = "::error::v1.10 is not a version such as v1.2.3, so no major tag is moved.",
            actual = moved.exceptionOrNull()?.message,
        )
        assertEquals(
            expected =
                listOf(
                    "v1 Earlier release",
                    "v1.10 New release",
                    "v1.9.0 Earlier release",
                    "v1.9.1-rc.1 Prerelease",
                ),
            actual = repository.tags(),
        )
    }
}
