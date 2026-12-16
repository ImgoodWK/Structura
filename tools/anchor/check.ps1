# Offline only. First run the normal Gradle build at the repository root.
[CmdletBinding()]
param(
    [string]$Python='python',
    [string]$JavaHome=$env:JAVA_HOME,
    [string]$Cache=$env:GRADLE_USER_HOME
)
$ErrorActionPreference='Stop'
if (!$Cache) { $Cache=Join-Path $HOME '.gradle' }
if (!$JavaHome) { throw 'Set JAVA_HOME to the development JDK.' }
$oldJava=$env:JAVA_HOME
Push-Location (Join-Path $PSScriptRoot '../..')
try {
    $env:JAVA_HOME=$JavaHome
    $gson=Get-ChildItem -LiteralPath (Join-Path $Cache 'caches/modules-2/files-2.1/com.google.code.gson/gson/2.2.4') -Recurse -Filter 'gson-2.2.4.jar' | Select-Object -First 1
    if (!$gson) { throw 'Gson 2.2.4 not cached.' }
    $cp="build/classes/java/main;build/rfg/recompiled_minecraft-1.7.10.jar;$($gson.FullName)"
    & "$JavaHome/bin/javac.exe" -J-XX:ActiveProcessorCount=2 -proc:none -encoding UTF-8 -cp $cp -d build/checks tools/anchor/AnchorChecks.java
    if ($LASTEXITCODE) { throw 'Anchor checks compilation failed.' }
    & "$JavaHome/bin/java.exe" -XX:ActiveProcessorCount=2 '-Djava.awt.headless=true' -cp "build/checks;$cp" structura.agent.AnchorChecks $Python
    if ($LASTEXITCODE) { throw 'Anchor checks failed.' }
    & $Python -B tools/anchor/test_agent.py -v
    if ($LASTEXITCODE) { throw 'Local client checks failed.' }
    & $Python -B tools/anchor/test_materials.py -v
    if ($LASTEXITCODE) { throw 'Simulated inventory checks failed.' }
    & $Python -B tools/anchor/verify.py
    if ($LASTEXITCODE) { throw 'Package checks failed.' }
} finally {
    $env:JAVA_HOME=$oldJava
    Pop-Location
}
