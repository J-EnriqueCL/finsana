# Firma de la app FinSana (Android)

Android exige que toda app esté firmada, y **solo deja actualizar una app instalada con la MISMA clave**. Hoy la versión `release`
se firma con la **clave de depuración local** de esta PC (`~/.android/debug.keystore`): sirve para desarrollar y probar, pero **no está
respaldada** y otra PC generaría una distinta. Si instalas con una clave y luego otra, Android obliga a **desinstalar** la app, y al
desinstalar **se pierden los datos locales**.

Por eso, antes de guardar datos reales:

1. Crea una clave **propia, estable y respaldada** (una sola vez).
2. **Exporta un respaldo** desde la app (pantalla *Respaldo*) antes de cambiar de clave.
3. Desinstala la versión firmada con la clave de depuración, instala la firmada con la clave propia y **restaura el respaldo**.

> Este repositorio **no contiene ni guarda ninguna clave ni contraseña**. Este documento solo describe el procedimiento.

## 1. Crear la clave (una vez, en tu PC)

Con el JDK (en esta máquina, el de `local.properties`, clave `finsana.jdk`):

```powershell
keytool -genkeypair -v -keystore "D:\ruta\fuera\del\repo\finsana-personal.jks" -alias finsana -keyalg RSA -keysize 4096 -validity 36500
```

- Guarda el archivo **fuera del repositorio** (el `.gitignore` ya excluye `*.jks` y `*.keystore`, pero no dependas de eso).
- Elige contraseñas largas y guárdalas en tu gestor de contraseñas.
- **Respalda el `.jks` y sus contraseñas en al menos dos lugares distintos** (por ejemplo, un gestor de contraseñas y una memoria USB
  guardada aparte). Si pierdes la clave, no podrás actualizar la app sin desinstalarla (y perder sus datos locales).

## 2. Decirle a Gradle que la use

Crea `android/firma.properties` (está en `.gitignore`; **nunca lo subas**):

```properties
storeFile=D:/ruta/fuera/del/repo/finsana-personal.jks
storePassword=...
keyAlias=finsana
keyPassword=...
```

Con ese archivo presente, `assembleRelease` firma con esa clave. Sin él, firma con la de depuración y avisa en la consola.

## 3. Compilar e instalar

```powershell
cd android
.\gradlew.bat assembleRelease
# APK: app\build\outputs\apk\release\app-release.apk
```

Verifica la firma y que no pide permisos:

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --print-certs app\build\outputs\apk\release\app-release.apk
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\aapt2.exe" dump permissions app\build\outputs\apk\release\app-release.apk
```

## 4. Primera instalación en el teléfono (cuando decidas hacerlo)

1. Copia `app-release.apk` al teléfono y ábrelo (Android pedirá permitir instalar apps de este origen; es una instalación directa,
   no pasa por Google Play).
2. Haz un **respaldo** (*Respaldo → Exportar*) apenas haya datos y guarda el archivo fuera del teléfono. **El archivo no está cifrado.**
3. Cada actualización posterior debe firmarse con la **misma clave** y tener un `versionCode` mayor (`app/build.gradle.kts`).
