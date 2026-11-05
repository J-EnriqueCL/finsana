<#
  Lanzador de Gradle para el proyecto de verificación.

  - Lee el JDK de `local.properties` (clave `finsana.jdk`, fuera de Git) y lo usa SOLO en este proceso:
    no toca JAVA_HOME ni PATH globales, ni el JDK o el wrapper del backend.
  - Usa `--no-daemon` para no dejar procesos de Gradle residentes.

  Uso (desde esta carpeta):
    .\compilar.ps1 assembleDebug
    .\compilar.ps1 buildEnvironment
#>
$ErrorActionPreference = 'Stop'
$raiz = $PSScriptRoot
$props = Join-Path $raiz 'local.properties'
if (-not (Test-Path $props)) { throw "Falta local.properties con sdk.dir y finsana.jdk" }

$jdk = $null
foreach ($linea in Get-Content $props) {
    if ($linea -match '^\s*finsana\.jdk\s*=\s*(.+)$') {
        # Formato .properties: '\:' -> ':' y '\\' -> '\'
        $jdk = $Matches[1].Trim() -replace '\\:', ':' -replace '\\\\', '\'
    }
}
if (-not $jdk) { throw "local.properties no define finsana.jdk" }
if (-not (Test-Path (Join-Path $jdk 'bin\java.exe'))) { throw "No se encontró java.exe en $jdk" }

# JAVA_HOME solo mientras corre Gradle, y se restaura el valor anterior de la sesión al terminar.
$anterior = $env:JAVA_HOME
try {
    $env:JAVA_HOME = $jdk
    & (Join-Path $raiz 'gradlew.bat') --no-daemon "-Dorg.gradle.java.home=$jdk" @args
    $codigo = $LASTEXITCODE
} finally {
    $env:JAVA_HOME = $anterior
}
exit $codigo
