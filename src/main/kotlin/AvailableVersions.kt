package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File

const val AVAILABLE_VERSIONS_FILE = "available-versions.json"

class AvailableVersions(
    val baseCommit: String,
    val changelog: String,
    val ofModules: Map<Module, Set<Version>>,
) {
    fun writeTo(file: File) {
        val json =
            buildJsonObject {
                put("baseCommit", baseCommit)
                put("changelog", changelog)
                putJsonArray("modules") {
                    ofModules.forEach { (module, versions) ->
                        addJsonObject {
                            put("coordinates", module.coordinates)
                            put("isPlugin", module.isPlugin)
                            putJsonArray("versions") { versions.forEach { add(JsonPrimitive(it.toString())) } }
                        }
                    }
                }
            }
        file.writeText(json.toString())
    }

    companion object {
        fun readFrom(file: File): AvailableVersions {
            val json = Json.parseToJsonElement(file.readText()).jsonObject
            return AvailableVersions(
                baseCommit = json.getValue("baseCommit").jsonPrimitive.content,
                changelog = json.getValue("changelog").jsonPrimitive.content,
                ofModules =
                    json.getValue("modules").jsonArray.map { it.jsonObject }.associate { module ->
                        Module(
                            coordinates = module.getValue("coordinates").jsonPrimitive.content,
                            isPlugin = module.getValue("isPlugin").jsonPrimitive.boolean,
                        ) to
                            module
                                .getValue("versions")
                                .jsonArray
                                .map { Version(text = it.jsonPrimitive.content) }
                                .toSet()
                    },
            )
        }
    }
}
