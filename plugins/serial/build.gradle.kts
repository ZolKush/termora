plugins {
    alias(libs.plugins.kotlin.jvm)
}



project.version = "0.0.5"


dependencies {
    testImplementation(kotlin("test"))
    compileOnly(project(":"))
    implementation(libs.jSerialComm)
}

apply(from = "$rootDir/plugins/common.gradle.kts")
