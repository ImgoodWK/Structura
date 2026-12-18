# Headless checks for a previously built development checkout. No world or game client.
[CmdletBinding()]
param([string]$Cache=$env:GRADLE_USER_HOME)
$ErrorActionPreference='Stop'
if (!$Cache) { $Cache=Join-Path $HOME '.gradle' }
$cacheRoot=Join-Path $Cache 'caches/modules-2/files-2.1/org.apache.logging.log4j'
Push-Location -LiteralPath (Join-Path $PSScriptRoot '../..')
try {
    $classes='build/classes/java/main'
    $mc='build/rfg/recompiled_minecraft-1.7.10.jar'
    $out='build/wear/check'
    if (!(Test-Path -LiteralPath "$classes/structura/ctm/WearLayout.class") -or !(Test-Path -LiteralPath $mc)) {
        throw 'Run gradlew build first.'
    }
    $logs=foreach ($part in 'api','core') {
        $file=Get-ChildItem -LiteralPath $cacheRoot -Recurse -Filter "log4j-$part-2.0-beta9-fixed.jar" -File | Select-Object -First 1
        if (!$file) { throw "Missing log4j-$part in $cacheRoot" }
        $file.FullName
    }
    New-Item -ItemType Directory -Force -Path $out | Out-Null
    $cp="$classes;$mc;$($logs -join ';')"
    javac -J-XX:ActiveProcessorCount=2 -encoding UTF-8 -proc:none -cp $cp -d $out src/main/java/structura/ctm/WearLayout.java tools/wear/CheckWear.java tools/wear/CheckWearHost.java tools/wear/BakeWear.java
    if ($LASTEXITCODE -ne 0) { throw 'Cannot compile wear checks' }
    java "-Djava.awt.headless=true" -XX:ActiveProcessorCount=2 -Xmx384m -cp $out CheckWear src/main/resources/assets/structura/textures/blocks/ctm_wear build/wear/actual-atlas.png
    if ($LASTEXITCODE -ne 0) { throw 'Wear texture checks failed' }

    # Minecraft's default logging configuration expects GUI appenders.
    $config="$out/log4j2.xml"
    Set-Content -LiteralPath $config -Encoding ASCII -Value '<Configuration status="WARN"><Appenders><Console name="Console" target="SYSTEM_ERR"/></Appenders><Loggers><Root level="warn"><AppenderRef ref="Console"/></Root></Loggers></Configuration>'
    java "-Djava.awt.headless=true" "-Dlog4j.configurationFile=$config" -XX:ActiveProcessorCount=2 -Xmx192m -cp "$cp;$out" CheckWearHost
    if ($LASTEXITCODE -ne 0) { throw 'Wear host checks failed' }
} finally {
    Pop-Location
}
