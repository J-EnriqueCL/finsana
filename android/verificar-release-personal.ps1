<#
  Verifica un APK release de la app PERSONAL de FinSana. Solo LEE el APK: no compila, no instala, no abre firma.properties
  ni ninguna clave, y no toca ningun dispositivo.

  Uso (desde la carpeta android):
    .\verificar-release-personal.ps1 -Apk app\build\outputs\apk\release\app-release.apk -HuellaEsperada <SHA-256 del certificado, hex>
    .\verificar-release-personal.ps1 -Apk app\build\outputs\apk\release\app-release.apk -VersionCodeEsperado 2

  -HuellaEsperada es la huella SHA-256 del certificado con el que esta firmada la app YA INSTALADA (o con el que quieres firmar a partir de ahora).
  Sin ella el script solo muestra la huella y avisa si es la clave de depuracion.
  Termina con codigo 0 si todo coincide y 1 si algo falla.
#>
param(
    [Parameter(Mandatory = $true)][string]$Apk,
    [string]$HuellaEsperada = '',
    [int]$VersionCodeEsperado = 0
)
$ErrorActionPreference = 'Stop'
$fallos = New-Object System.Collections.Generic.List[string]
function Ok([string]$m) { Write-Host "OK     $m" }
function Falla([string]$m) { Write-Host "FALLA  $m"; $script:fallos.Add($m) }
function Aviso([string]$m) { Write-Host "AVISO  $m" }
# apksigner escribe avisos de Java por stderr; en PowerShell 5.1 eso seria un error con -Stop. Se juntan stdout y stderr y se devuelve el texto.
function Ejecutar([string]$exe, [string[]]$argumentos) {
    $previo = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { $texto = (& $exe @argumentos 2>&1 | ForEach-Object { "$_" }) -join "`n"; $script:ultimoCodigo = $LASTEXITCODE; return $texto }
    finally { $ErrorActionPreference = $previo }
}

if (-not (Test-Path $Apk)) { throw "No existe el APK: $Apk" }
$Apk = (Resolve-Path $Apk).Path
$bt = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" -Directory | Where-Object { $_.Name -eq '36.0.0' } | Select-Object -First 1
if (-not $bt) { $bt = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" -Directory | Sort-Object { [version]($_.Name -replace '[^0-9.]', '') } -Descending | Select-Object -First 1 }
if (-not $bt) { throw 'No se encontro build-tools del SDK de Android.' }
$apksigner = Join-Path $bt.FullName 'apksigner.bat'
$aapt2 = Join-Path $bt.FullName 'aapt2.exe'
Write-Host "APK: $Apk"
Write-Host ("Tamano: {0} bytes | SHA-256 del archivo: {1}" -f (Get-Item $Apk).Length, (Get-FileHash $Apk -Algorithm SHA256).Hash.ToLower())
Write-Host "Herramientas: $($bt.Name)"
Write-Host ''

# 1. Firma
$salida = Ejecutar $apksigner @('verify', '--print-certs', $Apk)
if ($script:ultimoCodigo -ne 0) { Falla "apksigner no verifica la firma: $salida" } else { Ok 'La firma es valida (apksigner verify)' }
# El formato cambia entre versiones de build-tools («Signer #1 certificate ...» en la 36, «V2 Signer: certificate ...» en la 37): se aceptan ambos.
$dn = ([regex]::Match($salida, 'certificate DN: (.+)')).Groups[1].Value.Trim()
$huellas = @([regex]::Matches($salida, 'certificate SHA-256 digest: ([0-9a-fA-F]+)') | ForEach-Object { $_.Groups[1].Value.ToLower() } | Select-Object -Unique)
$huella = if ($huellas.Count -gt 0) { $huellas[0] } else { '' }
$nfirmantes = $huellas.Count
Write-Host "       Certificado: $dn"
Write-Host "       Huella SHA-256 del certificado: $huella"
if ($nfirmantes -ne 1) { Falla "Debia haber 1 firmante y hay $nfirmantes" }
if ($dn -match 'CN=Android Debug') { Aviso 'Esta firmado con la clave de DEPURACION local, no con una clave propia.' }
if ($HuellaEsperada -ne '') {
    $esperada = ($HuellaEsperada -replace '[: ]', '').ToLower()
    if ($huella -eq $esperada) { Ok 'La huella coincide con la esperada (se podra actualizar sobre la app instalada)' }
    else { Falla "La huella NO coincide. Esperada $esperada; el APK trae $huella. Android no actualizara sobre la app instalada (pediria desinstalar y se perderian los datos locales)." }
} else { Aviso 'No se dio -HuellaEsperada: no se pudo comparar con la app instalada.' }

# 2. Identificador, version y depuracion
$etiq = Ejecutar $aapt2 @('dump', 'badging', $Apk)
$paquete = ([regex]::Match($etiq, "package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'"))
$id = $paquete.Groups[1].Value; $codigo = [int]$paquete.Groups[2].Value; $nombre = $paquete.Groups[3].Value
Write-Host "       Paquete: $id | versionCode $codigo | versionName $nombre"
if ($id -eq 'com.finsana.app') { Ok 'El identificador es com.finsana.app' } else { Falla "Identificador inesperado: $id" }
if ($nombre -match 'prueba|comercial') { Falla "versionName de otra variante: $nombre" }
if ($VersionCodeEsperado -gt 0) {
    if ($codigo -eq $VersionCodeEsperado) { Ok "versionCode $codigo, el esperado" } else { Falla "versionCode $codigo; se esperaba $VersionCodeEsperado" }
}
if ($etiq -match 'application-debuggable') { Falla 'La aplicacion es DEPURABLE' } else { Ok 'No es depurable' }

# 3. Permisos
$permisos = (Ejecutar $aapt2 @('dump', 'permissions', $Apk)) -split "`r?`n" | Where-Object { $_ -match '^(uses-permission|permission)' }
if ($permisos.Count -eq 0) { Ok 'Sin permisos declarados' } else { Falla ('Permisos declarados: ' + ($permisos -join '; ')) }

# 4. Marcas que NO deben estar en el APK personal (codigo, recursos y paginas web)
Add-Type -AssemblyName System.IO.Compression.FileSystem
$prohibidas = 'ProxyAsistenteSimulado', 'TransporteFalso', 'OrquestadorDeConsulta', 'AutopruebasCuentas', 'AccesoPruebaActivity', 'ejemplo.invalid', 'sb_publishable_',
    'sb_secret_', 'supabase.co', 'supabase', '/asistente/mensajes', '/asistente/guiado', 'Chat financiero', 'ASISTENTE_OCUPADO'
$cuenta = @{}; foreach ($k in $prohibidas) { $cuenta[$k] = 0 }
$zip = [IO.Compression.ZipFile]::OpenRead($Apk)
$revisadas = 0
try {
    foreach ($e in $zip.Entries) {
        if ($e.Length -gt 0 -and ($e.FullName -like 'classes*.dex' -or $e.FullName -like 'assets/*' -or $e.FullName -eq 'AndroidManifest.xml' -or $e.FullName -like 'res/*.xml')) {
            $revisadas++
            $m = New-Object IO.MemoryStream; $s = $e.Open(); $s.CopyTo($m); $s.Close()
            $t = [Text.Encoding]::GetEncoding(28591).GetString($m.ToArray())
            foreach ($k in $prohibidas) { if ($t.Contains($k)) { $cuenta[$k]++ } }
        }
    }
} finally { $zip.Dispose() }
$halladas = $prohibidas | Where-Object { $cuenta[$_] -gt 0 }
if ($halladas) { Falla ('Marcas que no debian estar: ' + (($halladas | ForEach-Object { "$_ ($($cuenta[$_]))" }) -join ', ')) }
else { Ok "Ninguna de las $($prohibidas.Count) marcas prohibidas (simulador, transporte falso, chat, URLs de Supabase); $revisadas entradas revisadas" }

Write-Host ''
if ($fallos.Count -eq 0) { Write-Host 'RESULTADO: TODO CORRECTO'; exit 0 } else { Write-Host "RESULTADO: $($fallos.Count) FALLO(S)"; exit 1 }
