# Read only tracked lockfiles from the two commits, without executing the PR's Gradle scripts.
$ErrorActionPreference = 'Stop'
function Get-LockedCoordinates([string]$Revision) {
    if ($Revision -cnotmatch '^[a-f0-9]{40}$') { throw 'Expected a commit SHA' }
    $lines = git grep -h -E '^[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:' $Revision -- gradle.lockfile settings-gradle.lockfile 'plugins/*/gradle.lockfile'
    if ($LASTEXITCODE -ne 0) { throw 'Unable to read Gradle locks' }
    $lines | ForEach-Object {
        if ($_ -cnotmatch '^([A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[A-Za-z0-9_.+-]+)=') { throw 'Unexpected lock entry' }
        $Matches[1]
    } | Sort-Object -CaseSensitive -Unique
}

$old = Get-LockedCoordinates $env:BASE_SHA
$new = Get-LockedCoordinates $env:HEAD_SHA
$changes = @(Compare-Object $old $new -CaseSensitive)
if (!$changes.Count) { return }
$report = @(
    '### Gradle lock changes'
    ''
    '~~~diff'
    foreach ($change in $changes) {
        $prefix = if ($change.SideIndicator -eq '=>') { '+' } else { '-' }
        "$prefix $($change.InputObject)"
    }
    '~~~'
    'Check new POM, module and JAR checksums against independent official sources before updating gradle/verification-metadata.xml. Keep strict verification enabled.'
)
$report | Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY
$metadata = git diff --name-only $env:BASE_SHA $env:HEAD_SHA -- gradle/verification-metadata.xml
if ($LASTEXITCODE -ne 0) { throw 'Unable to compare verification metadata' }
if (!$metadata -and $changes.SideIndicator -contains '=>') {
    Write-Output '::warning::New coordinates with unchanged verification metadata. Check whether trusted checksums are already present.'
}
