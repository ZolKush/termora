plugins {
    alias(libs.plugins.kotlin.jvm)
}

project.version = "0.0.3"

dependencies {
    testImplementation(kotlin("test"))
    implementation(libs.aliyunsdkoss)
    implementation(libs.jaxbapi)
    implementation(libs.activation)
    implementation(libs.jaxbruntime)
    compileOnly(project(":"))
}


apply(from = "$rootDir/plugins/common.gradle.kts")
