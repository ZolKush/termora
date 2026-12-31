# Offline tests. The only network helper is replaced with local fixtures.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/verify.ps1"

function Assert-Rejected([scriptblock]$Action, [string]$Expected) {
    try { & $Action } catch {
        if ($_.Exception.Message -like "*$Expected*") { return }
        throw
    }
    throw "Expected rejection matching '$Expected'"
}

$raw = [IO.File]::ReadAllText("$PSScriptRoot/../../gradle/verification-metadata.xml").ReplaceLineEndings([char]10)
if ((Format-VerificationXml (Read-VerificationXml $raw)) -cne $raw) { throw 'Trusted XML would be reformatted' }
foreach ($bad in 'g:a:1.+','g:a:1-SNAPSHOT','g:a:latest.release','g:../a:2','g:a:1@zip','g:a:1:other') {
    Assert-Rejected { Assert-ReleaseCoordinate $bad } 'Unsupported'
}
Assert-Rejected { Read-VerificationXml '<!DOCTYPE test><test/>' } 'DTD'

$bytes = [Text.Encoding]::UTF8.GetBytes('example')
$hash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)).ToLowerInvariant()
$xml = @"
<verification-metadata xmlns="https://schema.gradle.org/dependency-verification">
  <components>
    <component group="g" name="tool" version="1">
      <artifact name="tool-1.jar"><sha256 value="$hash"/></artifact>
    </component>
  </components>
</verification-metadata>
"@
$base = Read-VerificationXml $xml
$original = Format-VerificationXml $base
if (@(Get-CandidateFiles $base $base 'g:tool:1').Count) { throw 'Existing hash proposed again' }
Assert-Rejected { Get-CandidateFiles $base $base 'g:tool:2' } 'No Gradle metadata'
Assert-Rejected { Get-CandidateFiles $base (Read-VerificationXml $xml.Replace($hash, ('a' * 64))) 'g:tool:1' } 'Pinned checksum conflict'
Assert-Rejected { Get-CandidateFiles $base (Read-VerificationXml $xml.Replace('tool-1.jar','../tool-1.jar')) 'g:tool:1' } 'Unexpected Gradle artifact'
$duplicate = $xml.Replace('</component>', "<artifact name='tool-1.jar'><sha256 value='$hash'/></artifact></component>")
Assert-Rejected { Get-CandidateFiles $base (Read-VerificationXml $duplicate) 'g:tool:1' } 'duplicate'
$probe = $xml.Replace('version="1"','version="2"').Replace('tool-1.jar','tool-2.jar').Replace('<components>', '<configuration><trusted-artifacts/></configuration><components>')
$files = @(Get-CandidateFiles $base (Read-VerificationXml $probe) 'g:tool:2')
if ($files.Count -ne 1 -or $files[0].Hash -cne $hash) { throw 'Missing new artifact' }

function Get-CheckFile([string]$Uri, [string]$Destination, [int]$Limit) {
    if ($Uri -ceq 'https://maven-central.storage-download.googleapis.com/maven2/g/tool/2/tool-2.jar') {
        if ($scenario -eq 'offline') { throw 'Unavailable' }
        [IO.File]::WriteAllBytes($Destination, $(if ($scenario -eq 'changed') { 0,1 } else { $bytes }))
        return
    }
    $key = [uri]::EscapeDataString([Convert]::ToBase64String([Convert]::FromHexString($hash)))
    if ($Uri -cne "https://api.deps.dev/v3/query?hash.type=SHA256&hash.value=$key" -or $scenario -eq 'unindexed') { throw 'No index' }
    $id = @{ system = 'MAVEN'; name = 'g:tool'; version = '2' }
    if ($scenario -eq 'wrong-name') { $id.name = 'G:tool' }
    if ($scenario -eq 'wrong-version') { $id.version = '1' }
    @{ results = @(@{ version = @{ versionKey = $id } }) } | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $Destination
}

$work = [IO.Directory]::CreateTempSubdirectory('termora-review-').FullName
try {
    $report = [Collections.Generic.List[string]]::new()
    foreach ($scenario in 'offline','changed','unindexed','wrong-name','wrong-version') {
        Assert-Rejected { Confirm-CandidateFiles $files $work $report } 'require manual investigation'
    }
    if ((Format-VerificationXml $base) -cne $original) { throw 'Failed checks modified trusted data' }
    $scenario = 'verified'
    Confirm-CandidateFiles $files $work $report
    Add-CheckedArtifact $base $files[0]
    $updated = Format-VerificationXml $base
    if ($updated.Contains('trusted-artifacts') -or !$updated.Contains('tool-2.jar')) { throw 'Unexpected trust changes' }
    if (@(Get-CandidateFiles (Read-VerificationXml $updated) (Read-VerificationXml $probe) 'g:tool:2').Count) {
        throw 'Second pass should be empty'
    }
    $candidate = "$work/candidate.xml"
    [IO.File]::WriteAllText($candidate, $updated)
    $entry = "100644 blob $(git hash-object --no-filters -- $candidate)`tgradle/verification-metadata.xml"
    Assert-MetadataEntry $entry $candidate
    Assert-Rejected { Assert-MetadataEntry $entry.Replace('100644', '120000') $candidate } 'differs'
    [IO.File]::WriteAllText($candidate, $original)
    Assert-Rejected { Assert-MetadataEntry $entry $candidate } 'differs'
} finally {
    [IO.File]::Delete("$work/candidate.xml")
    [IO.File]::Delete("$work/mirror.bin")
    [IO.File]::Delete("$work/index.json")
    [IO.Directory]::Delete($work)
}
Write-Output 'Checksum review tests passed'
