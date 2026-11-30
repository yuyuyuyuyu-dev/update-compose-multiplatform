package dev.yuyuyuyuyu.updatecomposemultiplatform

const val COMPOSE_NAME = "Compose Multiplatform"
private const val COMPOSE_PLUGIN_ID = "org.jetbrains.compose"
private const val MANUAL_MERGE_BRANCH = "chore/update-dependencies"
private const val AUTO_MERGE_BRANCH = "chore/update-dependencies-auto-merge"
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

class UpdateUnit(
    val name: String,
    val from: Version,
    val to: Version,
    val changes: List<Change>,
) {
    val type: String = from.updateType(to = to)
}

class Change(
    val slot: Slot,
    val to: Version,
)

class BranchUpdate(
    val name: String,
    val units: List<UpdateUnit>,
    val autoMerge: String?,
    val lockFilesOnly: Boolean,
) {
    val isPlanned: Boolean = units.isNotEmpty() || lockFilesOnly
}

class Planner(
    private val settings: Settings,
    private val versionSources: VersionSources,
    private val workspace: Workspace,
    private val logDestination: Appendable,
) {
    fun branchUpdates(): List<BranchUpdate> {
        val units = plan()
        val autoMerged = units.filter { settings.autoMerges(type = it.type) }
        val lockFilesOnly = units.isEmpty() && projectLockFiles(settings = settings, workspace = workspace).isNotEmpty()
        return listOf(
            BranchUpdate(
                name = AUTO_MERGE_BRANCH,
                units = autoMerged,
                autoMerge = settings.autoMerge,
                lockFilesOnly = lockFilesOnly && settings.enablesAutoMerge,
            ),
            BranchUpdate(
                name = MANUAL_MERGE_BRANCH,
                units = units - autoMerged.toSet(),
                autoMerge = null,
                lockFilesOnly = lockFilesOnly && !settings.enablesAutoMerge,
            ),
        )
    }

    fun catalog(update: BranchUpdate): String {
        val catalog = versionCatalog()
        update.units.flatMap { it.changes }.forEach { catalog.set(slot = it.slot, version = it.to) }
        return catalog.text()
    }

    private fun versionCatalog(): VersionCatalog = VersionCatalog(file = workspace.file(path = settings.projectPath(path = CATALOG_PATH)))

    private fun plan(): List<UpdateUnit> {
        val catalog = versionCatalog()
        val changelog = Changelog(text = fetch(url = versionSources.changelogUrl))
        val groups = changelog.libraryGroups()
        val composeSlots = catalog.slots.filter { slot -> slot.modules.any { composeKind(module = it, groups = groups) != null } }
        val composeUnit = composeUnit(slots = composeSlots, changelog = changelog, groups = groups)
        val otherUnits = otherUnits(slots = catalog.slots - composeSlots.toSet())
        return listOfNotNull(composeUnit) + otherUnits
    }

    private fun composeUnit(
        slots: List<Slot>,
        changelog: Changelog,
        groups: List<LibraryGroup>,
    ): UpdateUnit? {
        val composeVersions =
            slots
                .filter { slot -> slot.modules.any { composeKind(module = it, groups = groups) == COMPOSE_NAME } }
                .map { it.current }
                .distinct()
        check(composeVersions.isNotEmpty()) {
            "${settings.projectPath(path = CATALOG_PATH)} has no org.jetbrains.compose plugin " +
                "or compose-gradle-plugin library with a version. " +
                "This workflow is only for projects that take Compose Multiplatform from the version catalog."
        }
        check(composeVersions.size == 1) {
            "Compose Multiplatform must have one version in the catalog, " +
                "but has ${listed(items = composeVersions.map(Version::toString))}."
        }
        val current = composeVersions.single()
        val release = current.newest(candidates = changelog.releases())
        if (release == current) {
            return null
        }
        val components = changelog.components(release = release)
        val changes =
            slots.map { slot ->
                val kinds = slot.modules.mapNotNull { composeKind(module = it, groups = groups) }.distinct()
                val targets = kinds.map { components.version(kind = it, groups = groups) }
                check(targets.distinct().size == 1) {
                    "${listed(items = kinds)} share ${slot.label}, " +
                        "but the Compose Multiplatform CHANGELOG gives them different versions: " +
                        "${listed(items = targets.map(Version::toString))}."
                }
                Change(slot = slot, to = targets.first())
            }
        return UpdateUnit(name = COMPOSE_NAME, from = current, to = release, changes = changes.filter { it.slot.current != it.to })
    }

    private fun otherUnits(slots: List<Slot>): List<UpdateUnit> {
        val versions =
            MavenRepositories(urls = versionSources.mavenRepositoryUrls)
                .versions(modules = slots.flatMap { it.modules }.distinct())
        return slots.mapNotNull { slot ->
            val missing = slot.modules.filter { versions.getValue(it).isEmpty() }
            if (missing.isNotEmpty()) {
                val coordinates = listed(items = missing.map { it.coordinates })
                logDestination.appendLine("::warning::${slot.label} is not updated, because no repository has $coordinates.")
                null
            } else {
                val available = slot.modules.map { versions.getValue(it) }.reduce { common, next -> common intersect next }
                val target = slot.current.newest(candidates = available)
                if (target == slot.current) {
                    null
                } else {
                    UpdateUnit(name = slot.name, from = slot.current, to = target, changes = listOf(Change(slot = slot, to = target)))
                }
            }
        }
    }
}

private fun composeKind(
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
