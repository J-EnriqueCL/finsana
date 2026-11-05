# Verificación en Android (etapa 2 de la evaluación offline)

App **aislada** que ejecuta en Android el motor difuso de referencia y el **núcleo compartido** (`nucleo/`, el mismo artefacto que
consume el backend) contra los vectores dorados `referencia/vectores-dorados/v1`, y compara bit a bit o por igualdad exacta de
cadena. **No es la app
FinSana**: no guarda datos financieros, no tiene cuentas ni sincronización, no pide permisos (ni internet) y no usa Capacitor.

> Compilar o probar en la JVM de la PC **no** valida nada en Android. Solo cuenta lo que genera un informe ejecutado en Android.
>
> **Estado de este APK** (detalle y huellas en `docs/ESTADO.md` §18):
> - **Comprobado:** compila, `lintDebug` sin errores y ejecución en el **emulador Pixel_9, Android 17 (API 37), x86_64**: `COINCIDE`
>   (v1: 384 697 comprobaciones, 0 fallos).
> - **Todavía NO probado:** este APK en el **teléfono físico** (solo el APK anterior se ejecutó allí; su informe no valida esta versión).
> - **minSdk 26: no validado mediante ejecución.** Solo hay análisis estático de las APIs de `java.*` del núcleo.
> - **Puerto Transacciones:** solo se comprueba su **uso**; no valida atomicidad ni persistencia, y su sección no tiene control negativo propio.

## Combinación aprobada

| Herramienta | Versión | Dónde se fija |
|---|---|---|
| Android Gradle Plugin | 9.0.0 | `build.gradle.kts` |
| Gradle | 9.3.0 (wrapper propio, `distributionSha256Sum` fijado) | `gradle/wrapper/gradle-wrapper.properties` |
| Kotlin | 2.3.21, Kotlin integrado de AGP, `strictly` en el buildscript; la compilación falla si se resuelve otra | `build.gradle.kts`, `app/build.gradle.kts` |
| JDK de Gradle | JBR 21.0.10 de Android Studio | `local.properties` (`finsana.jdk`), usado por `compilar.ps1` |
| Plataforma / Build Tools | android-36.1 / 36.0.0 | `app/build.gradle.kts` |
| Bytecode | Java 17 | `app/build.gradle.kts` |
| minSdk | **26, requisito provisional de esta prueba** (`java.time` existe desde Android 8.0); **no validado mediante ejecución** (el emulador es API 37, el teléfono API 36) | `app/build.gradle.kts` |
| applicationId | `com.finsana.verificacion.vectores` (exclusivo de la prueba) | `app/build.gradle.kts` |

Dependencias del APK: `kotlin-stdlib` 2.3.21 (y `org.jetbrains:annotations` 13.0, que trae la stdlib) y el JAR del núcleo
`com.finsana:finsana-nucleo:0.1.0-SNAPSHOT`, que `settings.gradle.kts` sustituye por el build incluido `../nucleo`
(`includeBuild`). Sin AndroidX.

## Qué se compila (sin copiar el dominio)

**El dominio no se copia**: la app consume el JAR del núcleo (Kotlin puro, bytecode Java 17, sin Spring), el mismo artefacto
que el backend. La tarea `prepararEntradasVerificacion` copia en cada compilación, **sin cambios**, a `app/build/generated/verificacion`:

- `backend/src/test/kotlin/com/finsana/referencia/MotorDifusoReferencia.kt` (motor de **referencia**, no de producción);
- `backend/src/main/resources/fuzzy/finsana.fcl` y los 9 JSON de `referencia/vectores-dorados/v1` (como `assets`).

y escribe `assets/construccion.json` con la ruta relativa y el SHA-256 de cada uno, las versiones resueltas al compilar (AGP,
Kotlin Gradle Plugin, Gradle, JDK de Gradle) y la **trazabilidad del núcleo**: coordenada, SHA-256 del JAR que consume la app,
SHA-256 de cada una de sus clases y de cada fuente de `nucleo/src/main`. La tarea falla si el JAR no sale del build incluido
`nucleo/build/libs`. No entra ninguna ruta local en el APK.

Para comparar con lo que consume el backend, captura el JAR y los hashes de clase de `nucleo/build/libs` **antes** de compilar
la app: compilar el núcleo desde aquí reescribe esa carpeta.

**Transacciones.** El núcleo declara su límite con el puerto `Transacciones`. La app lo implementa con
`TransaccionesRegistradora`: ejecuta el bloque y registra operación, modo (`escritura`/`lectura`) y anidamiento, y deja pasar las
excepciones sin tocarlas. **Uso del puerto Transacciones; no valida atomicidad ni persistencia**: no simula confirmación, rollback,
rollback-only, aislamiento ni bloqueos. Un adaptador real de persistencia para Android es otra fase. Los repositorios de la prueba son
simulaciones en memoria que solo responden lo que usa cada servicio.

## Qué verifica en el teléfono

1. **Integridad**: SHA-256 de cada vector contra `manifiesto.json`, del FCL contra la huella del manifiesto, del propio
   manifiesto contra la registrada al compilar; recuento de elementos de cada archivo; `VersionModelo` del dominio compilado.
2. **Control negativo**: inyecta 6 discrepancias conocidas (1 ulp, cadena decimal, un bit de un archivo, puntaje bruto, grado de
   una regla, redondeo HALF_UP) por los mismos caminos de comparación y exige detectar cada una frente a una línea base del mismo
   caso. Si falla, el veredicto es `CONTROL_NEGATIVO_FALLIDO` y el resto no se da por bueno.
3. **Pertenencia** (56 609 valores), **motor** (12 + 12 167 + 4 000 casos: entradas recortadas, salud y riesgo en bits,
   puntajes a 6 y 2 decimales, niveles, reglas activas y grados), **puntajes** (68), **indicadores** (1 639, con
   `IndicadorFinancieroService` real) y **gasto de referencia** (314, con `GastoReferenciaService` real).
4. **Uso del puerto Transacciones** (314 comprobaciones, **aparte de v1** y con su propio veredicto): cada llamada a
   `GastoReferenciaService.calcular` registra una sola entrada `lectura`, nueva (no anidada), con el nombre
   `com.finsana.finanzas.domain.GastoReferenciaService.calcular`. No valida atomicidad ni persistencia. No tiene control negativo propio.
5. **Observación** (no es fallo por sí misma): si `Double.toString` de Android difiere del literal de JDK 25.

Informe: `files/informe-verificacion.json` y `.txt` (almacenamiento interno de la app) y resumen en logcat con la etiqueta
`FinSanaVerif`. Incluye por separado el **Kotlin del compilador** (registrado al compilar) y la **stdlib cargada en Android**
(`KotlinVersion.CURRENT`), que no prueba la versión del compilador.

## Compilar (desde esta carpeta)

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\compilar.ps1 assembleDebug
# APK: app\build\outputs\apk\debug\app-debug.apk
powershell -NoProfile -ExecutionPolicy Bypass -File .\compilar.ps1 lintDebug     # solo analiza las fuentes de la app, no el JAR del núcleo
powershell -NoProfile -ExecutionPolicy Bypass -File .\compilar.ps1 buildEnvironment      # AGP y Kotlin resueltos
powershell -NoProfile -ExecutionPolicy Bypass -File .\compilar.ps1 :app:dependencies --configuration debugRuntimeClasspath
```

`compilar.ps1` lee `finsana.jdk` de `local.properties`, pone `JAVA_HOME` solo mientras corre Gradle (restaura el valor
anterior) y usa `--no-daemon`. `local.properties` es local y no se versiona; si falta, créalo con `sdk.dir=` y `finsana.jdk=`.

## Instalar y ejecutar en el teléfono (PENDIENTE para este APK: requiere aprobación aparte)

El teléfono ya está identificado (ver `docs/ESTADO.md` §10) y ejecutó el APK **anterior**. Este APK **no** se ha instalado ni probado allí. Al
hacerlo: instalar solo con `--user 0` (el teléfono tiene un segundo perfil), apuntar a su dispositivo con `adb -s`, no cambiar ajustes y
guardar el informe con un nombre nuevo para no pisar los anteriores. Esquema, por USB:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l                                    # arranca el servidor adb local (127.0.0.1:5037)
& $adb install --user 0 app\build\outputs\apk\debug\app-debug.apk   # con -s <serie> si hay más de un dispositivo
& $adb shell am start --user 0 -n com.finsana.verificacion.vectores/com.finsana.verificacion.MainActivity
& $adb logcat -s FinSanaVerif                        # resumen; Ctrl+C para salir
New-Item -ItemType Directory -Force informes | Out-Null
cmd /c "`"$adb`" exec-out run-as com.finsana.verificacion.vectores cat files/informe-verificacion.json > informes\<nombre-nuevo>-informe-verificacion.json"   # no sobrescribir informes anteriores
& $adb uninstall com.finsana.verificacion.vectores   # al terminar, si se desea
& $adb kill-server
```
