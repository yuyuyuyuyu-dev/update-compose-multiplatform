package dev.yuyuyuyuyu.updatecomposemultiplatform

private const val COMPOSE_PLUGIN_ID = "org.jetbrains.compose"
private val composeModules =
    listOf(
        "org.jetbrains.compose:compose-gradle-plugin",
        "org.jetbrains.compose.components:components-*",
    )
private val pinnedLibraries =
    setOf(
        "org.jetbrains.compose.material:material-icons-core",
        "org.jetbrains.compose.material:material-icons-extended",
    )

class CatalogSlots(
    projects: List<Project>,
    groups: List<LibraryGroup>,
    workspace: Workspace,
) {
    private val all: Map<Project, List<Slot>> = projects.associateWith { versionCatalog(project = it, workspace = workspace).slots }

    val pairedWithCompose: Map<Project, List<Slot>> =
        all.mapValues { (_, slots) ->
            slots.filter { slot -> slot.modules.any { composeKind(module = it, groups = groups) != null } }
        }

    val notPairedWithCompose: Map<Project, List<Slot>> =
        all.mapValues { (project, slots) -> slots - pairedWithCompose.getValue(project).toSet() }
}

fun versionCatalog(
    project: Project,
    workspace: Workspace,
): VersionCatalog = VersionCatalog(file = workspace.file(path = project.catalogPath))

fun composeKind(
    module: Module,
    groups: List<LibraryGroup>,
): String? =
    when {
        module.isPlugin -> if (module.coordinates == COMPOSE_PLUGIN_ID) COMPOSE_NAME else null
        composeModules.any { matches(coordinates = module.coordinates, pattern = it) } -> COMPOSE_NAME
        module.coordinates in pinnedLibraries -> null
        else -> groups.firstOrNull { matches(coordinates = module.coordinates, pattern = it.coordinates) }?.name
    }

private fun matches(
    coordinates: String,
    pattern: String,
): Boolean = if (pattern.endsWith("*")) coordinates.startsWith(pattern.dropLast(1)) else coordinates == pattern
