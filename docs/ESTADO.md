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
