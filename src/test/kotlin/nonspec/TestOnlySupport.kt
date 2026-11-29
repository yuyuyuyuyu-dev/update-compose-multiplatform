package dev.yuyuyuyuyu.updatecomposemultiplatform.nonspec

import dev.yuyuyuyuyu.updatecomposemultiplatform.HANDOVER_FILE
import dev.yuyuyuyuyu.updatecomposemultiplatform.RunnerPaths
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

fun changelogNamed(name: String): String =
    checkNotNull(EditableChangelogServer::class.java.getResource("/nonspec/changelog/$name")) { "No CHANGELOG named $name." }.readText()

fun RunnerPaths.release(tag: String) {
    event.writeText(JsonObject(mapOf("release" to JsonObject(mapOf("tag_name" to JsonPrimitive(tag))))).toString())
}

fun RunnerPaths.editHandover(edit: (String) -> String) {
    val handover = File(temp, HANDOVER_FILE)
    handover.writeText(edit(handover.readText()))
}
