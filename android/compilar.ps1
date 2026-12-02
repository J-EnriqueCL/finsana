<#
  Compila la app FinSana para Android.

  Pasos:
    1. Construye el frontend (../frontend: tsc + vite build) y copia `dist` a app/src/main/assets/www
       (omitir con -SinFrontend si no cambió el frontend). Esa copia NO lleva el chat financiero: si alguna marca del
       chat aparece en ella, la compilación falla (el chat solo existe en la variante prueba).
    1b. Si alguna tarea de Gradle nombra la variante prueba (por ejemplo assemblePrueba), construye ADEMÁS el frontend
       con el chat (npm run build:prueba -> dist-prueba) y lo copia a app/src/prueba/assets/www, que Android entrega solo
       al APK de prueba (por encima de lo de main). Comprueba que esa copia SÍ lleva el chat.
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

# Marcas del chat financiero (Etapa 4). Deben estar SOLO en el frontend de la variante prueba; el normal no las puede contener.
$marcasDelChat = @('/asistente/mensajes', '/asistente/guiado', '/asistente/menu', 'Chat financiero', 'ASISTENTE_OCUPADO')
function Buscar-MarcasDelChat([string]$carpeta) {
    $hallazgos = @()
    foreach ($archivo in Get-ChildItem $carpeta -Recurse -File -Include *.js, *.html, *.css, *.json, *.webmanifest) {
        $texto = [IO.File]::ReadAllText($archivo.FullName)
        foreach ($marca in $marcasDelChat) {
            if ($texto.Contains($marca)) { $hallazgos += "$($archivo.Name): $marca" }
        }
    }
    return $hallazgos
}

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
    $enLaNormal = @(Buscar-MarcasDelChat $destino)
    if ($enLaNormal.Count -gt 0) { throw "El frontend NORMAL contiene el chat financiero (debe existir solo en la variante prueba): $($enLaNormal -join '; ')" }

    # Variante prueba: el mismo frontend CON el chat, entregado por encima de lo de main solo al APK de prueba.
    if (($resto -join ' ') -match 'Prueba') {
        Push-Location $frontend
        try {
            & npm.cmd run build:prueba
            if ($LASTEXITCODE -ne 0) { throw "Falló la construcción del frontend de prueba (código $LASTEXITCODE)" }
        } finally { Pop-Location }
        $destinoPrueba = Join-Path $raiz 'app\src\prueba\assets\www'
        if (Test-Path $destinoPrueba) { Remove-Item $destinoPrueba -Recurse -Force -Confirm:$false }
        New-Item -ItemType Directory -Force $destinoPrueba | Out-Null
        Copy-Item (Join-Path $frontend 'dist-prueba\*') $destinoPrueba -Recurse -Force
        if (-not (Test-Path (Join-Path $destinoPrueba 'index.html'))) { throw "El frontend de prueba construido no tiene index.html" }
        if (@(Buscar-MarcasDelChat $destinoPrueba).Count -eq 0) { throw "El frontend de PRUEBA no contiene el chat financiero (se esperaba que lo llevara)" }
    }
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
