function Get-TermoraLocks([string]$Revision) {
    if ($Revision -cnotmatch '^[a-f0-9]{40}$') { throw 'Expected a commit SHA' }
    $lines = git grep --no-color -E '^[^#=]+:' $Revision -- gradle.lockfile settings-gradle.lockfile 'plugins/*/gradle.lockfile'
    if ($LASTEXITCODE -ne 0) { throw 'Unable to read Gradle locks' }
    foreach ($line in $lines) {
        if ($line -cnotmatch '^[a-f0-9]{40}:([a-zA-Z0-9_./-]+):(([a-zA-Z0-9_.-]+:[a-zA-Z0-9_.-]+):[a-zA-Z0-9_.+-]+)=([a-zA-Z0-9_.,-]+)$') {
            throw 'Unexpected lock entry'
        }
        [pscustomobject]@{
            Path = $Matches[1]
            Coordinate = $Matches[2]
            Module = $Matches[3]
            Configurations = $Matches[4].Split(',')
        }
    }
}
