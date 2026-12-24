plugins {
    application
    alias(libs.plugins.kotlin.jvm)
}

application {
    mainClass = "dev.yuyuyuyuyu.updatecomposemultiplatform.MainKt"
}

kotlin {
    sourceSets.main {
        kotlin.srcDir("../src/main/kotlin")
    }
}

dependencies {
    implementation(libs.bundles.tool)
}
