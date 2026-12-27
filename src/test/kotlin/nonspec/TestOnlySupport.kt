package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.LOCK_FILES_FILE
import dev.yuyuyuyuyu.updatecomposemultiplatform.RunnerPaths
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

fun changelogNamed(name: String): String =
    checkNotNull(EditableChangelogServer::class.java.getResource("/nonspec/changelog/$name")) { "No CHANGELOG named $name." }.readText()

fun RunnerPaths.release(tag: String) {
    event.writeText(JsonObject(mapOf("release" to JsonObject(mapOf("tag_name" to JsonPrimitive(tag))))).toString())
}

fun RunnerPaths.editLockFiles(edit: (String) -> String) {
    val lockFiles = File(temp, LOCK_FILES_FILE)
    lockFiles.writeText(edit(lockFiles.readText()))
}
