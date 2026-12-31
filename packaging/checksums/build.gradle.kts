// This separate build only resolves data. Never load the pull request's build logic or plugins.
repositories { mavenCentral() }

val candidates = configurations.create("candidates") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false // Each added coordinate comes from a lockfile.
}
file("coordinates.txt").readLines().forEach { coordinate ->
    dependencies.add(candidates.name, coordinate)
}
// Metadata generation alone may skip unresolved modules. Require successful resolution.
candidates.resolve()
