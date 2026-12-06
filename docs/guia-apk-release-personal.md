# Guía: generar y comprobar el APK release firmado de la app personal

> Para que **el titular** lo haga en su terminal, con su clave. Claude no genera este APK ni abre `android/firma.properties`. Los comandos son de
> PowerShell, desde la carpeta `android` salvo que se diga otra cosa. `<SERIE>` es el identificador que muestra `adb devices` para el teléfono; no lo
> escribas en archivos del repositorio.

## 0. Qué se espera y qué no está comprobado

- Se espera un APK de `com.finsana.app` firmado con **la misma clave** que la app ya instalada, con `versionCode` mayor, no depurable, sin permisos, y
  **sin** código ni textos del simulador del asistente, del transporte falso, del chat ni de Supabase.
- Comprobado por Claude solo con el APK **debug** y el release anterior (sin clave propia): el script del §5 da 0 marcas prohibidas.
  **No comprobado:** que tu clave funcione, la instalación en el teléfono y la app abierta en él.
- Si el release se firma con una clave distinta de la instalada, Android exige desinstalar y **se pierden los datos locales**. Por eso el §1 y el §6.

## 1. Antes de tocar nada: respaldo y estado del teléfono

1. En la app del teléfono: **Respaldo → Exportar** y guarda el archivo **fuera del teléfono**. El archivo **no está cifrado**: guárdalo donde guardas lo privado.
   Sin este respaldo no hay vuelta atrás (ver §8).
2. Anota la versión instalada y guarda su APK:
   ```powershell
   adb devices
   adb -s <SERIE> shell dumpsys package com.finsana.app | findstr /i "versionCode versionName"
   adb -s <SERIE> shell pm path com.finsana.app
   adb -s <SERIE> pull <RUTA_QUE_DIO_pm_path> C:\ruta\fuera\del\repo\personal-instalada.apk
   ```
3. Huella del certificado con el que está firmada **la app instalada** (no es secreta; es la que debe coincidir):
   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs C:\ruta\fuera\del\repo\personal-instalada.apk
   ```
   Guarda la línea `SHA-256 digest`. Referencia: la clave de depuración local de esta PC da `71542ceb…d5d5`; si la instalada da otra, fue firmada con otra clave.
   `android/FIRMA.md` dice que hasta ahora el release se firmaba con la clave de depuración.

## 2. Tu clave

- `android/firma.properties` (fuera de Git) debe existir **en la carpeta `android` desde la que compilas**. En el árbol de trabajo `finsana-tramo3` mi compilación
  avisó que el release se firmaría con la clave de depuración: ahí el archivo no está o no define `storeFile`. Cópialo tú o compila desde donde lo tengas.
- Gradle **no falla** sin él: firma con la clave de depuración y solo avisa. Por eso el §4 pide revisar el aviso y el §5 compara la huella.
- Formato y creación de la clave: `android/FIRMA.md`.

## 3. Fijar el commit y subir `versionCode`

1. Compila desde un commit, no desde un árbol sucio: `git status` debe salir limpio y `git rev-parse --short HEAD` queda anotado junto al APK.
2. `versionCode` está en `android/app/build.gradle.kts` (`defaultConfig`, hoy `1`). Debe ser **mayor** que el instalado (§1.2). Súbelo (por ejemplo a `2`) en
   **su propio commit**. Ese valor se comparte con las demás variantes (tienen otro `applicationId`, no se pisan).

## 4. Compilar (incluye el frontend)

```powershell
cd android
.\compilar.ps1 assembleRelease
```

- Construye el frontend, **falla si encuentra marcas del chat** en él, y compila con el JDK de `local.properties`.
- **Si ves `AVISO: la versión release se firma con la clave de DEPURACIÓN`, detente**: no se leyó tu clave. No instales ese APK.
- Resultado: `app\build\outputs\apk\release\app-release.apk`. No uses `-SinFrontend`.

## 5. Verificar el APK (no instala nada)

```powershell
.\verificar-release-personal.ps1 -Apk app\build\outputs\apk\release\app-release.apk -HuellaEsperada <SHA-256 del §1.3> -VersionCodeEsperado 2
```

Debe terminar en `RESULTADO: TODO CORRECTO` (código de salida 0) con todas estas líneas en `OK`:

| Comprobación | Esperado |
|---|---|
| Firma válida y **un** firmante | `apksigner verify` sin errores |
| Huella | **igual** a la de la app instalada. Si no coincide: **no instales** (§6) |
| Aviso de clave de depuración | **no debe aparecer** (si aparece, no es tu clave) |
| Identificador | `com.finsana.app` (no `.prueba`, `.comercial` ni `.comercial.depuracion`) |
| `versionCode` | el que subiste, mayor que el instalado |
| Depurable | **no** (sin `application-debuggable`) |
| Permisos | ninguno |
| Marcas prohibidas (`ProxyAsistenteSimulado`, `TransporteFalso`, `OrquestadorDeConsulta`, `AutopruebasCuentas`, `AccesoPruebaActivity`, `ejemplo.invalid`, `sb_publishable_`, `sb_secret_`, `supabase`, `/asistente/…`, `Chat financiero`) | **0** en código, recursos y páginas web |

Anota también la huella SHA-256 del archivo que imprime el script y `git rev-parse --short HEAD`.

Si prefieres a mano: `apksigner verify --print-certs`, `aapt2 dump badging` (busca `package:` y que **no** salga `application-debuggable`) y `aapt2 dump permissions`,
todos en `%LOCALAPPDATA%\Android\Sdk\build-tools\36.0.0\`.

## 6. Si algo no cuadra

Detente y no instales. En particular, si la huella no coincide, hay tres caminos, todos con tu decisión: (a) firmar con la clave con la que se instaló;
(b) migrar a la clave propia con el procedimiento de `android/FIRMA.md` §«Por eso, antes de guardar datos reales» (desinstalar y **restaurar el respaldo**);
(c) no actualizar. Nunca uses `adb uninstall` sin el respaldo del §1.1 guardado y comprobado.

## 7. Comparar la huella y, solo si coincide, instalar

**Paso obligatorio antes de instalar:** compara la huella del certificado de la app instalada (§1.3) con la del APK nuevo. **Si no coinciden, no instales** (§6).

```powershell
$instalada = "<SHA-256 del §1.3, sin dos puntos>".ToLower()
$nueva = (& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs app\build\outputs\apk\release\app-release.apk 2>$null |
  Select-String 'SHA-256 digest' | Select-Object -First 1).ToString().Split(':')[-1].Trim().ToLower()
"instalada: $instalada"; "nueva:     $nueva"
if ($instalada -eq $nueva) { "COINCIDEN: se puede instalar" } else { "NO COINCIDEN: NO instales" }
```

El script del §5 hace la misma comparación con `-HuellaEsperada`; este paso es la comprobación manual, a la vista, justo antes de instalar. Las dos deben decir lo mismo.

### Instalar (solo si el §5 salió correcto y las huellas coinciden)

```powershell
adb -s <SERIE> install -r app\build\outputs\apk\release\app-release.apk
```

- `-r` conserva los datos. **No** uses `uninstall`. Si falla (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`, `INSTALL_FAILED_VERSION_DOWNGRADE`…), detente: es el caso del §6.
- Comprueba después: `adb -s <SERIE> shell dumpsys package com.finsana.app | findstr /i versionCode`, abre la app y mira que sigan tus movimientos y cuentas, y que **no
  haya pestaña de chat** (la app personal no lo tiene).

## 8. Vuelta atrás

No se puede bajar de versión una app release con `adb install` (Android rechaza bajar el `versionCode`). La vuelta atrás es **restaurar el respaldo del §1.1**
tras desinstalar e instalar la anterior (`personal-instalada.apk` del §1.2), y solo si algo falló de verdad. Por eso el respaldo va primero.
