# Read only tracked lockfiles from the two commits, without executing the PR's Gradle scripts.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/locks.ps1"

$old = (Get-TermoraLocks $env:BASE_SHA).Coordinate | Sort-Object -CaseSensitive -Unique
$new = (Get-TermoraLocks $env:HEAD_SHA).Coordinate | Sort-Object -CaseSensitive -Unique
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
