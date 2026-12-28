plugins {
    alias(libs.plugins.kotlin.jvm)
}


project.version = "0.0.2"


dependencies {
    testImplementation(kotlin("test"))
    implementation(libs.esdkobsjavabundle)
    compileOnly(project(":"))
}


apply(from = "$rootDir/plugins/common.gradle.kts")
