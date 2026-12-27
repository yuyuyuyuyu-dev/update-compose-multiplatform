import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.shadow)
    alias(libs.plugins.versionCatalogUpdate)
}

application {
    mainClass = "dev.yuyuyuyuyu.updatecomposemultiplatform.MainKt"
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.tomlj)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platformLauncher)
}

tasks.test {
    useJUnitPlatform()
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        freeCompilerArgs.add("-Xjdk-release=17")
    }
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

tasks.shadowJar {
    from("LICENSE") {
        into("META-INF")
    }
}

tasks.wrapper {
    retries = 3
}
