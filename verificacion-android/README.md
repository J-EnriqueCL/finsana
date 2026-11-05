# Verificación en Android (etapa 2 de la evaluación offline)

App **aislada** que ejecuta en un teléfono Android el motor difuso de referencia y el dominio real del backend contra los
vectores dorados `referencia/vectores-dorados/v1`, y compara bit a bit o por igualdad exacta de cadena. **No es la app
FinSana**: no guarda datos financieros, no tiene cuentas ni sincronización, no pide permisos (ni internet) y no usa Capacitor.

> Compilar o probar en la JVM de la PC **no** valida nada en Android. La validación solo cuenta cuando el informe se genera
> en el teléfono.

## Combinación aprobada

| Herramienta | Versión | Dónde se fija |
|---|---|---|
| Android Gradle Plugin | 9.0.0 | `build.gradle.kts` |
| Gradle | 9.3.0 (wrapper propio, `distributionSha256Sum` fijado) | `gradle/wrapper/gradle-wrapper.properties` |
| Kotlin | 2.3.21, Kotlin integrado de AGP, `strictly` en el buildscript; la compilación falla si se resuelve otra | `build.gradle.kts`, `app/build.gradle.kts` |
| JDK de Gradle | JBR 21.0.10 de Android Studio | `local.properties` (`finsana.jdk`), usado por `compilar.ps1` |
| Plataforma / Build Tools | android-36.1 / 36.0.0 | `app/build.gradle.kts` |
| Bytecode | Java 17 | `app/build.gradle.kts` |
| minSdk | **26, requisito provisional de esta prueba** (`java.time` existe desde Android 8.0); pendiente de comprobar el teléfono | `app/build.gradle.kts` |
| applicationId | `com.finsana.verificacion.vectores` (exclusivo de la prueba) | `app/build.gradle.kts` |

Dependencias del APK: solo `kotlin-stdlib` 2.3.21 (y `org.jetbrains:annotations` 13.0, que trae la stdlib). Sin AndroidX.

## Qué se compila (sin copiar a mano ni modificar)

La tarea `prepararEntradasVerificacion` copia en cada compilación, **sin cambios**, a `app/build/generated/verificacion`:

- los 19 archivos de `backend/src/main/kotlin/com/finsana/{finanzas,difuso,shared}/domain`;
- `backend/src/test/kotlin/com/finsana/referencia/MotorDifusoReferencia.kt`;
- `backend/src/main/resources/fuzzy/finsana.fcl` y los 9 JSON de `referencia/vectores-dorados/v1` (como `assets`).

y escribe `assets/construccion.json` con la ruta relativa y el SHA-256 de cada uno, y las versiones resueltas al compilar
(AGP, Kotlin Gradle Plugin, Gradle, JDK de Gradle). No entra ninguna ruta local en el APK.

**Anotaciones vacías de Spring** (`app/src/main/kotlin/org/springframework/...`): existen solo para que compilen las fuentes del
dominio. **No prueban transacciones, bloqueos, inyección ni ningún comportamiento de Spring**: los servicios se construyen a mano
y los repositorios son simulaciones en memoria que solo responden lo que usa cada servicio.

## Qué verifica en el teléfono

1. **Integridad**: SHA-256 de cada vector contra `manifiesto.json`, del FCL contra la huella del manifiesto, del propio
   manifiesto contra la registrada al compilar; recuento de elementos de cada archivo; `VersionModelo` del dominio compilado.
2. **Control negativo**: inyecta 6 discrepancias conocidas (1 ulp, cadena decimal, un bit de un archivo, puntaje bruto, grado de
   una regla, redondeo HALF_UP) por los mismos caminos de comparación y exige detectar cada una frente a una línea base del mismo
   caso. Si falla, el veredicto es `CONTROL_NEGATIVO_FALLIDO` y el resto no se da por bueno.
3. **Pertenencia** (56 609 valores), **motor** (12 + 12 167 + 4 000 casos: entradas recortadas, salud y riesgo en bits,
   puntajes a 6 y 2 decimales, niveles, reglas activas y grados), **puntajes** (68), **indicadores** (1 639, con
   `IndicadorFinancieroService` real) y **gasto de referencia** (314, con `GastoReferenciaService` real).
4. **Observación** (no es fallo por sí misma): si `Double.toString` de Android difiere del literal de JDK 25.

Informe: `files/informe-verificacion.json` y `.txt` (almacenamiento interno de la app) y resumen en logcat con la etiqueta
`FinSanaVerif`. Incluye por separado el **Kotlin del compilador** (registrado al compilar) y la **stdlib cargada en Android**
(`KotlinVersion.CURRENT`), que no prueba la versión del compilador.

## Compilar (desde esta carpeta)

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\compilar.ps1 assembleDebug
# APK: app\build\outputs\apk\debug\app-debug.apk
powershell -NoProfile -ExecutionPolicy Bypass -File .\compilar.ps1 buildEnvironment      # AGP y Kotlin resueltos
powershell -NoProfile -ExecutionPolicy Bypass -File .\compilar.ps1 :app:dependencies --configuration debugRuntimeClasspath
```

`compilar.ps1` lee `finsana.jdk` de `local.properties`, pone `JAVA_HOME` solo mientras corre Gradle (restaura el valor
anterior) y usa `--no-daemon`. `local.properties` es local y no se versiona; si falta, créalo con `sdk.dir=` y `finsana.jdk=`.

## Instalar y ejecutar en el teléfono (PENDIENTE: no hacer hasta identificar el teléfono)

Se detallará cuando se conozcan marca, modelo y versión de Android. Esquema previsto, por USB:

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l                                    # arranca el servidor adb local (127.0.0.1:5037)
& $adb install app\build\outputs\apk\debug\app-debug.apk
& $adb shell am start -n com.finsana.verificacion.vectores/com.finsana.verificacion.MainActivity
& $adb logcat -s FinSanaVerif                        # resumen; Ctrl+C para salir
New-Item -ItemType Directory -Force informes | Out-Null
cmd /c "`"$adb`" exec-out run-as com.finsana.verificacion.vectores cat files/informe-verificacion.json > informes\informe-verificacion.json"
& $adb uninstall com.finsana.verificacion.vectores   # al terminar, si se desea
& $adb kill-server
```
