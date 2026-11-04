# Referencia de la API (Módulos 2 a 4)

Estado de verificación en [ESTADO.md](ESTADO.md). Modelo y reglas en [modelo-financiero.md](modelo-financiero.md). Contrato
de datos del dashboard en [contrato-dashboard.md](contrato-dashboard.md).

Todas las rutas cuelgan de `/api/v1` y **todas exigen sesión** (salvo las tres públicas de `/auth`), incluidos `/contexto` y `/categorias`.

## Identidad: sesión y cookie

> Autenticación real desde el Módulo 4: **sesión HTTP en memoria + cookie `HttpOnly`** (sin JWT). Diseño, flujo CSRF, política de
> contraseñas, límites de intentos, configuración y limitaciones en [seguridad.md](seguridad.md).

- **Todas las rutas exigen sesión**, salvo `GET /auth/csrf`, `POST /auth/registro` y `POST /auth/login`. Sin sesión: `401 NO_AUTENTICADO`
  (también para rutas inexistentes: no se revela la forma de la API).
- **Toda escritura** (`POST`, `PUT`, `PATCH`, `DELETE`) —incluidos `registro`, `login` y `logout`— lleva la cabecera `X-XSRF-TOKEN`
  con el valor de `GET /auth/csrf`. Sin él, o con uno equivocado: `403 CSRF_INVALIDO`. Ese rechazo ocurre **antes** que el `401`.
- **La cabecera `X-Usuario-Id` ya no existe** (se retiró junto con `backend/dev/usuarios-dev.sql`): se ignora en todos los perfiles.
- El propietario de todo recurso sale **siempre** de la sesión: ningún cuerpo de solicitud acepta `usuarioId` (una propiedad
  desconocida se rechaza con `400`) y editar un recurso nunca cambia su propietario. Un recurso ajeno es `404`, idéntico a uno inexistente.
- Un usuario que deja de estar activo pierde el acceso aunque conserve su sesión (`401`).

### Endpoints de autenticación (`/api/v1/auth`)

| Método y ruta | Acceso | Respuesta |
|---|---|---|
| `GET /auth/csrf` | público | `200 { headerName, token }` y cookie `XSRF-TOKEN` |
| `POST /auth/registro` `{ email, password, nombre }` | público + CSRF | `201 { id, email, nombre }`; **no inicia sesión**. `403 REGISTRO_DESHABILITADO` si el registro está cerrado |
| `POST /auth/login` `{ email, password }` | público + CSRF | `200 { id, email, nombre }` + cookie de sesión `FINSANA_SESION`; renueva el token CSRF |
| `GET /auth/yo` | sesión | `200 { id, email, nombre }` |
| `POST /auth/logout` | CSRF | `204`; invalida la sesión y expira las cookies (idempotente) |

### Arrancar en modo dev

```powershell
cd backend
.\gradlew.bat bootRun --args="--spring.profiles.active=dev"
```

Requiere PostgreSQL arriba (`docker compose up -d`) y el puerto 8080 libre. El perfil `dev` solo escucha en `127.0.0.1`, no pone
`Secure` a las cookies y abre el registro; **no concede identidad**. Los usuarios se crean con `POST /auth/registro`. Registrar
usuarios en tu base de uso es una acción tuya: la documentación no lo hace por ti.

## Formato

- **Importes y ratios** de dominio (montos, porcentajes, meses de cobertura) viajan como **cadena decimal** con al
  menos dos decimales: `"150.50"`, `"0.00"`. Se aplica solo a esos campos; ids, contadores y paginación son números.
- Fechas `YYYY-MM-DD`; periodos `YYYY-MM`; instantes ISO-8601 en UTC.
- Peticiones con `Content-Type: application/json`. Las propiedades desconocidas se rechazan.
- **"Hoy"** es la fecha de negocio en `America/Mazatlan` (configurable con `FINSANA_ZONA_HORARIA`). `GET /contexto` la
  devuelve para que el cliente la use como fecha por defecto. No hay tolerancia para fechas futuras.

## Endpoints

| Método y ruta | Función |
|---|---|
| `GET /contexto` | `{ fechaNegocio, zonaHoraria }` |
| `GET /categorias` | Catálogos: tipos de movimiento, categorías (con `esencial`), tipos de activo y de deuda |
| `POST /movimientos` | Crear (`201` + `Location`) |
| `GET /movimientos?mes=&tipo=&categoria=&pagina=&tamano=` | Lista paginada + `resumenFiltrado` |
| `GET /movimientos/{id}` · `PUT` · `DELETE` | Consultar, reemplazar, borrar (`204`) |
| `GET /periodos/{mes}` | Estado, saldos declarados y suficiencia (con motivos) |
| `GET /periodos/{mes}/resumen` | Flujo del mes completo, `tasaExcedente`, `porCategoria`, `parcial` |
| `POST /periodos/{mes}/cerrar` · `/reabrir` | Cierre y reapertura explícitos |
| `GET /periodos/{mes}/saldos/sugeridos` | Saldos **actuales** como ayuda de captura; no guarda nada |
| `PUT /periodos/{mes}/saldos` | Declarar o reconfirmar los saldos del periodo (idempotente) |
| `GET/POST /deudas`, `GET/PUT /deudas/{id}` | Deudas. Se desactivan con `activa=false`; **no hay borrado** (`405`) |
| `PATCH /deudas/{id}/saldo` | Actualización explícita del saldo |
| `GET/POST /activos`, `GET/PUT/DELETE /activos/{id}` | Activos. El `tipo` es **inmutable** |
| `PUT /activos/{id}/reserva-emergencia` | Marca de reserva (solo activos `LIQUIDO`; aplica al valor completo) |
| `GET/POST /pasivos`, `GET/PUT/DELETE /pasivos/{id}` | Otros pasivos |
| `POST /periodos/{mes}/analisis` | Calcula y guarda un análisis difuso del periodo cerrado (`201` + `Location`). **Sin cuerpo.** |
| `GET /periodos/{mes}/analisis?pagina=&tamano=` | Lista paginada de los análisis del periodo: `creadoEn` e `id` descendentes |
| `GET /analisis/{id}` | Detalle completo: resultado, datos usados, indicadores, explicación y recomendaciones |

Los análisis **no se pueden modificar ni borrar**: `PUT`, `PATCH` y `DELETE` dan `405`. Un nuevo cálculo crea otro con su propio
`id`. Detalle, reglas y ejemplo real en [analisis.md](analisis.md).

### Lista de movimientos

- Orden **fijo y estable**: `fecha` descendente y luego `id` descendente. `pagina` empieza en 0; `tamano` por defecto 20,
  máximo 100.
- `resumenFiltrado` = `{ ingresosNetos, gastosConsumo, pagosDeudaReales, cantidad }` del **conjunto completo que cumple el
  filtro**, no solo de la página. No incluye excedente (no tendría sentido bajo un filtro por categoría); el excedente va
  en `GET /periodos/{mes}/resumen`.
- Página y resumen se leen en la misma transacción; con escrituras concurrentes pueden diferir por un instante.

### Reglas que conviene recordar

- `egresosTotales = gastosConsumo + pagosDeudaReales`; `excedente = ingresosNetos − egresosTotales`.
- Un `PAGO_DEUDA` **no modifica el saldo** de la deuda; el saldo solo cambia con `PATCH /deudas/{id}/saldo`.
- Un mes **cerrado** rechaza crear, editar, borrar y mover movimientos (`409 PERIODO_CERRADO`). Reabrir conserva los
  saldos pero los marca `requiereReconfirmacion`.
- Los saldos sugeridos son de **hoy**; solo los que el usuario declara con `PUT /periodos/{mes}/saldos` cuentan como
  saldos del periodo. Para un análisis definitivo la `fechaSaldo` debe ser el último día del mes.
- Una deuda no se borra; un activo conserva su tipo.

## Errores

Formato único: `{ "codigo": "...", "mensaje": "...", "detalles": [ { "campo": "...", "mensaje": "..." } ] }`.
`codigo` es estable; `mensaje` es legible para el usuario. Nunca incluye trazas ni nombres de clases.

| Estado | Códigos | Cuándo |
|---|---|---|
| 400 | `VALIDACION_FALLIDA` | Campos obligatorios o formato (con `detalles` por campo) |
| 400 | `CUERPO_INVALIDO` | JSON ilegible, enum desconocido, fecha mal escrita, propiedad no permitida (p. ej. `usuarioId`) |
| 400 | `PARAMETRO_INVALIDO` | Parámetro de ruta o de consulta no válido (`mes`, `tipo`, `tamano`...) |
| 401 | `NO_AUTENTICADO` | Sin sesión válida (o la sesión expiró / el usuario ya no está activo) |
| 401 | `CREDENCIALES_INVALIDAS` | `login`: correo desconocido, contraseña errónea o cuenta inactiva (respuesta idéntica) |
| 403 | `CSRF_INVALIDO` | Escritura sin token CSRF válido (el filtro CSRF rechaza antes que el 401). Pide `GET /auth/csrf` y repite **una vez** |
| 403 | `REGISTRO_DESHABILITADO` | El registro está cerrado por configuración |
| 429 | `DEMASIADOS_INTENTOS` | Límite de intentos de inicio de sesión o de registro; la cabecera `Retry-After` indica los segundos |
| 404 | `RECURSO_NO_ENCONTRADO` | El recurso no existe **o es de otro usuario** (respuesta idéntica en ambos casos) |
| 404 | `RUTA_NO_ENCONTRADA` | La ruta no existe |
| 405 / 415 | `METODO_NO_PERMITIDO`, `TIPO_DE_CONTENIDO_NO_SOPORTADO` | |
| 409 | `PERIODO_CERRADO`, `PERIODO_NO_TERMINADO`, `PERIODO_YA_CERRADO`, `PERIODO_NO_CERRADO`, `CONFLICTO_DE_DATOS` | Estado que impide la operación |
| 409 | `CORREO_YA_REGISTRADO` | `registro`: ya existe una cuenta con ese correo (limitación explícita del MVP: revela qué correos existen) |
| 409 | `ANALISIS_PERIODO_ABIERTO` | Analizar un periodo abierto, en curso o futuro (operación no permitida por estado) |
| 409 | `OPERACION_CONCURRENTE` | PostgreSQL detectó un conflicto de bloqueo entre operaciones simultáneas; reintentar |
| 422 | `DATOS_INSUFICIENTES` | No se puede evaluar: `detalles` lista cada motivo (`SALDOS_NO_DECLARADOS`, `INGRESOS_NETOS_CERO`, `SIN_REFERENCIA_DE_GASTO`...) |
| 500 | `MOTOR_DIFUSO_FALLO` | Fallo técnico del motor difuso (mensaje genérico; no se guarda nada). Distinto de los dos anteriores |
| 422 | `CONTRASENA_NO_VALIDA` | `registro`: la contraseña no cumple la política (mínimo 10 caracteres, máximo 72 bytes UTF-8, distinta del correo); `detalles` sin repetir la contraseña |
| 422 | `FECHA_FUTURA`, `FECHA_INVALIDA`, `MOVIMIENTO_INVALIDO`, `MONTO_INVALIDO`, `CONCEPTO_INVALIDO`, `FECHA_SALDO_INVALIDA`, `SALDOS_INVALIDOS`, `RESERVA_NO_LIQUIDA`, `IMPORTE_INVALIDO`, `NOMBRE_INVALIDO`, `TASA_INVALIDA` | Regla de negocio incumplida |
| 500 | `ERROR_INTERNO` | Mensaje genérico; el detalle solo va al registro |

Bean Validation cubre formato y obligatorios (400); las combinaciones de negocio (tipo, categoría y deuda) las valida el
dominio (422).

## Probar desde PowerShell

Requisitos: PostgreSQL arriba y el backend corriendo con el perfil `dev` (ver arriba). Los bloques usan Windows PowerShell 5.1,
`Invoke-RestMethod` y `127.0.0.1`; ejecútalos en una sola sesión. **El guion registra dos cuentas (`a@example.test` y `b@example.test`)
en la base a la que apunte el backend**: si es tu base de uso, es una decisión tuya; para probar sin tocarla usa una base desechable
(ver [analisis.md](analisis.md#9-cómo-probar-el-análisis-con-fixtures-desechables)). Si las cuentas ya existen, cambia los correos.

```powershell
$base = 'http://127.0.0.1:8080'
$clave = 'una-clave-segura-1'

# Para mostrar el cuerpo de un error HTTP en Windows PowerShell 5.1
function Mostrar-Error {
    param($e)
    "Estado HTTP : " + [int]$e.Exception.Response.StatusCode
    $lector = New-Object System.IO.StreamReader($e.Exception.Response.GetResponseStream())
    $lector.BaseStream.Position = 0
    "Cuerpo      : " + $lector.ReadToEnd()
}

# Cada usuario tiene su propia sesión (cookie). Las escrituras llevan el token CSRF; como iniciar sesión lo renueva,
# Api pide uno vigente antes de cada escritura.
function Nueva-Sesion($correo) {
    $s = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    $credenciales = @{ email = $correo; password = $clave }
    $t = (Invoke-RestMethod "$base/api/v1/auth/csrf" -WebSession $s).token
    $null = Invoke-RestMethod -Method Post "$base/api/v1/auth/registro" -WebSession $s -Headers @{ 'X-XSRF-TOKEN' = $t } `
        -ContentType 'application/json' -Body ($credenciales + @{ nombre = 'Prueba' } | ConvertTo-Json)
    $null = Invoke-RestMethod -Method Post "$base/api/v1/auth/login" -WebSession $s -Headers @{ 'X-XSRF-TOKEN' = $t } `
        -ContentType 'application/json' -Body ($credenciales | ConvertTo-Json)
    $s
}
$a = Nueva-Sesion 'a@example.test'; $b = Nueva-Sesion 'b@example.test'
function Api {
    param($metodo, $ruta, $cuerpo = $null, $ses = $a)
    $p = @{ Method = $metodo; Uri = "$base$ruta"; WebSession = $ses; ContentType = 'application/json' }
    if ($metodo -ne 'Get') { $p.Headers = @{ 'X-XSRF-TOKEN' = (Invoke-RestMethod "$base/api/v1/auth/csrf" -WebSession $ses).token } }
    if ($cuerpo) { $p.Body = ($cuerpo | ConvertTo-Json -Depth 5) }
    Invoke-RestMethod @p
}

# 0) Fecha de negocio (America/Mazatlan) y mes actual
$hoy = (Api Get '/api/v1/contexto').fechaNegocio
$mes = $hoy.Substring(0, 7)
```

**a) Crear un gasto**

```powershell
$creado = Api Post '/api/v1/movimientos' @{ tipo = 'GASTO'; monto = '150.50'; fecha = $hoy; categoria = 'ALIMENTACION'; concepto = 'Despensa' }
$creado | ConvertTo-Json      # respuesta 201; $creado.id se usa en el paso d
```

**b) Listar movimientos** (del mes; con filtros opcionales `tipo=` y `categoria=`)

```powershell
Api Get "/api/v1/movimientos?mes=$mes" | ConvertTo-Json -Depth 5
Api Get "/api/v1/movimientos?mes=$mes&tipo=GASTO&categoria=ALIMENTACION&pagina=0&tamano=20" | ConvertTo-Json -Depth 5
```

**c) Resumen mensual**

```powershell
Api Get "/api/v1/periodos/$mes/resumen" | ConvertTo-Json -Depth 5
```

Con solo un gasto (sin ingresos) verás `tasaExcedente.valor = null` con el motivo `INGRESOS_NETOS_CERO`: es lo
esperado, no un error.

**d) Comprobar el rechazo de acceso a datos de otro usuario, sin sesión y sin token CSRF**

```powershell
# B intenta leer el movimiento de A -> 404
try { Api Get "/api/v1/movimientos/$($creado.id)" $null $b } catch { Mostrar-Error $_ }
# Un id que no existe da EXACTAMENTE la misma respuesta (no se revela que el de A existe)
try { Api Get '/api/v1/movimientos/999999' $null $b } catch { Mostrar-Error $_ }
# B no ve nada de A en su lista
(Api Get "/api/v1/movimientos?mes=$mes" $null $b).total     # 0
# Sin sesión -> 401
try { Invoke-RestMethod "$base/api/v1/movimientos" } catch { Mostrar-Error $_ }
# Con sesión pero sin token CSRF en una escritura -> 403 CSRF_INVALIDO
# (Windows PowerShell 5.1 guarda en la sesión las cabeceras que se le pasan; hay que quitar la del token para esta prueba)
$null = $a.Headers.Remove('X-XSRF-TOKEN')
try { Invoke-RestMethod -Method Post "$base/api/v1/movimientos" -WebSession $a -ContentType 'application/json' -Body '{}' } catch { Mostrar-Error $_ }
```

Respuesta esperada del `404`:
`{"codigo":"RECURSO_NO_ENCONTRADO","mensaje":"El recurso solicitado (Movimiento) no existe","detalles":[]}`

## Limitaciones de este módulo

- No hay CORS configurado a propósito (mismo origen; en desarrollo el frontend usará el proxy de Vite). Las limitaciones de la autenticación (sesiones en memoria, registro del MVP, pendientes antes de publicar) están en [seguridad.md](seguridad.md#13-limitaciones-y-pendientes-antes-de-publicar).
- El análisis difuso y sus recomendaciones ya se exponen (ver [analisis.md](analisis.md)); no hay comparación entre periodos.
- Sin compras a crédito, transferencias entre cuentas ni conciliación bancaria (ver [modelo-financiero.md](modelo-financiero.md)).
- No hay detalle de inversiones (tabla `inversion`) en la API.
- Un cliente no puede cambiar el orden de la lista.
