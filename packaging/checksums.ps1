# Run from a trusted checkout. Only git object reads use the PR revision.
param([string]$BaseSha = $env:BASE_SHA, [string]$HeadSha = $env:HEAD_SHA)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/locks.ps1"
. "$PSScriptRoot/checksums/verify.ps1"

$old = (Get-TermoraLocks $BaseSha).Coordinate
$locks = Get-TermoraLocks $HeadSha
$added = @($locks.Coordinate | Sort-Object -Unique -CaseSensitive | Where-Object { $_ -cnotin $old })

$target = 'gradle/verification-metadata.xml'
$run = New-Item -ItemType Directory -Path "build/checksum-review/$HeadSha-$([guid]::NewGuid().ToString('N'))"
$work = (New-Item -ItemType Directory -Path "$run/work").FullName
$output = (New-Item -ItemType Directory -Path "$run/report").FullName
if ($env:GITHUB_OUTPUT) { "directory=$output" | Add-Content -LiteralPath $env:GITHUB_OUTPUT }
$report = [Collections.Generic.List[string]]::new()
$report.Add("### SHA-256 review for $HeadSha")
$report.Add("Base commit $BaseSha")
$report.Add('')
$report.Add('Match requires identical bytes from Maven Central and its Google mirror, plus the same Maven coordinates in the deps.dev SHA-256 index. These checks do not authenticate the publisher.')
$report.Add('')

try {
    if ($added.Count -gt 40) { throw 'Review more than 40 new coordinates in smaller batches' }
    $changed = git diff --name-only $BaseSha $HeadSha -- $target
    if ($LASTEXITCODE -ne 0) { throw 'Unable to compare verification metadata' }
    if ($changed -and !$added.Count) { throw 'Unexpected verification metadata changes without new coordinates' }
    if (!$added.Count) { $report.Add('No new locked coordinates. Check that the lockfiles reflect the proposed update.'); return }
    foreach ($coordinate in $added) { Assert-ReleaseCoordinate $coordinate }
    $source = git show "$BaseSha`:$target"
    if ($LASTEXITCODE -ne 0) { throw 'Missing trusted verification metadata' }
    $original = ($source -join [char]10) + [char]10
    $document = Read-VerificationXml $original
    if ((Format-VerificationXml $document) -cne $original) { throw 'Cannot preserve original XML formatting' }

    foreach ($lock in $locks) {
        if ($lock.Coordinate -cnotin $added -or 'runtimeClasspath' -cnotin $lock.Configurations) { continue }
        $compile = $locks | Where-Object {
            $_.Path -ceq $lock.Path -and $_.Module -ceq $lock.Module -and 'compileClasspath' -cin $_.Configurations
        }
        if ($compile -and $compile.Coordinate -cne $lock.Coordinate) {
            $report.Add("- Review $($lock.Path) — compile $($compile.Coordinate), runtime $($lock.Coordinate)")
            Write-Output "::warning::Compile and runtime versions differ for $($lock.Module) in $($lock.Path)"
        }
    }

    # Never run build scripts, plugins or the wrapper from the proposed revision.
    Copy-Item -LiteralPath "$PSScriptRoot/checksums/build.gradle.kts" -Destination $work
    'rootProject.name = "checksum-review"' | Set-Content -LiteralPath "$work/settings.gradle.kts"
    $added | Set-Content -LiteralPath "$work/coordinates.txt"
    $wrapper = if ($IsWindows) { './gradlew.bat' } else { './gradlew' }
    & $wrapper --no-daemon --no-configuration-cache --dependency-verification strict --refresh-dependencies --write-verification-metadata sha256 --dry-run -p $work help
    if ($LASTEXITCODE -ne 0) { throw 'Isolated Maven Central resolution failed' }
    $probe = Read-VerificationXml (Get-Content -Raw -LiteralPath "$work/gradle/verification-metadata.dryrun.xml")
    $files = @(Get-CandidateFiles $document $probe $added)
    if (!$files.Count) {
        if ($changed) { throw 'Unexpected verification metadata changes for already pinned files' }
        $report.Add('All resolved files already have pinned hashes.')
        return
    }

    Confirm-CandidateFiles $files $work $report
    foreach ($file in $files) { Add-CheckedArtifact $document $file }
    [IO.File]::WriteAllText("$work/base.xml", $original)
    [IO.File]::WriteAllText("$work/candidate.xml", (Format-VerificationXml $document))
    Push-Location $work
    try {
        $diff = git -c core.autocrlf=false diff --no-index --no-ext-diff --no-textconv --no-color --src-prefix=a/ --dst-prefix=b/ -- base.xml candidate.xml
        if ($LASTEXITCODE -ne 1 -or $diff -cmatch '^-[^-]') { throw 'Expected an additions-only patch' }
    } finally { Pop-Location }
    if ($changed) {
        # Compare Git objects. Never parse or execute the proposed metadata.
        $entry = git ls-tree $HeadSha -- $target
        if ($LASTEXITCODE -ne 0) { throw 'Unable to read the proposed metadata entry' }
        Assert-MetadataEntry $entry "$work/candidate.xml"
        $report.Add('')
        $report.Add('The PR already contains the exact verified additions. Review publisher provenance and run the strict build.')
        return
    }
    $patch = ($diff -join [char]10).Replace('a/base.xml', "a/$target").Replace('b/candidate.xml', "b/$target") + [char]10
    [IO.File]::WriteAllText("$output/verification-metadata.patch", $patch)
    $report.Add('')
    $report.Add("$($files.Count) files matched. Inspect the patch, verify publisher provenance and run the strict build before merging.")
} catch {
    $report.Add('')
    $report.Add('No patch produced. Check the failed step and verify the source manually.')
    throw
} finally {
    $report | Set-Content -LiteralPath "$output/review.md"
    if ($env:GITHUB_STEP_SUMMARY) { $report | Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY }
    Write-Output "Review directory: $output"
}
