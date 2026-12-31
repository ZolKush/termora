import groovy.json.JsonOutput
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import java.net.URLEncoder
import java.time.Instant

// Use the same repositories, overrides and locked configurations as the release build.
fun ModuleComponentIdentifier.purl(): String {
    fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
    return "pkg:maven/${encode(group)}/${encode(module)}@${encode(version)}"
}

gradle.projectsEvaluated {
    rootProject.tasks.register("dependencySnapshot") {
        doLast {
            val manifests = sortedMapOf<String, Any>()
            for (module in rootProject.allprojects.filter { it.pluginManager.hasPlugin("java") }) {
                val lock = module.file("gradle.lockfile")
                val entries = lock.readLines().filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("empty=") }
                check(entries.isNotEmpty()) { "No locked dependencies for ${module.path}" }
                val names = entries.flatMap { it.substringAfter('=').split(',') }.toSortedSet()
                val edges = sortedMapOf<String, MutableSet<String>>()
                val direct = mutableSetOf<String>()
                val runtime = mutableSetOf<String>()
                val locked = entries.map { it.substringBefore('=') }.toSet()
                val seen = mutableSetOf<String>()
                for (name in names) {
                    val graph = module.configurations.getByName(name).incoming.resolutionResult
                    val root = graph.rootComponent.get().id
                    for (edge in graph.allDependencies) {
                        if (edge is UnresolvedDependencyResult) throw edge.failure
                        if (edge !is ResolvedDependencyResult || edge.isConstraint) continue
                        val target = edge.selected.id as? ModuleComponentIdentifier ?: continue
                        val key = target.purl()
                        seen.add("${target.group}:${target.module}:${target.version}")
                        edges.getOrPut(key) { sortedSetOf() }
                        if (edge.from.id == root) direct.add(key)
                        if (name == "runtimeClasspath") runtime.add(key)
                        val parent = edge.from.id as? ModuleComponentIdentifier ?: continue
                        if (parent != target) edges.getOrPut(parent.purl()) { sortedSetOf() }.add(key)
                    }
                }
                check(seen == locked) { "Unexpected graph for ${module.path}, missing ${locked - seen}, extra ${seen - locked}" }
                val file = module.buildFile.relativeTo(rootProject.projectDir).invariantSeparatorsPath
                manifests[file] = mapOf("name" to file, "file" to mapOf("source_location" to file),
                    "resolved" to edges.mapValues { (key, children) ->
                        mapOf("package_url" to key, "dependencies" to children,
                            "relationship" to if (key in direct) "direct" else "indirect",
                            "scope" to if (key in runtime) "runtime" else "development")
                    })
            }
            check(manifests.isNotEmpty())
            val repo = requireNotNull(System.getenv("GITHUB_REPOSITORY"))
            val snapshot = mapOf(
                "version" to 0, "sha" to requireNotNull(System.getenv("GITHUB_SHA")),
                "ref" to requireNotNull(System.getenv("GITHUB_REF")), "scanned" to Instant.now().toString(),
                "job" to mapOf("id" to requireNotNull(System.getenv("GITHUB_RUN_ID")), "correlator" to "termora-gradle"),
                "detector" to mapOf("name" to "termora-gradle", "version" to "1", "url" to "https://github.com/$repo"),
                "manifests" to manifests
            )
            val output = rootProject.layout.buildDirectory.file("dependency-snapshot.json").get().asFile
            output.parentFile.mkdirs()
            output.writeText(JsonOutput.toJson(snapshot))
            logger.lifecycle("Generated dependency snapshot for ${manifests.size} modules")
        }
    }
}
