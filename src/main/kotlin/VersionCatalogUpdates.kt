package dev.yuyuyuyuyu.updatecomposemultiplatform

import kotlinx.serialization.Serializable

const val VERSION_CATALOG_UPDATES_FILE = "version-catalog-updates.json"

@Serializable
class VersionCatalogUpdates(
    val baseCommit: String,
    val projectDirectories: List<String>,
    val branches: List<BranchUpdate>,
)

@Serializable
class BranchUpdate(
    val name: String,
    val autoMerge: String?,
    val dependencies: List<DependencyUpdate>,
    val catalogs: Map<String, String>,
    val updatesLockFiles: Boolean,
) {
    val isPlanned: Boolean get() = dependencies.isNotEmpty() || updatesLockFiles
}

@Serializable
class DependencyUpdate(
    val name: String,
    val to: String,
    val changes: List<VersionChange>,
)

@Serializable
class VersionChange(
    val catalogPath: String,
    val label: String,
    val dependents: List<String>,
    val from: String,
    val to: String,
    val releaseUrl: String?,
)
