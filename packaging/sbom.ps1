# Inventory the packaged image, not all Gradle configurations or the user's plugin directory.
$ErrorActionPreference = 'Stop'
$image = (Resolve-Path 'build/package/Termora').Path
$lib = if ($IsWindows) { $image } elseif ($IsLinux) { Join-Path $image 'lib' } else { throw 'Unsupported OS' }
$version = (Get-Content -Raw 'VERSION').Trim()
$plugins = @(Get-ChildItem -LiteralPath "$lib/plugins")
if ($plugins.Count -ne 1 -or $plugins[0].Name -cne 'migration') { throw 'Unexpected plugin inventory' }

[xml]$metadata = Get-Content -Raw 'gradle/verification-metadata.xml'
$known = @{}
foreach ($component in $metadata.'verification-metadata'.components.component) {
    foreach ($artifact in $component.artifact) {
        if ($artifact.name -notlike '*.jar') { continue }
        foreach ($sha in $artifact.sha256) {
            $known["$($sha.value)/$($artifact.name)"] = $component
        }
    }
}

$files = @(Get-ChildItem -LiteralPath "$lib/app", "$lib/plugins/migration" -File -Filter '*.jar')
if ($files.Name -cnotcontains "termora-$version.jar" -or !($files.Name -cmatch '^migration-[\d.]+\.jar$')) {
    throw 'Application or migration JAR missing'
}
$files += Get-ChildItem -LiteralPath "$lib/app/dylib" -File -Recurse
$files += Get-Item -LiteralPath "$lib/runtime/lib/modules"
$runtime = Get-Content -LiteralPath "$lib/runtime/release" | ConvertFrom-StringData
$jdk = Get-Content -LiteralPath "$env:JAVA_HOME/release" | ConvertFrom-StringData
if (!$jdk.JAVA_RUNTIME_VERSION -or $jdk.JAVA_VERSION -ne $runtime.JAVA_VERSION) { throw 'Unexpected runtime' }
$components = foreach ($file in $files | Sort-Object FullName) {
    $relative = [IO.Path]::GetRelativePath($image, $file.FullName).Replace('\', '/')
    $hash = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $entry = @{
        type = 'file'; name = $relative; 'bom-ref' = $relative
        hashes = @(@{alg = 'SHA-256'; content = $hash})
    }
    if ($file.Name -ceq "termora-$version.jar") {
        $entry.type = 'application'
        $entry.name = 'Termora'
        $entry.version = $version
    } elseif ($file.Name -cmatch '^migration-([\d.]+)\.jar$') {
        $entry.type = 'library'
        $entry.name = 'migration'
        $entry.version = $Matches[1]
    } elseif ($file.Extension -eq '.jar') {
        $maven = $known["$hash/$($file.Name)"]
        if (!$maven) { throw "No verified coordinate for $relative" }
        $entry.type = 'library'
        $entry.name = $maven.name
        $entry.group = $maven.group
        $entry.version = $maven.version
        $entry.purl = "pkg:maven/$($maven.group)/$($maven.name)@$([uri]::EscapeDataString($maven.version))"
    } elseif ($file.Name -ceq 'modules') {
        $entry.type = 'framework'
        $entry.name = 'JetBrains Runtime (jlink modules)'
        $entry.version = $jdk.JAVA_RUNTIME_VERSION.Trim('"')
    }
    $entry
}

@{
    bomFormat = 'CycloneDX'; specVersion = '1.6'; version = 1
    components = @($components)
} | ConvertTo-Json -Depth 8 | Set-Content -Encoding utf8NoBOM -LiteralPath 'build/termora.cdx.json'
Write-Output "Inventoried $($components.Count) packaged components"
