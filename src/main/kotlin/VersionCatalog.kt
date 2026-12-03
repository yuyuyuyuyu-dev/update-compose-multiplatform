package dev.yuyuyuyuyu.updatecomposemultiplatform

import org.tomlj.Toml
import org.tomlj.TomlParseResult
import org.tomlj.TomlTable
import java.io.File

const val CATALOG_PATH = "gradle/libs.versions.toml"
private const val MAX_LIBRARY_PARTS = 3
private val dynamicVersion = Regex("""[+\[\](),]|^latest\.""")

class Module(
    val coordinates: String,
    val isPlugin: Boolean,
) {
    private val group: String = if (isPlugin) coordinates else coordinates.substringBefore(":")
    private val artifactId: String = if (isPlugin) "$coordinates.gradle.plugin" else coordinates.substringAfter(":")
    private val directory: String = "${group.replace('.', '/')}/$artifactId"

    val metadataPath: String = "$directory/maven-metadata.xml"

    fun pomPath(version: Version): String = "$directory/$version/$artifactId-$version.pom"

    override fun equals(other: Any?): Boolean = other is Module && other.coordinates == coordinates && other.isPlugin == isPlugin

    override fun hashCode(): Int = coordinates.hashCode()
}

class Slot(
    val path: List<String>,
    val label: String,
    val name: String,
    val current: Version,
    val modules: List<Module>,
    val render: (Version) -> String,
)

class Dependent(
    val alias: String,
    val value: Any?,
    val module: Module,
    val version: String?,
    val ref: String?,
)

class VersionCatalog(
    private val file: File,
) {
    private val document: TomlParseResult = Toml.parse(file.toPath())

    init {
        check(!document.hasErrors()) { "${file.path} is not valid TOML: ${document.errors().joinToString("; ")}" }
    }

    private val libraries = entries(table = "libraries").map { (alias, value) -> library(alias = alias, value = value) }
    private val plugins = entries(table = "plugins").map { (alias, value) -> plugin(alias = alias, value = value) }

    val slots: List<Slot> =
        keySlots() +
            inlineSlots(table = "libraries", dependents = libraries) +
            inlineSlots(table = "plugins", dependents = plugins)

    fun set(
        slot: Slot,
        version: Version,
    ) {
        document.set(slot.path, slot.render(version))
    }

    fun text(): String = document.toToml()

    private fun keySlots(): List<Slot> {
        val modulesByKey =
            (libraries + plugins)
                .filter { it.ref != null }
                .groupBy({ it.ref.orEmpty() }, { it.module })
        return entries(table = "versions").mapNotNull { (key, value) ->
            val modules = modulesByKey[key].orEmpty().distinct()
            if (value is String && modules.isNotEmpty() && isPlain(version = value)) {
                val name = modules.singleOrNull()?.coordinates ?: key
                Slot(
                    path = listOf("versions", key),
                    label = "versions.$key",
                    name = name,
                    current = Version(text = value),
                    modules = modules,
                ) { it.toString() }
            } else {
                null
            }
        }
    }

    private fun inlineSlots(
        table: String,
        dependents: List<Dependent>,
    ): List<Slot> =
        dependents.mapNotNull { dependent ->
            val version = dependent.version?.takeIf(::isPlain) ?: return@mapNotNull null
            val value = dependent.value
            val path =
                if (value is String) {
                    listOf(
                        table,
                        dependent.alias,
                    )
                } else {
                    listOf(table, dependent.alias, "version")
                }
            val module = dependent.module
            Slot(
                path = path,
                label = "$table.${dependent.alias}",
                name = module.coordinates,
                current = Version(text = version),
                modules = listOf(module),
            ) {
                if (value is String) "${value.substringBeforeLast(":")}:$it" else it.toString()
            }
        }

    private fun isPlain(version: String): Boolean = version.isNotBlank() && !dynamicVersion.containsMatchIn(version)

    private fun entries(table: String): List<Pair<String, Any?>> {
        val entries = document.getTable(table) ?: return emptyList()
        return entries.keySet().map { alias -> alias to entries.get(listOf(alias)) }
    }

    private fun library(
        alias: String,
        value: Any?,
    ): Dependent {
        val parts =
            when (value) {
                is String -> value.split(":")
                is TomlTable -> (value["module"] as? String)?.split(":") ?: listOf(value["group"], value["name"])
                else -> emptyList()
            }
        val group = parts.getOrNull(0) as? String
        val name = parts.getOrNull(1) as? String
        check(
            group != null && name != null && parts.size in 2..MAX_LIBRARY_PARTS,
        ) { "libraries.$alias in ${file.path} cannot be read." }
        val module = Module(coordinates = "$group:$name", isPlugin = false)
        return Dependent(
            alias = alias,
            value = value,
            module = module,
            version = version(value = value, inline = parts.getOrNull(2) as? String),
            ref = ref(value = value),
        )
    }

    private fun plugin(
        alias: String,
        value: Any?,
    ): Dependent {
        val parts =
            when (value) {
                is String -> value.split(":")
                is TomlTable -> listOf(value["id"] as? String)
                else -> emptyList()
            }
        val id = parts.getOrNull(0)
        check(id != null && parts.size in 1..2) { "plugins.$alias in ${file.path} cannot be read." }
        return Dependent(
            alias = alias,
            value = value,
            module = Module(coordinates = id, isPlugin = true),
            version = version(value = value, inline = parts.getOrNull(1)),
            ref = ref(value = value),
        )
    }

    private fun version(
        value: Any?,
        inline: String?,
    ): String? = if (value is TomlTable) value["version"] as? String else inline

    private fun ref(value: Any?): String? = ((value as? TomlTable)?.get("version") as? TomlTable)?.get("ref") as? String
}
