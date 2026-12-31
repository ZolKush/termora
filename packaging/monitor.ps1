# Read public metadata only. Never fetch binaries, accept new digests or execute upstream code.
$ErrorActionPreference = 'Stop'
$tools = Get-Content -Raw 'packaging/prepare-ci.ps1'
$report = [Collections.Generic.List[string]]::new()
$failures = [Collections.Generic.List[string]]::new()
$headers = @{ Accept = 'application/vnd.github+json' }
if ($env:GH_TOKEN) { $headers.Authorization = "Bearer $env:GH_TOKEN" }

function Get-PublicMetadata([string]$Path) {
    Invoke-RestMethod -Uri "https://api.github.com/repos/$Path" -Headers $headers -MaximumRedirection 0 -TimeoutSec 20 -MaximumRetryCount 1
}

function Get-Pin([string]$Text, [string]$Pattern) {
    $match = [regex]::Match($Text, $Pattern)
    if (!$match.Success) { throw 'Missing version or checksum in the build configuration' }
    $match.Groups[1].Value
}

function Test-Source([string]$Name, [scriptblock]$Check) {
    try { & $Check } catch {
        $failures.Add($Name)
        $report.Add("| $Name | - | - | Check failed |")
        Write-Output "::error::$Name - check failed. Verify the source, response format and pin."
    }
}

function Compare-Pin([string]$Name, [string]$Repo, [string]$Pin, [string]$Latest, [string]$Page = 'releases') {
    foreach ($value in @($Pin, $Latest)) {
        if ($value -cnotmatch '^[A-Za-z0-9._+-]{1,128}$') { throw 'Invalid version' }
    }
    $status = 'Unchanged'
    if ($Pin -cne $Latest) {
        $status = 'Review'
        Write-Output "::warning::$Name - $Pin -> $Latest. Review upstream changes."
    }
    $report.Add("| [$Name](https://github.com/$Repo/$Page) | $Pin | $Latest | $status |")
}

Test-Source 'JBR SDK 25' {
    $pin = Get-Pin $tools 'jbrsdk-(25[.\d]+)-'
    $build = Get-Pin $tools 'x64-b([\d.]+)\.tar\.gz'
    $releases = Get-PublicMetadata 'JetBrains/JetBrainsRuntime/releases?per_page=50'
    $latest = $releases | Where-Object {
        !$_.draft -and !$_.prerelease -and $_.tag_name -cmatch '^jbr-release-25\.[\d.]+b\d+\.\d+$'
    } | Sort-Object published_at -Descending | Select-Object -First 1
    Compare-Pin 'JBR SDK 25' 'JetBrains/JetBrainsRuntime' ("$pin" + "b$build") ($latest.tag_name -replace '^jbr-release-', '')
}

Test-Source 'Inno Setup' {
    $pin = Get-Pin $tools 'innosetup-([\d.]+)-x64\.exe'
    $releases = Get-PublicMetadata 'jrsoftware/issrc/releases?per_page=30'
    $versions = foreach ($release in $releases) {
        if (!$release.draft -and !$release.prerelease -and $release.name -cmatch '^Inno Setup (\d+\.\d+\.\d+)$') {
            [version]$Matches[1]
        }
    }
    Compare-Pin 'Inno Setup' 'jrsoftware/issrc' $pin ($versions | Sort-Object -Descending | Select-Object -First 1)
}

foreach ($item in @(
    @{ repo = 'AppImage/appimagetool'; asset = 'appimagetool-x86_64.AppImage'; tool = 'appimagetool' }
    @{ repo = 'AppImage/type2-runtime'; asset = 'runtime-x86_64'; tool = 'runtime-x86_64' }
)) {
    Test-Source $item.tool {
        $pin = Get-Pin $tools ([regex]::Escape("/continuous/$($item.asset)'") + ' [^\r\n]+?''([0-9a-f]{64})''')
        $javaPin = Get-Pin (Get-Content -Raw 'packaging/Package.java') ('tool\("' + $item.tool + '", "([0-9a-f]{64})"')
        $release = Get-PublicMetadata "$($item.repo)/releases/tags/continuous"
        $assets = @($release.assets | Where-Object name -CEQ $item.asset)
        if ($assets.Count -ne 1 -or $assets[0].digest -cne "sha256:$pin" -or $pin -cne $javaPin) {
            Write-Output "::error::$($item.tool) - missing asset or SHA-256 mismatch. Do not replace the pinned digest automatically."
            throw 'Unverified AppImage tool'
        }
        Compare-Pin $item.tool $item.repo 'SHA-256' 'SHA-256' 'releases/tag/continuous'
    }
}

Test-Source 'Moto' {
    $test = Get-Content -Raw 'plugins/s3/src/test/kotlin/app/termora/plugins/s3/S3FileSystemTest.kt'
    $pin = Get-Pin $test 'motoserver/moto:([\d.]+)@sha256:[0-9a-f]{64}'
    Compare-Pin 'Moto' 'getmoto/moto' $pin (Get-PublicMetadata 'getmoto/moto/releases/latest').tag_name
}

Test-Source 'GeoLite2' {
    $pin = Get-Pin (Get-Content -Raw 'gradle/libs.versions.toml') 'geolite2 = [^\r\n]+version = "(v1\.0-\d+)"'
    $tags = Get-PublicMetadata 'hstyi/geolite2/tags?per_page=50'
    $latest = $tags.name | Where-Object { $_ -cmatch '^v1\.0-\d{12}$' } | Sort-Object -Descending | Select-Object -First 1
    Compare-Pin 'GeoLite2' 'hstyi/geolite2' $pin $latest 'tags'
}

Test-Source 'Gitleaks' {
    $pin = Get-Pin (Get-Content -Raw '.github/workflows/security.yml') 'gitleaks/releases/download/(v[\d.]+)/'
    Compare-Pin 'Gitleaks' 'gitleaks/gitleaks' $pin (Get-PublicMetadata 'gitleaks/gitleaks/releases/latest').tag_name
}

# These commits are review checkpoints, not versions of the fork or claims of identical code.
foreach ($source in @(
    @{ repo = 'TermoraDev/termora'; ref = '2.x'; pin = 'f0acbb40845c4ab2ddeb588951204ee9a9f727a9' }
    @{ repo = 'scraymer/Zmodem-in-Java'; ref = 'HEAD'; pin = '5372a6963ba81bc5f8dc10ef4d689dd0ffde2bd6' }
)) {
    Test-Source $source.repo {
        $sha = (Get-PublicMetadata "$($source.repo)/commits/$($source.ref)").sha
        if ($sha -cnotmatch '^[0-9a-f]{40}$') { throw 'Invalid commit' }
        Compare-Pin $source.repo $source.repo $source.pin $sha "compare/$($source.pin)...$sha"
    }
}

Test-Source 'CodeQL Kotlin 2.5' {
    $issue = Get-PublicMetadata 'github/codeql/issues/23167'
    Compare-Pin 'CodeQL Kotlin 2.5' 'github/codeql' 'open' $issue.state 'issues/23167'
}

$summary = @('### Component monitoring', '', '| Source | Pinned or reviewed | Upstream | Status |', '|---|---|---|---|') + $report.ToArray()
if ($env:GITHUB_STEP_SUMMARY) { $summary | Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY }
$summary
if ($failures.Count) { throw "Incomplete monitoring: $($failures -join ', ')" }
