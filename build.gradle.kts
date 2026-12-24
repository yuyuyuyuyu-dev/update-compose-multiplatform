plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.versionCatalogUpdate)
}

dependencies {
    implementation(libs.bundles.tool)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platformLauncher)
}

tasks.test {
    useJUnitPlatform()
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
}

detekt {
    buildUponDefaultConfig = true
}

tasks.detekt {
    dependsOn(tasks.detektMain, tasks.detektTest)
}

ktlint {
    version = libs.versions.ktlintCli.get()
}

tasks.wrapper {
    retries = 3
}
