# Only exact, public Maven Central releases are eligible for a review patch.
function Assert-ReleaseCoordinate([string]$Coordinate) {
    if ($Coordinate.Length -gt 300 -or
        $Coordinate -cnotmatch '^[A-Za-z0-9_-]+(?:\.[A-Za-z0-9_-]+)*:[A-Za-z0-9_][A-Za-z0-9_.-]*:[A-Za-z0-9_][A-Za-z0-9_.+-]*$' -or
        $Coordinate -match 'SNAPSHOT|:latest\.|\+$') { throw 'Unsupported or dynamic Maven coordinate' }
}

function Assert-MetadataEntry([string]$Entry, [string]$Candidate) {
    $blob = git hash-object --no-filters -- $Candidate
    if ($LASTEXITCODE -ne 0 -or $Entry -cne "100644 blob $blob`tgradle/verification-metadata.xml") {
        throw 'PR verification metadata differs from the verified additions'
    }
}

function Read-VerificationXml([string]$Text) {
    $settings = [Xml.XmlReaderSettings]::new()
    $settings.DtdProcessing = [Xml.DtdProcessing]::Prohibit
    $settings.XmlResolver = $null
    $settings.MaxCharactersInDocument = 8MB
    $reader = [Xml.XmlReader]::Create([IO.StringReader]::new($Text), $settings)
    $document = [xml]::new()
    try { $document.Load($reader) } finally { $reader.Dispose() }
    if ($document.DocumentElement.NamespaceURI -cne 'https://schema.gradle.org/dependency-verification' -or
        !$document.'verification-metadata'.components.component) { throw 'Missing Gradle verification metadata' }
    $document
}

function Format-VerificationXml([xml]$Document) {
    $options = [Xml.XmlWriterSettings]::new()
    $options.Indent = $true
    $options.IndentChars = '   '
    $options.NewLineChars = [string][char]10
    $options.OmitXmlDeclaration = $true
    $text = [Text.StringBuilder]::new()
    $writer = [Xml.XmlWriter]::Create($text, $options)
    try { $Document.WriteTo($writer) } finally { $writer.Dispose() }
    '<?xml version="1.0" encoding="UTF-8"?>' + [char]10 + $text.ToString().Replace(' />','/>') + [char]10
}

function Get-CheckFile([string]$Uri, [string]$Destination, [int]$Limit) {
    $status = curl --disable --proto '=https' --silent --fail --max-time 25 --retry 1 --max-filesize $Limit --output $Destination --write-out '%{http_code}' $Uri
    if ($LASTEXITCODE -ne 0 -or $status -ne '200') { throw 'Unavailable or oversized response' }
}

function Test-PublicArtifact([string]$Coordinate, [string]$Name, [string]$Hash, [string]$Work) {
    $group, $module, $version = $Coordinate.Split(':')
    $path = "$($group.Replace('.', '/'))/$module/$version/$Name"
    $mirror = "$Work/mirror.bin"
    try {
        Get-CheckFile "https://maven-central.storage-download.googleapis.com/maven2/$path" $mirror 64MB
        if ((Get-FileHash -LiteralPath $mirror -Algorithm SHA256).Hash -ne $Hash) { return 'Mirror mismatch' }
    } catch { return 'Mirror unavailable' }
    $key = [uri]::EscapeDataString([Convert]::ToBase64String([Convert]::FromHexString($Hash)))
    try {
        Get-CheckFile "https://api.deps.dev/v3/query?hash.type=SHA256&hash.value=$key" "$Work/index.json" 2MB
        $response = Get-Content -Raw -LiteralPath "$Work/index.json" | ConvertFrom-Json -Depth 32
        foreach ($result in $response.results) {
            $id = $result.version.versionKey
            if ($id.system -ceq 'MAVEN' -and $id.name -ceq "${group}:$module" -and $id.version -ceq $version) {
                return 'Match'
            }
        }
        return 'No exact index match'
    } catch { return 'Index unavailable' }
}

function Confirm-CandidateFiles($Files, [string]$Work, $Report) {
    $Report.Add('')
    $Report.Add('| Coordinate | File | SHA-256 | Result |')
    $Report.Add('|---|---|---|---|')
    $blocked = 0
    foreach ($file in $Files) {
        $state = Test-PublicArtifact $file.Coordinate $file.Name $file.Hash $Work
        $Report.Add("| $($file.Coordinate) | $($file.Name) | $($file.Hash) | $state |")
        if ($state -cne 'Match') { $blocked++ }
    }
    if ($blocked) { throw "$blocked of $($Files.Count) artifacts require manual investigation" }
}

function Get-CandidateFiles([xml]$Base, [xml]$Probe, [string[]]$Requested) {
    $trusted = $Base.'verification-metadata'.components
    $found = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $keys = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($candidate in $Probe.'verification-metadata'.components.component) {
        $coordinate = "$($candidate.group):$($candidate.name):$($candidate.version)"
        Assert-ReleaseCoordinate $coordinate
        $component = $trusted.component | Where-Object {
            $_.group -ceq $candidate.group -and $_.name -ceq $candidate.name -and $_.version -ceq $candidate.version
        }
        foreach ($file in $candidate.artifact) {
            $name = $file.name
            $hash = $file.sha256.value
            if ($name -cnotmatch '^[A-Za-z0-9_][A-Za-z0-9_.+-]{0,249}\.(jar|pom|module)$' -or
                $hash -isnot [string] -or $hash -cnotmatch '^[a-f0-9]{64}$' -or
                !$keys.Add("$coordinate/$name") -or $keys.Count -gt 128) { throw 'Unexpected Gradle artifact or duplicate' }
            $null = $found.Add($coordinate)
            $existing = $component.artifact | Where-Object { $_.name -ceq $name }
            if ($existing) {
                if ($existing.sha256.value -cne $hash) { throw "Pinned checksum conflict for $coordinate/$name" }
                continue
            }
            [pscustomobject]@{ Coordinate = $coordinate; Name = $name; Hash = $hash }
        }
    }
    foreach ($coordinate in $Requested) {
        if (!$found.Contains($coordinate)) { throw "No Gradle metadata for $coordinate" }
    }
}

# Build fresh nodes. Never import trust configuration or alternate checksums from a generated document.
function Add-CheckedArtifact([xml]$Base, $File) {
    $trusted = $Base.'verification-metadata'.components
    $component = $null
    foreach ($entry in $trusted.component) {
        $key = "$($entry.group):$($entry.name):$($entry.version)"
        if ($key -ceq $File.Coordinate) { $component = $entry; break }
    }
    if (!$component) {
        $component = $Base.CreateElement('component', $trusted.NamespaceURI)
        $group, $module, $version = $File.Coordinate.Split(':')
        $component.SetAttribute('group', $group)
        $component.SetAttribute('name', $module)
        $component.SetAttribute('version', $version)
        $next = $trusted.component | Where-Object {
            [string]::CompareOrdinal("$($_.group):$($_.name):$($_.version)", $File.Coordinate) -gt 0
        } | Select-Object -First 1
        $null = $trusted.InsertBefore($component, $next)
    }
    $artifact = $Base.CreateElement('artifact', $trusted.NamespaceURI)
    $artifact.SetAttribute('name', $File.Name)
    $checksum = $Base.CreateElement('sha256', $trusted.NamespaceURI)
    $checksum.SetAttribute('value', $File.Hash)
    $checksum.SetAttribute('origin', 'Generated by Gradle')
    $null = $artifact.AppendChild($checksum)
    $null = $component.AppendChild($artifact)
}
