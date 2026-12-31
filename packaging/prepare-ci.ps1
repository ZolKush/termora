# Intended only for disposable GitHub runners. Use an existing JBR SDK for local development.
param([switch]$SdkOnly)
$ErrorActionPreference = 'Stop'
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ARCH -ne 'X64') { throw 'Expected an x64 GitHub runner' }

function Get-VerifiedTool([string]$Url, [string]$Path, [string]$Hash) {
    curl --fail --location --silent --show-error --retry 3 --proto '=https' --proto-redir '=https' --output $Path $Url
    if ($LASTEXITCODE) { throw "Download failed for $Path" }
    $algorithm = if ($Hash.Length -eq 128) { 'SHA512' } else { 'SHA256' }
    if ((Get-FileHash -LiteralPath $Path -Algorithm $algorithm).Hash -ne $Hash) { throw "Checksum mismatch for $Path" }
}

if ((Get-FileHash gradle/wrapper/gradle-wrapper.jar).Hash -ne '621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8') {
    throw 'Unexpected Gradle wrapper'
}
$version = (Get-Content -Raw VERSION).Trim()
if ($version -cnotmatch '^\d+\.\d+\.\d+(-[a-zA-Z0-9.-]+)?$') { throw 'Invalid VERSION' }
if ($env:GITHUB_REF_TYPE -eq 'tag' -and $env:GITHUB_REF_NAME -cne $version) { throw 'VERSION must equal the tag' }

$os = if ($IsWindows) { 'windows' } elseif ($IsLinux) { 'linux' } else { throw 'Unsupported runner' }
$archive = "$env:RUNNER_TEMP/jbr.tar.gz"
$homeDir = "$env:RUNNER_TEMP/jbr"
$sha = @{
    linux = 'fa55f740a8d15d25bcb6953cc4bab75803f9ddc22436981232b074ef54277f1e9619635328a62595e467cbf1ee00b95d23f93cf49f6ffb1b00c68f99a16ac14a'
    windows = '023de312f570107372fa0b829cc2e211f962a5f88aa098e73372a37608ba3eccd41305ba3360b540831f8a6c9ce973a5e57ead829f3c5da3c5489b62de545657'
}
Get-VerifiedTool "https://cache-redirector.jetbrains.com/intellij-jbr/jbrsdk-25.0.5.1-$os-x64-b635.117.tar.gz" $archive $sha[$os]
New-Item -ItemType Directory -Path $homeDir | Out-Null
tar -xzf $archive -C $homeDir --strip-components=1
if ($LASTEXITCODE) { throw 'JBR extraction failed' }
"JAVA_HOME=$homeDir" >> $env:GITHUB_ENV
"$homeDir/bin" >> $env:GITHUB_PATH
if ($SdkOnly) { return }

if ($IsWindows) {
    $inno = "$env:RUNNER_TEMP/inno.exe"
    Get-VerifiedTool 'https://github.com/jrsoftware/issrc/releases/download/is-7_1_1/innosetup-7.1.1-x64.exe' $inno '8a5a6711c3766a6e5fb74f280ba0e3551e719ce94538d901fdbd1f8f9920b3f0'
    $dir = "$env:RUNNER_TEMP\InnoSetup"
    $compiler = Start-Process -FilePath $inno -WindowStyle Hidden -ArgumentList "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /DIR=`"$dir`"" -Wait -PassThru
    if ($compiler.ExitCode -ne 0 -or !(Test-Path "$dir\ISCC.exe")) { throw 'Inno Setup unavailable' }
    "ISCC=$dir\ISCC.exe" >> $env:GITHUB_ENV
} else {
    $tools = 'build/toolchain'
    New-Item -ItemType Directory -Path $tools -Force | Out-Null
    Get-VerifiedTool 'https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage' "$tools/appimagetool" 'e8c1169c4af66c3184d7ee110713d4be04befe671fa358e2c1591ee840553b03'
    Get-VerifiedTool 'https://github.com/AppImage/type2-runtime/releases/download/continuous/runtime-x86_64' "$tools/runtime-x86_64" '617aa77314d57c8b8e4fae9c3f0b35af7b30d5529cb69e98f64f92510ed98a46'
    chmod +x "$tools/appimagetool" "$tools/runtime-x86_64"
    if ($LASTEXITCODE) { throw 'Cannot set tool permissions' }
}
