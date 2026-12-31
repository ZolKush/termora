plugins {
    java
    idea
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlinx.serialization)
}

group = "app.termora"
version = file("VERSION").readText().trim()

val pinned = libs.versions

allprojects {
    repositories {
        mavenCentral()
        maven("https://packages.jetbrains.team/maven/p/ij/intellij-dependencies") {
            content { includeGroup("com.jetbrains"); includeGroup("org.jetbrains.intellij.deps") }
        }
        maven("https://jitpack.io") {
            content {
                includeGroup("com.github.Dansoftowner")
                includeGroup("com.github.hstyi")
                includeGroup("com.github.steos.jnafilechooser")
            }
        }
    }
    dependencyLocking { lockAllConfigurations() }
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            val fixed = when (requested.group) {
                "commons-codec" -> pinned.commons.codec.get()
                "commons-io" -> pinned.commons.io.get()
                "org.bouncycastle" -> pinned.bouncycastle.get()
                "com.fasterxml.jackson.core", "com.fasterxml.jackson.datatype", "com.fasterxml.jackson" ->
                    if (requested.name == "jackson-annotations") "2.23" else "2.23.1"
                "org.springframework.security" -> "7.2.1"
                "org.apache.logging.log4j" -> "2.26.1"
                "org.apache.sshd" -> pinned.sshd.core.get()
                "com.squareup.okhttp3" -> pinned.okhttp.get()
                "com.squareup.okio" -> "3.19.0"
                "org.mozilla" -> "1.9.3"
                else -> when (requested.name) {
                    "commons-lang3" -> pinned.commons.lang3.get()
                    "slf4j-api", "jcl-over-slf4j" -> pinned.slf4j.get()
                    "snappy-java" -> "1.1.10.13"
                    "guava" -> "33.8.0-jre"
                    "gson" -> "2.15.0"
                    "opentelemetry-api", "opentelemetry-context" -> "1.69.1"
                    else -> null
                }
            }
            if (requested.group == "org.bouncycastle" && requested.name.endsWith("-jdk15on"))
                useTarget("org.bouncycastle:" + requested.name.replace("-jdk15on", "-jdk18on") + ":" + pinned.bouncycastle.get())
            else if (requested.group == "org.ini4j") useTarget("org.jetbrains.intellij.deps:ini4j:" + pinned.ini4j.get())
            else if (fixed != null) useVersion(fixed)
        }
    }
    tasks.withType<Test>().configureEach {
        maxHeapSize = "1g"
        useJUnitPlatform()
        environment("TERMORA_BASE_DATA_DIR", layout.buildDirectory.dir("test-profile").get().asFile)
        if (!providers.gradleProperty("integration").isPresent) exclude("**/S3FileSystemTest.class")
    }
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> { jvmToolchain(25) }
    }
}

dependencies {

    testImplementation(kotlin("test"))

    api(kotlin("reflect"))
    api(libs.slf4j.api)
    api(libs.pty4j)
    api(libs.slf4j.tinylog)
    api(libs.tinylog.impl)
    api(libs.commons.codec)
    api(libs.commons.io)
    api(libs.commons.lang3)
    api(libs.commons.csv)
    api(libs.commons.net)
    api(libs.commons.text)
    api(libs.kotlinx.coroutines.swing)
    api(libs.kotlinx.coroutines.core)

    api(libs.flatlaf)
    api(libs.flatlafextras)
    api(libs.flatlafswingx)

    api(libs.kotlinx.serialization.json)
    api(libs.swingx)
    api(libs.jgoodies.forms)
    api(libs.jna)
    api(libs.jna.platform)
    api(libs.versioncompare)
    api(libs.oshi.core) {
        exclude(group = "net.java.dev.jna", module = "jna-jpms")
        exclude(group = "net.java.dev.jna", module = "jna-platform-jpms")
    }
    api(libs.jSystemThemeDetector) { exclude(group = "*", module = "*") }
    api(libs.jfa) { exclude(group = "*", module = "*") }
    api(libs.jbr.api)
    api(libs.okhttp)
    api(libs.sshd.core)
    api(libs.sshd.sftp)
    api(libs.bcprov)
    api(libs.bcpkix)
    api(libs.jgit)
    api(libs.jgit.sshd) { exclude(group = "*", module = "sshd-osgi") }
    api(libs.jgit.agent) { exclude(group = "*", module = "sshd-osgi") }
    api(libs.jnafilechooser)

    api(libs.colorpicker)
    api(libs.ini4j)
    api(libs.restart4j)
    api(libs.exposed.core)
    api(libs.exposed.crypt)
    api(libs.exposed.jdbc)
    api(libs.sqlite)
    api(libs.jug)
    api(libs.semver4j)
    api(libs.jsvg)
    api(libs.dom4j) { exclude(group = "*", module = "*") }
}

application {
    mainClass = "app.termora.MainKt"
    applicationDefaultJvmArgs = listOf("-Xmx2048m", "--add-exports=java.base/sun.nio.ch=ALL-UNNAMED",
        "-DTERMORA_PLUGIN_DIRECTORY=" + layout.buildDirectory.dir("plugins").get().asFile)
}

tasks.register("check-license") {
    doLast {
        val iterator = File(projectDir, "THIRDPARTY").readLines().iterator()
        val thirdPartyNames = mutableSetOf<String>()

        while (iterator.hasNext()) {
            val name = iterator.next()
            if (name.isBlank()) {
                continue
            }

            // ignore license name
            iterator.next()
            // ignore license url
            iterator.next()

            thirdPartyNames.add(name)
        }

        for (dependency in configurations.runtimeClasspath.get().allDependencies) {
            if (!thirdPartyNames.contains(dependency.name)) {
                throw GradleException("${dependency.name} No license found")
            }
        }
    }
}

// Keep release inputs independent of locally built or installed plugins.
tasks.register<Sync>("stageApp") {
    dependsOn(":plugins:migration:stageMigration", "check-license")
    from(tasks.jar)
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("stage/app"))
}

for (format in listOf("jpackage", "dist")) {
    tasks.register<Exec>(format) {
        dependsOn("stageApp")
        commandLine("${System.getProperty("java.home")}/bin/java", "packaging/Package.java", format)
    }
}

tasks.distZip { enabled = false }
tasks.distTar { enabled = false }
tasks.startScripts { enabled = false }
