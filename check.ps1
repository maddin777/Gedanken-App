# Unit-Tests, Lint und Debug-Build. Exit 0 nur, wenn alles gruen ist.
# Aufruf: powershell -NoProfile -ExecutionPolicy Bypass -File check.ps1
# Datei bewusst nur mit ASCII: Windows PowerShell 5.1 liest sie ohne BOM sonst falsch.
$ErrorActionPreference = 'Stop'

# Immer setzen, nicht nur wenn leer: Standard-Java ist hier 25, damit laeuft Gradle 8.10.2 nicht.
$env:JAVA_HOME = 'D:\Tools\jdk-17.0.21+9'
$env:ANDROID_HOME = 'D:\Android\Sdk'
foreach ($ordner in $env:JAVA_HOME, $env:ANDROID_HOME) {
    if (-not (Test-Path -LiteralPath $ordner)) {
        Write-Host "check.ps1: Ordner fehlt: $ordner"
        exit 1
    }
}

Set-Location -LiteralPath $PSScriptRoot
if (-not (Test-Path -LiteralPath "$PSScriptRoot\gradlew.bat")) {
    Write-Host 'check.ps1: gradlew.bat fehlt'
    exit 1
}

# Gradle schreibt auch Warnungen nach stderr. Es zaehlt nur der Exit-Code.
$ErrorActionPreference = 'Continue'
& "$PSScriptRoot\gradlew.bat" testDebugUnitTest lintDebug assembleDebug --console=plain
# Leer heisst, Gradle ist gar nicht gelaufen. Ohne diese Zeile waere das Exit 0.
if ($null -eq $LASTEXITCODE) { exit 1 }
exit $LASTEXITCODE
