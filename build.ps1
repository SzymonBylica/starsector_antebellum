<#
.SYNOPSIS
    Builds jars/antebellum.jar and validates the mod's data files.

.DESCRIPTION
    Uses the JDK bundled with Starsector (jre\bin\javac.exe) unless -Jdk or STARSECTOR_JDK points elsewhere.
    Compiles against starsector-core's API jars only (never the obfuscated ones). Console Commands classes are
    compiled against mods\*\jars\lw_Console.jar when present, otherwise against the stubs in tools\stubs.

.EXAMPLE
    .\build.ps1
    .\build.ps1 -SkipValidate
    .\build.ps1 -GameDir "D:\Games\Starsector"
#>
param(
    [string]$GameDir = $env:STARSECTOR_DIR,
    [string]$Jdk = $env:STARSECTOR_JDK,
    [switch]$SkipValidate
)

$ErrorActionPreference = 'Stop'
$ModDir = $PSScriptRoot

if (-not $GameDir) { $GameDir = (Resolve-Path (Join-Path $ModDir '..\..')).Path }
$Core = Join-Path $GameDir 'starsector-core'
if (-not (Test-Path (Join-Path $Core 'starfarer.api.jar'))) {
    throw "starfarer.api.jar not found under '$Core'. Pass -GameDir or set STARSECTOR_DIR."
}
if (-not $Jdk) { $Jdk = Join-Path $GameDir 'jre' }
$javac = Join-Path $Jdk 'bin\javac.exe'
$jarTool = Join-Path $Jdk 'bin\jar.exe'
$java = Join-Path $Jdk 'bin\java.exe'
foreach ($tool in @($javac, $jarTool, $java)) {
    if (-not (Test-Path $tool)) { throw "Missing JDK tool: $tool. Pass -Jdk or set STARSECTOR_JDK." }
}

function To-ArgPath([string]$p) { return '"' + ($p -replace '\\', '/') + '"' }

$BuildDir = Join-Path $ModDir 'build'
$ClassesDir = Join-Path $BuildDir 'classes'
$StubsDir = Join-Path $BuildDir 'stubs'
if (Test-Path $BuildDir) { Remove-Item $BuildDir -Recurse -Force }
New-Item -ItemType Directory -Force $ClassesDir, $StubsDir | Out-Null

$apiJars = Get-ChildItem $Core -Filter *.jar |
    Where-Object { $_.Name -notmatch '_obf\.jar$' -and $_.Name -notmatch '-sources\.jar$' } |
    ForEach-Object { $_.FullName }

$consoleJar = Get-ChildItem (Join-Path $GameDir 'mods') -Recurse -Filter lw_Console.jar -ErrorAction SilentlyContinue |
    Select-Object -First 1 -ExpandProperty FullName
$classpath = @($apiJars)
if ($consoleJar) {
    Write-Host "Console Commands: $consoleJar"
    $classpath += $consoleJar
} else {
    Write-Host 'Console Commands not installed; compiling against tools\stubs.'
    $stubSources = Get-ChildItem (Join-Path $ModDir 'tools\stubs') -Recurse -Filter *.java | ForEach-Object { To-ArgPath $_.FullName }
    $stubArgs = Join-Path $BuildDir 'stubs.args'
    (@('--release', '17', '-encoding', 'UTF-8', '-nowarn', '-cp', (To-ArgPath ($apiJars -join ';')), '-d', (To-ArgPath $StubsDir)) + $stubSources) |
        Set-Content -Encoding ASCII $stubArgs
    & $javac "@$stubArgs"
    if ($LASTEXITCODE -ne 0) { throw 'Compiling Console Commands stubs failed.' }
    $classpath += $StubsDir
}

# -XDstringConcat=inline keeps string concatenation off invokedynamic, so no java.lang.invoke references reach the jar.
$sources = Get-ChildItem (Join-Path $ModDir 'src') -Recurse -Filter *.java | ForEach-Object { To-ArgPath $_.FullName }
if (-not $sources) { throw 'No sources found under src.' }
$argFile = Join-Path $BuildDir 'javac.args'
(@('--release', '17', '-encoding', 'UTF-8', '-g', '-Xlint:all,-serial,-rawtypes,-unchecked,-options', '-XDstringConcat=inline',
   '-cp', (To-ArgPath ($classpath -join ';')), '-d', (To-ArgPath $ClassesDir)) + $sources) |
    Set-Content -Encoding ASCII $argFile
& $javac "@$argFile"
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }

$JarsDir = Join-Path $ModDir 'jars'
New-Item -ItemType Directory -Force $JarsDir | Out-Null
$OutJar = Join-Path $JarsDir 'antebellum.jar'
if (Test-Path $OutJar) { Remove-Item $OutJar -Force }
& $jarTool --create --file $OutJar --no-manifest -C $ClassesDir .
if ($LASTEXITCODE -ne 0) { throw 'Packaging the jar failed.' }
Write-Host "Built $OutJar"

if (-not $SkipValidate) {
    & $java -cp (Join-Path $Core 'json.jar') (Join-Path $ModDir 'tools\Validate.java') $ModDir $Core
    if ($LASTEXITCODE -ne 0) { throw 'Validation failed.' }
}
