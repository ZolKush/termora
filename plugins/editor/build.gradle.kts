plugins {
    alias(libs.plugins.kotlin.jvm)
}



project.version = "0.0.8"


dependencies {
    testImplementation(kotlin("test"))
    compileOnly(project(":"))
    implementation(libs.rsyntaxtextarea)
    implementation(libs.languagesupport)
    implementation(libs.autocomplete)
}

apply(from = "$rootDir/plugins/common.gradle.kts")
