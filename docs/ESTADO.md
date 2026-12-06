# Estado verificado de FinSana

Este documento separa **quién comprobó qué** y **cuándo**. Un resultado solo se marca como aprobado si alguien
lo ejecutó de verdad. Última actualización: 2026-11-04.

## 1. Verificación previa (antes del Módulo 1)

Línea base del código de la Fase 1, ejecutada **antes** de implementar los cambios del Módulo 1. No valida
esos cambios.

**Ejecutado por Claude, 2026-11-03, con Docker**

| Comando | Resultado |
|---|---|
| `docker info --format 'ServerVersion={{.ServerVersion}} OS={{.OperatingSystem}}'` | Docker Desktop, Engine 29.9.2 |
| `docker ps` | `finsana-postgres` (`postgres:16`) `Up (healthy)` |
| `cd backend; .\gradlew.bat --no-daemon test --tests "*MigracionesFlywayTest*"` | **7 de 7** `PASSED` (Testcontainers, `postgres:16`) |
| `cd backend; .\gradlew.bat --no-daemon clean build` | `BUILD SUCCESSFUL`: **46 pasan, 0 fallan, 0 omitidos** |

**Reportado por el desarrollador:** `docker info` funciona; `finsana-postgres` `Up (healthy)`; el backend se conecta
a `jdbc:postgresql://localhost:5432/finsana`; Flyway aplicó 3 migraciones (v3); Tomcat inició en 8080;
`Started FinSanaApplicationKt`.

## 2. Módulo 1: modelo financiero (aprobado por el desarrollador el 2026-11-03)

`.\gradlew.bat --no-daemon clean build` con Docker: **145 pruebas pasan, 0 fallan, 0 omitidas**. Reglas y limitaciones en
[modelo-financiero.md](modelo-financiero.md).

| Clase de pruebas | Tests |
|---|---|
| `FuzzyEngineIntegrationTest` | 19 |
| `IndicadorFinancieroServiceTest` | 26 |
| `DatosMovimientoTest` · `MovimientoServiceTest` · `ResumenPeriodoServiceTest` | 7 · 16 · 6 |
| `GastoReferenciaServiceTest` · `PeriodoServiceTest` · `RelojConfigTest` | 10 · 18 · 3 |
| `MigracionesFlywayTest` (Testcontainers, V1–V5) | 17 |
| `PersistenciaIntegrationTest` · `CicloPeriodoIntegrationTest` (Testcontainers + Spring) | 13 · 10 |

Hallazgos de esa verificación, ya corregidos: el `CHECK` de V4 aceptaba un `GASTO` sin categoría (`NULL IN (...)` es
`NULL`); y la primera prueba de concurrencia no detectaba la falta del bloqueo de fila (se añadió el caso de cabecera
ya existente, que ahora falla sin el bloqueo).

## 3. Arranque real con V4 y V5 (`bootRun`): HECHO

**Ejecutado por Claude, 2026-11-03 22:44, con autorización expresa del desarrollador.**

Condiciones previas (todas comprobadas justo antes de arrancar):

| Condición | Resultado |
|---|---|
| Puerto 8080 | Libre. La instancia anterior (PID 30952, del desarrollador) fue detenida por el propio desarrollador. |
| Datasource | `jdbc:postgresql://localhost:5432/finsana`, usuario `finsana`; sin variables `FINSANA_*` ni perfil activo. |
| Base de destino | Contenedor `finsana-postgres`, `current_database() = finsana`, PostgreSQL 16.15. |
| `registro_mensual` | 0 filas (también 0 en las demás tablas). Esquema en v3. |

Comando: `cd backend; .\gradlew.bat --no-daemon bootRun` (flujo normal; sin saltar la guarda de V5).

Resultado (líneas del registro de arranque):

- `Successfully validated 5 migrations`; `Current version of schema "public": 3`.
- `Migrating schema "public" to version "4 - movimiento"` y `"5 - periodo saldos y reserva"`.
- `Successfully applied 2 migrations to schema "public", now at version v5`.
- Hibernate 6.6.53 arrancó con `ddl-auto: validate` **sin errores de validación** de las entidades.
- `Tomcat started on port 8080` y `Started FinSanaApplicationKt in 5.916 seconds`.

Verificación en la base tras el arranque: `flyway_schema_history` con las versiones 1 a 5 `success = true`
(`max version = 5`); existen `movimiento` y `saldo_periodo`; `registro_mensual` quedó con las columnas
`id, usuario_id, periodo, creado_en, actualizado_en, estado, cerrado_en`; existe `activo.es_reserva_emergencia`;
0 filas en `registro_mensual`, `movimiento` y `usuario`.

Cierre: Claude detuvo **solo** su instancia (PID 3088, que no existía antes). El 8080 quedó libre, sin sesiones
JDBC residuales y sin tocar ningún otro proceso. El aviso `exit code 1` de esa tarea en segundo plano es el
esperado al terminar la aplicación con `Stop-Process`.

## 4. Módulo 2: API financiera (implementada; aprobada por el desarrollador el 2026-11-03)

**Ejecutado por Claude, 2026-11-03, con Docker.** Comando final:

```powershell
cd backend
.\gradlew.bat --no-daemon clean build
```

Resultado: `BUILD SUCCESSFUL`: **219 pruebas pasan, 0 fallan, 0 omitidas** (las 145 anteriores + 74 nuevas).

| Clase de pruebas | Tests | Tipo |
|---|---|---|
| `IdentidadApiTest` | 9 | HTTP (perfil `dev`): 401, usuario inactivo, guardia de dirección local |
| `SinPerfilDevApiTest` | 1 | HTTP **sin** perfil `dev`: la cabecera se ignora, 401 |
| `MovimientosApiTest` | 17 | HTTP: CRUD, validación, fechas y medianoche, mes cerrado, deuda ajena, aislamiento, filtros, paginación y resumen del conjunto filtrado |
| `PeriodosApiTest` | 11 | HTTP: resumen, cierre y reapertura, saldos sugeridos/declarados, reconfirmación, aislamiento |
| `PatrimonioApiTest` | 13 | HTTP: deudas, activos (tipo inmutable, reserva), pasivos, aislamiento, `usuarioId` rechazado |
| `ContratoApiTest` | 7 | HTTP: importes como cadena, formato único de error sin trazas, 405/415, contexto y catálogo |
| `UsuariosDevSqlTest` | 3 | Testcontainers: el SQL de usuarios dev es idempotente y no está en `resources` ni en migraciones |
| `OperacionesPatrimonioTest` | 11 | Unitaria (MockK): validaciones, propiedad, reserva, consulta con resumen |
| `PersistenciaIntegrationTest` | 15 | +2 sobre las 13 anteriores: `totalesFiltrados` frente a la suma manual y frente al listado |
| Resto (Módulo 1 y motor difuso) | 132 | Sin cambios de comportamiento |

Todas las pruebas HTTP usan **dos usuarios**, MockMvc y PostgreSQL de Testcontainers, y un `Clock` fijo en
2026-11-03 12:00 (`America/Mazatlan`).

**Comprobación de sensibilidad (mutación temporal, revertida).** Se debilitaron a propósito tres filtros por
propietario (`buscar` de movimientos, la condición de propietario de listados y totales, y `buscar` de deudas): **8
pruebas de aislamiento fallaron**, como debían. El código quedó restaurado y la suite final se ejecutó después.

**Comandos de PowerShell de [api.md](api.md) verificados en la práctica.** Se ejecutaron (crear gasto, listar, resumen
mensual, acceso de otro usuario y sin identidad) contra una instancia con el perfil `dev` en el puerto **8081**, con una
base PostgreSQL **desechable** (`finsana-verificacion`, puerto 55432, sin volumen), no contra tu base. Resultados
observados: `201` con `monto "150.50"` como cadena; el resumen devolvió `egresosTotales "150.50"` y `tasaExcedente.valor
null` con motivo `INGRESOS_NETOS_CERO`; el usuario B recibió `404` idéntico al de un id inexistente y su lista
`total = 0`; sin cabecera `401`. El servidor escuchó solo en `127.0.0.1`. La carga de usuarios dev se ejecutó dos veces
(`INSERT 0 1` y luego `INSERT 0 0`): idempotente. Esa instancia se detuvo y el contenedor desechable se eliminó
(`docker rm -f finsana-verificacion`); `finsana-postgres` y su volumen no se tocaron.

**No verificado:**
- Los comandos de PowerShell en **tu** instancia (puerto 8080, tu base): no se ejecutaron ahí porque requieren cargar
  usuarios en tu base, que no se hace sin avisarte.
- PowerShell 7 (la función `Mostrar-Error` se probó en Windows PowerShell 5.1).
- Ninguna prueba desde el celular (no corresponde: el perfil `dev` no es autenticación).

**Limitaciones conocidas del Módulo 2** (aprobadas junto con el módulo):
- (Histórico del Módulo 2) El perfil `dev` no era autenticación; la autenticación llegó con el Módulo 4.
- La API no expone análisis difuso, carga de deuda ni cobertura de emergencia (Módulo 3).
- No hay detalle de inversiones (tabla `inversion`) en la API.
- La página y el `resumenFiltrado` se leen en una transacción de aislamiento `READ COMMITTED`: con escrituras
  concurrentes pueden diferir por un instante.
- El orden de la lista es fijo (`fecha` e `id` descendentes); el cliente no puede cambiarlo.
- Las deudas no se borran (se desactivan) y el `tipo` de un activo es inmutable.

**Procesos Java previos (PIDs 8956, 14428, 25968, 31472, 35960):** no son de Claude; se dejan como están mientras no
bloqueen ninguna operación.

## 5. Estado actual de tu base de desarrollo

**Esquema en v6** desde el 2026-11-04 (ver abajo). 0 usuarios, 0 movimientos, 0 análisis, 0 recomendaciones. **No se ha
insertado ningún usuario** (tampoco con el Módulo 4, que no tiene migración): para usar la API hay que registrar una cuenta con `POST /auth/registro` y iniciar sesión (ver [seguridad.md](seguridad.md)); eso es una acción tuya. El perfil `dev` abre el registro; sin él está cerrado.

### Arranque real con V6 (`bootRun`): HECHO

**Ejecutado por Claude, 2026-11-04 01:16, con autorización expresa del desarrollador.** Comando: `cd backend; .\gradlew.bat
--no-daemon bootRun` (flujo normal, sin perfil).

Condiciones previas, comprobadas justo antes (solo lectura):

| Condición | Resultado |
|---|---|
| Datasource | `jdbc:postgresql://localhost:5432/finsana`, usuario `finsana`; sin variables `FINSANA_*` ni perfil activo |
| Base de destino | `finsana-postgres` (`postgres:16`), `current_database() = finsana`, PostgreSQL 16.15 |
| Versión previa | v5 (`periodo saldos y reserva`, `success = true`) |
| Tablas que V6 transforma | `analisis_financiero = 0` filas y `recomendacion = 0` filas (la guarda no abortaba); además 0 usuarios, movimientos y registros mensuales |
| Puerto 8080 | Libre |

Resultado del registro de arranque: `Successfully validated 6 migrations`; `Current version of schema "public": 5`;
`Migrating schema "public" to version "6 - analisis snapshot"`; `Successfully applied 1 migration to schema "public", now at
version v6`; Hibernate 6.6.53 arrancó con `ddl-auto: validate` **sin errores** de validación de las entidades nuevas (`jsonb`
incluido); `Tomcat started on port 8080`; `Started FinSanaApplicationKt in 6.917 seconds`.

Verificación en la base: `flyway_schema_history` con las versiones 1 a 6 `success = true` (`max version = 6`); existen
`tasa_excedente`, `carga_deuda`, `cobertura_emergencia`, `huella_modelo`, `traza_inferencia` y `excedente`; la columna antigua
`tasa_ahorro` ya no existe; 0 filas en `analisis_financiero`, `recomendacion` y `usuario`.

Cierre: Claude detuvo **solo** su instancia (PID 36672, que coincidía con el PID del registro y no estaba entre los procesos
previos). El 8080 quedó libre, sin sesiones JDBC residuales; los procesos Java previos (8956, 14428, 31472, 35960) no se
tocaron. El aviso `exit code 1` de la tarea en segundo plano es el esperado al terminar la aplicación con `Stop-Process`.

## 5b. Módulo 3: análisis financiero difuso (aprobado por el desarrollador el 2026-11-04)

**Ejecutado por Claude, 2026-11-04, con Docker.** Comando final:

```powershell
cd backend
.\gradlew.bat --no-daemon clean build
```

Resultado: `BUILD SUCCESSFUL`: **315 pruebas pasan, 0 fallan, 0 omitidas** (las 219 anteriores + 96 nuevas; entre ellas se
sustituyeron 2 pruebas de esquema de V3 por 8 de V6 y la de V5 mantiene su guarda).

| Clase de pruebas | Tests | Tipo |
|---|---|---|
| `MigracionesFlywayTest` | 23 (+6) | Testcontainers: V6 (renombres, restricciones aritméticas, recorte, unicidades, guarda que aborta con datos) |
| `AnalisisServiceTest` | 16 | Unitaria (MockK): orquestación, orden de bloqueos, cada causa de datos insuficientes, ratios fuera del universo |
| `GeneradorRecomendacionesTest` | 15 | Unitaria: cada regla en sus bordes, alertas independientes del puntaje, determinismo, términos prohibidos, huella del catálogo |
| `NivelesYVersionTest` | 7 | Unitaria: cortes, redondeo coherente con el valor mostrado, versión y huella de parámetros |
| `MotorTrazaIntegrationTest` | 14 | **jFuzzyLogic real**: seis casos, traza contra cálculo independiente (1 573 puntos), huella, sin activación, concurrencia |
| `AnalisisServicioIntegrationTest` | 17 | Testcontainers + Spring: análisis completo, snapshot inalterado, aislamiento, inmutabilidad del agregado, atomicidad, fallo del motor |
| `AnalisisConcurrenciaIntegrationTest` | 7 | Testcontainers: reapertura, declarar saldos, escritura, cabecera anterior inexistente, cierre en curso, análisis simultáneos |
| `AnalisisApiTest` | 14 | HTTP con dos usuarios: 201/409/422/500 distintos, lista paginada estable, 404 idéntico, 405 sin endpoints de edición |

**Comprobación de sensibilidad (mutaciones temporales, revertidas).**
- Se quitaron los bloqueos de la ventana (sin crearlos ni tomarlos): fallaron **las 6 pruebas de concurrencia** que dependen de
  ellos. Se quitó el filtro de propietario en la lectura y en las recomendaciones: fallaron las **pruebas de aislamiento** (servicio
  y API). Se quitó `@Immutable` de la recomendación: falló la prueba de **inmutabilidad del agregado**.
- Mutación específica del caso pedido: bloquear las cabeceras anteriores que existen pero **sin crear las ausentes** (`FOR UPDATE`
  no bloquea una fila ausente): falló **únicamente** la prueba de la cabecera anterior inexistente.
- La prueba de atomicidad describe un comportamiento (el análisis y sus recomendaciones se insertan en una sola transacción) que
  PostgreSQL ya garantiza; no se encontró una mutación sencilla que la distinga, así que no se afirma su sensibilidad.

**Hallazgos durante la verificación (corregidos):**
1. La respuesta al crear y la respuesta al consultar difería en el **orden de las claves de `evidencia`**, porque `jsonb` las
   reordena. Ahora se normaliza (orden alfabético) al crear y al leer.
2. Un escáner de términos prohibidos marcaba la frase *negada* "no implica una capacidad de inversión garantizada"; se quitó
   ese término del escáner (hay una prueba específica de esa frase).
3. Las huellas de regresión (FCL, parámetros, catálogo) se fijaron a partir del estado actual; obligan a subir la versión, no
   validan el contenido.

**Verificación manual en una instancia y base desechables** (puerto 8081, PostgreSQL `finsana-verificacion` en el 55432, sin
volumen; no tu base): las 6 migraciones se aplicaron en una sola ejecución, la validación JPA de las entidades nuevas pasó y se
recorrió el guion de [analisis.md](analisis.md) (periodo abierto → `409`; cerrado sin saldos → `422 SALDOS_NO_DECLARADOS`;
con saldos → análisis `id=1`: salud 54.24 `MEDIA`, riesgo 50.00 `MEDIO`, tasa 23.33, carga 30.00, cobertura 3.60, traza con
las reglas 14 y 23 de salud y 41 y 50 de riesgo, recomendación `MANTENER_PLAN`; un segundo cálculo crea el `id=2`; el usuario B
recibe `404` y su lista da `total=0`; `PUT` da `405`). Se detuvo esa instancia (solo el PID propio) y se eliminó el contenedor.
Los procesos Java previos del desarrollador no se tocaron (el 25968, un daemon de Gradle, ya no estaba al final; no lo detuvo Claude).

**No verificado:**
- Interbloqueos: no se afirma su ausencia.
- Ninguna validación de la calidad semántica de los consejos (el escáner es solo una comprobación adicional).

Nota: los ganchos que pausan el análisis o hacen fallar al motor (`GanchosPruebas`) viven solo en `src/test`.

## 5c. Módulo 4: seguridad (implementado; pendiente de tu aprobación)

Sesión HTTP en memoria + cookie `HttpOnly` con Spring Security 6.5.11 (gestionado por Boot 3.5.16); **sin JWT, refresh tokens,
OAuth, Redis ni frontend**. Diseño, flujo CSRF, política y limitaciones en [seguridad.md](seguridad.md). Dependencias nuevas
(aprobadas): `spring-boot-starter-security` y `spring-security-test`, versión gestionada por Boot. **Sin migración**: el esquema
sigue en v6. FCL **sin cambios** (SHA-256 `d45f840a…8edad`, el mismo del Módulo 3).

**Ejecutado por Claude, 2026-11-04, con Docker** — `cd backend; .\gradlew.bat --no-daemon clean build`:
`BUILD SUCCESSFUL`, **375 pruebas pasan, 0 fallan, 0 omitidas** (315 del Módulo 3 − 5 retiradas + 65 nuevas).

| Clase de pruebas | Tests | Tipo |
|---|---|---|
| `AutenticacionServidorRealTest` | 7 | **Tomcat real** (puerto aleatorio) + PostgreSQL de Testcontainers, cliente HTTP y jarra de cookies manual: CSRF → registro → login → cookie → `yo` → movimiento con CSRF nuevo → logout → sesión vieja sin efecto; sesión plantada; id/URL; PC y celular; aislamiento de dos usuarios; timeout configurado = 120 min |
| `SesionExpiraServidorRealTest` | 1 | Tomcat real, **timeout de 2 s exclusivo de la prueba**: la actividad renueva, la inactividad expira (401) |
| `SeguridadSesionApiTest` | 27 | MockMvc con la cadena real: CSRF (ausente, equivocado, sin cookie), registro, login, rotación de id y de token, correo/contraseña/inactivo idénticos, multibyte 72 bytes, sin recorte ni NFC/NFD, logout (cookies expiradas, sesión destruida), matriz 401/403/404, límites por cuenta, IP y registro, `X-Forwarded-For`, cabeceras `no-store`, CORS, sin redirecciones HTML, `X-Usuario-Id` |
| `SeguridadLogsTest` | 2 | Con `DEBUG`: ni contraseñas, hashes, ids de sesión, tokens CSRF ni cuerpos en los registros |
| `ConfiguracionSeguridadTest`, `RegistroCerradoApiTest`, `PerfilDevSeguridadTest` | 3 + 2 + 3 | Cookie por defecto, 2 h de inactividad, registro cerrado por defecto y por propiedad, perfil `dev` |
| `PoliticaContrasenaTest`, `LimitadorIntentosTest`, `InicioSesionServiceTest` | 7 + 9 + 4 | Política (bytes UTF-8), límites (hilos, tamaño acotado, expiración con reloj), límite antes de verificar contraseña |
| `IdentidadApiTest` | 8 | Toda ruta exige sesión (antes 9); usuario inexistente/inactivo; guardia de dirección local |
| Pruebas API de los demás módulos | — | Adaptadas: autentican con `authentication(...)` de `spring-security-test` + token CSRF de doble envío sobre la cadena real |
| Retiradas | −5 | `UsuariosDevSqlTest` (3) y `SinPerfilDevApiTest` (1): ya no hay SQL ni cabecera; −1 neto en `IdentidadApiTest` |

**Comprobaciones con servidor real (Claude, 2026-11-04).** Instancia propia con perfil `dev` en el puerto 8081 y una base
PostgreSQL **desechable** (`finsana-verificacion`, `--rm`, sin volumen), con `curl.exe` y Windows PowerShell 5.1: Flyway aplicó
las 6 migraciones a la base vacía; no apareció la contraseña generada por Boot (su usuario por defecto no existe); el flujo de
12 pasos de [seguridad.md](seguridad.md#14-ejemplo-de-flujo-probado) dio los resultados esperados; el guion de
[analisis.md](analisis.md) (registro de dos cuentas, inicio de sesión, escrituras con CSRF, análisis y aislamiento → `404`) y los bloques de
[api.md](api.md) se ejecutaron adaptados, y el `403 CSRF_INVALIDO` sin token también. Se detuvo solo mi instancia (PID verificado
contra el log de arranque) y se eliminó el contenedor desechable. **No se tocó** tu base (`finsana-postgres`, esquema v6, sin
usuarios), ni los Java previos (8956, 31472, 34984).

**Sensibilidad (mutaciones temporales, revertidas).** Se quitó cada pieza y fallaron las pruebas correspondientes:
renovación de CSRF tras el login (3 fallos), cambio del id de sesión (1), filtro de usuario activo (1), expiración de la
cookie de sesión al salir (2), límite antes de verificar la contraseña (5). Código restaurado y suite completa ejecutada después.

**Hallazgos durante las pruebas (corregidos):**
- Con `DEBUG` activado, Spring escribía el **id de sesión** (`SecurityContextLogoutHandler`) y el **contenido de los cuerpos**
  (importes) en el registro; se fijaron esos registradores en `INFO` en `application.yml` (prueba de registros).
- `csrf()` de `spring-security-test` cambia de forma permanente el repositorio de tokens del filtro compartido por el contexto
  cacheado y rompía las pruebas de cookies según el orden de ejecución; las pruebas usan el doble envío real.
- MockMvc no vuelca `SameSite` de las cookies del repositorio CSRF a la cabecera; los atributos reales se comprueban con Tomcat.
- Windows PowerShell 5.1 conserva en la sesión las cabeceras pasadas con `-Headers`; el ejemplo de [api.md](api.md) lo indica.

**Cambios respecto al plan presentado** (todos más estrictos o de detalle): el registro está **cerrado por defecto**
(`FINSANA_REGISTRO_HABILITADO=false`; el perfil `dev` lo abre) en lugar de abierto; `logout` es idempotente (`204` también sin
sesión, en lugar de `401`); el correo se recorta en el DTO antes de validarlo; el principal en sesión solo imprime el id.

**No verificado:**
- **HTTPS real:** Tomcat emitió `Secure` en `Set-Cookie` (prueba con servidor real, sobre HTTP), pero no se probó con TLS ni detrás de un proxy.
- **Navegadores reales** (SameSite, jarras de cookies de PWA instalada en iOS) y **ninguna prueba desde el celular**.
- La **expiración de 2 horas no se esperó**: solo se comprobó la configuración (120 min) y la expiración real con 2 s de prueba.
- **Varias instancias** del backend; **PowerShell 7**; el costo (tiempo) de bcrypt en tu máquina; **tiempos constantes**
  entre correo desconocido y contraseña errónea (no se garantizan).
- El aislamiento de `inversion` sigue pendiente (sin API).
- Las pruebas de aislamiento de los demás recursos usan `authentication(...)` y no inician sesión con cookies; solo movimientos
  se probaron con dos sesiones reales (Tomcat).

## 6. Propiedad de los recursos

Relaciones reales del esquema (V1–V5). No todas las tablas llevan `usuario_id`.

| Tabla | Propietario | Relación | Cómo se comprueba | Probado |
|---|---|---|---|---|
| `usuario` | Ella misma | `id` | La identidad (`UsuarioActual`) | Sí |
| `registro_mensual` | Directa | `usuario_id` | Consultas por `usuarioId` | Sí (API y servicios) |
| `movimiento` | Directa | `usuario_id` (+ FK compuesta a `deuda`) | `findByIdAndUsuarioId`; listados y totales con `usuarioId` | Sí (repositorio, servicios y API) |
| `deuda` | Directa | `usuario_id` | `findByIdAndUsuarioId` | Sí (servicios y API) |
| `activo` | Directa | `usuario_id` | `findByIdAndUsuarioId` | Sí (servicios y API) |
| `pasivo` | Directa | `usuario_id` | `findByIdAndUsuarioId` | Sí (servicios y API) |
| `saldo_periodo` | **Indirecta** | `registro_id` → `registro_mensual.usuario_id` | *Join* a la cabecera, por usuario y mes | Sí (repositorio y API) |
| `analisis_financiero` | Directa | `usuario_id` | `findByIdAndUsuarioId` | Sí (servicio y API) |
| `inversion` | **Indirecta** | `activo_id` → `activo.usuario_id` | *Join* a `activo` | Pendiente (sin API aún) |
| `recomendacion` | **Indirecta** | `analisis_id` → `analisis_financiero.usuario_id` | Consulta con *join* a `analisis_financiero` filtrando por `usuario_id` | Sí (repositorio, servicio y API) |

- Ajeno o inexistente → `404 RECURSO_NO_ENCONTRADO` con **cuerpo idéntico** en ambos casos (probado por comparación del
  cuerpo para movimientos, deudas y activos).
- La FK compuesta `(deuda_id, usuario_id)` de `movimiento` es **defensa adicional**; la autorización está en servicios
  y consultas. Se probó que un pago no puede asociarse a la deuda de otro usuario, en la base de datos y en la API.
- Los DTOs no aceptan `usuarioId` (propiedad desconocida → `400`) y editar nunca cambia el propietario (comprobado en
  la base de datos tras ediciones propias y ajenas).

## 7. Identidad (reemplaza a la identidad temporal por cabecera)

- `UsuarioActual` es una interfaz; la implementa `UsuarioActualSpring` con la sesión autenticada (Módulo 4, ver [seguridad.md](seguridad.md)).
- **Se retiraron** `UsuarioActualPorCabecera`, `UsuarioActualNoAutenticado`, el interceptor `IdentidadWebConfig`, la cabecera
  `X-Usuario-Id` y `backend/dev/usuarios-dev.sql`. La cabecera se ignora en todos los perfiles (probado, incluido `dev`).
- El perfil `dev` solo escucha en `127.0.0.1` (`DevProfileGuard`), no pone `Secure` a las cookies y abre el registro; no concede identidad.
- Ninguna migración inserta usuarios.

## 8. Verificación del motor previa al Módulo 3 (2026-11-03)

**Ejecutado por Claude** con un programa de verificación **fuera del repositorio** (no versionado), que carga el
`finsana.fcl` real con jFuzzyLogic real y lo contrasta con un cálculo independiente: parser del texto del FCL más
Mamdani (AND, activación = mínimo; acumulación = máximo) y COG por integración numérica propios. Ningún archivo del
proyecto se modificó.

**Los seis casos del requerimiento** (entradas dentro de rango, sin recorte):

| tasa_ahorro | deuda_ingreso | meses_emergencia | salud_financiera | riesgo_financiero | Reglas activas (grado) |
|---|---|---|---|---|---|
| 0 | 60 | 0 | **9.2592** | **82.9225** | 1 (1.0) · 28 (1.0) |
| 10 | 30 | 2 | **39.5187** | **60.7894** | 4, 5 (0.286) · 13, 14 (0.5) · 31, 32 (0.286) · 40, 41 (0.5) |
| 15 | 25 | 4 | **57.5862** | **39.2307** | 14 (0.667) · 17 (0.333) · 41 (0.667) · 44 (0.333) |
| 30 | 55 | 1 | **25.0000** | **82.9225** | 19 (1.0) · 46 (1.0) |
| 2 | 5 | 8 | **75.0000** | **17.0250** | 9 (1.0) · 36 (1.0) |
| 35 | 0 | 10 | **92.1963** | **17.0250** | 27 (1.0) · 54 (1.0) |

(Reglas 1 a 27: bloque `salud`; 28 a 54: bloque `riesgo`.)

**Hallazgos** (registrados; no se propone ningún cambio al FCL):

1. **Los grados de activación de `Rule.getDegreeOfSupport()` son fiables.** En una rejilla de 1 573 puntos coinciden
   con el cálculo independiente con diferencia máxima **0**; al evaluar A, B, A la traza de A se repite (sin estado
   residual). Por eso una traza real de inferencia es recuperable.
2. **Cobertura de reglas:** en toda la rejilla, la suma de grados de cada bloque fue **≥ 1.0**: ninguna entrada dentro
   de rango deja sin activar un bloque, así que `DEFAULT := 0` no interviene. Aun así, una evaluación sin activación
   debe tratarse como fallo técnico, no como puntaje válido.
3. **Rango alcanzable, no 0–100:** salud ∈ [9.26, 92.20] y riesgo ∈ [17.03, 82.92] en la rejilla. Los puntajes no llegan
   a 0 ni a 100 por construcción (COG de los conjuntos de salida).
4. **Agrupamiento en centroides:** cuando una sola regla domina, el puntaje es el centroide de su término (25.00, 75.00,
   82.92, 17.03...). Los casos 1 y 4 dan el **mismo** riesgo (82.9225) aunque sus entradas son muy distintas: dentro de un
   término, el puntaje no distingue grados de gravedad.
5. **El caso 5** (excedente de solo 2 %, sin deuda y con 8 meses de reserva) obtiene salud **75.0**: la tabla de reglas
   no limita la salud por un excedente bajo. Es una consecuencia del diseño de las reglas, no un error de ejecución.
6. **Discretización de la librería:** difiere del COG por integración fina en hasta **0.045** (rejilla) y 0.026 en los
   seis casos. Los puntajes cercanos a un umbral de nivel (p. ej. 39.52 frente a 40) son sensibles a esa diferencia.
7. **Entradas fuera del universo sin recortar** dan el mismo resultado que recortadas (la librería extiende el borde);
   el recorte del adaptador es redundante para el valor evaluado, pero se conserva y se registra.

## 5d. Módulo 5: frontend (compila y pasa sus 14 pruebas automatizadas; pruebas de navegador PENDIENTES)

### Validación con Node (Claude, 2026-11-04, Windows PowerShell 5.1)

Node.js v26.13.0 y npm 11.20.0 (instalados por el desarrollador). Mi terminal no los tenía en el PATH porque la sesión era
anterior a la instalación; añadí `C:\Program Files\nodejs` al PATH **solo de mi proceso** (no se modificó Windows).
`package.json` no declara `engines`; no existía `package-lock.json`, así que se usó `npm.cmd install` (139 paquetes, sin errores;
creó `package-lock.json`, **pendiente de commit**).

| Comprobación | Resultado |
|---|---|
| `npm.cmd run typecheck` (`tsc --noEmit`) | 1.ª ejecución: **2 errores** TS2322 en `Patrimonio.tsx` (líneas 138 y 145: `normalizarTasa` devuelve `null`, el DTO espera `undefined`). Corregido con `?? undefined`. 2.ª ejecución: **limpio** |
| `npm.cmd test` (1.ª pasada, vitest 2.1.9; repetida abajo con vitest 4.1.12) | **14 de 14 pasan** (9 de `http.test.ts` + 5 de `formato.test.ts`); idéntico antes y después de la corrección |
| `npm.cmd run build` (`tsc` + `vite build`, vite 5.4.21) | **OK**: 645 módulos; `index-*.js` 605 kB (176 kB gzip), CSS 7.6 kB. Aviso de vite: chunk > 500 kB (Recharts), no es error |

Único cambio de código: `frontend/src/pages/Patrimonio.tsx` (una línea: `normalizarTasa(...) ?? undefined`). No se tocó backend,
migraciones, FCL, fórmulas ni seguridad. Dependencias sin cambios.

### Avisos de seguridad de npm: diagnóstico y corrección (Claude, 2026-11-04)

**Diagnóstico (sin modificar nada).** La primera instalación (vite 5.4.21, vitest 2.1.9, react-router-dom 6.30.6) dio `npm audit` con
8 avisos (2 críticos, 1 alto, 5 moderados). `npm audit --omit=dev` solo marcaba `react-router`/`react-router-dom` (2 moderados:
GHSA-wrjc-x8rr-h8h6, redirección abierta con `\` en `Link`/`navigate`; GHSA-337j-9hxr-rhxg, `deserializeErrors()` en SSR). El resto
eran herramientas de desarrollo: `vite` (8 avisos del servidor de desarrollo, incl. `launch-editor`), `esbuild` (`serve`), `vitest`
(UI y mocks), `@vitest/mocker` y `tinypool` (contaminación de prototipo). Ninguno parecía explotable con nuestro uso (rutas fijas,
`HashRouter` sin SSR, sin `vi.mock` ni UI de Vitest, `vite` solo en localhost), pero **no había corrección dentro de las líneas
vite 5 / vitest 2 / react-router 6**, de modo que el cambio de versión mayor era la única vía.

**Corrección aprobada por el desarrollador** (solo `frontend/package.json`; antes de instalar se verificó en el registro que las
versiones existen y que `engines`/`peerDependencies` son compatibles con las dependencias reales, sin `--force` ni `--legacy-peer-deps`):

| Paquete | Rango antes → después | Instalado |
|---|---|---|
| `vite` | `^5.4.11` → `^6.4.5` | 6.4.5 (con `esbuild` 0.25.12) |
| `vitest` | `^2.1.8` → `^4.1.12` | 4.1.12 (con `@vitest/mocker` 4.1.12; ya no hay `tinypool` ni `vite-node`) |
| `react-router-dom` | `^6.28.0` → `^7.18.5` | 7.18.5 (con `react-router` 7.18.5) |

Sin cambios: `react` 18.3.1, `react-dom` 18.3.1, `recharts` 2.15.4, `typescript` 5.6.3, `@vitejs/plugin-react` 4.7.0, `@types/react` 18.3.31,
`@types/react-dom` 18.3.7. No se añadieron dependencias directas.

**Resultados tras el cambio (Node 26.13.0, npm 11.20.0):**

| Comprobación | Resultado |
|---|---|
| `npm.cmd install` | OK (9 añadidos, 9 quitados, 19 cambiados); `found 0 vulnerabilities` |
| `npm.cmd run typecheck` | Limpio, sin cambios de código |
| `npm.cmd test` (vitest 4.1.12) | **14 de 14 pasan** (2 archivos), sin tocar las pruebas |
| `npm.cmd run build` (vite 6.4.5) | OK: 470 módulos; `index-*.js` 633.6 kB (185.2 kB gzip). Mismo aviso de chunk > 500 kB |
| `npm.cmd audit` | **0 vulnerabilidades** |
| `npm.cmd audit --omit=dev` | **0 vulnerabilidades** |

La migración no exigió ninguna corrección de código ni de configuración (`vite.config.ts` y las páginas no cambiaron). Un `0` en `npm audit`
significa «sin avisos conocidos en la base de npm en este momento», no que el código sea seguro. Los archivos de `dist/` no se inspeccionaron.

**Sigue pendiente:**
- `recharts@2.15.4` está marcado como obsoleto (existe la v3); decisión del desarrollador: no actualizarlo por ahora.
- `esbuild@0.25.12` tiene un script de instalación aún sin aprobar en la política `allowScripts` de npm 11 (aviso, no error; el build funciona).
- `package-lock.json` y los cambios de `package.json` y `Patrimonio.tsx` están **sin commit**.
- Con la nueva mayor de `react-router`, la navegación solo se ejercitó con typecheck y build: **no hay prueba de navegador**.

### Verificación del entorno para el arranque local: BLOQUEADA (Claude, 2026-11-04, esta laptop)

Comprobado en solo lectura; **no se arrancó ni se instaló nada, no se creó ningún usuario ni dato**.

| Elemento | Resultado |
|---|---|
| Java | `java version "25.0.2" 2026-01-20 LTS` (Oracle, HotSpot); coincide con el JDK 25 del proyecto. `JAVA_HOME` sin definir (no hace falta) |
| Gradle (wrapper de `backend`) | `gradlew.bat --version`: Gradle 9.8.2, Kotlin 2.4.10 (de Gradle), JVM lanzadora 25.0.2. Funciona; **no se compiló ni se probó el backend** |
| Node / npm | v26.13.0 / 11.20.0; `frontend/node_modules` instalado |
| Puertos 8080, 5173, 5432, 4173, 8081 | Todos **libres** (ningún proceso escuchando) |
| Variables `FINSANA_*` / `SPRING_*` | Ninguna definida: aplicarían los valores por defecto de `application.yml` |
| **Docker / Docker Compose** | **No instalado**: `docker` no está en el PATH ni existe `docker.exe`, ni las carpetas de Docker Desktop, Rancher Desktop o Podman; sin procesos ni servicio de Docker. Tampoco se puede consultar contenedores ni volúmenes |
| PostgreSQL local alternativo | **No hay**: sin servicio, sin `psql`/`pg_ctl`, sin `C:\Program Files\PostgreSQL`, y el 5432 está libre |

**Base de destino según la configuración** (sin credenciales): `docker-compose.yml` define el contenedor `finsana-postgres`
(`postgres:16`, volumen nombrado `finsana-pgdata`, puerto `${FINSANA_DB_PORT:-5432}`); Spring apunta por defecto a
`jdbc:postgresql://localhost:5432/finsana` (host local, base `finsana`). Es una base **local de desarrollo**, pero **en esta laptop no
existe**: no hay contenedor, volumen ni servidor. Los datos y el esquema v6 descritos en este documento pertenecen a la otra PC y
**no se copiaron con el código**. Por tanto no se pudo revisar versión de esquema ni migraciones pendientes; Flyway aplicaría V1–V6
sobre una base vacía (sin datos que proteger), pero eso no se comprobó aquí.

**Consecuencia:** no se arrancaron PostgreSQL, backend ni frontend (el backend no inicia sin base: Flyway y `ddl-auto: validate`).
Para desbloquear hace falta una decisión del desarrollador: instalar Docker Desktop (el flujo documentado) u otra instalación de PostgreSQL 16.

### Lo que NO está verificado
- **Ninguna prueba de navegador**: no se arrancó el backend ni `npm run dev`/`preview`, no se creó ningún usuario. Pendiente: registro, login,
  CSRF tras login/logout, movimientos, cierre/reapertura, saldos, análisis, gráficas, diseño responsive.
- **PWA**: instalación, service worker, Cache Storage sin `/api/**`, Lighthouse.
- No hay pruebas de componentes ni end-to-end; las 14 pruebas cubren solo el cliente HTTP/CSRF y utilidades.
- Las 375 pruebas del backend no se volvieron a ejecutar (backend sin cambios).

### Historial: código escrito antes de tener Node
Hasta esta validación el código estaba escrito sin compilar (Node no instalado). La lista siguiente describe lo escrito.

**Hecho (código escrito el 2026-11-04; ahora compila y pasa pruebas unitarias, ver arriba; sin probar en navegador; detalle en [frontend.md](frontend.md)):**
- [x] 1. Proyecto React + TypeScript + Vite, cliente HTTP (`api/http.ts`, `servicios.ts`, `tipos.ts` con los DTO reales).
- [x] 2. Registro (con login encadenado), login, sesión por cookie, renovación de CSRF (inicio, tras login y tras logout), logout.
- [x] 3. Movimientos: alta, edición, borrado, filtros, paginación, totales del conjunto filtrado.
- [x] 4. Resumen mensual con gráfica por categoría, estado del periodo y último análisis.
- [x] 5. Deudas (saldo explícito, desactivar), activos (reserva de emergencia), otros pasivos.
- [x] 6. Cierre y reapertura de periodos; declaración de saldos (con saldos actuales solo como ayuda explícita).
- [x] 7. Cálculo, historial y detalle de análisis con recomendaciones, indicadores, datos usados, traza y limitaciones.
- [x] 8. Diseño responsive (celular y PC), claro/oscuro.
- [x] 9. PWA: manifest, iconos, service worker que solo cachea código (`/api/**` nunca), registro solo en producción.
- [x] Pruebas escritas con vitest: 9 casos del cliente HTTP/CSRF y 5 de utilidades (**no ejecutadas**).

Única comprobación hecha (estática, con un script de PowerShell, no sustituye a `tsc`): las 21 fuentes `.ts`/`.tsx` importan solo archivos que existen y nombres que el módulo importado exporta; el manifest y `index.html` apuntan a íconos existentes; los íconos se generaron y el de 512 px se vio a ojo.

**Nada de lo anterior está verificado**: sin Node no hubo `npm install`, `tsc`, `vitest`, `vite build` ni navegador. No se ejecutó ninguna prueba
del frontend; las pruebas del backend (375) no cambiaron y no se volvieron a ejecutar porque el backend no se tocó.

**Pendiente / bloqueado:** ver [frontend.md](frontend.md#pendientes-y-bloqueos) (instalar Node y ejecutar los comandos; probar en navegador;
verificar la PWA; decidir cómo servir el frontend en producción: el backend hoy no sirve estáticos y exige sesión en toda ruta).

**Supuestos de la implementación:** `HashRouter`, CSS propio, service worker manual, procedencia de saldos derivada de si el usuario modifica
los valores; lista completa en [frontend.md](frontend.md#supuestos-decisiones-menores-elegida-la-opción-más-sencilla).

### Arranque local en esta PC (Claude, 2026-11-04 15:12; solo comprobaciones HTTP, **no** prueba de navegador)

- **Entorno:** Java 25.0.2, Gradle wrapper 9.8.2, Docker 29.9.2, Compose v5.6.1, Node v26.13.0 / npm 11.20.0.
- **Base de destino (identificada antes de arrancar Spring, solo lectura):** contenedor existente `finsana-postgres` (`postgres:16`, PostgreSQL 16.15,
  local, volumen `finsana_finsana-pgdata`), base `finsana`, usuario por defecto del compose. **Flyway en v6, 6 de 6 migraciones exitosas, ninguna
  pendiente; todas las tablas con 0 filas** (usuario, registro_mensual, movimiento, deuda, activo, pasivo, saldo_periodo, analisis_financiero,
  recomendacion), así que la guarda de V6 no estaba en juego. Spring registró «Successfully validated 6 migrations» y «Schema is up to date. No migration necessary.».
- **Backend:** `gradlew.bat bootRun --args="--spring.profiles.active=dev"`; «Started FinSanaApplicationKt in 6.6 s», escucha en `127.0.0.1:8080`.
  No se ejecutó la batería de pruebas del backend en esta comprobación.
- **Frontend:** `npm.cmd run dev`; Vite 6.4.5 listo en `http://localhost:5173/` (solo `::1`, sin `--host`).
- **Comprobado por HTTP (no es prueba de navegador):** `/` → 200 con `<title>FinSana</title>`; `/src/main.tsx`, `App.tsx`, `pages/Acceso.tsx`,
  manifest e icono → 200; `GET /api/v1/auth/csrf` vía el proxy → 200 con `XSRF-TOKEN` (`Path=/; SameSite=Strict`, sin `Secure` por ser perfil dev) y
  `Cache-Control: no-store`; `GET /api/v1/auth/yo` sin sesión → 401. Tras las pruebas, `usuario` sigue con 0 filas: no se registró nada.
- **No comprobado:** renderizado real de la pantalla de acceso, consola y red del navegador; registro, login y el resto de pantallas.
- **Observación:** el compose publica PostgreSQL como `0.0.0.0:5432` (accesible desde la red local). No se cambió; si no lo quieres, el cambio sería
  `"127.0.0.1:${FINSANA_DB_PORT:-5432}:5432"` en `docker-compose.yml` (requiere recrear el contenedor, sin tocar el volumen).

### PostgreSQL limitado a 127.0.0.1 (Claude, 2026-11-04 ~15:20, esta PC)

- **Cambio aprobado y aplicado:** `docker-compose.yml`, una línea: `"127.0.0.1:${FINSANA_DB_PORT:-5432}:5432"` (antes publicaba en `0.0.0.0`).
- **Primer intento de recrear (`docker compose up -d postgres`) falló** al iniciar el contenedor nuevo: `ports are not available: listen tcp4 127.0.0.1:5432: bind: Solo se permite un uso de cada dirección de socket`; el contenedor quedó en `Created`. Causa **no confirmada** (hipótesis: el
  puerto del contenedor anterior aún se estaba liberando; al revisar poco después nada escuchaba en 5432). El volumen no se tocó.
- **Único reintento autorizado: correcto.** Contenedor `Up (healthy)`, publicación `5432/tcp -> 127.0.0.1:5432`, único listener `127.0.0.1:5432`, volumen
  `finsana_finsana-pgdata` montado en `/var/lib/postgresql/data`.
- **Flyway:** v1 a v6, todas `success = true`, sin migraciones nuevas. **Recuentos sin cambio:** 0 filas en usuario, registro_mensual, movimiento, deuda, activo,
  pasivo, saldo_periodo, analisis_financiero y recomendacion (comprobado antes del arranque del backend y de nuevo tras él: `usuario` = 0).
- **Backend** (perfil dev, nuevo PID 38844, `127.0.0.1:8080`): «Successfully validated 6 migrations», «Schema "public" is up to date», «Started FinSanaApplicationKt». Vite sigue en `localhost:5173`.
- **Proxy:** `GET http://localhost:5173/api/v1/auth/csrf` → 200, `XSRF-TOKEN` con `Path=/; SameSite=Strict`, `Cache-Control: no-store`. Solo HTTP; no es prueba de navegador.
- No se usó `down`, `-v`, `volume rm` ni `prune`; no se registraron usuarios.

## 9. Evaluación offline, etapa 1: estudio del motor y vectores dorados (Claude, 2026-11-04, esta PC)

Investigación autorizada; **no** se implementó almacenamiento, cifrado, sincronización ni UI offline, y no se eligió todavía entre PWA y
Android. Sin cambios en producción, en el FCL (SHA-256 sigue `d45f840a…edad`) ni en pruebas existentes; sin dependencias nuevas; no se usó
ninguna base de datos. Archivos nuevos (sin commit):

- `backend/src/test/kotlin/com/finsana/referencia/ExportadorVectoresDoradosTest.kt`: exportador aislado. Solo corre con
  `FINSANA_EXPORTAR_VECTORES=1`; sin ella **se omite** (comprobado: `tests="1" skipped="1"`). No levanta Spring ni abre conexiones.
- `backend/src/test/kotlin/com/finsana/referencia/MotorDifusoReferencia.kt`: reimplementación independiente del algoritmo (solo pruebas).
- `referencia/vectores-dorados/README.md` (formato y semántica) y `referencia/vectores-dorados/v1/*.json` (≈ 7.2 MB, datos sintéticos).

**Ejecutado** (JDK 25.0.2, Gradle `--no-daemon`): la exportación pasó tres veces. Los 7 archivos de datos salieron **idénticos byte a byte**
en las tres; `estudio.json` también, una vez quitado un campo de tiempo de ejecución que tenía la primera versión.

**Lectura del motor** (fuentes `.java` incluidas en el JAR fijado `1f421d1b17`, contrastadas con su bytecode con `javap`): COG discreto de
1000 puntos (`sipush 1000`), abscisas `x += 0.1` acumuladas desde 0, sin incluir 100; suma izquierda; `NaN` si la suma es 0. Detalle en el README.

**Resultados medidos** (`referencia/vectores-dorados/v1/estudio.json`):

| Comparación | Casos | Resultado |
|---|---|---|
| Reimplementación vs jFuzzyLogic (salud, riesgo, traza) | 516 028 (12 167 frontera + 4 000 aleatorios + 12 casos + rejilla de 499 849) | **0 diferencias de bits**; trazas idénticas |
| Pertenencia, reimplementación vs jFuzzyLogic | 56 609 valores | 0 diferencias de bits |
| Variante `x = i × paso` | 16 167 | bits distintos en 97.4 % (salud) y 99.6 % (riesgo); máx. 9.5e-13; sin cambios en 6 ni 2 decimales en estos casos |
| Variante 1001 puntos (incluye 100) | 16 167 | máx. 0.068; cambia el puntaje mostrado en 824 (salud) y 3 608 (riesgo) casos; 1 cambio de nivel |
| jFuzzyLogic vs integral continua (punto medio, 100 000 puntos) | 500 | máx. 0.031 (salud) y 0.035 (riesgo); cambia el mostrado en 63 y 268 casos |
| Distancia a frontera HALF_UP (salidas de jFuzzyLogic) | 1 032 056 | 2 decimales: mínima 1.45e-6. 6 decimales: mínima **2.6e-14**; 73 casos a < 1e-9 y 6 a < 1e-12 |
| `BigDecimal.valueOf(d)` vs valor binario exacto al redondear | 1 032 056 | 0 discrepancias a 2 y a 6 decimales |

**Indicadores** (`indicadores.json`, servicio real): hay empates negativos (`-0.125 → -0.13`), no existe `-0.00` y hay resultados de 17 cifras
(`-19999999999999700.00`), fuera del entero seguro de JavaScript.

**Compatibilidad Android de jFuzzyLogic (análisis estático con `jdeps`; NO ejecutado en Android):** el cierre de clases alcanzable desde `FIS`
(147 clases: 105 del JAR, incluido el runtime de ANTLR 3) solo usa 42 clases de `java.base` (`java.io`, `java.lang`, `java.util`) y no usa
reflexión. Bytecode versión 50 (Java 6). Pero el JAR "gordo" (2 260 clases) trae ANTLRWorks, JFreeChart y JGoodies (Swing/AWT, `java.desktop`
y APIs `com.apple.eawt` eliminadas), que no existen en Android: haría falta reducción R8 con reglas o reempaquetar. Licencia LGPL-3.0 (POM
de JitPack). `jdeps` no ve reflexión ni comportamiento en tiempo de ejecución: **no se declara compatible**.

**No verificado:** ejecución en ART/Android (ni de jFuzzyLogic ni de la reimplementación), `Double.toString` de ART, JavaScript/TypeScript
contra los vectores, y vectores de recomendaciones y del flujo completo de análisis.

## 10. Evaluación offline, etapa 2: app de verificación Android COMPILADA; **validación en Android aún pendiente** (Claude, 2026-11-04, esta PC)

Ruta B elegida por el desarrollador como candidata (React + Capacitor con núcleo Kotlin). Proyecto aislado `verificacion-android/` (ver su
README). Sin cambios en backend (JDK, wrapper, dependencias, configuración), producción, FCL ni pruebas existentes; sin variables globales;
no se instaló nada en el teléfono ni se arrancó el emulador ni `adb`; no se instalaron componentes del SDK.

- **Combinación aprobada y efectivamente usada** (comprobado): AGP **9.0.0** (`buildEnvironment`; AGP pide KGP `2.2.10 -> 2.3.21`), Kotlin Gradle
  Plugin **2.3.21** (`{strictly 2.3.21} -> 2.3.21`; además una comprobación en el script falla si es otra), Gradle **9.3.0** con JVM del daemon JBR
  **21.0.10** (`--version`), `kotlin-stdlib` **2.3.21** como única dependencia del APK (más `annotations` 13.0), bytecode **Java 17** (versión 61) y
  metadatos Kotlin `mv=[2,3,0]` (`javap`), compileSdk 36.1, Build Tools 36.0.0, minSdk 26 (provisional), applicationId `com.finsana.verificacion.vectores`.
- **Descargas:** Gradle 9.3.0 (validado por el wrapper con `distributionSha256Sum` `0d585f69…15e0e0`; el wrapper borra el zip tras descomprimirlo, así
  que no se recalculó por separado), AGP 9.0.0 y dependencias desde Google Maven y Maven Central. `gradle-wrapper.jar` generado con Gradle 9.8.2 en
  caché: SHA-256 `3b8a2577…8e98`, igual al publicado por Gradle.
- **Compilación:** `assembleDebug` BUILD SUCCESSFUL con `--warning-mode all`; único aviso: «SDK XML version 4» (SDK instalado por un Android Studio
  más nuevo que AGP 9.0). Primera compilación con un error propio detectado al inspeccionar el APK: `.MainActivity` se resolvía al paquete
  `com.finsana.verificacion.vectores`; corregido con el nombre completo y recompilado.
- **APK** (`verificacion-android/app/build/outputs/apk/debug/app-debug.apk`, fuera de Git): 1 775 071 B, SHA-256
  `daadde19ca32a84f5c5f6d7f408effc8b016dafb70e9399f1bbf01eec0a9885d`, firmado v2 con el certificado de depuración local. `aapt2`: sin permisos
  declarados, minSdk 26, targetSdk 36. `dexdump`: contiene los 19 archivos de dominio, `MotorDifusoReferencia`, la app y 3 anotaciones vacías. Los 9
  vectores y el FCL dentro del APK son **byte a byte iguales** a los originales; `construccion.json` sin rutas locales.
- **No verificado:** nada se ha ejecutado en Android. Pendiente: identificar el teléfono, instalar por USB, ejecutar y recuperar el informe.

**Cobertura del motor en la prueba Android** (análisis en JVM con un programa temporal fuera del proyecto, solo lectura de los vectores; no es
validación en Android). Las 516 028 evaluaciones del estudio = 16 179 casos guardados (12 + 12 167 + 4 000) + rejilla de 499 849 que solo produjo
estadísticas: **la rejilla no se repite en el teléfono**. Frontera HALF_UP a 2 decimales: el mínimo global (1.45e-6) está en los guardados
(aleatorio #1283). A 6 decimales: el mínimo global (2.6e-14) y los 6 casos a < 1e-12 están en los guardados; de los 73 a < 1e-9, 13 están en los
guardados y 60 solo en la rejilla. El único cambio de nivel de la variante de 1001 puntos está en los guardados: aleatorio #1618,
entradas 41.66 / 24.41 / 5.76, salud 79.99 BUENA (jFuzzyLogic) frente a 80.03 EXCELENTE (1001 puntos). Un motor de diagnóstico en Java
reprodujo en bits las 32 358 salidas guardadas antes de localizarlo.

**Teléfono identificado por `adb` (Claude, 2026-11-04 20:22; APK aún NO instalado):** un solo dispositivo USB, autorizado por el usuario
(estado `device`). Samsung SM-F946U1 (Galaxy Z Fold5, `q5q`), Android 16, API 36 (`sdk_full` 36.1), One UI 8.5, parche de seguridad
2026-09-05, ABI `arm64-v8a` (también `armeabi-v7a`), compilación `user`, módulo ART `com.google.android.art` 372042720, heap por app 512 MB,
111 GB libres en `/data`. El paquete `com.finsana.verificacion.vectores` no estaba instalado. Cumple minSdk 26 y targetSdk 36; el APK no tiene
código nativo. Hay 2 perfiles de usuario: `pm` sin `--user 0` falla con `SecurityException` para el usuario 150, así que la instalación debe
ir con `--user 0`. El servidor `adb` quedó en marcha (`127.0.0.1:5037`).

**Instalación y primera ejecución (Claude, 2026-11-04 20:37):** SHA-256 del APK recalculado antes de instalar: coincide (`daadde19…9885d`); un
solo dispositivo autorizado. `adb -d install --user 0` → `Success` (sin bloqueo de Samsung ni de Play Protect); `pm`: instalado solo comprobado en el
usuario 0, `DEBUGGABLE`, `LARGE_HEAP`, minSdk 26, targetSdk 36. `am start --user 0` → arranque en frío, 735 ms. Durante unos 2 min 40 s el proceso
siguió vivo y aún no había escrito el informe. **A las 20:39:47 el teléfono dejó de aparecer en `adb`** (`no devices found`); Windows sigue
viendo «SAMSUNG Mobile USB Composite Device» y «SAMSUNG Mobile USB Modem», pero sin interfaz ADB. No se reconectó ni se cambió nada.
**Sin informe recuperado: la verificación NO está aprobada ni rechazada.**

- **Reportado por el usuario (no comprobado por Claude):** en la pantalla del teléfono se ve «0 fallos» y «VEREDICTO: COINCIDE».
- **Comprobado por Claude, 20:47–20:51:** `adb` sigue sin ver el dispositivo (0 dispositivos durante 3 min de espera). Windows sigue mostrando el
  dispositivo compuesto y el módem de Samsung, sin interfaz ADB. No se reinstaló, no se relanzó la app, no se repitió ninguna prueba y no se cambió
  ningún ajuste. El informe sigue en el almacenamiento interno de la app, pendiente de recuperar.

**Informe recuperado y revisado (Claude, 2026-11-04 20:56–20:58).** Tras reconectar el usuario el cable, `adb` vio un solo dispositivo: el mismo
SM-F946U1, Android 16, API 36.1, usuario 0. Con `run-as` se copiaron **solo** `files/informe-verificacion.json` (7 740 B, SHA-256 `ef37dfed…c664a`) y
`files/informe-verificacion.txt` (984 B, `7a97ff2b…1c044`), con la misma huella en el teléfono y en la PC, a `verificacion-android/informes/` (fuera de
Git). No se reinstaló, no se relanzó la app, no se repitió la prueba y no se leyeron registros generales ni datos de otras apps.

- **Corresponde a esta ejecución:** el teléfono está en UTC−7 y la PC en UTC−6. Instalación a las 19:36:33 (teléfono, = 20:36:33 de la PC);
  informes escritos a las 19:40 (= 20:40 de la PC); app lanzada una sola vez, a las 20:37:03 de la PC; duración medida en el teléfono 182 942 ms.
  El JSON está completo y se interpreta entero. Registra AGP 9.0.0, KGP 2.3.21, Gradle 9.3.0 y las mismas huellas de las fuentes y los vectores que el APK.
- **Veredicto del informe: `COINCIDE`.** Control negativo **6/6** (cada inyección: base 0 fallos, alterada 1 fallo). Integridad **21/21** (SHA-256 de
  los 8 vectores del manifiesto, del FCL `d45f840a…`, del manifiesto, lista de archivos, recuentos y `VersionModelo`).
- **Comprobaciones, todas con 0 fallos**, y cada recuento igual al calculado de forma independiente a partir de los vectores (sin omisiones):
  membresía 58 613; motor-casos 208 (12 casos); motor-frontera 243 560 (12 167); motor-aleatorio 77 864 (4 000); puntajes 340 (68); indicadores
  2 873 (1 639); gasto de referencia 1 239 (314). **Total: 384 697.**
- **Casos delicados:** el más cercano a una frontera de 2 decimales (aleatorio #1283), los 6 a < 1e-12 a 6 decimales (incluidos frontera #3857 y
  #8081) y el cambio de nivel de la variante de 1001 puntos (aleatorio #1618) están en conjuntos con todas sus comprobaciones ejecutadas y 0
  fallos. Se deduce de esos recuentos: el informe no los enumera uno a uno.
- **Diferencias Android/referencia:** ninguna. Observación: `Double.toString` de Android igual al literal de JDK 25 en **32 426 de 32 426** valores.
- **Runtime:** Dalvik/ART `java.vm.version` 2.1.0, módulo ART 372042720, `arm64-v8a`; stdlib Kotlin cargada 2.3.21, compilador registrado 2.3.21.
- **Tiempo en el teléfono:** 182,9 s en total; las comparaciones suman unos 33,7 s (membresía 0,95 s, frontera 24,7 s, aleatorio 8,0 s). El resto, unos
  149 s, corresponde sobre todo a leer y analizar los JSON. La integridad no se cronometró por separado.
- **Alcance de la conclusión:** en **este** teléfono, con **este** APK (`daadde19…9885d`), el dominio y el motor de referencia en Kotlin reproducen exactamente
  los 16 179 casos del motor y el resto de los vectores v1. **No cubre** la rejilla de 499 849 puntos (no guardada), otros dispositivos u otras
  versiones de Android o ART, la persistencia, las transacciones, los bloqueos, la inyección de Spring (las anotaciones eran vacías) ni la app FinSana.
  La app de verificación sigue instalada; el servidor `adb` sigue en marcha.

## 11. Extracción del núcleo Kotlin, fase 1a (Claude, 2026-11-04, esta PC; sin commit)

Alcance aprobado: **solo** 5 archivos, sin cambiar su contenido ni sus paquetes. No se tocaron servicios, transacciones, inyección, seguridad,
pruebas, FCL, migraciones ni la configuración de la aplicación; no hay cambios de visibilidad ni rutas de acceso amigas.

- **Antes:** rama `chore/frontend-validado-laptop` en `01bed2d`, con cambios previos sin confirmar (`docker-compose.yml`, `docs/ESTADO.md`,
  y archivos nuevos en `backend/src/test/kotlin/com/finsana/referencia/`, `referencia/` y `verificacion-android/`), conservados.
- **Movidos con `git mv`** (renombres R100; SHA-256 idéntico antes y después) de `backend/src/main/kotlin/com/finsana/` a
  `nucleo/src/main/kotlin/com/finsana/`: `difuso/domain/ModeloDifuso.kt` (`822301bd…`), `difuso/domain/MotorDifusoService.kt` (`2994d24b…`),
  `finanzas/domain/ParametrosModelo.kt` (`72b423f4…`), `finanzas/domain/Movimiento.kt` (`afb00c61…`), `shared/domain/Excepciones.kt` (`5d27c7d5…`).
- **Nuevos:** `nucleo/settings.gradle.kts` (`rootProject.name = "finsana-nucleo"`) y `nucleo/build.gradle.kts` (`group = "com.finsana"`, versión
  `0.1.0-SNAPSHOT`, `kotlin("jvm")` 2.3.21, `jvmTarget` 17, `-Xjdk-release=17`, Java 17). **Modificados:** `backend/settings.gradle.kts`
  (`includeBuild("../nucleo")`) y `backend/build.gradle.kts` (`implementation("com.finsana:finsana-nucleo:0.1.0-SNAPSHOT")`).
- **Sustitución comprobada:** `com.finsana:finsana-nucleo:0.1.0-SNAPSHOT -> project ':nucleo'`; dependencias del núcleo: solo
  `kotlin-stdlib` 2.3.21 (y `annotations` 13.0).
- **`clean build` del backend con Docker:** línea base ANTES del cambio, 376 pruebas en 35 clases: 375 aprobadas, 1 omitida
  (el exportador, sin su variable), 0 fallidas, 0 errores. DESPUÉS: los mismos 376 casos con los mismos nombres; por clase, idéntico; 375 aprobadas,
  1 omitida, 0 fallidas, 0 errores. BUILD SUCCESSFUL.
- **Exportador** (hacia una carpeta temporal, sin sobrescribir `v1`): PASSED. Los 8 archivos del manifiesto y el propio `manifiesto.json` salieron con el
  **mismo SHA-256** que `v1`; `v1` sigue intacto.
- **Bytecode:** núcleo 33 clases, todas versión 61 (Java 17); backend 211 clases, versión 69 (Java 25), como antes. **Duplicados:** ninguna clase
  del núcleo en `backend/build/classes`; el JAR ejecutable lleva `BOOT-INF/lib/finsana-nucleo-0.1.0-SNAPSHOT.jar` y ninguna de esas clases en
  `BOOT-INF/classes`.
- **Sin cambios** (SHA-256 iguales a los previos): FCL `d45f840a…`, migraciones V1–V6, `application.yml` y `application-dev.yml`.
- **Pendientes:**
  - `verificacion-android/` sigue leyendo las rutas anteriores del backend y **no compila hasta adaptarlo**. El APK instalado
    (`daadde19…`) es de la estructura anterior y **no valida** esta.
  - El servidor de desarrollo arrancado antes (`127.0.0.1:8080`) sigue respondiendo, pero con las clases anteriores; no se reinició.
  - Fase 1b (`Patrimonio`, `Periodo`, `Calculo`, `Puertos`, `Analisis` y `OperacionesPatrimonio.kt`), bloqueada hasta revisar sus transacciones.
  - Sustituir las anotaciones transaccionales y el motor Kotlin de producción: sin empezar.

## 12. Caracterización transaccional del grupo de patrimonio, C1 y C2 (Claude, 2026-11-04, esta PC; sin commit)

Antes de la fase 1b, sobre el código ACTUAL (`OperacionesPatrimonio.kt` sin tocar). Solo pruebas nuevas; producción y pruebas existentes sin
cambios; sin dependencias nuevas; solo PostgreSQL desechable de Testcontainers.

- **Archivos nuevos:** `backend/src/test/kotlin/com/finsana/caracterizacion/SondaTransaccional.kt` (sonda que envuelve solo los puertos
  `DeudaRepositorio`, `ActivoRepositorio` y `PasivoRepositorio`) y `…/TransaccionesPatrimonioCaracterizacionTest.kt` (72 pruebas). El informe legible
  se escribe en `backend/build/caracterizacion/transacciones-patrimonio.md`, fuera de Git.
- **Cómo mide:**
  - La sonda no abre ni une transacciones y los servicios son los proxies reales. Antes de cada llamada se comprueba que la prueba no está
    dentro de una transacción, salvo en P1–P3, que la crean a propósito.
  - Transacción física = `pg_backend_pid()@transaction_timestamp()`, leído por la conexión ligada a la transacción. Desenlace con una
    `TransactionSynchronization` que solo observa.
  - "Confirmado" se lee desde otra conexión del pool con autocommit. En el fallo se separan tres estados: Hibernate pendiente (`Session.isDirty`),
    SQL enviado (visible en la propia transacción) y confirmado (visible desde otra conexión).
- **Resultados (ejecutados):** clase sola, 72/72 aprobadas. `clean build` completo con Docker: **448 pruebas en 36 clases, 447 aprobadas, 1 omitida
  (el exportador), 0 fallidas**. Las 35 clases anteriores, idénticas a la línea base de la §11.
- **Observado:**
  - **C1:** los 16 métodos, cada uno en una transacción física propia, con nombre `Clase.metodo`, que confirma. Lecturas: `readOnly` en Spring y
    `transaction_read_only = on` en PostgreSQL, sin xid. Escrituras: `off`, con xid y con el cambio visible desde otra conexión. Aislamiento: por
    defecto en Spring, `read committed` en PostgreSQL.
  - **C2:** en los 10 métodos de escritura, un fallo inyectado tras la escritura deja Hibernate sin pendientes, el SQL enviado y nada confirmado;
    termina en ROLLED_BACK y sin cambios. Una `IOException` (comprobada) **confirma** la transacción y se propaga sin envolver; un `Error` revierte.
  - **P1:** dentro de una transacción externa de escritura, los 16 se unen a ella (misma transacción física y mismo nombre). Su `readOnly`
    declarado no cambia la externa y no confirman por su cuenta.
  - **P3:** un fallo dentro de un método unido, aunque se capture, hace que la externa termine en `UnexpectedRollbackException` y se revierta.
  - **Reglas:** un único `JpaTransactionManager` con `globalRollbackOnParticipationFailure = true`, `rollbackOnCommitFailure = false`,
    `validateExistingTransaction = false`, sin timeout y sincronización `ALWAYS`. Atributos de los 16 métodos: `REQUIRED`, `DEFAULT`, sin timeout,
    `readOnly` según lo declarado, rollback ante `RuntimeException`/`Error` y no ante `IOException`. Ninguna configuración global lo modifica.
- **Hallazgo previo, NO corregido (H5, P2):** dentro de una transacción externa de solo lectura, `crear` y `eliminar` fallan
  (`JpaSystemException`: `cannot execute INSERT/DELETE in a read-only transaction`). En cambio, `DeudaService.editar`, `actualizarSaldo`,
  `ActivoService.editar`, `definirReservaEmergencia` y `PasivoService.editar` **terminan sin error y devuelven el objeto modificado, sin escribir
  nada**, y la externa confirma. Hoy ningún camino de producción llama así a estos métodos.
- **Pendiente:** fase 1b sin empezar. Ningún cambio en producción.

## 13. Fase 1b (grupo de patrimonio): completada y verificada dentro de su alcance (Claude, 2026-11-04; sin commit)

Historia de la fase: primero se detuvo por un bloqueo de compilación (ver abajo). El desarrollador aprobó una excepción de alcance solo para
`PeriodoApi.kt`, y después se completó la verificación (ver «Verificación final»).

- **Antes del cambio:** se añadieron a la caracterización 48 pruebas **RC** por comportamiento (16 métodos × `RuntimeException`, `IOException` y
  `Error`: desenlace, misma instancia propagada, cambio confirmado o no, nombre, `readOnly`, aislamiento y timeout dentro de la transacción).
  Se ejecutaron sobre el código ANTERIOR: **120/120 aprobadas** (72 + 48). El informe se guardó como referencia de "antes".
- **Aplicado (sin commit):**
  - `git mv` sin cambios de contenido (SHA-256 iguales antes y después) de `Patrimonio.kt`, `Periodo.kt`, `Calculo.kt`, `Puertos.kt` y
    `Analisis.kt` al núcleo.
  - `git mv` de `OperacionesPatrimonio.kt` y adaptación: sin Spring, constructor con `Transacciones`, los 16 cuerpos envueltos en
    `escritura`/`lectura` con el mismo nombre `Clase.metodo`.
  - Nuevos: `nucleo/…/shared/domain/Transacciones.kt`, `backend/…/shared/infrastructure/TransaccionesSpring.kt` y `TransaccionesConfig.kt`,
    y `backend/…/finanzas/infrastructure/ServiciosPatrimonioConfig.kt`.
  - Pruebas: `TransaccionesSpringTest` (nueva, diferencial frente a `TransactionInterceptor` de spring-tx 6.2.19) y `TransaccionesDirectas`
    (nueva, de ayuda). `OperacionesPatrimonioTest`: solo los 3 constructores. Caracterización: se sustituyeron la prueba R de atributos y la
    comprobación CGLIB.
- **Bloqueo:** `compileKotlin` del backend falla en `finanzas/api/PeriodoApi.kt:172`: «Smart cast to 'SuficienciaPeriodo.Insuficiente' is
  impossible, because 'suficiencia' is a public API property declared in different module». `ConsultaPeriodo` está ahora en el núcleo, y Kotlin
  no permite ese *smart cast* entre módulos. Corregirlo exige cambiar `PeriodoApi.kt`, fuera del alcance aprobado, así que **no se cambió**.
  Las pruebas no se compilaron ni ejecutaron con la nueva estructura. Ninguna prueba de esta fase está verificada.

### Verificación final de la fase 1b (tras aprobar la excepción de `PeriodoApi.kt`)

- **Excepción aplicada:** `PeriodoApi.kt` usa ahora `when (val s = suficiencia)` y `s.motivos`. Solo cambia la forma: sin casts forzados, sin `!!`,
  sin cambios de visibilidad, de DTO, del contrato HTTP ni de validaciones. Ningún otro bloqueo de compilación.
- **Compilación:** producción y pruebas compilan. Avisos: los dos de `SeguridadConfig.kt` ya existían en la línea base. El aviso previo de `!!`
  innecesario en `AnalisisServicioIntegrationTest:109` ya no aparece. Un aviso por constructor obsoleto en la prueba nueva se corrigió usando la
  sobrecarga vigente.
- **Adaptador:** `TransaccionesSpringTest` 23/23. Incluye 17 escenarios que comparan el registro de llamadas, la definición y el desenlace con
  el `TransactionInterceptor` real de spring-tx 6.2.19: retorno normal, `RuntimeException`, `Error`, `IOException`, fallo al iniciar, fallo en el
  commit y en el rollback con `TransactionSystemException`, `UnexpectedRollbackException`, otra `RuntimeException` o `Error`. Comprueba
  explícitamente: definición nueva por llamada, ningún segundo rollback tras un commit fallido, la misma instancia relanzada,
  `applicationException`/`originalException` = la original cuando el gestor lanza `TransactionSystemException`, y que el bloque no se ejecuta si
  falla el inicio.
- **Caracterización antes y después:** antes, sobre el código anterior, 120 pruebas; después, 104 (se quitaron las 16 de la prueba R de
  atributos, sustituida por RC). Las **103 observaciones de comportamiento** (C1 16, C2 12, P1 16, P2 10, P3 1, RC 48) son **idénticas** línea a
  línea, y la configuración del gestor (fila R) también. R ahora comprueba que los servicios no tienen proxy y que hay una sola implementación
  `TransaccionesSpring`.
- **`clean build` completo con Testcontainers:** **503 pruebas en 37 clases: 502 aprobadas, 1 omitida (el exportador), 0 fallidas, 0 errores.**
  Las 35 clases de la línea base de la §11, incluida `OperacionesPatrimonioTest`, dan los mismos resultados; las nuevas son la caracterización (104)
  y `TransaccionesSpringTest` (23).
- **Vectores:** exportador hacia una carpeta temporal, PASSED. Los 8 archivos del manifiesto y `manifiesto.json` con el mismo SHA-256 que `v1`;
  `v1` sigue intacto.
- **Núcleo:** 95 clases, todas versión 61. Ninguna referencia a `org/springframework`, `jakarta` ni `org/hibernate` en sus clases; `jdeps` solo
  muestra `java.base` y la stdlib de Kotlin. Ninguna clase ni fuente duplicada en el backend (154 clases, versión 69).
- **Alcance (Git):** 11 renombres R100 en el índice (los 5 de la fase 1a y los 6 de esta). Cambios en el árbol de trabajo: `OperacionesPatrimonio.kt`
  (adaptado), `PeriodoApi.kt` (excepción aprobada), los 3 constructores de `OperacionesPatrimonioTest`, `backend/{build,settings}.gradle.kts`
  (fase 1a) y la documentación. Nuevos: `Transacciones.kt`, `TransaccionesSpring.kt`, `TransaccionesConfig.kt`, `ServiciosPatrimonioConfig.kt` y las
  pruebas. Sin cambios en FCL (`d45f840a…`), migraciones ni `application*.yml`.
- **Diferencias conocidas del adaptador**, que no afectan a estos servicios: no expone `TransactionAspectSupport.currentTransactionStatus()` (sin uso
  en el proyecto) y no trata valores `Future`/Vavr devueltos (ningún servicio los devuelve). H5 se mantiene como limitación de Spring/Hibernate,
  documentada en el puerto como no contractual.
- **Pendiente:** G2 (`ResumenPeriodoService`, `GastoReferenciaService`), G3 (`PeriodoService`, `MovimientoService`) y G4 (`AnalisisService`)
  siguen con `@Transactional` en el backend. `IndicadorFinancieroService` y `GeneradorRecomendacionesPorReglas` siguen en el backend.
  `verificacion-android` sigue pendiente de adaptar y su APK no valida esta estructura. Motor Kotlin de producción: sin empezar. El servidor de
  desarrollo (`127.0.0.1:8080`) sigue con las clases anteriores: no se reinició.

### Cierre de la fase 1b: completada y verificada, aceptada por el desarrollador (2026-11-04)

- **Comportamiento conservado:** las **103 observaciones de comportamiento** de la caracterización (C1 16, C2 12, P1 16, P2 10, P3 1,
  RC 48) son idénticas antes (código con `@Transactional`) y después (puerto `Transacciones` + `TransaccionesSpring`).
- **Sustitución aprobada:** las 16 pruebas R que leían los atributos de `@Transactional` (mecanismo anterior) se sustituyeron por las 48 RC, que
  comprueban por comportamiento el desenlace, la misma instancia propagada, el nombre, `readOnly`, el aislamiento y el timeout de cada método
  con `RuntimeException`, `IOException` y `Error`. La comprobación CGLIB pasó a comprobar que no hay proxy y que hay una sola `TransaccionesSpring`.
- **Excepción de alcance aprobada:** `PeriodoApi.kt`, `when (val s = suficiencia)`, por el *smart cast* entre módulos. Sin cambios de contrato
  HTTP, DTO, validaciones ni comportamiento.
- **H5** (escritura unida a una transacción de solo lectura: INSERT/DELETE fallan; UPDATE de una entidad cargada se descarta sin error) se
  mantiene como **limitación del backend (Spring/Hibernate), no del contrato** del puerto. Android no debe copiarlo.
- **Pendientes:** G2 `ResumenPeriodoService` y `GastoReferenciaService`; G3 `PeriodoService` y `MovimientoService`; G4 `AnalisisService`;
  además `IndicadorFinancieroService` y `GeneradorRecomendacionesPorReglas` (sin transacciones, siguen en el backend). Motor Kotlin de producción
  sin empezar.
- **Limitaciones de la verificación:**
  - Los fallos en el commit real contra PostgreSQL no se caracterizaron; solo con el gestor falso de `TransaccionesSpringTest`.
  - La concurrencia no se caracterizó para este grupo, que no usa bloqueos.
  - `verificacion-android` no está adaptado a las rutas nuevas y su APK (`daadde19…`) no valida esta estructura.

## 14. Cierre definitivo de la fase 1b: commits, verificación aislada y fines de línea (Claude, 2026-11-04)

- **Commits** en la rama `chore/frontend-validado-laptop`, sin push, merge, tag ni rebase:
  1. `894dccb` `chore(infra)`: PostgreSQL de desarrollo solo en 127.0.0.1.
  2. `d9abb37` `test(referencia)`: vectores dorados v1 y exportador.
  3. `6757d36` `test(android)`: proyecto `verificacion-android` (18 archivos; sin `local.properties` ni artefactos).
  4. `1789e54` `refactor(nucleo)`: fases 1a y 1b.
  5. `e0ffbb9` `chore(repo)`: `.gitattributes` con `referencia/vectores-dorados/** -text` y `gradlew eol=lf`.
  6. `c4dd571` `chore(repo)`: `.gitattributes` con `backend/src/main/resources/fuzzy/*.fcl -text`.
- **Por qué `.gitattributes`:** el repositorio no tenía ese archivo y esta PC usa `core.autocrlf=true`. Lo guardado en Git estaba bien (LF; se
  comprobó en el índice antes del commit 2). Pero un worktree del commit 4, con la configuración normal de esta PC, sacó los 9 JSON y
  `finsana.fcl` con CRLF: ninguna huella coincidía con el manifiesto y el FCL daba `fbb6b1c7…` en vez de `d45f840a…`.
- **Verificación aislada del commit `c4dd571`** (worktree temporal fuera del repositorio, configuración normal de esta PC, sin tocar nada dentro,
  sin la base de uso):
  - Los 9 JSON de `v1` coinciden con el manifiesto y no tienen CR. `finsana.fcl` = `d45f840a…`, sin CR. Los `gradlew` con LF.
  - `clean build` con Testcontainers: **503 pruebas en 37 clases, 502 aprobadas, 1 omitida (el exportador), 0 fallidas, 0 errores**.
  - **Idéntico por clase** al `clean build` de la fase 1b (0 diferencias en 37 clases).
  - Worktree eliminado: `git worktree remove` dio de baja el registro, pero la carpeta no se borró por rutas largas de `build/`; se borró con
    `rd` usando la ruta literal. Repositorio principal limpio.
- **Limitación conocida:** el **commit 4 histórico** (`1789e54`), sacado por sí solo en una PC con `core.autocrlf=true`, sigue produciendo vectores
  y FCL con CRLF (huellas distintas). La protección empieza en los commits 5 y 6. El historial no se reescribió.
- **Flyway y fines de línea, comprobado; no hace falta regla:** se usa Flyway 11.7.2.
  - En sus fuentes, `ChecksumCalculator.calculate` (el que usa `SqlMigrationResolver` para las migraciones SQL) lee el recurso con
    `BufferedReader.readLine()`, que descarta el terminador de línea (`\n`, `\r\n` o `\r`). Solo calcula el CRC32 con los bytes UTF-8 del
    contenido de cada línea y quita el BOM de la primera. Su Javadoc dice: «The checksum is encoding and line-ending independent».
  - Se comprobó ejecutando ese `ChecksumCalculator` del JAR 11.7.2, con un programa temporal fuera del proyecto, sobre V1–V6 en versión LF,
    CRLF y CR: **misma checksum en los tres casos** para las 6 migraciones.
  - Por eso las migraciones no tienen regla en `.gitattributes`. Cualquier otro cambio de contenido (espacios, texto) sí cambia la checksum,
    y la regla de no editar migraciones aplicadas sigue igual.
- **Pendiente de migración al núcleo:** G2 (`ResumenPeriodoService`, `GastoReferenciaService`), G3 (`PeriodoService`, `MovimientoService`), G4
  (`AnalisisService`), `IndicadorFinancieroService` y `GeneradorRecomendacionesPorReglas`. También siguen pendientes la adaptación de
  `verificacion-android` y el motor Kotlin de producción.

## 15. Fase 2 (grupo G2: `ResumenPeriodoService` y `GastoReferenciaService`): implementada y verificada (Claude, 2026-11-04/05; commit pendiente de aprobación)

- **Caracterización previa** (sobre el código con `@Transactional`): nueva `TransaccionesConsultaPeriodoCaracterizacionTest` (15 pruebas) con la
  sonda `SondaConsultaPeriodo`, que envuelve `MovimientoRepositorio` y `PeriodoRepositorio` y reutiliza `SondaTransaccional.Observador`.
  **15/15 aprobadas**, coherentes con lo deducido. Cubre:
  - **G2-C1:** cada método solo abre su propia transacción de solo lectura: `read_only = on`, `read committed`, sin xid, termina en COMMITTED.
    Operaciones: `resumen` = `totales` y `buscar`; `calcular` = `estados` y 3 × `totales`.
  - **G2-P1 / G2-PR:** se unen a una transacción externa de escritura o de lectura, con el nombre y el modo de la externa, y no confirman por su
    cuenta.
  - **G2-A:** dentro de `AnalisisService.calcular` real, todo ocurre en una sola transacción física (`AnalisisService.calcular`, escritura).
    Secuencia: `buscar`, 4 × `obtenerOCrearBloqueado`, y después las lecturas de G2 (1 `estados` y 4 `totales`), con los bloqueos ya tomados; una
    sola confirmación.
  - **G2-RC:** `RuntimeException` y `Error` → ROLLED_BACK; `IOException` → COMMITTED; misma instancia propagada; nombre `Clase.metodo`,
    `readOnly`, aislamiento por defecto y sin timeout.
  - **G2-P3:** un fallo en un método unido deja la transacción externa rollback-only (`UnexpectedRollbackException`).
- **Cambios:**
  - `git mv` de `ResumenPeriodoService.kt` y `GastoReferenciaService.kt` al núcleo (SHA-256 iguales al mover). Adaptación: sin Spring,
    `transacciones: Transacciones` como último parámetro y el cuerpo completo en `transacciones.lectura("<Clase>.<método>")`.
  - En `GastoReferenciaService` los `return` anticipados pasan a `return@lectura`, con el mismo resultado y el mismo orden de lecturas.
    `MESES_HISTORIAL` sigue como `const` pública.
  - Nuevo: `backend/…/finanzas/infrastructure/ServiciosConsultaPeriodoConfig.kt` (beans `resumenPeriodoService` y `gastoReferenciaService`, mismos
    nombres y tipos).
  - Pruebas, solo constructores (aprobado): `ResumenPeriodoServiceTest`, `GastoReferenciaServiceTest` y `ExportadorVectoresDoradosTest` (este
    último con el `import` de `TransaccionesDirectas`).
  - Sin cambios en `AnalisisService`, `PeriodoApi`, G3, G4, FCL, migraciones ni `application*.yml`. Ningún *smart cast* entre módulos.
- **Verificación:**
  - Caracterización G2 después: **15/15**, informe **idéntico línea a línea** a la referencia previa.
  - Caracterización de patrimonio: **104/104**, las 104 filas idénticas a la referencia de la fase 1b.
  - `clean build` con Testcontainers: **518 pruebas en 38 clases: 517 aprobadas, 1 omitida (el exportador), 0 fallidas, 0 errores**. Las 37 clases
    de las 503 previas, idénticas; la única diferencia es la clase nueva (15).
  - Exportador hacia una carpeta temporal: los 9 archivos con la misma SHA-256 que `v1`; `v1` intacto.
  - Núcleo: 99 clases, todas versión 61, sin referencias a Spring, Jakarta ni Hibernate; sin clases ni fuentes duplicadas en el backend.
- **Pendiente:**
  - La verificación en un worktree aislado del commit final, después de que se apruebe el commit.
  - G3 (`PeriodoService`, `MovimientoService`), G4 (`AnalisisService`), `IndicadorFinancieroService` y `GeneradorRecomendacionesPorReglas`.
  - `verificacion-android`, que tampoco compilaría con el nuevo constructor de `GastoReferenciaService`, y el motor Kotlin de producción.

## 16. Fase 3 (grupo G3: `PeriodoService` y `MovimientoService`): implementada y verificada (Claude, 2026-11-05; commit pendiente de aprobación)

- **Caracterización previa** (sobre el código con `@Transactional`), nueva `TransaccionesPeriodoMovimientoCaracterizacionTest`:
  - Usa la sonda `SondaPeriodoMovimiento`, que envuelve `PeriodoRepositorio`, `SaldoPeriodoRepositorio`, `PosicionPatrimonialRepositorio`,
    `MovimientoRepositorio` y `DeudaRepositorio`. Reutiliza `SondaTransaccional.Observador` y registra además:
    - el mes de cada petición de bloqueo de cabecera;
    - un gancho tras cada operación de puerto;
    - las entradas de servicio en el gestor de transacciones. Para esto envuelve el `PlatformTransactionManager` con un delegado que solo anota.
  - Los bloqueos se sondean desde otra conexión con `SELECT … FOR UPDATE NOWAIT` (`55P03` = bloqueada).
  - **Primer intento: 121/122.** Falló G3-P2 en `reabrir` por una deducción mía equivocada (ver H7). Con la expectativa corregida y G3-K5
    añadida, ambas cosas aprobadas por el desarrollador: **124/124**, guardado como referencia.
- **Lo que fija (124 pruebas):**
  - **G3-C1 (14):** cada método solo usa una transacción física propia, con nombre `Clase.metodo`, `readOnly` según lo declarado, `read committed`
    y COMMITTED, y abre **una sola entrada** en el gestor. `PeriodoService.consultar` (4 lecturas) y `MovimientoService.consultar` no registran una
    segunda entrada de servicio. La sonda anota solo las entradas al gestor con nombre de servicio del dominio o de transacción externa de la prueba;
    no ve las de los repositorios de Spring Data, que se unen a la transacción en curso.
  - **G3-C2 (6):** un fallo tras la escritura real deja Hibernate sin pendientes y el SQL enviado sin confirmar, y revierte todo, también las
    cabeceras creadas en la llamada.
  - **G3-RC (42):** `RuntimeException`/`Error` revierten; `IOException` confirma. Se propaga la misma instancia, con el nombre, el `readOnly`, el
    aislamiento por defecto y sin timeout.
  - **G3-P1 (14) y G3-PR (8):** dentro de una transacción externa (de escritura, o de lectura para las 8 lecturas) se unen a ella y no
    confirman por su cuenta.
  - **G3-P2 (6):** dentro de una externa de solo lectura, las 6 escrituras fallan en PostgreSQL con `JpaSystemException`, se revierten y no
    confirman nada:
    - `cerrar`, `declararSaldos`, `crear`, `actualizar` y `eliminar` fallan en el `INSERT … ON CONFLICT` de `obtenerOCrearBloqueado`;
    - `reabrir` falla en el `SELECT … FOR NO KEY UPDATE` de `buscarBloqueado`.
  - **G3-P3 (14):** un fallo en un método unido deja la externa rollback-only (`UnexpectedRollbackException`).
  - **G3-K1 (8), en su propia transacción**, para `cerrar`, `reabrir`, `declararSaldos`, `crear`, `eliminar` y `actualizar` en el mismo mes, de
    octubre a septiembre y de septiembre a octubre:
    - en la escritura están bloqueadas **exactamente** las cabeceras esperadas, sobre agosto–octubre;
    - los meses se piden en orden ascendente, también de octubre a septiembre;
    - se liberan al confirmar.
  - **G3-K2 (8):** unida a una externa, el bloqueo sigue después de volver el método y se libera al confirmar la externa.
  - **G3-K5 (2), modo efectivo:** con la cabecera retenida, por `obtenerOCrearBloqueado` y por `buscarBloqueado`:
    - `FOR UPDATE`, `FOR NO KEY UPDATE` y `FOR SHARE` con `NOWAIT` son rechazados;
    - `FOR KEY SHARE` pasa;
    - tras confirmar, ninguno es rechazado.
  - **G3-K4 (1), dos `actualizar` cruzados simultáneos** (septiembre→octubre y octubre→septiembre):
    - T1 se detiene, con un `CountDownLatch`, tras bloquear septiembre;
    - T2 queda esperando el bloqueo de septiembre, sin haber pedido octubre. Se detecta consultando `pg_stat_activity` con un plazo máximo,
      sin pausas fijas;
    - al liberar T1, las dos confirman, sin interbloqueo y con el estado final esperado.
    - Se ejecutó 4 veces en total, todas aprobadas. Eso no prueba que nunca sea intermitente.
  - **G3-A (1):** dentro de `AnalisisService.calcular`, `evaluarSuficiencia` se une a su transacción, dentro de una sola transacción física. Los
    bloqueos se toman en orden: julio, agosto, septiembre y octubre.
- **Cambios:**
  - `git mv` de `PeriodoService.kt` y `MovimientoService.kt` al núcleo y adaptación:
    - sin Spring, con `transacciones: Transacciones` como último parámetro;
    - cada método público completo en `escritura`/`lectura`, con su nombre actual;
    - los `return` finales pasan a ser la expresión final;
    - `TAMANO_POR_DEFECTO`, `TAMANO_MAXIMO` y `FECHA_MINIMA` siguen públicos.
  - **Llamadas internas (opción a, aprobada):** los cuerpos de `evaluarSuficiencia` y `listar` pasan a funciones privadas sin transacción
    (`suficienciaDe`, `paginaDe`). `consultar` llama a la privada, como antes, cuando la auto-invocación no pasaba por el proxy. Los métodos
    públicos conservan su envoltura y su nombre.
  - Nuevo: `backend/…/finanzas/infrastructure/ServiciosPeriodoMovimientoConfig.kt` (beans `periodoService` y `movimientoService`, mismos nombres y
    tipos).
  - Pruebas, solo constructores (aprobado): `PeriodoServiceTest`, la función `servicio(...)` de `MovimientoServiceTest` y los dos de
    `OperacionesPatrimonioTest`.
  - Sin cambios en `PeriodoApi`, `MovimientoApi`, `AnalisisService`, `IntegracionBase`, FCL, migraciones ni `application*.yml`. Ningún *smart cast*
    entre módulos.
- **Verificación (ejecutada):**
  - Caracterización G3 después: **124/124**, informe **idéntico byte a byte** (SHA-256) a la referencia previa. Por tanto: los mismos bloqueos, el
    mismo orden, la misma duración, la misma participación y las mismas entradas en el gestor.
  - Caracterizaciones de G2 (15) y de patrimonio (104): idénticas byte a byte a sus referencias, tomadas sobre el código previo a esta fase.
  - `clean build` con Testcontainers: **642 pruebas en 39 clases: 641 aprobadas, 1 omitida (el exportador), 0 fallidas, 0 errores.** Las 38 clases
    previas tienen exactamente los mismos resultados que en la §15, incluidas `CicloPeriodoIntegrationTest` (10) y
    `AnalisisConcurrenciaIntegrationTest` (7). La única clase nueva es la caracterización G3 (124). Sus informes, también idénticos.
  - Exportador hacia una carpeta temporal: los 9 archivos con la misma SHA-256 que `v1` y su manifiesto. FCL `d45f840a…`.
  - Núcleo: 103 clases, todas versión 61; `jdeps` solo muestra `java.*` y `kotlin.*`, sin Spring, Jakarta ni Hibernate. Las 150 clases del
    backend no duplican ninguna del núcleo.
- **Hallazgos, documentados y NO corregidos:**
  - **H2, comprobado en el código; sin prueba de concurrencia:** las lecturas de una misma transacción no comparten instantánea (READ
    COMMITTED). Por ejemplo:
    - `PeriodoService.consultar` hace 4 consultas;
    - en `MovimientoService.consultar`, la página y los totales podrían no coincidir si otra transacción confirma entre medias.
    - Su KDoc («ambas lecturas ocurren en la misma transacción») es cierto, pero no implica la misma instantánea.
  - **H3, comprobado en el código:** algunas peticiones usan dos transacciones. `PeriodoController` llama a `cerrar` y luego a `consultar`, y a
    `reabrir` y luego a `consultar`. Entre las dos, otra petición puede cambiar los datos que se devuelven.
  - **H6, deducido; sin prueba:** `actualizar` y `eliminar` leen el movimiento antes de bloquear la cabecera de su mes, y `crear` y
    `actualizar` comprueban la deuda antes de bloquear. Dos ediciones simultáneas del mismo movimiento podrían validar el mes de origen con un
    dato ya cambiado por la otra.
  - **H7, comprobado en G3-P2 y G3-K5:** la cabecera se bloquea con **`FOR NO KEY UPDATE`**, no con `FOR UPDATE`. Es lo que genera Hibernate
    en PostgreSQL para `PESSIMISTIC_WRITE`.
    - Choca con `FOR NO KEY UPDATE`, `FOR UPDATE` y `FOR SHARE`.
    - No choca con `FOR KEY SHARE`, el modo que toman las comprobaciones de clave foránea. Por ejemplo, un INSERT en `saldo_periodo`
      que apunte a la cabecera.
    - Hoy toda escritura de G3 y G4 pasa antes por el bloqueo de la cabecera, así que se serializan entre sí. La garantía práctica depende de
      esa disciplina, no del modo de bloqueo.
- **Pendiente:**
  - Verificación en un worktree aislado del commit, cuando se apruebe.
  - G4 (`AnalisisService`), `IndicadorFinancieroService` y `GeneradorRecomendacionesPorReglas`.
  - `verificacion-android`, sin adaptar.
  - El motor Kotlin de producción.
  - El servidor de desarrollo (`127.0.0.1:8080`) sigue con las clases anteriores: no se reinició.

## 17. Fase 4 (G4 `AnalisisService`, `IndicadorFinancieroService`, `GeneradorRecomendacionesPorReglas`): implementada y verificada (Claude, 2026-11-05, ejecución autónoma; commit `85b7e40`, publicado)

Orden: se inspeccionaron las dependencias antes de mover nada. `AnalisisService` usa los otros dos (por constructor, y el generador por su puerto
`GeneradorRecomendaciones`), así que se extrajeron primero **B** (indicadores), luego **C** (recomendaciones) y al final **A** (análisis), verificando
cada bloque antes de pasar al siguiente. Solo PostgreSQL desechable de Testcontainers; no se usó la base de uso ni el PostgreSQL de desarrollo.

- **Línea base** (HEAD `8662989`, árbol sin cambios de código): `clean build` = 642 pruebas en 39 clases, 641 aprobadas, 1 omitida (el exportador),
  0 fallidas; **idéntico clase por clase** a la verificación aislada de G3. Informes de caracterización de G3, G2 y patrimonio idénticos byte a byte.
- **Caracterización previa** (sobre el código con `@Transactional`/`@Service`/`@Component`, antes de mover nada):
  - `TransaccionesAnalisisCaracterizacionTest` (34) con `SondaAnalisis` (envuelve solo `AnalisisRepositorio`) y la sonda de G3 (puertos de periodos,
    saldos y movimientos, meses bloqueados y entradas en el gestor). Cubre:
    - **G4-C1 (3):** `calcular` ocurre en UNA sola transacción física. Las **entradas lógicas** al gestor de los servicios participantes son cuatro,
      no una: la de `calcular` abre la transacción y las otras tres se unen a ella (no abren otra). La sonda solo registra entradas de servicios del
      dominio y de transacciones externas de la prueba, no las de los repositorios. Lo observado = `calcular(nueva, rw)`,
      `PeriodoService.evaluarSuficiencia(unida, ro)`, `ResumenPeriodoService.resumen(unida, ro)`, `GastoReferenciaService.calcular(unida, ro)`.
      `obtener` y `listar`: una entrada de solo lectura cada una, sin bloqueos.
    - **G4-C2 (3):** un fallo tras guardar (con y sin cabeceras anteriores) o un fallo del motor revierte todo: ni análisis, ni recomendaciones,
      ni las cabeceras creadas en la ventana. Hibernate sin pendientes y otra conexión no ve nada antes del rollback.
    - **G4-RC (9), G4-P1 (3), G4-PR (2), G4-P3 (3):** `RuntimeException`/`Error` revierten, `IOException` confirma, misma instancia, nombre,
      `readOnly`, aislamiento por defecto y sin timeout; unión a una externa de escritura/lectura; rollback-only.
    - **G4-P2 (1):** `calcular` dentro de una externa de solo lectura falla en el `INSERT … ON CONFLICT` de `obtenerOCrearBloqueado`, se revierte
      y no confirma nada.
    - **G4-K1 (2) y G4-K2 (1):** `calcular` pide julio, agosto, septiembre y octubre **en ese orden**. Con historial, las cuatro cabeceras están
      bloqueadas al guardar; sin cabeceras anteriores, las tres creadas no son visibles para otra conexión (aún no confirmadas) y octubre está
      bloqueada. Junio, fuera de la ventana, no se toca. Todo se libera al confirmar su transacción (K1) o la externa (K2).
    - **G4-R (5):** el análisis y las recomendaciones guardados coinciden con lo devuelto, y `obtener` devuelve las mismas recomendaciones en el mismo
      orden (5 escenarios: válido, estimado sin historial, excedente negativo, reserva cero, carga elevada). **G4-O (1):** otro usuario no obtiene ni
      lista; su `calcular` da `ANALISIS_PERIODO_ABIERTO` sin crear ni bloquear cabeceras y sin tocar los datos del propietario. **G4-B (1):** nombres
      de bean y tipos.
  - `RecomendacionesCaracterizacionTest` (1): rejilla de **14 400 combinaciones** alrededor de cada umbral, con la SHA-256 del texto completo de cada
    resultado; huella global `a38a211a48c9c3c885ae4a6077d126edf01d8dff7f2bc775eee01bdc59881c01`.
  - **Registro de intentos:** intento 1, 34 + 1 pruebas con 8 fallos, todos en `obtener` y `listar` de G4-P3/G4-RC. Causa: un defecto de **mi
    arnés** (en un `@TestFactory`, `@BeforeEach` corre una vez por fábrica, no por prueba dinámica, y el fallo inyectado en `calcular` seguía
    activo). Se corrigió el arnés con `nuevoUsuarioLimpio()`, sin cambiar producción ni aserciones. Intento 2: 35/35. Todas las expectativas
    deducidas coincidieron; no hubo hallazgos nuevos.
- **Bloque B** (`IndicadorFinancieroService`): `git mv` sin cambios de contenido (SHA-256 iguales), se quitó `@Service`, y el bean pasó a
  `ServiciosAnalisisConfig` (`indicadorFinancieroService`). Pruebas del servicio, de análisis y de ciclo: sin fallos; las dos caracterizaciones
  nuevas, idénticas. Exportador: 9 archivos con las huellas de `v1`.
- **Bloque C** (`GeneradorRecomendacionesPorReglas`): `git mv` sin cambios de contenido, se quitó `@Component`; bean `generadorRecomendacionesPorReglas`
  (tipo concreto, como antes). 104 pruebas en 7 clases sin fallos; caracterizaciones idénticas.
- **Bloque A** (`AnalisisService`): `git mv` y adaptación: sin Spring, `transacciones: Transacciones` como último parámetro, `calcular` en
  `escritura`, `obtener` y `listar` en `lectura`, con los nombres `AnalisisService.<método>` de siempre; los `return` finales pasan a ser la
  expresión final y `TAMANO_*` siguen públicos. Bean `analisisService` en `ServiciosAnalisisConfig`. No hay auto-invocaciones entre métodos
  públicos, así que no hizo falta extraer funciones privadas. El KDoc decía `FOR UPDATE`: se corrigió a `FOR NO KEY UPDATE` (H7). Sin *smart casts*
  entre módulos. Pruebas, solo el constructor de `AnalisisServiceTest`.
- **Verificación final:**
  - `clean build` con Testcontainers: **677 pruebas en 41 clases: 676 aprobadas, 1 omitida (el exportador), 0 fallidas, 0 errores**. Las 39 clases de la
    línea base tienen **exactamente** los mismos resultados; las únicas diferencias son las 2 clases nuevas: `TransaccionesAnalisisCaracterizacionTest`
    (34) y `RecomendacionesCaracterizacionTest` (1), es decir, +35.
  - Los 5 informes de caracterización (G4, rejilla, G3, G2, patrimonio) son idénticos byte a byte a sus referencias; `AnalisisConcurrenciaIntegrationTest`
    (7) y `CicloPeriodoIntegrationTest` (10) igual que antes.
  - Exportador hacia una carpeta temporal: los 9 archivos con la misma SHA-256 que `v1` y su manifiesto; FCL `d45f840a…` sin cambios.
  - Núcleo: 110 clases, todas versión 61, sin referencias a Spring, Jakarta ni Hibernate. Ninguna clase ni fuente con la misma ruta en núcleo y
    backend. En el backend ya no queda ningún `@Transactional` ni `@Service`/`@Component` en el dominio; solo `TransaccionesSpring` usa la API de
    transacciones de Spring.
  - Registro de intentos del `clean build`: el primero falló con 12 pruebas, todas de la caracterización de G3 (`initializationError`), por
    `FATAL: sorry, too many clients already (53300)` al crear su contexto de Spring. No fue una regresión: la clase nueva añadía un contexto más (con
    su pool) al mismo PostgreSQL desechable. Se añadió `@DirtiesContext(AFTER_CLASS)` **solo** a `TransaccionesAnalisisCaracterizacionTest`, sin tocar
    aserciones ni referencias. El segundo intento lo interrumpió el usuario. El tercero pasó.
- **Limitaciones y observaciones (no corregidas):**
  - La suite de integración queda cerca del límite de conexiones del PostgreSQL desechable: cada configuración distinta de `@Import` crea un contexto
    con su pool. Sin `@DirtiesContext` en la clase nueva, el build fallaba. Otro contexto nuevo en el futuro podría reabrir el problema. No se midió
    el límite exacto ni se cambió la configuración del contenedor ni del pool.
  - H2, H3, H5, H6 y H7 siguen como se documentaron; no se corrigieron. G4-K1 observa, no garantiza, que no hay interbloqueos.
  - `verificacion-android` no se adaptó (su `Verificador` construye `IndicadorFinancieroService()` y `GastoReferenciaService`): sigue sin validar la
    estructura nueva.
- **Pendiente:**
  - Verificación en un worktree aislado del commit, cuando se apruebe.
  - Adaptar `verificacion-android` (hecho después: ver §18) y el motor Kotlin de producción.
  - El servidor de desarrollo (`127.0.0.1:8080`) sigue con las clases anteriores: no se reinició.

## 18. `verificacion-android` adaptada al núcleo actual (Claude, 2026-11-05; commit `82f1825`, local, no publicado)

Separado en tres planos: **compilación y análisis estático**, **ejecución en Android (un emulador)** y **persistencia (fuera de alcance, no
validada)**. No se tocó el teléfono físico, el backend, el frontend, `nucleo/` (fuentes), los vectores v1, el FCL ni los permisos de Claude.

- **Qué estaba desactualizado:** la tarea copiaba `backend/…/{finanzas,difuso,shared}/domain/*.kt`, que ya no tienen el dominio (solo queda
  `UsuarioActual.kt`); `GastoReferenciaService` pedía un tercer parámetro (`Transacciones`); las anotaciones vacías de Spring sobraban; el README
  hablaba de «19 archivos del backend». El APK `daadde19…` y su informe del teléfono **no validan** la estructura nueva.
- **Decisiones aprobadas:** opción A (consumir `com.finsana:finsana-nucleo:0.1.0-SNAPSHOT` con `includeBuild("../nucleo")`, sin copiar el
  dominio); `TransaccionesRegistradora`; 314 comprobaciones del puerto aparte de v1; v2, rejilla de recomendaciones y secuencias G2/G3/G4 fuera
  de esta etapa.
- **Cambios:** `settings.gradle.kts` (`includeBuild`), `app/build.gradle.kts` (dependencia, tarea sin dominio y con trazabilidad del núcleo,
  `versionCode` 2, `versionName` `2-vectores-v1-nucleo`), `Verificador.kt` (constructor y sección del puerto), `InformeTexto.kt`, nuevo
  `TransaccionesRegistradora.kt`, eliminadas `AnotacionesVacias.kt` y `Transactional.kt`, `README.md` y las referencias de `CLAUDE.md`. Sin
  cambios en `applicationId`, manifest, `MainActivity`, wrapper ni otras dependencias; las comparaciones, casos y controles de v1 quedan intactos.
- **`TransaccionesRegistradora`:** ejecuta el bloque y registra operación, modo y anidamiento; deja pasar las excepciones. **Uso del puerto
  Transacciones; no valida atomicidad ni persistencia**: no simula confirmación, rollback, rollback-only, aislamiento ni bloqueos. Un adaptador
  real para Android (p. ej. SQLite) es otra fase, con sus propias pruebas en dispositivo; SQLite no tiene bloqueo por fila, así que el protocolo
  de bloqueo del backend no se traslada tal cual.

### Compilación y análisis estático (no es ejecución)

- **`assembleDebug`:** BUILD SUCCESSFUL. Primer intento fallido por un error de **mi script** (`java.util.zip.ZipFile` no se resolvía como
  `java.…` dentro del DSL de Gradle, donde `java` es una extensión); se importó `ZipFile` y el segundo intento compiló. Sin cambiar versiones.
- **Trazabilidad del núcleo:** referencia capturada **antes** de compilar la app, a partir del `nucleo/build/libs` del backend (construido con
  Gradle 9.8.2 y JDK 25): JAR de 199 027 B, SHA-256 `51700b6ede520944c3287b74e07e01496a06e02f4dc3dada9eccbbbc6ffe2428`, 110 clases. Luego la
  app **reconstruyó** el núcleo (`:nucleo:compileKotlin` y `:nucleo:jar` se ejecutaron, no estaban al día) con Gradle 9.3.0 y JBR 21. El JAR
  resultante, que es el que registra `construccion.json` (`includeBuild ../nucleo`, ruta relativa `nucleo/build/libs/…`), tiene el **mismo
  SHA-256** y las 110 clases con el mismo hash que la referencia. Los JAR son reproducibles (entradas con fecha 1980-02-01). Es identidad de este
  JAR en esta PC con estas herramientas; no se generaliza a otras versiones de Gradle o JDK.
- **APK nuevo** (`app/build/outputs/apk/debug/app-debug.apk`, fuera de Git): 1 791 220 B, SHA-256
  `a8dc3e016e9c6c45c0cb6a096d44148f935e9902051d16a9b5b9b5f52ae7997d`; `versionCode` 2. El anterior (`daadde19ca32a84f5c5f6d7f408effc8b016dafb70e9399f1bbf01eec0a9885d`)
  se conservó aparte. `aapt2`: **0 permisos**, minSdk 26, targetSdk 36, depurable, actividad `com.finsana.verificacion.MainActivity`.
- **Contenido:** 8 `classes*.dex` con 1 327 clases: 60 de la app, 12 del motor de referencia y 148 del núcleo (las 110 del JAR, todas presentes, más
  38 clases sintéticas de D8 `$$ExternalSyntheticLambda`). **0** clases de `org.springframework`, `jakarta` ni `org.hibernate`. Los 9 vectores v1 y el
  FCL empaquetados son **byte a byte** los originales (FCL `d45f840a…`). `construccion.json` no contiene rutas locales. La tarea solo copia
  `MotorDifusoReferencia.kt`; ninguna fuente del núcleo ni anotación de Spring queda en la app.
- **`lintDebug`:** 0 errores y 8 avisos (Gradle 9.3.0 con 9.8.2 disponible, `allowBackup`, falta de icono y 5 de textos fijos en `MainActivity`);
  **ninguno de compatibilidad de API**. Importante: lint solo analiza las fuentes de la app, **no el JAR del núcleo**.
- **minSdk 26, análisis estático adicional del núcleo** (script temporal fuera del proyecto, `javap` + `api-versions.xml` de android-36.1): las **94**
  referencias distintas a `java.*` de las 110 clases existen en la API 26 o antes (máximo requerido: 26, por `java.time`). No cubre la stdlib de
  Kotlin (va empaquetada) ni sustituye a ejecutar en un dispositivo con API 26. **minSdk 26 sigue siendo provisional y no está validado por ejecución.**

### Ejecución en Android: un emulador (NO el teléfono físico)

- **Dispositivo:** AVD `Pixel_9` ya existente (no se cambió su configuración ni se descargó nada): `Google sdk_gphone16k_x86_64`, **Android 17, API 37**,
  x86_64 (QEMU, WHPX), imagen Google APIs Play Store con páginas de 16 KB. Arrancado sin ventana y con `-no-snapshot-save`; instalado el APK solo en
  `emulator-5554`. Tras la prueba se desinstaló la app del emulador y se cerró; el teléfono físico no estaba conectado.
- **Resultado:** `VEREDICTO: COINCIDE`. Control negativo **6/6**; integridad **21/21**; vectores v1: **384 697** comprobaciones, **0 fallos**, con los
  mismos recuentos por sección que el informe del teléfono (membresía 58 613, motor-casos 208, motor-frontera 243 560, motor-aleatorio 77 864,
  puntajes 340, indicadores 2 873, gasto de referencia 1 239). `Double.toString` de Android igual al literal de JDK 25 en 32 426 de 32 426. Tiempo
  total 112 285 ms (el teléfono tardó 182 942 ms).
- **Puerto Transacciones (aparte de v1):** **314** comprobaciones, **0 fallos**, veredicto propio `COINCIDE`. Cada llamada a
  `GastoReferenciaService.calcular` registró una sola entrada `lectura`, nueva y no anidada, con el nombre `…GastoReferenciaService.calcular`.
  **Uso del puerto Transacciones; no valida atomicidad ni persistencia.** Esta sección no tiene control negativo propio.
- **Informes** (nuevos, en `verificacion-android/informes/`, fuera de Git): `emulador-api37-nucleo-informe-verificacion.json` (24 716 B, SHA-256
  `d8c52e819aa15f8886d709808450c0c92c61f92b433cf3b2eceed5f986200318`) y `….txt` (1 144 B, `653630b1e724a9b2d4a41c8cac9bb858d7289b026c541b01cd84a0346adfce32`),
  con la misma huella en el emulador y en la PC. Los informes anteriores del teléfono, **sin cambios** (comparados por huella). Se leyeron solo esos
  dos archivos de la app con `run-as`; no se leyeron registros generales.
- **Alcance de la conclusión:** en **este emulador (API 37, x86_64)**, con **este APK**, el núcleo consumido como artefacto y el motor de referencia
  reproducen exactamente los vectores v1. Es evidencia adicional; no sustituye a una ejecución en el teléfono con este APK (pendiente, con
  aprobación aparte) y no valida otras versiones de Android desde minSdk 26, ni la rejilla de 499 849 puntos no guardada, ni la persistencia.

### Pendiente y limitaciones

- Instalar y ejecutar este APK en el teléfono (aprobación aparte; solo `--user 0`, sin tocar el segundo perfil ni ajustes).
- Adaptador real de persistencia/transacciones para Android y sus pruebas; el motor Kotlin de producción; vectores v2, rejilla de
  recomendaciones y secuencias G2/G3/G4 en Android (etapa 2 aparte).
- El puerto se comprueba solo en `GastoReferenciaService.calcular`; los demás servicios del núcleo no se ejecutan en Android en esta etapa.
- La app tarda unos 2 min por la lectura y análisis de los JSON; no se optimizó.
- Avisos de lint sin tratar. El servidor de desarrollo (`127.0.0.1:8080`) no se reinició.

### Verificación aislada del commit `82f1825` y reproducibilidad de las huellas de fuentes (Claude, 2026-11-05)

- **Commit:** `82f1825893ebe8e7d0f2f6287a8480bd7268e70e` (resultado del `amend` de `7de4620`, que había quedado incompleto por un `git add` fallido que no
  vigilé; nunca se publicó). Verificado en un worktree temporal fuera del repositorio, con `core.autocrlf=true` y un `local.properties` no versionado.
- **Compilación y análisis estático (worktree):** `assembleDebug` correcto (reconstruyó el núcleo); `lintDebug` 0 errores y 7 avisos (ya no apareció
  `AndroidGradlePluginVersion`, un aviso que depende de datos de versiones en caché; sin causa demostrada ni relación con el contenido). Consumo por
  `includeBuild`; sin `org/springframework`; la única fuente copiada es `MotorDifusoReferencia.kt`. JAR resuelto `nucleo/build/libs/…`, SHA-256
  `51700b6ede520944c3287b74e07e01496a06e02f4dc3dada9eccbbbc6ffe2428`, **idéntico** a la referencia del backend y con las 110 clases iguales. APK
  `95b2be36f74c475b15a93db01147d0549227471debf586c40f94aaeda8d666c3` (1 791 228 B): 0 permisos, minSdk 26, targetSdk 36, `versionCode` 2; 1 327 clases en los
  dex (110 del núcleo, ninguna de Spring/Jakarta/Hibernate); 9 de 9 vectores y el FCL (`d45f840a…`) iguales a los originales del commit.
- **Ejecución en el emulador `Pixel_9` (Android 17, API 37, x86_64; no el teléfono):** `COINCIDE`; control negativo 6/6; integridad 21/21; vectores v1
  384 697 comprobaciones, 0 fallos, con los mismos recuentos por sección que las ejecuciones anteriores; puerto Transacciones 314 comprobaciones, 0
  fallos, aparte. Informes nuevos (fuera de Git, sin pisar los anteriores): `emulador-api37-commit82f1825-informe-verificacion.json`
  (24 711 B, SHA-256 `fecdd0bd096e5b2521bc6fed78055eb07c60fd50efa481a8f6a5f620c41a76af`) y `.txt` (1 143 B, `7f517a0e68c015662ddd0f9ef8e323e86eed7dd293b50d900acf4c1dc288d198`).
  Emulador cerrado, app desinstalada y worktree eliminado; 0 cambios en archivos versionados.
- **Diferencia con el APK anterior (`a8dc3e01…`), explicada:** de las 30 entradas, solo `assets/construccion.json` cambió; dex, vectores, FCL, manifest y recursos
  son idénticos. Cambiaron los SHA-256 de las **fuentes** `.kt` (las 19 de `nucleo/src/main` y `MotorDifusoReferencia.kt`), no los de las clases ni del JAR.
  Causa: Git guarda esas fuentes con LF y, con `core.autocrlf=true`, un checkout las deja con CRLF; mi árbol principal las tenía con LF. Los bytes
  ejecutables no cambian, pero la huella de las fuentes registrada dependía de cómo se extrajo el commit.
- **Corrección de reproducibilidad (solo atributos de Git):** `.gitattributes` añade `nucleo/src/main/**/*.kt text eol=lf` y
  `backend/src/test/kotlin/com/finsana/referencia/MotorDifusoReferencia.kt text eol=lf`. No cambia el cálculo de hashes (siguen siendo sobre los bytes
  reales, sin normalizar en código), no renormaliza el repositorio y no toca producción, vectores ni FCL. Comprobado: los 20 blobs de `HEAD` ya
  estaban en LF y `git hash-object --path` da el mismo blob para los 20 (la regla no cambia ninguno); en un checkout temporal con `core.autocrlf=true`,
  **sin** la regla las 20 fuentes salen con CRLF y 0 coinciden con las huellas registradas, y **con** la regla las 20 salen con LF y las 20 coinciden.
  No se reconstruyó el APK ni se volvió a ejecutar el emulador, porque solo cambian atributos y documentación y las fuentes conservan sus bytes; la regla
  afecta a checkouts nuevos (una copia de trabajo que ya tenga CRLF lo conserva hasta que se vuelva a extraer).
- **Los 9 JSON de `v1` incluyen el manifiesto**, según el código: la tarea copia todos los `*.json` de la carpeta (9, con `manifiesto.json`), y el manifiesto
  enumera los **otros 8** (el recuento de «8 de 8» se refiere a ellos). La app compara cada uno de esos 8 con el manifiesto, y el propio
  `manifiesto.json` con la huella que `construccion.json` registró al compilar; además exige que «archivos empaquetados = manifiesto + manifiesto.json».
- **Pendiente real:** ejecutar este APK en el teléfono físico (aprobación aparte); minSdk 26 sin validar por ejecución; adaptador de persistencia y motor de
  producción; v2/rejilla/secuencias en Android. (`82f1825` y `8f7c552` se publicaron después: la rama quedó sincronizada en `8f7c552`.)

## 19. App personal FinSana para Android (Claude, 2026-11-05; en curso, por bloques)

Objetivo: una app instalable de uso personal, sin servidor y sin permiso de internet, que reutiliza el frontend React y ejecuta el núcleo Kotlin con
SQLite local. Vía aprobada: la WebView carga el `dist` del frontend desde `assets/`; `api()` envía cada petición por un puente nativo a un router local
que llama a los servicios del núcleo. Un único usuario local (apertura directa; el bloqueo de pantalla del teléfono es la protección). No se toca el
backend ni la autenticación de la versión web.

### Bloque 0: motor Kotlin de producción (hecho)

- **Antes:** el motor de producción era jFuzzyLogic (`JFuzzyMotorDifusoAdapter`, solo backend); el de referencia (`MotorDifusoReferencia`) vivía en las
  pruebas, era `internal` y solo servía de oráculo de estudio.
- **Ahora:** `nucleo/…/difuso/domain/MotorDifusoKotlin.kt` implementa `MotorDifusoService` sin jFuzzyLogic: recorte de entradas, huella SHA-256 de los bytes
  del FCL, traza de reglas (grado > 0, orden por bloque y número) y `MotorDifusoException` ante FCL inválido, bloque sin activación o valor no finito,
  igual que el adaptador. El backend sigue usando jFuzzyLogic. `MotorDifusoReferencia` queda en las pruebas, intacto.
- **Evidencia (no depende de la referencia):** `MotorDifusoKotlinTest` (6/6, backend, sin Spring ni Docker): igualdad de **bits** con los 16 179 casos de
  los vectores v1 (generados con jFuzzyLogic) y con **jFuzzyLogic en vivo** sobre 41 412 entradas de rejilla (con fronteras y valores fuera de rango) y 40 000
  pseudoaleatorias con semilla fija (resultado igual, o fallo en ambos); huella `d45f840a…` igual a la del manifiesto y a la de jFuzzyLogic.
- **En Android:** la verificadora ahora ejecuta `MotorDifusoKotlin` (ya no copia ninguna fuente) con las mismas comparaciones de v1: emulador Pixel_9, API 37,
  x86_64, `COINCIDE`, control negativo 6/6, integridad 21/21, v1 384 697 comprobaciones y 0 fallos, puerto 314/0. Informes (fuera de Git, sin pisar los
  anteriores): `emulador-api37-motor-produccion-informe-verificacion.json` (SHA-256 `8302a37b83113337859093c2f5f61af32e6561a3a9c1e9ea91a648c6099e8278`) y `.txt`.
  **Incidencia:** una primera ejecución del mismo APK no produjo informe en 8 min y no pude diagnosticarla porque desinstalé antes de leer el registro de la
  app; la repetición, con el mismo APK, terminó en ~62 s. Causa no determinada.
- **Backend:** `clean build` 683 pruebas, 682 aprobadas, 1 omitida, 0 fallidas; las 41 clases anteriores iguales y la única nueva es `MotorDifusoKotlinTest` (+6).

### Bloque 1: carcasa Android, transporte nativo y usuario local (hecho)

- **Proyecto `android/`** (`applicationId` `com.finsana.app`, wrapper y combinación de herramientas de `verificacion-android`: AGP 9.0.0, Gradle 9.3.0, Kotlin
  2.3.21, minSdk 26, targetSdk 36). Consume el núcleo con `includeBuild("../nucleo")`. **Sin permisos** (0, comprobado con `aapt2`), `allowBackup` apagado y sin
  copias en la nube. Compilar: `android\compilar.ps1 assembleDebug` (construye el frontend, lo copia a `assets/www` y lanza Gradle; `-SinFrontend` lo omite).
- **Dependencias:** además del núcleo, **`androidx.webkit:webkit:1.17.1`** (aprobada): `WebViewAssetLoader` y `addWebMessageListener`; estable, exige compileSdk 33 y
  AGP 7.2 (comprobado en los metadatos del AAR; las 1.15 a 1.18 tienen los mismos requisitos). Para pruebas, `junit:junit:4.13.2` (ejecutor por defecto de AGP).
- **Cómo se conectan interfaz y servicios:** la WebView carga el frontend desde `assets/www` en `https://appassets.androidplatform.net` (sin `file://`, sin servidor). El
  frontend envía cada petición de `api()` por `window.finsanaNativo.postMessage` (solo para ese origen); el nativo la valida (`ValidadorSolicitud`), la ejecuta en el
  hilo de datos único y responde por el mismo canal (`ProcesadorPuente`; el cuerpo viaja como texto JSON escapado, sin `evaluateJavascript`). Todo mensaje recibe una
  respuesta; en el frontend un temporizador de 20 s rechaza lo que no responda. Transporte (`transporte/`), router y reglas (`api/`) y datos están separados.
- **Seguridad de la vista:** origen único; el listener vuelve a comprobar origen y marco principal; navegación y recursos de otros orígenes bloqueados (403);
  respuestas locales con CSP estricta (`connect-src 'self'`, sin scripts externos); sin acceso a archivos ni contenido de otras apps; sin ventanas múltiples.
- **Usuario local:** un único usuario (`id` 1, «Yo»), apertura directa; `/auth/yo` y `/auth/csrf` existen solo por compatibilidad del cliente; registro e inicio de sesión
  devuelven 404. No cambia la autenticación del backend ni de la versión web. El frontend, en la app, no registra el service worker ni muestra «Salir» ni el aviso de red.
- **Frontend:** `api/transporte.ts` (nuevo), una rama en `enviar()` de `http.ts`, `registrar.ts` y `Layout.tsx`. El funcionamiento web no cambia (sin puente, todo va por `fetch`).
- **Pruebas:** frontend `typecheck` correcto y **26/26** (14 anteriores + 12 del transporte: correlación por id, abortar, respuesta tardía, canal roto, TIMEOUT); Android JVM
  **35/35** (JSON estricto, validador del puente, router y mapeo de errores, procesador). **En el emulador** (Pixel_9, API 37, x86_64) el frontend real carga con el
  usuario local y recibe los errores del router con el formato del backend.
- **Hallazgo:** el motor de expresiones regulares de Android (ICU) rechaza una `}` suelta que la JVM acepta; las pruebas JVM no lo detectaron y la app se cerró al arrancar
  (corregido: llaves escapadas). Por eso lo que depende del entorno Android debe probarse también en el emulador.

### Bloque 2: patrimonio, SQLite y transacciones reales (hecho)

- **Almacenamiento:** SQLite del sistema (`datos/`), sin librerías. Migración por versión (`PRAGMA user_version`, dentro de la transacción del helper; una base de una
  versión **más nueva** que la app se rechaza sin tocarla). V1: `usuario` (con el usuario local `id` 1), `deuda`, `activo`, `pasivo`. Claves foráneas **activadas** por conexión,
  `synchronous=FULL`, sin WAL. **Dinero y ratios como texto decimal exacto** (`"1234.50"`), nunca `REAL`; las sumas se hacen con `BigDecimal` en Kotlin, no con `SUM()`. Fechas ISO; instantes
  UTC con 6 decimales fijos (orden alfabético = cronológico). Restricciones `CHECK` (importe bien formado, nombre, tipo, activa 0/1, reserva solo en activos líquidos, formato de instante).
  Limitación: la afinidad TEXT de SQLite convierte un número a texto antes del CHECK, así que la base no distingue un `REAL`; que nunca se enlace un `double` lo garantizan el código y las pruebas.
- **Transacciones reales** (`TransaccionesLocales` sobre `ConexionSqlite`), con el contrato del puerto: sin transacción en curso abre y confirma; con una en curso se une (no abre otra y no
  cambia el modo); `RuntimeException`/`Error` revierten y, si estaba unida, marcan la exterior (**rollback-only**: al terminar se revierte y se lanza `TransaccionRevertidaException`); una excepción
  comprobada confirma y relanza la misma instancia. **Escritura dentro de lectura: falla siempre** (`PRAGMA query_only` mientras dura una lectura): INSERT, UPDATE y DELETE lanzan
  `SQLiteReadOnlyException` y no cambian nada; **no se copia H5** (el UPDATE descartado en silencio del backend). Transacción exterior inmediata (`beginTransactionNonExclusive`). **No se traducen los
  bloqueos de PostgreSQL** (`FOR NO KEY UPDATE`): no hay bloqueos por fila en SQLite; la exclusión la dan el hilo de datos único y la transacción. `EjecutorDatos.exigirHilo()` hace fallar de inmediato
  cualquier acceso a los datos desde otro hilo, así que peticiones, y más adelante respaldo y restauración, siguen el mismo protocolo.
- **Repositorios** de deudas, activos, pasivos y posición actual (puertos del núcleo, siempre con propietario; ajeno e inexistente indistinguibles; listas ordenadas por nombre con `Collator` en español).
  **API local** de patrimonio con el contrato del backend: `LectorCuerpo` reproduce Jackson (400 `CUERPO_INVALIDO`: cuerpo ausente, propiedad desconocida, enumeración o decimal ilegible) y Bean Validation
  (400 `VALIDACION_FALLIDA`, un detalle por campo, mismos mensajes); las reglas de negocio las aplica el núcleo (422).
- **Diálogos de JavaScript:** el frontend usa `window.confirm` (eliminar y cerrar/reabrir); una WebView sin `WebChromeClient` lo ignora y devuelve `false`. Se implementó `DialogosWeb` (diálogos nativos, solo para el origen local).
- **Pruebas:** JVM **58/58** (política transaccional con un motor falso: 13; lector de cuerpos; transporte). **Autopruebas en el emulador con SQLite real: 22/22** (solo en el build de depuración, bases temporales con
  datos ficticios): esquema y migración, versión más nueva, claves foráneas y borrado en cascada, CHECK, decimales exactos (`0.10 + 0.20 = 0.30`), instantes, **reinicio**, commit, rollback por
  `RuntimeException` y `Error`, comprobada, **rollback-only**, **escritura dentro de lectura**, violación de clave foránea revirtiendo lo anterior, acceso desde otro hilo, **200 peticiones simultáneas** sin pérdidas,
  aislamiento por propietario, posición actual, y el contrato HTTP completo por el puente. **Interfaz real por CDP** (`android/e2e`): registrar activos, reserva, deudas con tasa y saldo, pasivos, error de validación comprensible,
  baja con confirmación, **cerrar la app y recuperar los datos**; y el diálogo nativo (Aceptar → `true`, Cancelar → `false`). Frontend 26/26.


### Bloque 3: movimientos, periodos y saldos (hecho)

- **Migración V2** (SQLite, `PRAGMA user_version` 2; V1 intacta): `registro_mensual` (cabecera; `periodo` = día 1; estado/`cerrado_en` coherentes por CHECK), `saldo_periodo` (1 por cabecera, cascada) y `movimiento`
  (combinación tipo/categoría/deuda por CHECK como en PostgreSQL; FK compuesta `(deuda_id, usuario_id)`; monto > 0). Importes como texto; totales y sumas en `BigDecimal`, nunca `SUM()`.
  **Limitación:** "reserva ≤ líquidos" y "líquidos + inversiones ≤ totales" no están en la base (comparar texto no es comparar números); las aplica el dominio (`PosicionPatrimonial`).
- **Sin bloqueos de fila:** `obtenerOCrearBloqueado` = `INSERT OR IGNORE` + lectura; `buscarBloqueado` = `buscar`. La exclusión la dan el hilo de datos y la transacción. Dentro de una lectura, crear la cabecera
  **falla** (no se ignora) y no deja nada; si una escritura falla tras crear la cabecera, esta se revierte (ambos probados).
- **Rutas** `/movimientos` y `/periodos` con el contrato del backend (errores 400/404/409/422 con los mismos códigos); `LectorCuerpo` suma `fecha`, `entero` y `mayorQueCero`.
- **Pruebas:** JVM **61/61**; autopruebas en emulador **38/38** (22 del bloque 2 + 16 nuevas: migración 1→2 con datos, CHECK de la base, contrato HTTP, orden/paginación/filtros, cierre y reapertura,
  saldos y reconfirmación, resumen exacto, rollback de la cabecera, aislamiento entre dos usuarios, persistencia tras reiniciar); interfaz real por CDP `e2e/movimientos.mjs` **10/10** (alta, edición, baja con confirmación,
  saldos, rechazo de saldo inválido, cierre, bloqueo, reinicio de la app, reapertura) y `patrimonio.mjs` 7/7 sin regresión. Solo emulador (Pixel_9, API 37); no probado en teléfono.
- **Hallazgos:** mis expectativas de prueba (tasa de excedente = porcentaje con 2 decimales; categorías con movimientos) estaban mal, no el código; el ayudante CDP debe preferir campos de formulario ante etiquetas repetidas.

### Bloque 4: análisis, indicadores y recomendaciones (hecho)

- **Motor:** `MotorDifusoKotlin` (bloque 0) con el FCL **copiado sin modificar** del backend en el build (`copiarFcl`, Variant API; una sola fuente). La app calcula la huella SHA-256 y la guarda en cada análisis;
  una autoprueba en el dispositivo comprueba que es `d45f840a…8edad`.
- **Migración V3** (SQLite, `user_version` 3): `analisis_financiero` y `recomendacion` con la forma final que el backend alcanza tras su V6 (la app nace después). Decimales con signo donde corresponde (excedente,
  patrimonio, indicadores), puntajes originales a 6 decimales, traza y evidencia como JSON en texto. **Inmutabilidad también en la base:** disparadores que abortan cualquier `UPDATE` de análisis o recomendaciones.
  `fecha_saldo` debe ser el último día del mes (`date(periodo,'+1 month','-1 day')`). **No están en la base** (comparar texto no es comparar números): las igualdades aritméticas de la fotografía y el rango 0–100 de los puntajes;
  las garantiza el dominio.
- **Repositorio y rutas** (`/periodos/{mes}/analisis` POST y GET, `/analisis/{id}`) con el contrato del backend; sin rutas de edición ni borrado (405). Recomendaciones leídas por acceso indirecto (unidas al análisis del propietario).
  La traza dice `origen: "MotorDifusoKotlin"` (el backend dice `jFuzzyLogic`: es el motor real de cada plataforma).
- **Pruebas:** JVM **61/61**; autopruebas en emulador **49/49** (38 previas + 11 nuevas: migración 2→3, huella del FCL, cálculo con indicadores exactos / recorte / referencia estimada / resultado igual al del motor,
  excedente negativo, datos insuficientes y estados 409/422 sin guardar nada, sin ingresos, fotografía inmutable con datos cambiantes, disparadores, restricciones incoherentes y atomicidad de las recomendaciones,
  aislamiento entre dos usuarios, persistencia idéntica tras reiniciar); interfaz real por CDP `e2e/analisis.mjs` **5/5**; regresión de `patrimonio` 7/7, `movimientos` 10/10 y `dialogo` 3/3. Solo emulador; no probado en teléfono.

### Bloque 5: respaldo, restauración y APK instalable (hecho)

- **Formato** (`datos/Respaldo.kt`): una línea de encabezado JSON (formato, versión, esquema, fecha, tamaño y SHA-256 del cuerpo) + cuerpo JSON con TODAS las filas de todas las tablas y los contadores de `AUTOINCREMENT`
  (los ids no se reutilizan). **El archivo NO está cifrado** (la pantalla y el mensaje final lo advierten). Las tablas se versionan por esquema (`TABLAS_POR_ESQUEMA`): al agregar una migración con tablas nuevas hay que añadir
  una entrada, para que los respaldos antiguos sigan siendo válidos. Esquema mínimo 3 (no hay respaldos anteriores); un respaldo de un esquema **más nuevo** que la app se rechaza.
- **Exportar:** fotografía consistente en una transacción de lectura → selector «guardar» del sistema (sin permisos de almacenamiento) → escritura → **lectura de vuelta y comparación** (no se afirma guardado sin comprobarlo).
- **Restaurar:** selector «abrir» → validación completa **en una base temporal** con el mismo esquema, restricciones y claves foráneas (y migración al esquema actual si hiciera falta) → resumen «ahora / en el respaldo» →
  **confirmación explícita** (`confirmo: true` + la huella exacta de lo validado + diálogo nativo en la interfaz) → UNA transacción que reemplaza todo con la misma función que se validó. Falla = rollback, datos anteriores
  intactos. `RespaldoInvalido` es `RuntimeException` a propósito (una comprobada **confirmaría** la transacción). Todo corre en el hilo de datos: durante la restauración ninguna otra operación toca la base.
- **Limitación conocida:** la validación se apoya en CHECK, claves foráneas, tipos y huella; no recalcula coherencias de dominio entre tablas (p. ej. que un análisis coincida con sus movimientos). Un respaldo manipulado a mano
  **y vuelto a firmar** con una huella válida pero con datos coherentes para la base se aceptaría. La huella detecta daño, no autoría. Tope de 32 MB al leer.
- **APK release** (`app-release.apk`, 1.3 MB, `versionName 0.1.0-personal`): firma v2 válida, **sin permisos**, no depurable, sin código de autopruebas, `allowBackup=false`, `usesCleartextTraffic=false`; incluye el FCL y el frontend.
  **Firmada con la clave de depuración local (provisional).** Procedimiento para una clave propia, estable y respaldada: `android/FIRMA.md` (no se creó ni guardó ninguna clave). Cambiar de clave obliga a desinstalar y perder
  los datos locales: exportar un respaldo antes.
- **Pruebas:** JVM **68/68** (7 del formato); autopruebas en emulador **56/56** (49 previas + 7: ida y vuelta idéntica con contadores, validar sin tocar, 20 archivos dañados/manipulados/de otra versión, restauración que falla a mitad se revierte,
  fallo y escritura incompleta del destino, contrato HTTP, 240 lecturas concurrentes durante una restauración sin ver datos a medias); frontend **27/27**; interfaz real por CDP con **los selectores reales del sistema (DocumentsUI)**
  `e2e/respaldo.mjs` **10/10** (exportar, archivo en Descargas con su encabezado, validar sin cambiar, cancelar, confirmar con diálogo nativo, basura, byte alterado, selector cancelado, reinicio); `e2e/release.mjs` **6/6** sobre el APK release
  (sin CDP, con Wi-Fi y datos apagados, conserva los datos del build anterior).
- **Hallazgos:** un clic que abre `window.confirm` bloquea el hilo JS (el guion debe pulsar el diálogo sin esperar el clic); `uiautomator dump` falla a veces mientras anima (reintento); tras restaurar, la ruta `#/respaldo` se conserva al recargar.

### Bloque 6: validación del flujo completo (hecho en emulador)

Criterio de terminación, cada punto comprobado **en el emulador Pixel_9 (API 37)** con datos ficticios: registrar patrimonio (`patrimonio.mjs`); registrar y editar movimientos, declarar saldos, cerrar y reabrir un periodo
(`movimientos.mjs`); calcular y consultar análisis y recomendaciones (`analisis.mjs`); cerrar y reabrir la app y recuperar los datos (en los tres guiones y `respaldo.mjs`); usar la app sin red (`release.mjs`, Wi-Fi y datos apagados;
la app además no declara permiso de internet); exportar y restaurar un respaldo con los selectores del sistema (`respaldo.mjs`). **No probado en un teléfono físico** (no se instaló nada fuera del emulador).
**No validado:** comportamiento con otras versiones de WebView/Android distintas de API 37 (`minSdk 26` no se ejecutó), rendimiento con años de datos, y el APK release se firmó con la clave de depuración.

### Simplificación: requisitos del análisis y «Analizar mes» (primera entrega; sin commit)

- **Núcleo (sin cambiar fórmulas, reglas difusas ni semántica):** `RequisitosAnalisisService` (solo lectura: no guarda, no cierra, no reabre, no crea cabeceras ni análisis) devuelve estado del mes, flujo, saldos, suficiencia, historial de los 3 meses anteriores,
  gastos básicos del propio mes, fuente de la referencia (`PROMEDIO_TRES_MESES_CERRADOS` / `ESTIMADO_USUARIO` / `FALTA_ESTIMADO`), motivos concretos y `listoParaCerrar`. `GastoReferenciaService.historial` es la primera mitad de `calcular` expuesta tal cual.
  `ClasificacionGastos` (BASICO_SUGERIDO / POR_REVISAR) es solo ayuda de pantalla: no cambia qué categorías son esenciales.
- **API:** `GET /periodos/{mes}/requisitos-analisis` en backend y Android, mismo JSON. **Prioridad de fuentes sin cambios:** si los 3 meses anteriores están cerrados gana su promedio y el estimado se ignora.
- **Interfaz:** `/analizar` (acceso desde Inicio y desde la pantalla de análisis); pasos Movimientos → Datos al cierre → Gastos básicos (solo si no hay promedio) → Revisar y analizar. Guardar, cerrar y analizar son acciones separadas y explícitas.
  Los borradores viven solo en memoria de la sesión (no en `localStorage`): se conservan al navegar dentro de la app y se pierden si se cierra la app antes de guardar. Nunca se reutiliza un estimado de otro mes.
- **Pruebas:** backend completo 710 (0 fallos, 1 omitida por diseño: el exportador de vectores); 20 de requisitos con servicios reales sobre repositorios simulados (vista previa = análisis real) y 7 de API en PostgreSQL real (aislamiento entre dos usuarios, sin efectos); Android JVM 68; autopruebas en emulador 65/65;
  frontend 59; interfaz real por CDP: `analizar.mjs` 11/11 y regresión `inicio` 10/10, `patrimonio` 7/7, `movimientos` 10/10, `analisis` 5/5, `dialogo` 3/3, `respaldo` 10/10. Solo emulador; no probado en teléfono.
- **No incluido (a propósito):** selector de vista, clasificación persistente por movimiento, migraciones, cambios de versión del modelo, recálculo de análisis antiguos.

### Perfil financiero, Etapa 1 (persistencia y «Más → Mi perfil»)

- **Qué es:** preferencias por usuario (enfoque, vista, nivel de explicación y cinco módulos: Gastos, Deudas, Reserva, Inversiones, «Análisis de mi situación»). **No cambia fórmulas, resultados, códigos técnicos ni recomendaciones**; solo qué se muestra. **Sin fila = comportamiento actual** (nunca se crea sola; el formulario parte de valores por omisión que no se guardan hasta pulsar «Guardar perfil»). Metas, onboarding, cambios en Inicio/navegación y detección de pagos recurrentes quedan fuera.
- **Reglas (núcleo, `Perfil.kt`):** Gastos siempre activo (`MODULO_GASTOS_OBLIGATORIO`); Análisis requiere Deudas y Reserva (`ANALISIS_REQUIERE_DEUDAS_Y_RESERVA`). Ambas también como CHECK en la base.
- **Persistencia:** SQLite V4 y PostgreSQL V7 (aditivas, tabla `perfil_financiero`, una fila por usuario). Respaldo: esquema 4 incluye la tabla; un respaldo v3 se restaura **sin perfil** (quita el existente).
- **API:** `GET /perfil` → `{configurado, perfil|null}`; `PUT /perfil` reemplazo completo, campos obligatorios, propiedades desconocidas → 400, reglas → 422. Mismo contrato en backend y Android.
- **Interfaz:** «Más → Mi perfil»; «Análisis de mi situación» nunca desaparece: con perfil y Deudas/Reserva/Análisis apagados sale «No disponible» con explicación y «Activar lo que falta»; distingue «desactivado» de «sin datos» y avisa si hay deudas o pagos con el módulo apagado. Respaldo aclara que contiene información financiera y preferencias y no está cifrado.
- **Verificado por mí:** backend 727 (0 fallos, 1 omitida por diseño) incl. `PerfilServiceTest` (6), `PerfilApiTest` (10, PostgreSQL real, dos usuarios) y V7 en `MigracionesFlywayTest`; Android JVM 68; autopruebas en emulador 71/71 (6 de perfil: migración 3→4 con todos los datos, reinicio, respaldo v4 y v3, validación, análisis idéntico con distintos perfiles); Vitest 72; e2e en emulador: perfil 8/8, inicio 10/10, analizar 11/11, patrimonio 7/7, movimientos 10/10, análisis 5/5, diálogo 3/3, respaldo 10/10.
- **No verificado:** teléfono físico; restauración de un respaldo v3 real exportado por la APK anterior (se probó con un archivo v3 armado desde el mismo código); APK release (no se regeneró).

### Piloto Supabase: prueba técnica de acceso con correo y contraseña (variante `prueba`; sin commit)

- **Alcance:** variante Android `com.finsana.app.prueba` («FinSana Prueba», firma de depuración) con una pantalla aparte «Acceso (prueba)» que inicia y cierra sesión con Supabase Auth (correo y contraseña de un usuario precreado). **No** es el acceso definitivo de FinSana, **no** protege rutas ni datos, **no** sincroniza nada, **no** usa Google todavía, **no** persiste la sesión (solo memoria de la pantalla) y no toca la app personal (otro `applicationId` = otra carpeta de datos). INTERNET existe solo en esta variante; los manifiestos combinados de debug y release siguen sin permisos.
- **Configuración:** `supabase.url` y `supabase.publishableKey` en `android/local.properties` (fuera de Git) o por `-P`; solo la variante `prueba` los incorpora. Una clave `sb_secret_` o `service_role` hace fallar el build de esa variante. Sin configuración, la variante compila y la pantalla dice qué falta.
- **Contrato (leído del OpenAPI de `supabase/auth`):** `POST /auth/v1/token?grant_type=password` con la clave publishable en `apikey` y sin `Authorization`; `POST /auth/v1/logout?scope=local` con `apikey` más `Authorization: Bearer <token del usuario>`.
- **Verificado por mí (ejecutado):**
  - JVM de la variante `prueba`: 80 pruebas, 0 fallos (12 nuevas de contrato, clasificación de errores, configuración y ausencia de secretos en textos, más las 68 de siempre); `testDebugUnitTest` 68, 0 fallos.
  - `assembleDebug`, `assemblePrueba`, `processReleaseMainManifest` y `compileReleaseKotlin` compilan sin configuración de Supabase; el APK de debug no contiene código ni cadenas de Supabase.
  - Emulador (sin red real hacia Supabase): escenario sin configuración 13/13 y escenario de fallo de red con dominio `.invalid` 12/12. Convivencia con un build normal: la base de esa app tiene la misma huella SHA-256 antes y después. La ventana usa FLAG_SECURE. El registro del sistema no contiene contraseña, tokens ni clave.
  - Un defecto detectado y corregido en el emulador: el campo de contraseña no estaba enmascarado (`setSingleLine()` posterior al tipo de contraseña).
- **Pruebas manuales reportadas por el usuario (en su teléfono, con el APK configurado; NO ejecutadas por mí):**
  1. Inicio de sesión con el usuario real: correcto.
  2. Cerrar sesión: mensaje «sesión cerrada en este dispositivo y confirmada por el servicio».
  3. Contraseña incorrecta: rechazada.
  4. Sin conexión: mensaje de problema de conexión.
- **No verificado:** el comportamiento con las respuestas reales de error de Supabase más allá de lo que el usuario observó (no se comprobó qué texto exacto vio en el caso 3); la sesión huérfana en el servidor si el proceso muere de golpe; cualquier flujo con Google (no existe); registro cerrado frente a cuentas no invitadas con Google (no probado).
- **Fuera de alcance de esta prueba:** Google, sincronización, migración de datos, persistencia de sesión, bases por cuenta y sustituir el acceso normal de FinSana.

### Piloto Supabase: «Continuar con Google» en la variante `prueba` (implementado; pendiente de prueba real; sin commit)

- **Alcance:** solo `com.finsana.app.prueba`. Conserva el acceso por correo y contraseña. Registro público CERRADO: no se abre ni temporalmente; si la vinculación falla, se detiene y se reporta. Sin sincronización, sin acceso a datos financieros, sin persistir sesión (solo memoria), cierre de Supabase con `scope=local`. No sustituye el acceso normal ni toca la app personal.
- **Diseño:** `GetSignInWithGoogleOption` (flujo de botón de Credential Manager: siempre muestra el selector con todas las cuentas y permite añadir otra; sin selección automática). Nonce NUEVO por intento (UUID original → Supabase; su SHA-256 en hexadecimal → Google), con la validación de nonce de Supabase activada. El ID token pasa una sola vez al intercambio `POST /auth/v1/token?grant_type=id_token` (`provider`, `id_token`, `nonce`; clave publishable en `apikey`; sin `Authorization`) y no se guarda ni se registra. Al cerrar sesión se llama a `clearCredentialState()` para poder elegir otra cuenta: según la guía de Android solo limpia la sesión de credenciales de esta app; no cierra la cuenta de Google del teléfono ni revoca permisos.
- **Control de acceso (qué se espera y qué NO está demostrado):** del código de `supabase/auth` (rama principal; no una prueba sobre el servicio alojado): el cierre de registro solo se comprueba al CREAR usuarios (`signup_disabled`, HTTP 422); una cuenta con correo verificado por Google se VINCULA al usuario existente si hay exactamente un usuario con una identidad de ese correo. Sigue sin demostrarse hasta la prueba real. El rechazo de una cuenta no invitada solo cuenta si la respuesta `signup_disabled` llega de Supabase; un fallo de Google o de Credential Manager no lo demuestra (la app lo dice así en pantalla).
- **Dependencias (solo variante `prueba`):** `androidx.credentials:credentials` 1.6.0 y `credentials-play-services-auth` 1.6.0 (estables; la 1.7 está en alfa) y `googleid` 1.2.1, con sus transitivas de Google Play Services. Debug y release no las incluyen. El manifiesto combinado de `prueba` suma, además de INTERNET, `USE_BIOMETRIC`, `USE_FINGERPRINT` y un permiso propio de receptores dinámicos (de las librerías); debug y release siguen sin permisos. El APK de prueba pasó de 1.9 a 5.8 MB.
- **Configuración:** `supabase.googleWebClientId` (ID de cliente Web de Google; identificador público) en `android/local.properties` o por `-P`. Si falta, el botón explica qué falta.
- **Verificado por mí (ejecutado):**
  - JVM de la variante `prueba`: 91 pruebas, 0 fallos (23 del acceso: nonce con vector SHA-256 conocido y unicidad, forma del intercambio, `signup_disabled` como rechazo del servidor, ausencia de secretos en textos, validación del ID de cliente Web, mensajes de fallo de Google); `testDebugUnitTest` 68, 0 fallos. `assembleDebug`, `assemblePrueba`, `processReleaseMainManifest` y `compileReleaseKotlin` compilan.
  - Dependencias: ninguna de Google/credentials en `debugRuntimeClasspath` ni `releaseRuntimeClasspath`; el APK de debug no contiene `androidx/credentials` ni cadenas de Supabase.
  - Emulador (con Google Play Services, sin cuentas de Google, sin tocar el Supabase real): sin ID de Google, el botón lo explica (9/9); con un ID ficticio aparece el selector real de Credential Manager («Choose an account»), la cancelación deja «Elección de cuenta cancelada… No se envió nada a Supabase y no hay sesión» y el botón vuelve a estar disponible (11/11); el acceso por contraseña sigue igual (sin configuración 13/13, sin red 12/12). El registro de la app no contiene tokens ni cadenas con forma de JWT. No se añadió ninguna cuenta de Google al emulador.
- **NO ejecutado por mí (queda para el usuario en su teléfono):** el acceso real con la cuenta invitada y su vinculación; el rechazo real de una cuenta no invitada; la limpieza del estado de Credential Manager al cerrar sesión y la elección de otra cuenta (no se pudo ejercitar sin una sesión); que el acceso por correo y contraseña siga funcionando tras vincular Google; el comportamiento del fallo de red durante el intercambio.
- **Paneles:** no se asume que estén completos; el usuario debe comprobarlos (ver la respuesta de esta entrega).

#### Actualización de la prueba con Google: identidades confirmadas y cierre más robusto (variante `prueba`; sin commit)

- **Hallazgo reportado por el usuario (prueba manual en su teléfono, NO ejecutada por mí):** el acceso con «Continuar con Google» funcionó y, en Authentication → Users, el usuario muestra Email y Google, pero la app decía solo «Métodos vinculados: email». El usuario aún NO ha confirmado que el UID coincida con el original ni que no se creara otro usuario: ambos criterios siguen PENDIENTES (no verificados).
- **Diagnóstico de la lista (probable, no demostrado):** la app tomaba `identities` de la respuesta del inicio de sesión y solo usaba `app_metadata.providers` si `identities` venía vacía. Según el código de `supabase/auth`, al vincular una identidad el servidor la crea y actualiza `app_metadata.providers`, pero no actualiza `identities` del objeto usuario que devuelve en esa respuesta. La app no registra esa respuesta, así que no se pudo comprobar qué traía cada campo.
- **Corrección (opción B, aprobada):** tras un acceso correcto se consulta `GET /auth/v1/user` (apikey publishable + token del usuario en `Authorization`) y se muestran sus identidades como «confirmados por el servidor». Si la consulta falla por cualquier causa (red, estado distinto de 200, cuerpo ilegible o sin identidades), la sesión obtenida se CONSERVA y se muestra la unión de `identities` y `app_metadata.providers` como «lista no confirmada»; nunca se presenta como confirmada. No se muestran tokens ni respuestas completas; solo nombres cortos en minúsculas.
- **Cierre de sesión (mejora PREVENTIVA; el fallo observado NO tiene una causa demostrada):** el usuario recuerda haber visto «sesión cerrada en este dispositivo», que la pantalla pareció no responder un momento y que después pudo pulsar «Continuar con Google»; no confirmó que se quedara en «Cerrando sesión…». La revisión del código encontró un punto frágil: la pantalla esperaba SIN LÍMITE la respuesta de `clearCredentialState()` antes de mostrar el resultado y volver a habilitar los botones. Ahora (`CoordinadorCierre`): el resultado de Supabase se muestra cuando llega; la limpieza de Credential Manager tiene un límite de 5 s, tras el cual se informa «no se pudo confirmar la limpieza»; «Continuar con Google» queda deshabilitado solo mientras limpia (dentro de ese límite); las respuestas tardías o de intentos anteriores se ignoran por tickets y no alteran una sesión nueva ni los botones. El cierre remoto conserva sus tiempos de espera (10 s de conexión y 15 s de lectura).
- **Verificado por mí (ejecutado):** JVM de la variante `prueba`: 111 pruebas, 0 fallos (29 del cliente, incluidas la lectura de identidades confirmadas, el respaldo no confirmado ante 9 tipos de fallo, y la ausencia de secretos; 14 del coordinador con reloj simulado: éxito en ambos órdenes, fallo, límite de 5 s, limpieza tardía ignorada, respuestas de cierres anteriores ignoradas, invalidación; y las 68 de siempre); `testDebugUnitTest` 68, 0 fallos; debug y release siguen sin librerías de Google ni permisos. Emulador con valores ficticios y sin cuentas de Google: sin configuración 13/13, sin red 12/12, sin ID de Google 10/10 y selector con ID ficticio y cancelación 11/11.
- **NO ejecutado por mí:** la lectura real de identidades contra el Supabase del usuario; el cierre de sesión real con Google (la limpieza de Credential Manager con una sesión real, el límite de 5 s y la elección de otra cuenta); que UID e identidades coincidan; que no se haya creado otro usuario; el rechazo real de una cuenta no invitada.

#### Defecto de hilo en el cierre de sesión con Google: encontrado y corregido (variante `prueba`; sin commit)

- **Síntoma reportado por el usuario (prueba manual en su teléfono; NO ejecutada por mí):** tras cerrar sesión ya no podía volver a iniciar con Google, pero sí con correo y contraseña. Su observación sobre qué mensaje o aspecto tenía el botón no fue detallada.
- **Defecto de hilo (ENCONTRADO Y CORREGIDO, demostrado en el emulador):** el callback de `clearCredentialState()` llega en un hilo de binder aunque se le pase el ejecutor del hilo principal. La pantalla tocaba el coordinador y las vistas desde ahí: `CalledFromWrongThreadException` en `botonGoogle.isEnabled`, capturada y descartada por el Binder, de modo que `actualizarBotones()` quedaba a medias y el temporizador de 5 s ya estaba cancelado. Ocurre cuando la limpieza responde DESPUÉS del cierre remoto. El callback del selector (`getCredentialAsync`) sí llegaba en el hilo principal.
- **Corrección:** `enHiloPrincipal(...)` lleva las respuestas de la limpieza de Credential Manager y del selector al hilo principal ANTES de tocar el coordinador o las vistas. La validez (pantalla viva e intento actual) se comprueba al ejecutarse, ya en el hilo principal, no al encolar. Se conservan los tickets, el límite de 5 s y la protección frente a callbacks tardíos. La red sigue fuera del hilo principal.
- **Verificado por mí (ejecutado):**
  - JVM de la variante `prueba`: 117 pruebas, 0 fallos (6 nuevas con hilos reales: la acción corre en el hilo principal aunque el callback se llame desde otro; la validez se comprueba al ejecutarse; ambos órdenes de respuesta con un hilo ajeno; limpieza tardía tras el límite ignorada; callback de un cierre anterior ignorado). `testDebugUnitTest` 68, 0 fallos. Debug y release siguen sin librerías de Google ni permisos.
  - Emulador (copia desechable instrumentada con sesión simulada y retrasos para FORZAR cada orden; Credential Manager real; sin cuentas de Google; servicio ficticio `.invalid`): limpieza antes del cierre remoto 14/14; limpieza después del cierre remoto 14/14 (y tres ciclos seguidos, 42/42); limpieza que no responde y llega tarde (límite de 5 s) 15/15. En todos: ninguna `CalledFromWrongThreadException`; el callback de Credential Manager llegó en un hilo de binder; todas las notificaciones a la pantalla y recálculos de botones ocurrieron en el hilo principal; «Continuar con Google» quedó habilitado tras el cierre y la limpieza (o su límite); al pulsarlo se abrió el selector y se pudo cancelar.
  - Regresión del emulador con compilaciones ficticias: sin configuración 13/13, sin red 12/12, sin ID de Google 10/10, selector con ID ficticio 11/11.
- **PENDIENTE de verificar (no ejecutado por mí): el bloqueo del celular del usuario.** Aunque el defecto de hilo está corregido y es plausible que explicara el síntoma, en el emulador el síntoma original («no puedo volver a iniciar con Google») NO se reprodujo con el código sin corregir (el indicador interno quedaba habilitado). No está demostrado que esa fuera la causa en el teléfono: falta que el usuario repita Google → cerrar sesión → Google (tres veces) con el APK actualizado. Si el síntoma persistiera, el mensaje o aspecto exacto del botón distingue entre botón deshabilitado, botón que no responde, selector que abre pero falla y rechazo durante el intercambio con Supabase.
- **También pendiente (sin cambios):** que el UID coincida con el original y que no se haya creado otro usuario (el usuario aún no lo ha confirmado); el rechazo real de una cuenta no invitada; el cierre real con Google con sesión real.

#### Resultados manuales con el APK corregido (REPORTADOS por el usuario en su teléfono; NO ejecutados por mí)

- **Cierre y reingreso con Google:** tras instalar el último APK, el cierre de sesión y el reingreso con Google funcionan y el botón «Continuar con Google» no queda bloqueado. El usuario no indicó cuántas veces lo repitió. Esto es coherente con la corrección del defecto de hilo (ver sección anterior), pero **no demuestra** por sí solo que ese defecto fuera la causa del bloqueo que vio antes.
- **Cuenta invitada:** entra, y la app muestra «email» y «google» entre los métodos vinculados. El usuario no precisó si el texto decía «confirmados por el servidor» o «lista no confirmada».
- **Otra cuenta de Google (no invitada):** Supabase responde HTTP 422 y la app muestra que «esta cuenta no está invitada y el registro está cerrado». Se anota tal como lo observó el usuario; **no transcribió el código interno del error**, así que aquí no se afirma su grafía exacta. Por diseño de la app, ese texto solo se muestra cuando Supabase respondió con un rechazo de ese tipo, por lo que el resultado es coherente con un rechazo emitido por el servidor y no por Google ni por Credential Manager. No lo ejecuté yo.
- **PENDIENTE de comprobación del usuario en el panel de Supabase:** (1) que el UID del usuario original no haya cambiado; (2) que no se haya creado ningún usuario nuevo. Hasta entonces los criterios de vinculación y de no creación de usuarios NO se consideran verificados, y la prueba de Google NO se da por terminada.
- **Lo que sí ejecuté yo (sin cambios):** pruebas JVM, compilaciones, manifiestos, dependencias y los escenarios del emulador con Credential Manager real pero sin cuentas de Google y con un servicio ficticio (ver las secciones anteriores). Nunca he probado el acceso real con cuentas del usuario.

### FinSana Prueba: etapa 1 de la entrada real (puerta neutra `ControlAcceso`; sin commit)

- **Alcance aprobado y hecho:** el contrato `ControlAcceso` y su gancho mínimo en `ApiLocal.manejar`, sin cambios visibles. NO se integró la sesión real, ni el icono o la entrada, ni la composición por cuenta, ni los archivos de base de datos, ni la persistencia de sesión.
- **Diseño:** el control se consulta al principio de `ApiLocal.manejar`, antes de buscar la ruta (una ruta desconocida o con otro método tampoco lo elude ni revela si existe), una vez por solicitud. Denegar = `401 NO_AUTENTICADO`. Una excepción o error del control cuenta como DENEGACIÓN con la misma respuesta. El validador de formato del puente sigue actuando antes: lo malformado recibe su 400 o 404 de siempre, sin tocar datos.
- **Sin valor por omisión:** ni `ApiLocal` ni `Servicios` aceptan un control implícito. Cada variante declara el suyo en su propio `ConfiguracionAcceso` (`src/debug`, `src/release`, `src/prueba`); `main` no define ninguno, así que una variante sin él NO compila (comprobado en una copia: «Unresolved reference 'ConfiguracionAcceso'» en release y en prueba). Debug y release eligen explícitamente `ControlAbierto` (el comportamiento permisivo de siempre de la app personal); prueba declara el suyo aparte, `ControlTransitorioPrueba` (permisivo y TRANSITORIO hasta la etapa de la sesión real), fijado por una prueba para que no quede abierto por herencia u olvido.
- **Verificado por mí (ejecutado):**
  - JVM: debug 81 pruebas (68 de siempre + 12 de `ControlAccesoTest` + 1 de configuración), prueba 131; 0 fallos. Cubren: `ControlAbierto` conserva 200/201/404/405/500 como antes; un control que deniega no invoca ninguna ruta; rutas desconocidas u otros métodos no lo eluden (mismo cuerpo, sin 404/405); excepciones y errores (incluidos `StackOverflowError` y `OutOfMemoryError`) son denegación; una lista explícita solo deja pasar lo listado (ninguna variante de ruta ni de método); el puente completo devuelve 401.
  - Bytecode de `ConfiguracionAcceso`: release y debug devuelven `ControlAbierto`; prueba devuelve `ControlTransitorioPrueba`.
  - Compilación: debug, release (solo compilación y manifiesto combinado; no se generó un release firmado) y prueba. Los manifiestos de debug y release siguen sin permisos y sus dependencias sin librerías de Google.
  - Emulador, app normal (debug): autopruebas 71/71 y e2e perfil 8/8, inicio 10/10, analizar 11/11, patrimonio 7/7, movimientos 10/10, análisis 5/5, diálogo 3/3, respaldo 10/10.
  - Emulador, variante prueba: su app normal (WebView y puente) muestra el Inicio sin ningún 401 y sin cierres; escenarios de acceso sin configuración 13/13, sin red 12/12, sin ID de Google 10/10 y selector con ID ficticio 11/11.
- **NO ejecutado:** el release firmado de la app personal; la app en el teléfono; autopruebas en el emulador de la variante prueba (la actividad de autopruebas solo existe en debug); pruebas unitarias del código de release (AGP solo las crea para debug y prueba), que se cubre con compilación y bytecode.
- **Siguiente (NO autorizado todavía; solo dirección):** entrada nativa como único icono de FinSana Prueba; una base por UID conservando los IDs locales dentro de cada base; `finsana.db` anterior intacta y sin adopción automática; cerrar sesión conserva datos sin ofrecer borrado; sesión solo en memoria. Sin decidir: persistencia, modo sin conexión, cifrado de la base y FLAG_SECURE de las pantallas financieras. Sin habilitar: restauración de respaldos en la arquitectura de cuentas (debe diseñarse aparte para que restaurar no sobrescriba la vinculación de la cuenta). Orden revisado: antes de permitir acceso real de varias cuentas deben resolverse el aislamiento por cuenta, el cierre seguro de servicios y peticiones en curso y la limpieza del estado del WebView; la base compartida actual no se usa como etapa intermedia de uso real.

### FinSana Prueba: etapa 2 de la entrada real (infraestructura interna de cuentas; sin commit)

- **Alcance aprobado y hecho:** solo infraestructura interna y pruebas, dentro de la variante `prueba` (`src/prueba/.../cuentas`): abrir y cerrar servicios por cuenta, una base distinta por UID. NO está conectada a la sesión real, a la interfaz, al puente ni a la autenticación; NO hay persistencia, sincronización, restauración, entrada única ni cuentas reales. No se cambió ningún archivo compartido (`main`, `debug`, `release`) en esta etapa. El control transitorio de la variante `prueba` (etapa 1) es permisivo y NO es una protección activa.
- **Base por cuenta:** `finsana-<SHA-256 completo del UID>.db` (64 caracteres hexadecimales, sin truncar; solo del UID, nunca del correo). El UID debe ser un UUID canónico en minúsculas; cualquier otra cosa (un correo, mayúsculas, espacios) se rechaza sin efectos. `finsana.db` no se abre, ni se copia, ni se adopta, ni se borra, ni se migra; el nombre derivado nunca puede coincidir con él.
- **Diseño del ciclo de vida:** una sola cuenta abierta a la vez; la anterior se cierra SIEMPRE antes de abrir la siguiente; si abrir la siguiente falla, no queda ninguna cuenta activa (no se vuelve a la anterior ni se reutilizan sus servicios). Cada apertura tiene su propia guardia: al cerrar la cuenta, el verificador que reciben `Almacen` y las transacciones lanza en cada acceso y el control de acceso de la cuenta deniega todo (401 por el puente), por cualquier referencia conservada y aunque la misma cuenta se reabra después. Un cierre cuyo recurso falla deja igualmente la cuenta inutilizable. El respaldo está deshabilitado en estos servicios (archivos rechazados).
- **Verificado por mí (ejecutado):**
  - JVM: prueba 146 pruebas (15 nuevas de ciclo de vida, guardia, control y nombre de base), debug 81; 0 fallos.
  - Emulador con SQLite real (UIDs simulados, sin cuentas reales): 7/7 casos: datos de A y B sin cruce en servicios y en los archivos; cerrar y reabrir A conserva lo suyo y B nunca se crea sin abrirse; servicios y referencias de una cuenta cerrada no leen, no escriben y no operan por el puente, y nada se redirige a B; un fallo al abrir B (base de versión más nueva, que la app rechaza sin tocarla) deja sin cuenta activa y B abre vacía después; UID inválido sin efectos; respaldo no habilitado. El ejecutor comprobó la huella de `finsana.db` antes y después de cada caso, y desde fuera con `sha256sum`: idéntica. No quedaron archivos de las pruebas, ni cierres inesperados, ni excepciones de hilo.
  - Comprobación de que las pruebas detectan fallos: en una copia desechable, introducir a propósito (a) servicios que no comprueban su guardia, (b) el gestor sin cerrar la cuenta anterior; cada defecto, por separado, hizo fallar las pruebas correspondientes.
  - Nada fuera del paquete de cuentas y sus pruebas referencia la infraestructura; el APK de debug no la contiene; debug y release siguen sin permisos ni librerías de Google; la app normal de la variante prueba abre su Inicio sin cambios.
- **Actividad de autopruebas de cuentas:** sin icono ni filtros de intención. Una actividad no exportada no puede lanzarse ni con `adb shell am start` (SecurityException comprobada), así que se exporta protegida con `android.permission.DUMP`. No probé que otra app sin ese permiso sea rechazada.
- **NO ejecutado:** nada en el teléfono; pruebas con cuentas reales; autopruebas y e2e de la app normal (debug) en esta etapa, porque no cambió código compartido; el release firmado.
- **Límites y riesgos pendientes:** (1) `Almacen` usa el manejador de errores por omisión de Android, que ante un archivo CORRUPTO borra la base y la recrea vacía; con cuentas sería pérdida silenciosa de datos. No se cambió (código compartido); requiere decisión. (2) Cerrar una cuenta mientras hay peticiones del puente en curso, y la limpieza del estado del WebView, son la etapa 3. (3) La marca de propiedad de la base (tabla, disparadores y migración) NO se implementó y sigue pendiente de aprobación; sería una comprobación contra la mezcla accidental, no cifrado ni protección contra manipulación de archivos. (4) La actividad de autopruebas viaja dentro del APK de la variante prueba.

### FinSana Prueba: etapa 2.1 de la entrada real (apertura segura de la base por cuenta; sin commit)

- **Alcance aprobado y hecho:** marca de propiedad en las bases POR CUENTA de la variante `prueba` y apertura segura (validar antes de migrar, corrupción sin borrar, restos de inicialización conservados). NO está conectada a la sesión real ni a la interfaz; sin respaldos, paneles, usuarios, sincronización, commit ni push. Único cambio compartido: `Almacen` acepta un parámetro OPCIONAL `manejadorErrores` (por omisión `null` = comportamiento actual de Android). `finsana.db`, el esquema y las migraciones de la app personal no cambian.
- **Marca de propiedad:** tabla `propiedad_cuenta` (una fila con la huella SHA-256 del UID, con `CHECK id=1`) y tres disparadores (sin UPDATE, sin DELETE, sin segunda fila). Vive fuera de `Migraciones` y no está en el formato de respaldo. Es una comprobación contra la mezcla accidental de bases, no cifrado ni protección frente a quien pueda escribir en los archivos.
- **Orden de apertura:** (1) validar el UID; (2) cerrar la cuenta anterior; (3) clasificar archivos: cualquier resto de una inicialización anterior (`<base>.nueva` y sus auxiliares, o auxiliares del definitivo sin archivo principal) se rechaza con `INICIALIZACION_INTERRUMPIDA` sin tocar nada; (4) cuenta nueva: reservar el temporal con `O_EXCL`, crearlo (`journal_mode=DELETE` comprobado, marca en una transacción, `user_version=0`), `quick_check`, cerrar, reabrir en SOLO LECTURA para validar y cerrar, comprobar que no hay conexiones ni auxiliares, y publicar con `Os.link` sin sobrescribir; (5) validar la base definitiva en SOLO LECTURA (`quick_check`, marca, versión) SIN migrar; (6) solo entonces abrir `Almacen` (que migra y crea el esquema con `onCreate`) con un manejador que no borra; (7) comprobar la marca de nuevo por la conexión abierta. Cualquier rechazo deja la cuenta sin servicios y los archivos como estaban. Motivos: CORRUPTA, SIN_MARCA, MARCA_DISTINTA, VERSION_MAS_NUEVA, INICIALIZACION_INTERRUMPIDA, RECUPERACION_REQUERIDA, PUBLICACION_NO_SOPORTADA, DESTINO_YA_EXISTE.
- **(SUPERADA por el ajuste de creación exclusiva de la sección siguiente: ya no se usa `Os.link`, y `SistemaDeArchivosSoloPruebas` se eliminó) LIMITACIÓN medida en el emulador (Android API 37, SELinux en modo Enforcing):** `Os.link` sobre el almacenamiento privado de la app se DENIEGA (`errno 13 EACCES`; registro del sistema: `avc: denied { link } ... tclass=file`). Con la publicación aprobada, una cuenta NUEVA no puede crearse allí: se rechaza con `PUBLICACION_NO_SOPORTADA`, se conserva el temporal (con su marca válida) y el siguiente intento rechaza por restos. No se añadió ninguna alternativa (ni renombrado tras comprobar, ni otra primitiva); queda pendiente de decisión. NO se probó en un teléfono real ni en otras versiones de Android, así que no se sabe si ocurre igual allí.
- **Verificado por mí (ejecutado):**
  - JVM SIMULADAS (sin SQLite ni archivos reales): prueba 164 pruebas (18 nuevas: restos en 9 variantes, B no bloqueada por restos de A, base ajena/sin marca/corrupta, publicación ordenada, sin conexiones abiertas al enlazar, destino que aparece, enlace no soportado, no se quita el temporal si falla, auxiliares tras crear, reserva ganada por otro intento, muerte simulada en cada frontera, concurrencia, clasificador, formato de respaldo); debug 81; 0 fallos.
  - Emulador con SQLite REAL (variante prueba, UIDs simulados): 24/24 casos (7 de la etapa 2 + 17 nuevos): onCreate convive con la marca; los disparadores bloquean modificar, borrar y una segunda fila; la validación pasa sobre un archivo sin permiso de escritura (no usa lectura/escritura); base de esquema 3 con marca ajena rechazada con el archivo principal idéntico, `user_version` en 3 y sin esquema nuevo; corrupción (archivo que no es base y base con páginas dañadas) rechazada y conservada; `Almacen` con el manejador sin borrado conserva un archivo corrupto; restos rechazados sin cambios; fallo de `onCreate` (tabla en conflicto) sin servicios activos, sin esquema parcial, `user_version` 0 y marca intacta, también al reintentar, y tras quitar la causa se completa el esquema; `O_EXCL` real no sobrescribe; con el enlace real denegado la cuenta nueva se rechaza como se diseñó; aplicar un contenido de respaldo sobre una base de cuenta no cambia la marca (prueba aislada, sin habilitar restauración); la validación se rechaza en el hilo principal.
  - Con el ENLACE SUSTITUIDO SOLO EN LA PRUEBA (renombrado tras comprobar; `SistemaDeArchivosSoloPruebas`, no es producción): orden crear, validar temporal, enlazar, quitar, validar definitiva; 0 conexiones abiertas al enlazar; temporal en modo `delete`, sin auxiliares y `user_version` 0; dos aperturas simultáneas inicializan una sola vez. El `link` real NO está demostrado.
  - Regresión: app personal (debug) autopruebas 72/72 (con el caso nuevo: sin manejador inyectado, Android sigue borrando y recreando un archivo corrupto, riesgo conocido sin cambios, y la base no tiene tabla de marca); e2e patrimonio 7/7, movimientos 10/10, análisis 5/5, diálogo 3/3, perfil 8/8, inicio 10/10, respaldo 10/10 (en la primera pasada perfil e inicio fallaron una vez con «Se cerró la conexión con la página» y al repetirlos solos aprobaron; la causa del fallo transitorio no se investigó); compilación de release correcta (no se generó ni se instaló ningún release firmado).
  - `finsana.db` de la variante prueba: mismo SHA-256 antes y después de las autopruebas, comprobado desde fuera con `sha256sum`; el directorio de bases queda sin archivos de cuentas ni temporales.
  - Comprobación de que las pruebas detectan fallos (copia desechable, cada defecto por separado): sin apertura segura, 15 de 24 casos fallan; `Almacen` sin el manejador inyectado, falla el caso del cableado; validación en lectura/escritura, fallan 5 casos; restos ignorados, fallan 2 casos; publicar con conexiones abiertas, falla la prueba JVM correspondiente.
- **MEDICIONES con SQLite real (OPEN_READONLY; no son garantías):**
  - Sin cambios de esquema ni escrituras de datos pedidas por la app: el archivo PRINCIPAL quedó idéntico (contenido y fecha) en todos los casos medidos.
  - Comportamiento interno de SQLite sobre auxiliares: base en modo DELETE, ningún archivo creado ni modificado; base con la cabecera en modo WAL y sin auxiliares, SQLite CREÓ `-wal` y `-shm` al abrirla en solo lectura y los dejó tras cerrar; base en WAL con `-wal`/`-shm` sobrantes (copiados en vivo, con la marca solo en el `-wal`), la validación leyó el `-wal` (resultado válido) y MODIFICÓ el `-shm`. Por tanto «solo lectura» no implica «no toca auxiliares».
  - Casos que se rechazan por requerir recuperación: un journal activo (copia de la base y su journal en mitad de una transacción, con el journal ya sincronizado) da `RECUPERACION_REQUERIDA`, sin ningún cambio en base ni journal; el gestor rechaza igual y deja los archivos idénticos.
- **NO demostrado / NO ejecutado:** `Os.link` funcionando (aquí está denegado); la publicación completa de una cuenta nueva con el sistema de archivos real; muerte REAL del proceso (solo simulada por fronteras en JVM); apagado o pérdida de energía (no se garantiza: el `fsync` es de mejor esfuerzo y `quick_check` no es una garantía completa de integridad); cuentas reales; teléfono real; otras versiones de Android; release firmado.
- **Límites y riesgos pendientes:** (1) la publicación aprobada no funciona con esta política de SELinux: hay que decidir cómo crear la base nueva antes de cualquier uso real; (2) un `-journal` activo o un WAL no legible en solo lectura dejan la cuenta sin abrir hasta que se diseñe una recuperación; (3) restos de una inicialización interrumpida, o los dos nombres si muere entre enlazar y quitar, se conservan y bloquean la cuenta hasta una limpieza diseñada aparte; (4) ventana entre la validación en solo lectura y la apertura con `Almacen` (el directorio es privado de la app; no es protección contra manipulación); (5) la app personal conserva el manejador por omisión que borra bases corruptas (sin cambios); (6) cerrar cuentas con peticiones en curso y limpiar el WebView siguen siendo la etapa 3.

### FinSana Prueba: etapa 2.1, ajuste de creación exclusiva (sustituye a la publicación con `Os.link`; sin commit)

- **Decisión aplicada:** como SELinux deniega `link` en el almacenamiento privado, se retira la publicación mediante `Os.link`. Una cuenta realmente nueva reserva directamente el archivo DEFINITIVO con `O_CREAT|O_EXCL`. Ya no se crea ningún `.nueva`; los heredados siguen bloqueando y no se tocan. Alcance: solo variante `prueba`, sin cambios en `Almacen` respecto al paso anterior; sin sesión, interfaz, paneles, usuarios, commit, push ni etapa 3.
- **Flujo:** bajo un cerrojo de proceso: (1) restos heredados → `INICIALIZACION_INTERRUMPIDA` sin tocar nada; (2) cuenta nueva (no existe ningún archivo) → reserva exclusiva del definitivo; si devuelve `EEXIST` NO trunca ni escribe, reclasifica UNA vez y sigue la ruta de archivo existente o rechaza (sin bucles ni reintentos); (3) solo si ESTA ejecución consiguió la reserva se entrega una `AutorizacionDeInicializacion` de un solo uso, ligada a ese archivo y esa cuenta (nunca se deduce de que el archivo esté vacío, sin marca o recién creado); (4) `inicializarMarca`: `journal_mode=DELETE` comprobado, marca y disparadores en una transacción, `user_version=0`, `quick_check`, cierre de toda conexión; después se comprueba que no hay conexiones ni auxiliares y se hace `fsync` de mejor esfuerzo; (5) validación previa en SOLO LECTURA; (6) `Almacen` (migra y crea el esquema) con el manejador sin borrado; (7) re-comprobación de la marca. Ningún servicio se entrega antes de completar el esquema y re-comprobar la marca. Motivos de rechazo (seis): CORRUPTA, SIN_MARCA, MARCA_DISTINTA, VERSION_MAS_NUEVA, INICIALIZACION_INTERRUMPIDA, RECUPERACION_REQUERIDA (se eliminaron PUBLICACION_NO_SOPORTADA y DESTINO_YA_EXISTE).
- **Garantía aceptada (cambio explícito):** una interrupción puede dejar el archivo definitivo vacío, incompleto o sin marca. La siguiente apertura lo conserva y lo rechaza (SIN_MARCA o RECUPERACION_REQUERIDA); no se adopta, no se marca a posteriori y no se reinicia. Si la marca quedó confirmada y la validación pasa, continúa hacia `Almacen`. NO se promete protección frente a pérdida de energía.
- **Resultados reales (ejecutados por mí):**
  - JVM SIMULADAS: prueba 166 pruebas, debug 81; 0 fallos. Las pruebas de `AperturaSeguraTest` se reescribieron (restos en 9 variantes, B no bloqueada por restos de A, destino preexistente vacío/ajeno/marca de otra cuenta/corrupto sin reservar ni inicializar, destino válido por la ruta normal, orden dir-reservar-inicializar-sync-validar, autorización de un solo uso y ligada, EEXIST con reevaluación única en 4 variantes y el caso válido, conexión abierta tras inicializar, auxiliares tras inicializar, muerte simulada tras reservar y tras confirmar, dos solicitudes concurrentes, primera solicitud que muere y segunda que rechaza, clasificador, motivos).
  - Emulador con SQLite y archivos REALES, sin `SistemaDeArchivosSoloPruebas`: 29/29 casos. Nuevos o reescritos: cuenta nueva con identidad sintética nueva (reserva `O_EXCL`, marca, esquema por `onCreate`, orden reservar-inicializar-validar, 0 conexiones, reapertura que solo valida y conserva datos); destino preexistente vacío (SIN_MARCA), ajeno (SIN_MARCA), corrupto (CORRUPTA) y válido (abre), sin reservar ni inicializar y con el archivo idéntico; `EEXIST` al reservar con archivo que aparece vacío, corrupto, con resto heredado o válido: una sola reserva, sin truncar ni escribir ni inicializar; concurrencia de dos solicitudes (una inicialización, ambas terminan bien) y variante en la que la primera muere tras reservar (la segunda rechaza el archivo vacío con SIN_MARCA, nadie inicializa, el archivo queda vacío y conservado, y el gestor lo rechaza sin servicios); corte inyectado tras reservar (queda vacío; siguiente apertura SIN_MARCA e idéntico); corte tras confirmar la marca (siguiente apertura solo valida y completa el esquema); `onCreate` fallido en una cuenta creada por el flujo nuevo (tabla en conflicto: sin servicios, `user_version` 0, sin esquema parcial, marca intacta, la reapertura tampoco expone nada y, quitada la causa, se completa); `.nueva` y auxiliar heredados intactos al crear otra cuenta y bloqueando solo a la suya; `O_EXCL` real sin truncar ni escribir.
  - Regresión: autopruebas de la app personal (debug) 72/72; `finsana.db` de la variante prueba con el mismo SHA-256 antes y después, comprobado desde fuera; compilación de release correcta. NO se repitieron los e2e de la interfaz en este paso: no cambió código compartido (la última pasada completa de la sección anterior sigue siendo la referencia).
  - Mutaciones en copia desechable (cada defecto por separado): inicializar al reevaluar tras `EEXIST` → falla el caso de reevaluación; deducir la autorización de que el archivo esté vacío → fallan 4 casos; quitar el cerrojo → falla el caso de concurrencia; ignorar los restos heredados → fallan 2 casos; quitar la comprobación de conexiones → falla la prueba JVM correspondiente.
- **Restos conservados:** ninguno al terminar. Cada caso limpia solo los archivos de las identidades que él creó (prefijos propios) y ya no se borra globalmente `finsana-*`; el informe del emulador listó «restos previos: ninguno» al empezar y «restos al terminar: ninguno». Si una ejecución anterior dejara restos de las identidades de prueba, el caso falla y lo dice en vez de limpiarlos. Fuera del repositorio queda una copia desechable en `scratchpad\mut2` (con copias de `local.properties` y `firma.properties`): el sistema bloqueó mi borrado y no se hizo; puede borrarla el usuario.
- **Comportamientos inesperados de SQLite/Android medidos:** (1) las bases abiertas por `Almacen` NO quedaron en modo WAL: tras cerrar una cuenta nueva quedó `base` y un `-journal` de 0 bytes (modo de journal leído: `delete`), así que mi suposición anterior de que el WAL de compatibilidad aplicaría era incorrecta; los casos «WAL» de las mediciones se fabrican a mano y no representan lo que crea `Almacen`. Un `-journal` vacío junto a una base válida es normal y no bloquea (el clasificador lo tolera). (2) Un gancho de prueba que abría la base con el modo de journal por omisión dejó un `-journal` vacío que, con razón, bloqueó el flujo por restos (era un defecto de la prueba, ya corregido). (3) Las mediciones de `OPEN_READONLY` con auxiliares (crea `-wal`/`-shm` si la cabecera dice WAL; modifica `-shm`; journal activo → RECUPERACION_REQUERIDA) se mantienen tal como se documentaron.
- **NO demostrado:** la MUERTE REAL del proceso durante la transacción de la marca ni durante `onCreate` (solo se demostró: corte inyectado tras reservar y tras confirmar, una copia del estado de archivos a mitad de la transacción —no es una muerte real— y un fallo REAL de `onCreate` que SQLite revierte); apagado o pérdida de energía (no garantizado; `fsync` de mejor esfuerzo; `quick_check` no es garantía completa de integridad); teléfono real y otras versiones de Android; cuentas reales; e2e de la interfaz en este paso; release firmado.
- **Límites y riesgos pendientes:** un archivo definitivo vacío o sin marca (por una interrupción) y un journal activo bloquean la cuenta hasta que se diseñe una limpieza o recuperación aparte; restos `.nueva` heredados siguen bloqueando; ventana entre la validación en solo lectura y la apertura con `Almacen`; la app personal conserva el manejador por omisión que borra bases corruptas; cerrar cuentas con peticiones en curso y limpiar el WebView siguen siendo la etapa 3.

### FinSana Prueba: CIERRE de la etapa 2.1 (estado real; commits locales, sin push)

La etapa 2.1 queda cerrada para el alcance aprobado. La etapa 3 (conectar la autenticación real de la variante `prueba` a la app y al WebView) NO se ha empezado: su diseño se presentó y se aprobó con las decisiones recomendadas (cierre de sesión como control nativo, `PuenteDeCuenta` propio de `prueba`, límite visible de 10 s en «Cerrando…», cierre remoto también si falla la apertura de la cuenta, `MainActivity` oculta solo con el manifiesto `prueba` y `FLAG_SECURE` en la pantalla de datos), pero su inicio ESPERA LA AUTORIZACIÓN EXPLÍCITA del usuario. Esta sección resume el estado real y prevalece sobre cualquier frase anterior de las secciones 2.1 que lo contradiga (en particular, la publicación con `Os.link` ya no existe).

- **Implementada y probada en emulador con SQLite y sistema de archivos REALES** (Android API 37, variante `prueba`, identidades sintéticas): 29/29 casos; JVM simuladas: prueba 166, debug 81; autopruebas de la app personal (debug) 72/72; `finsana.db` con el mismo SHA-256 antes y después; compilación de release correcta.
- **Demostrado con archivos y SQLite reales:** creación completa de una cuenta nueva (reserva `O_CREAT|O_EXCL`, marca, `onCreate`) y su reapertura; `EEXIST` con reevaluación única y sin inicializar; concurrencia (una sola inicialización; si la primera muere tras reservar, la segunda rechaza el archivo vacío); restos heredados (`.nueva` y auxiliares) intactos y bloqueando solo a su cuenta; archivo corrupto rechazado y conservado; destino preexistente vacío, ajeno, corrupto o válido nunca inicializado por la vía exclusiva; `onCreate` fallido revertido por SQLite sin servicios ni esquema parcial.
- **SIMULADO (no es una muerte real):** los cortes tras reservar y tras confirmar la marca se inyectaron lanzando un error desde el propio código de prueba; el estado a mitad de la transacción de la marca se SIMULÓ copiando la base y su journal a OTRA identidad con un gancho de prueba (la transacción del proceso vivo se revirtió después); las pruebas JVM usan un sistema de archivos y una base falsos.
- **NO demostrado:** la muerte REAL del proceso durante la transacción de la marca ni durante `onCreate` (no se intentó `kill -9` ni nada equivalente; queda como decisión separada para después); la pérdida de energía NO está garantizada (el `fsync` es de mejor esfuerzo y `quick_check` no es una garantía completa de integridad); NO se ha probado en un teléfono real, en otras versiones de Android, con cuentas reales ni con un release firmado.
- **e2e de interfaz:** no se repitieron en este paso porque no cambió código compartido; la última ejecución completa (patrimonio 7/7, movimientos 10/10, análisis 5/5, diálogo 3/3, perfil 8/8, inicio 10/10, respaldo 10/10) corresponde al paso anterior.
- **Alcance conservado:** solo variante `prueba` salvo el parámetro opcional `manejadorErrores` de `Almacen`; sin sesión real, interfaz, paneles, usuarios, sincronización, respaldos ni Supabase; la app personal y su esquema no cambian; sin commit ni push.
- **LIMPIEZA PENDIENTE (separada):** existe una copia desechable en `scratchpad\mut2` de la sesión (fuera del repositorio) que contiene copias de `local.properties` y `firma.properties`. No se ha borrado ni movido; NO debe incluirse en Git ni en un commit y debe eliminarse por separado.
- **Riesgos residuales:** un archivo definitivo vacío o sin marca (tras una interrupción) y un journal activo bloquean la cuenta hasta que se diseñe una limpieza o recuperación aparte; los `.nueva` heredados siguen bloqueando; ventana entre la validación en solo lectura y la apertura con `Almacen` (no es protección contra manipulación); la app personal conserva el manejador de Android que borra bases corruptas; cerrar cuentas con peticiones en curso y limpiar el WebView siguen pendientes (etapa 3).
- **Estado de Git (solo commits locales; NO hay push):** el trabajo está en commits locales separados y verificados cada uno en un worktree temporal: `6803de1` (núcleo y backend: perfil y requisitos), `220aaf0` (frontend), `23f2d17` (app personal Android: perfil, requisitos, respaldo v4 y puerta `ControlAcceso`; mezcla esos dos temas porque sus hunks están mezclados y lo dice su mensaje), `4a9dd97` (renombrado de la configuración de firma de release) y `47b5468` (variante `prueba`, etapas 1, 2 y 2.1). Los encabezados anteriores que dicen «sin commit» describen el momento en que se escribieron. Este documento y la maqueta del recorrido comercial se commitean después, por separado.
- **Pendiente / no demostrado, sin cambios:** muerte real del proceso, pérdida de energía, teléfono real, otras versiones de Android, cuentas reales y release firmado con la clave propia. Limpieza pendiente fuera del repositorio: los worktrees temporales y `scratchpad\mut2`, que no se han borrado.

### FinSana Prueba: etapa 3 (la sesión autenticada decide la cuenta y abre el WebView; commit local, sin push)

- **Alcance (solo variante `prueba`; ningún cambio compartido):** icono único hacia la entrada; la sesión autenticada de Supabase decide qué base por UID se abre; pantalla de datos con un WebView NUEVO por sesión y una barra nativa; cierre de sesión en dos fases; control restrictivo por lista explícita. NO cambian la app personal ni su esquema, el frontend, los paneles, los usuarios, el registro cerrado, los respaldos (siguen denegados) ni la sincronización. Sin persistencia de la sesión, sin refresco, sin bloqueo por inactividad y sin modo sin conexión.
- **Decisiones aplicadas (D1–D4):** D1 opción A: sin vencimiento propio; el token solo sirve para el cierre remoto y la cuenta local sigue abierta hasta cerrar sesión o morir el proceso. **Una revocación o eliminación del usuario en el servidor NO se detecta hasta el siguiente inicio de sesión.** D2: el UID del inicio de sesión se contrasta con `GET /auth/v1/user`; si difieren se rechaza; si esa consulta falla por red se continúa con el UID del login (no es un bloqueo permanente). D3: prueba con `am force-stop` (solo comprueba, no borra ni repara). D4: la barra nativa muestra los primeros 8 caracteres de la huella de la base como «ID técnico de la base (verificación; no es tu UID)»; no es el UID ni un dato financiero y no se registra en logs ni se envía a Supabase.
- **Flujo:** `SIN_SESION → ABRIENDO → ACTIVA → CERRANDO → SIN_SESION` (`ControladorDeSesion`, puro y probado). Identidad inválida (sin UID, no canónico, discordante) o apertura rechazada (marca, corrupción, restos…): no se entra, se muestra un mensaje genérico sin UID, la sesión se descarta y se pide su cierre remoto; no se repara ni se borra nada. La sesión ya NO vive en la pantalla de acceso: la tiene el controlador del proceso (solo memoria); destruir la pantalla no cierra la sesión.
- **Cierre de cuenta con peticiones en curso (dos fases):** (1) bloqueo inmediato desde cualquier hilo (`GuardiaDeCuenta.bloquear`): el control deniega lo que aún no empezó y la sesión del puente deja de ser vigente; la pantalla se cubre con una vista neutra; (2) el cierre de la cuenta va al hilo de datos DETRÁS de lo que ya estaba en la cola: la petición en curso termina entera (atómica) y las demás reciben 401 sin tocar datos; una respuesta que llega después se DESCARTA sin entregarla ni registrarla. Pasados 10 s se avisa «Cerrando…» sin forzar nada. El cierre local no espera a la red; el cierre remoto se pide después.
- **WebView:** `FinanzasPruebaActivity` copia la configuración de seguridad de `MainActivity` (una prueba JVM lee ambos archivos y exige que sean idénticas), con `FLAG_SECURE`. Al cerrar o destruirse: `about:blank`, historial, caché y formularios, quitar y `destroy()`, y cookies y `WebStorage` del proceso. Nunca se reutiliza. «Atrás» en la raíz manda la app a segundo plano SIN cerrar la sesión.
- **Control de acceso:** el singleton heredado (`finsana.db`) deniega TODO; cada cuenta usa la lista explícita de 37 rutas (de las 43 del router), con `/respaldo/*` y `POST /auth/logout` denegados a propósito. Una prueba del emulador exige que cada ruta del router esté en la lista permitida o en la denegada.
- **Manifiesto:** `MainActivity` sin icono y no exportada; `AccesoPruebaActivity` es la única entrada (`singleTop`); la pantalla de datos no está exportada.
- **Verificado por mí (ejecutado):**
  - JVM SIMULADAS: prueba 209 (43 nuevas: identidad, control por lista, guardia en dos fases, máquina de estados, despachador con descarte de tardíos, paridad del WebView, UID confirmado en el cliente) y debug 81; 0 fallos.
  - Emulador con SQLite REAL y el hilo de datos real (autopruebas): 31/31, incluidos (a) cada ruta del router clasificada y el control real de la cuenta respetado y (b) cierre con una petición en curso y otras en cola, en dos variantes (vigencia o solo guardia): la petición en curso termina entera, las encoladas no escriben, lo tardío no se entrega y toda referencia vieja falla.
  - Emulador, interfaz REAL con un Supabase SIMULADO (sin red real ni credenciales; usuarios, contraseñas y UID inventados): 15/15 pasos: un solo icono y `MainActivity` no lanzable (`SecurityException`); Ana inicia sesión y se abre la base nombrada con el SHA-256 de SU UID; el ID técnico de la barra coincide con la huella de esa base; la finsana.db heredada (`Composicion.servicios`) nunca se inicializa; «Atrás» conserva la sesión y el mismo WebView; «Cerrar sesión» vuelve a la entrada y pide el cierre remoto; Beto entra con un WebView nuevo sin nada de Ana (historial 1 al abrir, sin cookies, sin `localStorage`, sin la memoria de la página, sin sus datos); cada cuenta ve solo lo suyo; identidad discordante y UID en mayúsculas rechazados sin crear bases y con cierre remoto; consulta de usuario caída por red no bloquea; contraseña incorrecta sin sesión; WebView caído (`Page.crash`) se recrea con la misma sesión; `am force-stop` con la sesión activa: al volver es la entrada, sin servicios activos y con las bases byte a byte iguales.
  - Defecto encontrado y corregido durante las pruebas: el mensaje de rechazo («no coinciden… no se abrió ninguna cuenta») se perdía al llegar el resultado del cierre remoto; ahora se conserva.
  - Mutaciones sembradas en una copia desechable (cada una por separado, solo pruebas JVM): control que ignora el bloqueo, entrega de respuestas tardías, no retirar el WebView, no contrastar el UID, no destruir el WebView, permitir una ruta de respaldo y no bloquear antes de cerrar; todas detectadas.
- **Residuos del WebView (medidos, no supuestos):** tras cerrar las sesiones de Ana y de Beto, `app_webview` queda con ~42 archivos / ~4,6 MB y `cache` con 8–11 archivos / ~250 KB: es el tiempo de ejecución de Chromium (índices vacíos de caché HTTP y de código, bases `Cookies`, `Local Storage`, `Session Storage`, `WebStorage`, `Crashpad` y datos de variaciones). Una búsqueda de cadenas en TODOS esos archivos no encontró «Cuenta de A», «Cuenta de B», los correos, las contraseñas ni los tokens simulados, y no hay volcados `.dmp`. Una búsqueda de cadenas NO prueba que no haya datos codificados.
- **Observación del entorno:** una vez el emulador (2 GB de RAM) quedó sin memoria y sin swap y la app mostró «no responde» (ANR) al iniciar sesión; tras reiniciarlo no se reprodujo en ninguna de las ejecuciones siguientes. No se demostró un defecto de la app, pero tampoco se descartó.
- **NO demostrado / NO ejecutado:** Supabase real, Google real y Credential Manager real (los probará el usuario a mano); vencimiento real del token; que una revocación en el servidor no se detecte hasta el siguiente login (es la decisión D1, no una prueba); cierre de la cuenta con una petición en curso por la interfaz (solo se probó a nivel de hilo de datos, con el despachador real); muerte REAL del proceso durante una transacción o `onCreate`; pérdida de energía; teléfono real y otras versiones de Android; release firmado; los e2e de la app personal (debug) no se repitieron porque no cambió código compartido (los últimos completos son los de la etapa 2.1).
- **Riesgos residuales:** los tokens quedan en memoria del proceso hasta que el recolector los libere; un proceso terminado deja la sesión del servidor viva hasta que caduque; con la app en segundo plano la sesión sigue abierta (sin bloqueo por inactividad); el WebView conserva los directorios de ejecución de Chromium aunque no contengan datos de la cuenta; la copia de la configuración del WebView depende de la prueba de paridad; el cierre puede quedar en «Cerrando…» si el hilo de datos tarda mucho (la cuenta sigue bloqueada, no se fuerza nada); `FLAG_SECURE` no impide la captura por accesibilidad ni por quien tenga el dispositivo desbloqueado.
- **Cómo probar con Supabase REAL de forma segura (lo hace el usuario, no Claude):** (1) compila con tu `android/local.properties` (fuera de Git) con `supabase.url`, `supabase.publishableKey` y, para Google, `supabase.googleWebClientId`; nunca una clave `sb_secret_`/service_role (el build falla si la detecta); (2) `assemblePrueba` e instala solo la variante `com.finsana.app.prueba` (no toca tu app personal); (3) abre «FinSana Prueba» y entra con tu usuario invitado; (4) comprueba que la barra muestra tu correo y un ID técnico de 8 caracteres, y que ese ID es `SHA-256(tu UID)` truncado: en PowerShell, `$b=[Text.Encoding]::UTF8.GetBytes('<tu UID del panel>'); (([BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash($b)) -replace '-','').ToLower()).Substring(0,8)` (ejecútalo en tu máquina; no pegues el UID en chats ni en archivos del repositorio); (5) registra un dato, pulsa «Cerrar sesión» y comprueba que vuelves a la entrada y que el panel de Supabase no muestra usuarios nuevos ni cambios; (6) vuelve a entrar y comprueba que tus datos siguen; (7) prueba una cuenta de Google no invitada y confirma que el servidor la rechaza (sin crear usuario); (8) opcional: termina la app desde recientes y comprueba que al volver pide iniciar sesión otra vez. No pegues contraseñas, tokens ni claves; si algo falla, copia solo el mensaje de la pantalla.

### FinSana Prueba: etapa 4 (demostrar el recorrido existente del sistema experto por cuenta; commit local, sin push)

- **Alcance (decisiones aprobadas):** SOLO demostrar y documentar el recorrido que ya existe, por cuenta autenticada. NO hay código de producto nuevo: ni entidades, campos, categorías, reglas, rutas ni sincronización; no cambian la app personal ni su esquema, el frontend compartido, el control restrictivo (siguen las 37 rutas permitidas) ni `/respaldo/*` (sigue denegado). El perfil financiero queda fuera del recorrido mínimo. Lo añadido es solo código de PRUEBAS y guiones: `SuiteRecorrido.kt` (autopruebas del emulador), usuarios con sufijo numérico en el Supabase SIMULADO (`TransporteFalso.kt`), `ayudas-prueba.mjs` y `recorrido-prueba.mjs` (e2e), y el registro de la suite en `AutopruebasCuentasActivity`.
- **Recorrido mínimo demostrado («cerrar un mes y analizarlo»):** un activo, los movimientos del mes anterior, los saldos declarados al cierre del mes, cierre del periodo, requisitos (solo lectura), generar el análisis (motor difuso `MotorDifusoKotlin` con `finsana.fcl` y recomendaciones por reglas) y leerlo del historial. Todo corre en el teléfono sobre la base de la cuenta; el backend no interviene en ejecución (solo aporta el archivo del modelo en el build y las pruebas de referencia). Los datos del mes de Ana son los de `analizar.mjs`; los de Beto son otros (más deuda, sin reserva).
- **Verificado por mí (ejecutado), en un worktree temporal con exactamente el contenido del commit:**
  - Autopruebas del emulador con SQLite REAL y el hilo de datos real: 36/36 (5 casos nuevos): (1) Ana, Beto y una tercera cuenta con las MISMAS entradas que Ana; (2) solo se analiza un mes terminado, cerrado y con saldos; (3) el motor falla a mitad del análisis; (4) fallo justo DESPUÉS de guardar, dentro de la transacción; (5) cierre de la cuenta con un análisis EN CURSO.
  - e2e de interfaz REAL con un Supabase SIMULADO (sin red real ni credenciales; cuentas nuevas en cada ejecución): `recorrido-prueba.mjs` 8/8 y `sesion-prueba.mjs` (etapa 3) 15/15.
  - JVM: debug 81 y prueba 209, 0 fallos. Backend con Docker (Testcontainers): 727 pruebas, 0 fallos, 1 omitida (exportador opcional de vectores). Compilación de release correcta; manifiestos combinados de debug y release con 0 permisos; la variante prueba con un solo icono de lanzamiento.
  - Regresión de la app personal (debug): autopruebas 72/72 y e2e patrimonio 7/7, movimientos 10/10, análisis 5/5, analizar 11/11, diálogo 3/3, perfil 8/8, inicio 10/10 y respaldo 10/10.
  - Mutaciones sembradas en una copia desechable NUEVA (`mut3`; no se tocó `mut2`), cada una por separado y ejecutando las autopruebas del emulador: dejar de exigir mes terminado y cerrado → falla el caso del mes terminado; todas las cuentas comparten una base → fallan 10 casos, incluidos aislamiento y cierre en curso; el modelo ignora sus entradas → falla el caso de determinismo (resultado distinto entre entradas distintas); el bloqueo de la guardia no niega lo nuevo → fallan los dos casos de cierre con petición en curso; la transacción confirma aunque falle → falla el caso del fallo tras guardar. (Una primera pasada de las cinco no valió: el build de la copia falló por excluir los `.png` de `res`; se repitió.)
- **Evidencia de aislamiento entre Ana y Beto:** (a) cada análisis queda solo en la base de su cuenta: Ana 2 análisis (4 recomendaciones), Beto 1 (4) y la tercera cuenta 1; 5 movimientos de Ana y 4 de Beto; la base de Ana no tiene el activo de Beto ni al revés; la marca de cada base es la huella de su UID; (b) los ids locales coinciden entre bases (ambas empiezan en 1) y aun así `GET /analisis/1` devuelve lo de cada cuenta; (c) Beto no ve movimientos, cierre ni análisis de Ana (tampoco en la interfaz) y Ana, al volver, conserva todo idéntico; (d) tras `am force-stop` todas las bases quedan byte a byte iguales.
- **Evidencia de determinismo:** el mismo cálculo repetido en la misma cuenta, y las mismas entradas en otra cuenta, dan resultados idénticos (se comparan en forma canónica sin ids ni instantes); entradas distintas dan salud/riesgo e indicadores distintos. No se reejecutó la verificación de vectores dorados del motor contra el backend en esta etapa (la de etapas anteriores sigue siendo la referencia).
- **Evidencia de atomicidad y cierre seguro:** (a) el motor que falla antes de guardar: 0 análisis y 0 recomendaciones, y luego el cálculo real guarda 1 análisis y sus recomendaciones; (b) fallo DESPUÉS de guardar (se escribe y falla dentro de la transacción): se REVIERTE todo (0 y 0); (c) cierre de la cuenta con un análisis a medias (bloqueado dentro de su transacción): el análisis en curso termina entero (1 análisis con TODAS sus recomendaciones), las peticiones encoladas detrás no escriben (devuelven 401 o se descartan según la sesión siga vigente o no), lo tardío no se entrega y toda referencia vieja falla con `CuentaCerradaException`.
- **Solo un mes terminado:** el mes en curso, un mes futuro, un mes terminado pero abierto y un mes cerrado sin saldos se rechazan (409 o 422) sin crear análisis ni recomendaciones; la interfaz del mes en curso dice «todavía no termina» y no ofrece «Generar análisis». Los casos calculan «el mes anterior» con la fecha del dispositivo.
- **Restos conservados (a propósito):** en el emulador quedan 9 bases de cuentas simuladas de los e2e (cada ejecución usa cuentas nuevas) con sus journals de 0 bytes; las autopruebas informan de ellas como «restos previos» y no las tocan. No se borró nada.
- **NO demostrado / NO ejecutado:** Supabase y Google reales (los probará el usuario a mano); el cierre con un análisis en curso por la interfaz (solo se probó a nivel de hilo de datos con el despachador real); muerte REAL del proceso durante una transacción o durante un análisis (`am force-stop` solo se probó con la sesión en reposo); pérdida de energía; teléfono real y otras versiones de Android; release firmado y el e2e `release.mjs`; los e2e dependen de la interfaz compartida.
- **Limitaciones y riesgos residuales:** los datos de cada cuenta viven SOLO en ese dispositivo (sin respaldo ni sincronización; `/respaldo/*` denegado): desinstalar la app los pierde; el análisis solo se puede generar para un mes terminado; un análisis lento retrasa el cierre de la cuenta (aviso «Cerrando…» a los 10 s, sin forzar nada); el modelo se valida por su huella y por los vectores dorados de etapas anteriores, no se reevalúa aquí; la interfaz es la compartida con la app personal y no se revisaron sus textos legales; siguen vigentes los riesgos de la etapa 3 (tokens en memoria, sesión del servidor viva tras terminar el proceso, revocación no detectada hasta el siguiente login, ANR puntual observado con el emulador sin memoria).
- **Cómo probar este recorrido con Supabase REAL de forma segura (lo hace el usuario, no Claude):** (1) compila `assemblePrueba` con tu `android/local.properties` (fuera de Git; nunca una clave secret o service_role) e instala solo la variante `com.finsana.app.prueba`; (2) entra con tu usuario invitado y comprueba el ID técnico de la barra (ver la sección de la etapa 3); (3) en Inicio registra al menos un ingreso y un gasto con fecha del MES ANTERIOR; (4) abre «Analizar» del mes anterior y sigue los pasos: datos al cierre, gastos básicos (acepta la sugerencia o escribe una cifra), guardar, cerrar y «Generar análisis»; (5) cierra sesión y vuelve a entrar: el análisis debe seguir igual; (6) comprueba en el panel de Supabase que no aparecen usuarios nuevos ni cambios; (7) opcional: repite con una segunda cuenta invitada y confirma que no ve nada de la primera; (8) intenta analizar el mes en curso: debe decir que todavía no termina. No pegues contraseñas, tokens, claves ni tu UID en chats ni en archivos del repositorio; si algo falla, copia solo el mensaje de la pantalla.

### Asistente de chat (variante `prueba`): bloque 4.7, extremo a extremo con el proxy alojado (2026-12-01; publicado el 2026-12-02 en `chore/tramo3-asistente`)

- **Detalle y evidencia:** `docs/asistente-chat-etapa4.md` §12. Resumen del estado:
- **Ejecutado por mí (medido):** casos negativos, cuota exacta de 20, aislamiento entre dos usuarios y 5 fallos reales contra el servicio alojado; en el emulador `Pixel_9` con el APK de `prueba`: chat normal con y sin saldos, modo guiado con y sin red, sin conexión, sesión vencida, cuota agotada, fallos agotados, mes pasado, más de 24 meses, fuera de lista y rechazos locales de importe sin red.
- **Reportado por la usuaria (no ejecutado por mí):** creación del proyecto, aplicación de la migración (tres comprobaciones vistas en sus capturas), secretos, despliegue de la función, los cambios de «Confirm email» y del nombre del modelo, y la revisión en el panel de los registros de la última invocación (sin filas pegadas).
- **Hallazgo grave corregido (`101f80a`):** la variante `prueba` se cerraba al abrir la cuenta por una expresión regular del núcleo incompatible con el motor de Android (llave de cierre sin escapar); las pruebas JVM no podían detectarlo. Prueba nueva `RegexCompatiblesConAndroidTest` (solo cubre llaves). La app personal no se ve afectada: no incluye código del asistente.
- **Abierto / no verificado:** los registros de las pruebas de ayer (no se pudieron ver en el panel; no se determinó si por el rango o por la retención; una primera consulta, sin modificar el selector de rango —valor desconocido—, dio 0 filas; en la vista Logs, con el selector en 24 horas y el filtro Edge Function, el panel no muestra registros de ayer, reportado por la usuaria; no se afirma nada sobre su contenido), un token realmente caducado, el teléfono real y el gasto real en AI Studio. **Solo se revisó la invocación de la llamada 12**, hecha el 2026-12-02 a las 00:15:45 hora de Mazatlán; la revisión en el panel fue a las 00:19 de ese día (reportada por la usuaria, sin filas pegadas): 1 fila de la plataforma y 3 de la función (`booted`, `{"evento":"ASISTENTE_OK"}`, `shutdown`) que, según ella, no contienen pregunta, saldos, token ni claves. **Verificado:** el modelo restaurado, con la llamada 12 (200 a las 00:15:45 hora de Mazatlán, medido por mí; contador 12 de 15; unos 0,0002 USD estimados). Lo demás de la etapa 4 sigue como en §7–§11 del plan.

### Personalización por cuenta (alcance A): re-verificación de B1 a B5 (2026-12-02; publicado en `chore/tramo3-asistente`)

- **Ejecutado por mí (medido):** pruebas JVM forzadas (101 en depuración, 379 en `prueba`, 0 fallos); autopruebas de Kotlin (74 de 74 y 38 de 38); 11 guiones e2e en el emulador Pixel_9 (105 pasos, 0 fallos); `tsc` y Vitest (823 de 823); escaneo de los APK.
- **Un fallo, de prueba y no de producto:** `capacidades-prueba.mjs` falló en el paso 3 porque la variante `prueba` expone también la clave `asistente` (mi commit `8bcdb43`, bloque 4.3 del chat). Se corrigió la aserción (commit `9cf8611`, solo de prueba): ahora exige exactamente las tres claves. Una mutación sembrada (quitar `personalizacionPospuesta` de `CapacidadesWeb.kt`) hizo fallar el guion en el paso 3 y el archivo se restauró con el mismo hash (`EE03CCA9…F1B2`) sin commitearse.
- **Pendiente cerrado:** `addDocumentStartJavaScript` / `DOCUMENT_START_SCRIPT` funciona en el emulador (Chrome 157.0.8103.50).
- **No verificado:** teléfono real (después se probó la variante `prueba` sin proyecto alojado: ver la entrada siguiente); APK `release`; muerte real del proceso durante el guardado del perfil; la diferencia de ~122 KB del APK de depuración (2,213,150 bytes frente a 2,090,803 en una medición anterior) **no está explicada ni investigada**.
- **Los guiones usan un Supabase simulado:** no contactaron el proyecto alojado. Las autopruebas de depuración usan bases temporales y no tocan `finsana.db`; `modulos-personal` y `presentacion-personal` hicieron `pm clear` de `com.finsana.app` en el emulador.

### Teléfono real: variante `prueba` sin proyecto alojado (2026-12-02)

- **Dispositivo:** teléfono plegable Samsung con Android 17 (API 37), WebView `com.google.android.webview` 157.0.8103.50. No se anotan serie ni datos personales.
- **Ejecutado por Claude (medido):** `com.finsana.app.prueba` compilada con valores ficticios (558 entradas del APK revisadas, 0 valores reales) e instalada solo en el perfil principal (`--user 0`); la app personal ya instalada no se tocó (misma fecha de actualización antes y después). Siete guiones e2e por CDP, sin reintentos ni fallos, 85 pasos: `capacidades-prueba` 10 de 10, `cuestionario-prueba` 17 de 17, `cuestionario-atras` 5 de 5, `regresion-prueba` 11 de 11, `sesion-prueba` 15 de 15, `modulos-prueba` 17 de 17 y `presentacion-prueba` 10 de 10. Usan un Supabase simulado.
- **Reportado por la usuaria (no ejecutado ni observado por Claude):** las ocho pruebas manuales salieron bien: teclado; rotación a mitad del cuestionario y del modo guiado; modo guiado en modo avión; ir a segundo plano y volver; captura de pantalla bloqueada; plegar y desplegar a mitad del cuestionario y del modo guiado.
- **No verificado en el teléfono:** el chat real; un token realmente caducado; los guiones de la app personal y las autopruebas de Kotlin; un APK `release`. No se registró en qué posición del plegable corrieron los guiones.
- **Pendiente:** chat real en el teléfono y token caducado; gasto real en AI Studio; APK `release`; los ~122 KB del APK de depuración; cierre 4.9 (limpieza de credenciales y del proyecto de pruebas). Aparte, verificar de qué proyecto es el valor con prefijo `sb_publishable_` de `RenovadorDeSesionTest.kt`, ya presente en la base publicada (sin tocar).

### Chat real en el teléfono, token caducado, APK `release` y pendientes (2026-12-02; actualiza las dos entradas anteriores)

- **Detalle:** `docs/asistente-chat-etapa4.md` §13.
- **Reportado por la usuaria (no ejecutado ni observado por Claude):** el chat real en el teléfono respondió bien en cuatro consultas (contador de 19 a 15) y sin conexión ofreció el modo guiado. En AI Studio no hay cuenta de facturación (nivel gratuito, 0 USD; 499 solicitudes en total, sin valor anterior).
- **Token realmente caducado, petición HTTP desde la PC (medido):** respuesta **401** `UNAUTHORIZED_ASYMMETRIC_JWT` / `Invalid JWT`. La consulta salió a las 17:41, unas 3 h 37 min después de caducar el token, no a las 14:07; **no se comprobó la causa del retraso**. Ese 401 **no dice por sí mismo que fue por caducidad**: lo sabemos por el campo `exp`. **El caso de token caducado sigue sin probarse en el teléfono.**
- **429 de Gemini (leído en el código, no ejecutado contra un 429 real):** el teléfono muestra el aviso genérico de servicio no disponible. **Mejora pendiente antes de publicar:** decir que se alcanzó un límite de uso y que se vuelva a intentar más tarde.
- **~122 KB del APK de depuración (medido): explicados.** Son huecos del ZIP por el empaquetado incremental; las 69 entradas son idénticas.
- **APK `release` (medido):** comparado con la base y probado al arrancar en el emulador; sin permisos, sin clases del paquete del asistente ni marcas del chat.
- **Controles de no regresión:** prueba nueva del control 3 (commit `c8819e2`, solo `src/test`); la lista de rutas se arma con las mismas funciones que `Servicios.kt`, no construyendo `Servicios`.
- **Riesgo pendiente:** el nivel gratuito de Gemini permite a Google usar lo enviado (no se verificaron los términos vigentes). Antes de usar datos reales: clave de pago con tope de gasto.
- **Pendiente:** token caducado en el teléfono; revisar el proceso de la app `prueba` del teléfono tras la última instalación; mejora del aviso del 429; cierre 4.9 (consolas, credenciales, proyecto de pruebas, `%TEMP%\fs-ab` y la app `prueba` del teléfono), aplazado por decisión de la usuaria.

### Aviso propio ante el límite de uso del proveedor (2026-12-02; commit `7ad57f3`; actualiza la entrada anterior)

- **Detalle:** `docs/asistente-chat-etapa4.md` §14.
- **Hecho:** ante `503 PROVEEDOR_SATURADO` la variante `prueba` dice que se alcanzó un límite de uso y que se vuelva a intentar más tarde, con el modo guiado disponible.
- **Ejecutado por Claude (medido):** `testPruebaUnitTest` 384 y `testDebugUnitTest` 105 pruebas, 0 fallos; Vitest 823 de 823; `typecheck` sin errores; cuatro mutaciones detectadas.
- **No probado ni comprobado:** no se probó contra un 429 real ni en el teléfono; no se comprobó que la función desplegada sea idéntica al código; no se ejecutaron las variantes comerciales.
- **Límite conocido:** un 429 de la plataforma de Supabase seguirá mostrando el aviso genérico, y ahora hay una prueba que lo fija.
- **Prueba del frontend:** la comprobación de `chatGuiado.test.ts` admite ahora exactamente un texto compartido, y la pareja la fija la tabla de la propia prueba.
- **Pendiente:** token caducado en el teléfono; revisar el proceso de la app `prueba` del teléfono; cierre 4.9. **La limpieza de consolas depende de la prueba del token caducado o de que la usuaria decida saltársela.**

### Alcances D y E: PR #1 en `main` y prueba en el teléfono (2026-12-03)

- **Detalle:** `docs/progreso-d-e.md` §16.
- **Ejecutado por Claude:** `com.finsana.app.prueba` compilada desde `8a8925c` e instalada con `install -r` en el perfil principal, sin borrar ni desinstalar; la app personal del teléfono no se tocó.
- **Reportado por quien es titular del repositorio (no ejecutado ni observado por Claude):** D básico y E probados en el teléfono, TalkBack incluido; la migración de la base al esquema 5 se completó sin incidencias.
- **Pendiente:** D2 y D3 pospuestos; la app personal del teléfono no se ha actualizado desde esta sesión.

### Rediseño visual, fase 0 (2026-12-03; rama `feat/rediseno-visual`)

- **Detalle y resultados:** `docs/plan-rediseño-visual.md` §12.
- **Ejecutado por Claude (emulador y PC, datos ficticios):** el fallo de «Respaldo» en `prueba` se reprodujo antes de corregirlo; tras el cambio, Vitest 865 de 865, tipos y 21 guiones del emulador aprobados.
- **No comprobado:** teléfono real, tema oscuro, variante comercial en ejecución.

### Rediseño visual, fase 0b: respaldo en `prueba` (2026-12-03; rama `feat/rediseno-visual`)

- **Detalle y resultados:** `docs/plan-rediseño-visual.md` §12.1.
- **Cambio de seguridad:** el control de `prueba` permite ahora las cinco rutas `/respaldo/*` (antes denegadas); `POST /auth/logout` sigue denegado.
- **Ejecutado por Claude (emulador y PC, datos ficticios):** Vitest 867, JVM 105/389/433/430, autopruebas de `prueba` 38 de 38 y 14 guiones del emulador, incluido exportar y restaurar con el selector real, también en otra cuenta.
- **No comprobado:** teléfono real y guiones de la comercial.

### Chat: «Entendí», «Corregir», mes calculado en el teléfono y fecha que falta (2026-12-05; rama `feat/chat-viabilidad`; **sin commit**)

- **Detalle y decisiones:** `docs/asistente-entendi-propuesta.md` (§10). Solo la variante `prueba` y el núcleo; **la función de Supabase no cambió** (versión 5, `6eb019e`) y no se desplegó nada. Consultas de Claude a Gemini: **20**, sin cambios.
- **Qué hay:** el teléfono reconoce la fecha escrita y calcula el mes (si hay un solo mes distinto manda él, aunque el modelo proponga otro; sin fecha o con dos meses distintos pide el mes con botones, sin gastar otra consulta); «Entendí» con importe y mes siempre; «Corregir» abre el modo guiado con los datos; ayuda sobre «pesos» o `$`; el extractor ya no toma «en 2027» o «para 2027» por un importe. Proxy simulado solo en `prueba`, con pruebas que impiden que llegue a personal o comercial.
- **Aprobado por el titular (2026-12-05):** fase 4; «Entendí» con letra 1.5 puede requerir desplazar; la fecha incidental gana sobre la del modelo (la línea «Mes: escribiste…» lo muestra). **Aplazado:** botones para fechas incompletas («en 2027», «en marzo»). **Sin confirmar:** que los atajos «Otro importe/Otro mes» salgan solo tras un resultado real y los demás cambios listados en el §10 del documento; los textos, que el titular revisa en las capturas.
- **Ejecutado por Claude (PC y emulador `emulator-5554`, datos ficticios, transporte simulado, sin `pm clear`; wifi y datos del emulador apagados en los guiones de regresión y del repaso personal/comercial, **no** en `fecha-prueba`, que corrió con la red encendida pero con el APK apuntando a una URL ficticia y sin ninguna de Supabase):**
  - Pruebas escritas **antes** y vistas fallar (backend 11 de 23, Android `prueba` 9 de 410, frontend 11 de 941); después, todas en verde: dominio sin Docker 353/353, `prueba` 410, `debug` 106, `comercial` 437, `comercialDepuracion` 433, Vitest 941/941, `tsc` sin errores, proxy 204 (178 aprobadas, 26 omitidas, sin tocar). Se actualizaron expectativas existentes por el comportamiento aprobado (las dos pruebas de «30 preguntas» esperan el mes que dice cada pregunta; «fuera de lista» lleva su aviso; el cuerpo de la lista incluye `entendido`).
  - **Backend completo con Docker 29.9.2** (`gradlew clean build`): `BUILD SUCCESSFUL`, 58 clases, 906 pruebas, 1 omitida (`ExportadorVectoresDoradosTest`), 0 fallos.
  - Guiones de emulador con letra 1.0 y 1.5: `fecha-prueba` 13/13 y 13/13; `viabilidad-prueba` 12/12 y 12/12; `rediseno-ronda1-prueba` 9/9 y 9/9; `rediseno-ronda2-prueba` 12/12 y 12/12; `rediseno-ronda2-verificacion` 6/6 en claro 1.0, oscuro 1.5 y sin animaciones 1.0. Ninguno esperaba textos antiguos del chat. Con 1.5 el primer botón de mes se ve entero sin desplazar (el guion lo exige); «Entendí» queda bajo el borde en «falta la fecha» y en las proyecciones.
  - App **personal** (APK debug recompilado, `install -r`): `capacidades-personal` 5/5 y `cuestionario-personal` 4/4 (solo observan); `#/chat` redirige a Inicio y no hay pestaña de chat; el APK no contiene clases del simulador ni del asistente (0 en 13 marcas).
  - App **comercial** (gemelo de depuración recompilado, `install -r`): primero un arranque manual sin fallos en el registro; después, con `pm clear` autorizado **solo para `com.finsana.app.comercial.depuracion`** en `emulator-5554` (confirmado con `pm list packages` que es distinto de `com.finsana.app` y de `.prueba`), siete guiones aprobados: `comercial-depuracion` 13/13, `borrado-cuenta` 6/6, `compra-comercial` 11/11, `libre-sin-red` 4/4, `revocacion-comercial` 5/5, `sesion-persistente` 6/6 y `tema-comercial` 4/4. **No se ejecutó `compatibilidad-respaldo`**: limpia también la app personal y no estaba autorizado. La variante `comercial` real no se ejecutó (437 pruebas JVM en verde). Quedaron en las descargas del emulador dos archivos ficticios de `libre-sin-red`; la base de la app personal y las de `prueba` siguen igual.
- **Correcciones a los guiones:** `ayudas-prueba.mjs` esperaba 2,5 s fijos y en un arranque en frío abría el acceso antes de instalarse el transporte simulado (el guion falló sin escribir credenciales y la app intentó una URL ficticia sin red); ahora espera la línea de registro. `rediseno-ronda2-verificacion.mjs` devuelve el tema a «sistema» por el canal de la app si estaba forzado (en su primer intento falló con fondo oscuro en modo claro; esa corrección no se llegó a activar en las corridas aprobadas y no sé explicar con certeza el primer fallo). Nuevo `fecha-prueba.mjs`.
- **Incidentes:** el emulador se cerró solo dos veces durante la sesión; se arrancó en frío (`-no-snapshot-load`). Las bases de la app personal y las 9 de `prueba` anotadas al inicio conservan su huella; se añadieron cuentas ficticias de `prueba` (una por corrida). Docker Desktop no estaba en marcha: se arrancó.
- **Verificación del release personal:** nuevo `android/verificar-release-personal.ps1` y `docs/guia-apk-release-personal.md`; probados con APK ya existentes (el release anterior, firmado con la clave de depuración, da «TODO CORRECTO» salvo el aviso de clave; el debug falla por depurable; el de `prueba`, por identificador, permisos y marcas). **No se generó ningún release firmado.** `docs/guion-prueba-telefono-entendi.md`: guion para el teléfono, pendiente de aprobación (gasta 3 consultas del proxy).
- **Automatización al fusionar:** el repositorio no tiene `.github` ni scripts de despliegue (en `origin/main` `6eb019e` tampoco) y `servicio-asistente/supabase/config.toml` no define integración con GitHub. No se pudo consultar GitHub (`gh` no está instalado) ni el panel de Supabase.
- **No comprobado:** teléfono real, modelo real con el prompt vigente, TalkBack, APK release firmado con la clave del titular, `compatibilidad-respaldo`, y los botones para fechas incompletas (no implementados; fase aparte). **Verificación por commit omitida:** solo se comprobó el conjunto.

### Chat: viabilidad de un gasto (2026-12-04; rama `feat/chat-viabilidad`)

- **Detalle, parámetros aprobados, pasos de despliegue y lo no comprobado:** `docs/asistente-chat.md` §18.
- **Segunda ronda:** recorte de como máximo el 50 %, dos cambios de texto, veredicto visible sin subir y el proxy propone `viabilidad_gasto` (desplegado después como versión 4 y **revertido**; ver abajo).
- **Ejecutado por Claude (emulador y PC, datos ficticios):** Vitest 930, dominio del asistente 146/146, JVM 105/397/435/432, proxy 178 aprobadas y 26 omitidas, y los guiones del chat en `prueba` con letra 1.0 y 1.5 (la pregunta escrita, contra un proxy simulado), aprobados.
- **Textos de «fuera de lista» y «no pude entender» aprobados y aplicados;** pasos de despliegue en §18.6 (su ejecución, abajo).
- **No comprobado en esas pruebas:** teléfono real, modelo real con el prompt nuevo y función desplegada.
- **Pruebas pendientes, ejecutadas por Claude después (código de `6a73160`):** Vitest 930/930; `backend` completo con Testcontainers, 873 pruebas, 0 fallos y 1 omitida (exportador de vectores, se activa con una variable de entorno); JVM comercial 435 y comercialDepuracion 432, sin fallos; en el emulador, 15 guiones de `prueba` (21 ejecuciones con repeticiones por letra y modo) y 19 de la app personal (incluido `release.mjs`), aprobados. `patrimonio.mjs` falló un paso la primera vez («No hay un campo con la etiqueta: Nombre», en Deudas) y pasó 7/7 en tres repeticiones: se trata como **fallo intermitente del guion, no de la app** (criterio del proyecto; la causa exacta no se confirmó).
- **Los 9 guiones restantes (con `pm clear` autorizado solo en el emulador):** aprobados `tema-prueba` 5/5, `borrado-cuenta` 6/6, `compatibilidad-respaldo` 4/4, `compra-comercial` 11/11, `libre-sin-red` 4/4, `revocacion-comercial` 5/5, `sesion-persistente` 6/6 y `tema-comercial` 4/4. **`comercial-depuracion` falla tal como está en el repositorio (10 de 11 antes de detenerse):** espera `esquema` 4 en el respaldo y la app escribe 5 desde `cf33892`. Una copia temporal que solo cambia esa expectativa pasó 13/13. **Corregido en `819b136`** (la expectativa pasa a 5) y el guion del repositorio pasó 13/13 en el emulador.
- **Pendiente:** `restaurar-v3` (falta un respaldo v3 real).
- **Paso C de §18.6, comprobado por Claude en el teléfono (2026-12-04):** app `prueba` instalada con `adb install -r --user 0` (`Success`); la huella del APK instalado coincide con la del APK del paso B (SHA-256 `6BBCF5DE…20F3A`). Bases de FinSana Prueba: 21 antes y 21 después, con la misma lista de nombres (no se abrió su contenido). App personal sin cambios (fechas de instalación y actualización y huella del APK). Sin desinstalar ni borrar nada. **No comprobado:** la app abierta en el teléfono (sesión, datos, chat y «¿Cabe un gasto?»).
- **Pasos D y E, ejecutados por Claude con autorización del titular (2026-12-04):** CLI 3.4.0; función `asistente` ACTIVE, versión 3 (actualizada el 2026-12-02 03:47:17 UTC). Copia descargada a una carpeta fuera del repositorio y comprobada en disco: sus 16 archivos `.ts` son iguales a los de `6eb019e` salvo los finales de línea; la descarga no trajo `deno.lock`. Antes, el titular había reportado D y «Respaldo listo» en E, pero la carpeta no estaba en disco; no se sabe por qué.
- **Paso F, ejecutado por Claude con autorización del titular, incluido `--yes` (2026-12-05 07:17:39 UTC):** `asistente` pasó a la versión 4 (ACTIVE) con el código de `f4e84d3`. Un primer intento sin `--yes` fue rechazado por el CLI sin cambiar nada.
- **Paso G, reportado por el titular:** en una pregunta, la app mostró «El asistente en línea no está disponible por ahora, intenta de nuevo más tarde. Mientras tanto, el modo guiado sigue disponible». **Sin reportar:** cuál pregunta, la hora, el código de estado, los registros de la función, las respuestas a las demás preguntas y si el asistente en línea funcionaba antes en ese teléfono con la versión 3.
- **Paso H (vuelta atrás), ejecutada por Claude con autorización del titular, incluido `--yes` (2026-12-05 07:41:50 UTC):** se desplegó la copia de E; `asistente` quedó ACTIVE en la versión 5. Solo se desplegó esa función.
- **Con la versión 5, reportado por el titular (2026-12-05, 01:03 MST):** repitió una vez la pregunta que había fallado y el asistente **respondió**, explicando que enero de 2027 está a 1 mes de calendario y que los meses se cuentan por calendario, no por 30 días. No se reportó el texto de la pregunta ni el código de estado o el registro.
- **La causa del fallo del asistente en línea todavía no está confirmada:** que la versión 5 responda hace sospechosa a la versión 4, pero no descarta un fallo pasajero. Faltan los registros del fallo. La viabilidad por pregunta escrita **no está desplegada**.
- **Paso I:** `SUPABASE_ACCESS_TOKEN` se borró de la sesión tras cada ejecución de Claude. El token se compartió en la conversación; el titular reportó haberlo revocado.
- **Estado al cerrar (2026-12-05):** la función `asistente` está activa en la **versión 5**, con el código anterior (`6eb019e`). La **viabilidad por pregunta escrita queda pendiente** hasta medir el prompt nuevo con Gemini real (el modo guiado «¿Cabe un gasto?» no usa el proxy). La **causa del fallo de la versión 4 sigue sin confirmar**; la revisión de sus registros queda aplazada por decisión del titular (no urgente).
- **Antes del PR, ejecutado por Claude (2026-12-05):** proxy 204 (178 aprobadas, 26 omitidas), `typecheck` y Vitest 930/930, dominio del asistente 146/146 y JVM `prueba` 397, `debug` 105, `comercial` 435 y `comercialDepuracion` 432, sin fallos. No se repitieron la suite completa de `backend` ni el emulador. Texto del PR: `docs/texto-pr-viabilidad.md`.

### Rediseño visual, Ronda 2: fases 3, 4 y 6 (2026-12-04; rama `feat/rediseno-ronda2`)

- **Detalle, resultados y lo no comprobado:** `docs/plan-rediseño-visual.md` §16. La fase 7 se omite por decisión del proyecto.
- **Ejecutado por Claude (emulador y PC, datos ficticios):** Vitest 922, JVM 105/391/435/432 y los guiones afectados de `prueba`, aprobados.
- **Segunda verificación en el emulador (§16.3):** claro, oscuro y sin animaciones, letra 1.0 y 1.5; puntos de §14.2 confirmados. Corregido: el tema oscuro del sistema no llegaba a la interfaz de `prueba`.
- **No comprobado:** teléfono real, TalkBack, pantallas nativas a la vista, servicio real del chat, variantes personal y comercial en ejecución.

### Rediseño visual, Ronda 1: fases 1, 2 y 5 (2026-12-03; rama `feat/rediseno-ronda1`)

- **Detalle, resultados y lo no comprobado:** `docs/plan-rediseño-visual.md` §15.
- **Ejecutado por Claude (emulador y PC, datos ficticios):** Vitest 905, JVM 105/391/435/432 y los guiones afectados de `prueba` y de la app personal, aprobados.
- **No comprobado:** aspecto de las pantallas nativas, teléfono real, TalkBack, variante comercial en ejecución.
