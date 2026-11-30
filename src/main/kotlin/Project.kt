package dev.yuyuyuyuyu.updatecomposemultiplatform

import java.io.File

class Project(
    directoryAsPassed: String,
) {
    val directory: String =
        File(directoryAsPassed)
            .toPath()
            .normalize()
            .toString()
            .ifEmpty { "." }
    val isAtRoot: Boolean = directory == "."
    val catalogPath: String = path(path = CATALOG_PATH)

    fun path(path: String): String =
        File(directory, path)
            .toPath()
            .normalize()
            .toString()
}
