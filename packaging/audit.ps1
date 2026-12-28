# Send only public Maven package names and versions, never paths, source, or credentials.
$ErrorActionPreference = 'Stop'
$locks = @('gradle.lockfile', 'settings-gradle.lockfile') + (Get-ChildItem 'plugins/*/gradle.lockfile').FullName
$locked = Get-Content -LiteralPath $locks | Where-Object { $_ -match '^[\w.-]+:[\w.-]+:[^=]+=' } |
    ForEach-Object { $_.Split('=')[0] }
[xml]$metadata = Get-Content -Raw 'gradle/verification-metadata.xml'
$jars = foreach ($component in $metadata.'verification-metadata'.components.component) {
    if ($component.artifact.name -like '*.jar') {
        "$($component.group):$($component.name):$($component.version)"
    }
}
$coordinates = @(($locked + $jars) | Sort-Object -Unique)
if (!$locked -or !$jars -or !$coordinates.Count) { throw 'Empty dependency inventory' }
$queries = @(foreach ($coordinate in $coordinates) {
    $parts = $coordinate.Split(':')
    @{package = @{name = $parts[0] + ':' + $parts[1]; ecosystem = 'Maven'}; version = $parts[2]}
})
$body = @{queries = $queries} | ConvertTo-Json -Depth 6 -Compress
$osv = Invoke-RestMethod -Method Post -Uri 'https://api.osv.dev/v1/querybatch' -ContentType 'application/json' -Body $body -TimeoutSec 60 -MaximumRetryCount 2
if ($osv.results.Count -ne $coordinates.Count) { throw 'Incomplete response from OSV' }
$affected = 0
for ($i = 0; $i -lt $coordinates.Count; $i++) {
    $result = $osv.results[$i]
    if ($result.vulns -or $result.next_page_token) {
        Write-Output "$($coordinates[$i]) $($result.vulns.id -join ', ')"
        $affected++
    }
}
Write-Output "OSV checked $($coordinates.Count) Maven coordinates, $affected affected"
if ($affected) { throw 'Dependency review required' }
