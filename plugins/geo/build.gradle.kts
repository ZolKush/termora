plugins {
    alias(libs.plugins.kotlin.jvm)
}

project.version = "0.0.8"

dependencies {
    testImplementation(kotlin("test"))
    compileOnly(project(":"))
    implementation(libs.geoip2)
    // https://github.com/hstyi/geolite2
    implementation(libs.geolite2)
}

apply(from = "$rootDir/plugins/common.gradle.kts")
