<#
  Compila la app FinSana para Android.

  Pasos:
    1. Construye el frontend (../frontend: tsc + vite build) y copia `dist` a app/src/main/assets/www
       (omitir con -SinFrontend si no cambió el frontend).
    2. Lanza Gradle con el JDK de `local.properties` (clave `finsana.jdk`, fuera de Git), solo en este proceso:
       no toca JAVA_HOME ni PATH globales. Usa --no-daemon.

  Uso (desde esta carpeta):
    .\compilar.ps1 assembleDebug
    .\compilar.ps1 assembleRelease
    .\compilar.ps1 -SinFrontend testDebugUnitTest
#>
$ErrorActionPreference = 'Stop'
$raiz = $PSScriptRoot
$sinFrontend = $args -contains '-SinFrontend'
$resto = @($args | Where-Object { $_ -ne '-SinFrontend' })

if (-not $sinFrontend) {
    $frontend = Join-Path (Split-Path $raiz -Parent) 'frontend'
    Push-Location $frontend
    try {
        & npm.cmd run build
        if ($LASTEXITCODE -ne 0) { throw "Falló la construcción del frontend (código $LASTEXITCODE)" }
    } finally { Pop-Location }
    $destino = Join-Path $raiz 'app\src\main\assets\www'
    if (Test-Path $destino) { Remove-Item $destino -Recurse -Force -Confirm:$false }
    New-Item -ItemType Directory -Force $destino | Out-Null
    Copy-Item (Join-Path $frontend 'dist\*') $destino -Recurse -Force
    if (-not (Test-Path (Join-Path $destino 'index.html'))) { throw "El frontend construido no tiene index.html" }
}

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

$anterior = $env:JAVA_HOME
try {
    $env:JAVA_HOME = $jdk
    & (Join-Path $raiz 'gradlew.bat') --no-daemon "-Dorg.gradle.java.home=$jdk" @resto
    $codigo = $LASTEXITCODE
} finally {
    $env:JAVA_HOME = $anterior
}
exit $codigo
