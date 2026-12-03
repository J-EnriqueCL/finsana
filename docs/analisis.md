# Análisis financiero difuso (Módulo 3)

Estado de verificación en [ESTADO.md](ESTADO.md). Endpoints en [api.md](api.md). Modelo y definiciones de los indicadores en
[modelo-financiero.md](modelo-financiero.md).

Un **análisis** evalúa un periodo cerrado con el motor difuso (Mamdani, COG, `finsana.fcl`) y guarda una **fotografía
inmutable** de todo lo usado, del resultado y de las recomendaciones. Cada cálculo crea un análisis nuevo con su propio
`id`; no existe ninguna operación para modificar o borrar uno.

## 1. Precondiciones y errores

Se distinguen tres situaciones:

| Situación | Respuesta | Ejemplos |
|---|---|---|
| **Operación no permitida por estado** | `409 ANALISIS_PERIODO_ABIERTO` | El periodo está abierto, es el mes en curso o es futuro |
| **Datos insuficientes** | `422 DATOS_INSUFICIENTES` + un `detalle` por motivo | `SALDOS_NO_DECLARADOS`, `SALDOS_NO_SON_DEL_CIERRE_DEL_MES`, `SALDOS_REQUIEREN_RECONFIRMACION`, `INGRESOS_NETOS_CERO`, `SIN_REFERENCIA_DE_GASTO`, `GASTO_REFERENCIA_CERO` |
| **Fallo técnico del motor** | `500 MOTOR_DIFUSO_FALLO` (mensaje genérico) | Error de jFuzzyLogic, valor no finito, o **ninguna regla activada** |

Para un análisis definitivo: periodo cerrado; saldos declarados o confirmados por el usuario, con `fecha_saldo` igual al
último día del mes y sin reconfirmación pendiente; un gasto de referencia válido; y las tres entradas calculables.

- Los datos faltantes **nunca** se convierten en cero. Una reserva de emergencia de 0 con una referencia de gasto positiva es
  una cobertura válida de 0; un gasto de referencia de 0 no permite calcularla.
- Si ninguna regla de un bloque se activa, el valor por defecto del FCL (`DEFAULT := 0`) **no** se devuelve como resultado:
  es un fallo técnico y no se guarda nada.
- Un indicador complementario no calculable (por ejemplo pasivos sobre activos con activos = 0) **no** impide el análisis: se
  guarda nulo con su motivo.

## 2. Entradas del motor

Los nombres internos del FCL se conservan; este es su significado real:

| Variable del FCL | Indicador | Fórmula |
|---|---|---|
| `tasa_ahorro` | Tasa de excedente | `excedente / ingresos netos × 100` |
| `deuda_ingreso` | Carga comprometida de deuda | `cuotas previstas / ingresos netos × 100` |
| `meses_emergencia` | Cobertura de emergencia | `reserva de emergencia / gasto de referencia mensual` |

Cada valor se evalúa **recortado** al universo de su variable (`[0,50]`, `[0,100]`, `[0,12]`), pero el análisis guarda ambos:
el original y el recortado (un `CHECK` de la base garantiza que lo evaluado es exactamente el original recortado). No se
normalizan los puntajes: el motor devuelve lo que devuelve.

## 3. Resultado, redondeo y niveles

- El motor devuelve un puntaje de salud y otro de riesgo. Se guardan **dos precisiones**: el original (6 decimales) y el
  **mostrado** (2 decimales, `HALF_UP` sobre la representación decimal más corta del `double`).
- El nivel se calcula **siempre sobre el valor mostrado**, para que coincida con lo que ve el usuario. Ejemplo: un original de
  39.996 se muestra como 40.00 y su nivel es `MEDIA`.
- Cada límite inferior pertenece al nivel superior (20.00 es `BAJA`, no `CRITICA`).

| Salud | Riesgo |
|---|---|
| `CRITICA` < 20 · `BAJA` 20–<40 · `MEDIA` 40–<60 · `BUENA` 60–<80 · `EXCELENTE` ≥ 80 | `BAJO` < 35 · `MEDIO` 35–<65 · `ALTO` ≥ 65 |

**Estos cortes son decisiones iniciales del MVP, no una escala validada.** Viven en `ParametrosModelo` (no forman parte del
FCL) y no hay un sistema de configuración: son constantes documentadas. El riesgo **no** es una probabilidad de impago ni una
calificación crediticia.

## 4. Recomendaciones

Son **reglas de negocio explícitas** (`GeneradorRecomendacionesPorReglas`), distintas de las reglas difusas del FCL, y
deterministas. Son educativas y generales: no recomiendan activos ni productos, no afirman capacidad de inversión y no hacen
afirmaciones sobre atrasos (el modelo no conoce vencimientos ni pagos aplicados).

| Código | Tipo | Condición (sobre indicadores **originales**) |
|---|---|---|
| `EXCEDENTE_NEGATIVO` | ALERTA | excedente < 0 |
| `CARGA_DEUDA_ELEVADA` | ACCIÓN | carga comprometida ≥ 36 % |
| `COBERTURA_INSUFICIENTE` | ACCIÓN | cobertura < 3 meses (texto propio si la reserva es 0) |
| `EXCEDENTE_BAJO` | ACCIÓN | 0 ≤ tasa de excedente < 10 % |
| `PATRIMONIO_NEGATIVO` | INFORMATIVA | patrimonio < 0 |
| `REFERENCIA_ESTIMADA` | INFORMATIVA | el gasto de referencia usó el estimado del usuario |
| `REVISAR_OBJETIVOS` | INFORMATIVA | sin alertas, acciones ni patrimonio negativo, cobertura ≥ 6 y tasa de excedente ≥ 20 % |
| `MANTENER_PLAN` | INFORMATIVA | sin alertas, acciones ni patrimonio negativo, salud ≥ `MEDIA` y riesgo ≠ `ALTO` |

- **Umbrales: parámetros académicos del proyecto.** No son límites oficiales ni universales. En particular el 36 % se calcula
  sobre el **ingreso neto** y no equivale a las razones DTI sobre ingreso bruto. Están centralizados en `ParametrosModelo`.
- Salida ordenada: alertas, acciones, informativas; prioridades 1..n únicas. Cada recomendación guarda su título, su explicación
  y la **evidencia** (datos y condición) que la justifica.
- `REVISAR_OBJETIVOS` no analiza composición de inversiones ni insinúa diversificación: solo sugiere revisar metas y prioridades.
  `MANTENER_PLAN` dice que no se detectaron alertas **dentro del alcance limitado del modelo** y que eso no garantiza seguridad.
- Una alerta no depende del puntaje: un puntaje bueno **no** elimina un excedente negativo.
- Una prueba busca términos prohibidos en los textos (atrasos, compra de productos, diversificación...). Es una comprobación
  **adicional**, no una validación semántica de los consejos.

## 5. Explicación: por indicadores y traza real, por separado

La respuesta trae dos bloques distintos en `explicacion`:

1. **`porIndicadores`**: derivado de los valores guardados (qué significa cada entrada, su valor original y evaluado, el
   universo y si hubo recorte). Es una explicación **de los datos**, no del motor.
2. **`trazaInferencia`**: las reglas del `finsana.fcl` que realmente se activaron (bloque `salud` o `riesgo` y número), con su
   **grado de soporte**, leído de jFuzzyLogic bajo el mismo bloqueo del motor. Es una **traza real** de la inferencia.
   Si no pudiera recuperarse, el campo es `null`; nunca se sustituye por una explicación inventada.

Cómo interpretarlos:

- El **grado de soporte es la intensidad de activación de una regla** (el mínimo de las pertenencias de sus antecedentes), entre 0
  y 1. **No es una probabilidad ni un porcentaje de certeza.**
- Reglas con distinta evidencia pueden producir **el mismo puntaje**: cuando una sola regla domina, el puntaje es el centro
  de su conjunto de salida. Por eso casos muy distintos pueden coincidir (ver sección 8).
- Un puntaje bueno no elimina las alertas específicas.
- Los grados se contrastaron con un cálculo independiente que parsea el propio texto del FCL (ver [ESTADO.md](ESTADO.md)).

## 6. Consistencia: protocolo de bloqueo

Un análisis lee varias tablas con consultas distintas; en `READ COMMITTED` cada consulta ve su propia versión, así que
`@Transactional` por sí solo **no** da una fotografía estable. Por eso el servicio usa el protocolo de bloqueo que ya cumplen
todas las escrituras:

1. Toda operación que cambia un mes (crear, editar o borrar movimientos; cerrar; reabrir; declarar saldos) toma un bloqueo de
   escritura (`SELECT ... FOR NO KEY UPDATE`) sobre la cabecera de ese mes. Las que tocan dos meses los toman **en orden cronológico
   ascendente**.
2. El análisis toma el mismo bloqueo sobre los **tres meses anteriores y el analizado, en orden ascendente, antes de leer**, y lo
   conserva hasta confirmar.
3. No lee los saldos vivos (activos, deudas, pasivos): solo los saldos declarados del periodo.
4. **Cabecera anterior inexistente.** `FOR NO KEY UPDATE` no bloquea una fila ausente. Si no existe la cabecera de un mes anterior,
   el análisis la **crea** (abierta, equivalente a su ausencia) y luego la bloquea. Sin eso, un cierre concurrente de ese mes
   podría colarse entre la lectura de su estado y la de sus movimientos. Efecto secundario: puede aparecer una fila de
   cabecera abierta en los tres meses anteriores.
5. Una comprobación temprana evita crear filas o bloquear para periodos abiertos, el mes en curso y los meses futuros.

Qué está probado (pruebas deterministas con pausas): reabrir el mes analizado, reabrir un mes de la ventana, declarar saldos,
escribir un movimiento en un mes de la ventana, cerrar un mes cuya cabecera aún no existe y un cierre en curso sobre un mes de
la ventana. Todas esperan al análisis (o el análisis las espera) y el resultado es coherente.

Qué **no** se afirma: que no puedan ocurrir interbloqueos. Ordenar los bloqueos los reduce, pero no los descarta; si PostgreSQL
detecta uno, aborta una transacción y la API responde `409 OPERACION_CONCURRENTE` para reintentar. Tampoco hay un tiempo máximo
de espera por bloqueo. Dos análisis del mismo usuario con ventanas solapadas se serializan.

La atomicidad es la de una única transacción: el análisis y todas sus recomendaciones se insertan juntos o no se inserta nada
(probado forzando un fallo en la segunda recomendación, después de insertar el análisis).

## 7. Versionado

`versionModelo` identifica la evaluación **completa**:

```
formulas=1;referencia=1;fcl=1;niveles=1;recomendaciones=1
```

| Componente | Qué cubre |
|---|---|
| `formulas` | Fórmulas de los indicadores y definición de las tres entradas |
| `referencia` | Método del gasto de referencia (promedio de 3 meses cerrados o estimado del usuario) |
| `fcl` | Reglas y funciones de pertenencia de `finsana.fcl` |
| `niveles` | Cortes de salud y riesgo y regla de redondeo |
| `recomendaciones` | Reglas, umbrales y textos del catálogo |

Además se guarda la **huella SHA-256 del archivo FCL** (`huellaModelo`). Esa huella sola **no** identifica toda la evaluación.
Tres pruebas fijan huellas de regresión (del FCL, de los parámetros y del catálogo de recomendaciones): si alguien cambia algo
sin subir el componente de `VersionModelo`, la prueba falla con el mensaje de qué actualizar. Las huellas del catálogo y de los
parámetros se calcularon a partir del estado actual: obligan a subir la versión, pero no validan que los textos sean correctos.

## 8. Observaciones del modelo (registradas; no se cambió el FCL)

Ver los datos en [ESTADO.md](ESTADO.md#8-verificación-del-motor-previa-al-módulo-3-2026-11-03).

- **Rango alcanzable.** En la rejilla probada, salud ∈ [9.26, 92.20] y riesgo ∈ [17.03, 82.92]. La escala 0–100 no se alcanza
  por construcción del COG; no se normaliza.
- **Agrupamiento en centroides.** Los casos (0, 60, 0) y (30, 55, 1) dan el mismo riesgo, 82.92. Dentro de un término el puntaje
  no distingue la gravedad.
- **Excedente bajo con salud alta.** El caso (2, 5, 8) obtiene salud 75.0 aunque su excedente sea de 2 %: las reglas no limitan
  la salud por un excedente bajo. Se mitiga con las alertas independientes del puntaje.
- **Discretización.** El COG de la librería difiere de la integración fina hasta 0.045; un puntaje cercano a un corte de nivel
  (39.52 frente a 40) es sensible a eso.
- **Alcance de las comprobaciones.** Las verificaciones de cobertura de reglas y de coincidencia de la traza se hicieron sobre
  una **malla de 1 573 puntos** (excedente 0–50 de 5 en 5, carga 0–100 de 10 en 10, cobertura 0–12 de 1 en 1). Son **evidencia
  sobre los puntos probados**, no una demostración matemática de todo el dominio continuo. Por eso una evaluación sin activación
  se trata como fallo técnico en lugar de suponerse imposible.

Resultados reales de los seis casos del requerimiento (jFuzzyLogic real):

| tasa_ahorro | deuda_ingreso | meses_emergencia | Salud | Riesgo | Reglas activas (grado) |
|---|---|---|---|---|---|
| 0 | 60 | 0 | 9.2592 → CRITICA | 82.9225 → ALTO | 1 (1.0) · 28 (1.0) |
| 10 | 30 | 2 | 39.5187 → BAJA | 60.7894 → MEDIO | 4, 5 (0.286) · 13, 14 (0.5) · 31, 32 (0.286) · 40, 41 (0.5) |
| 15 | 25 | 4 | 57.5862 → MEDIA | 39.2307 → MEDIO | 14 (0.667) · 17 (0.333) · 41 (0.667) · 44 (0.333) |
| 30 | 55 | 1 | 25.0000 → BAJA | 82.9225 → ALTO | 19 (1.0) · 46 (1.0) |
| 2 | 5 | 8 | 75.0000 → BUENA | 17.0250 → BAJO | 9 (1.0) · 36 (1.0) |
| 35 | 0 | 10 | 92.1963 → EXCELENTE | 17.0250 → BAJO | 27 (1.0) · 54 (1.0) |

## 9. Cómo probar el análisis con fixtures desechables

Nunca hace falta cargar nada en tu base de desarrollo.

**a) Con las pruebas automáticas** (Testcontainers crea y destruye su propia base):

```powershell
cd backend
.\gradlew.bat test --tests "*AnalisisApiTest" --tests "*AnalisisServicioIntegrationTest" --tests "*AnalisisConcurrenciaIntegrationTest"
```

`prepararPeriodoValido(...)` (en `IntegracionBase`) arma un periodo analizable con los servicios reales: historial cerrado de
julio a septiembre, el mes con ingresos, consumo y pago real de deuda, cierre y saldos declarados al último día del mes.

**b) A mano, con una base desechable** (verificado). Un contenedor propio, sin volumen, en otro puerto:

```powershell
# 1) PostgreSQL desechable en el puerto 55432 (no toca finsana-postgres ni su volumen)
docker run -d --name finsana-verificacion -e POSTGRES_DB=finsana -e POSTGRES_USER=finsana -e POSTGRES_PASSWORD=verif `
  -p 127.0.0.1:55432:5432 --tmpfs /var/lib/postgresql/data postgres:16

# 2) Backend en modo dev apuntando a esa base, en el puerto 8081 (otra ventana de PowerShell)
$env:FINSANA_DB_URL = "jdbc:postgresql://localhost:55432/finsana"
$env:FINSANA_DB_USER = "finsana"; $env:FINSANA_DB_PASSWORD = "verif"
cd backend
.\gradlew.bat bootRun --args="--spring.profiles.active=dev --server.port=8081"
```

No hay usuarios que cargar: el perfil `dev` abre el registro y el guion crea dos cuentas e inicia sesión con cada una
(registro → `login`, con el token CSRF; ver [seguridad.md](seguridad.md)). El guion usa Windows PowerShell 5.1.

Luego, el guion (crea dos usuarios, una deuda, una reserva, cuatro meses de movimientos, los cierra, declara saldos y analiza):

```powershell
$base = 'http://127.0.0.1:8081'
$clave = 'una-clave-segura-1'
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
function Mostrar-Error { param($e)
    "Estado HTTP : " + [int]$e.Exception.Response.StatusCode
    $lector = New-Object System.IO.StreamReader($e.Exception.Response.GetResponseStream())
    $lector.BaseStream.Position = 0
    "Cuerpo      : " + $lector.ReadToEnd() }

# Datos de apoyo: una deuda y un activo líquido marcado como reserva de emergencia
$deuda = Api Post '/api/v1/deudas' @{ nombre = 'Tarjeta'; tipo = 'TARJETA_CREDITO'; saldoActual = '5000.00'; pagoMensual = '900.00' }
$cuenta = Api Post '/api/v1/activos' @{ nombre = 'Cuenta de ahorro'; tipo = 'LIQUIDO'; valor = '7200.00' }
$null = Api Put "/api/v1/activos/$($cuenta.id)/reserva-emergencia" @{ esReserva = $true }

# Movimientos de julio a octubre de 2026 (tres meses de historial + el mes a analizar)
foreach ($mes in '2026-07', '2026-08', '2026-09', '2026-10') {
    $null = Api Post '/api/v1/movimientos' @{ tipo = 'INGRESO'; monto = '3000.00'; fecha = "$mes-05"; categoria = 'SALARIO' }
    $null = Api Post '/api/v1/movimientos' @{ tipo = 'GASTO'; monto = '1100.00'; fecha = "$mes-06"; categoria = 'VIVIENDA' }
    $null = Api Post '/api/v1/movimientos' @{ tipo = 'GASTO'; monto = '300.00'; fecha = "$mes-07"; categoria = 'ENTRETENIMIENTO' }
}
$null = Api Post '/api/v1/movimientos' @{ tipo = 'PAGO_DEUDA'; monto = '900.00'; fecha = '2026-10-15'; deudaId = $deuda.id }

# Con el periodo abierto no se puede analizar (409)
try { Api Post '/api/v1/periodos/2026-10/analisis' } catch { Mostrar-Error $_ }

# Cerrar los cuatro meses; cerrado pero sin saldos declarados -> 422 DATOS_INSUFICIENTES
foreach ($mes in '2026-07', '2026-08', '2026-09', '2026-10') { $null = Api Post "/api/v1/periodos/$mes/cerrar" }
try { Api Post '/api/v1/periodos/2026-10/analisis' } catch { Mostrar-Error $_ }

# Declarar (aquí, confirmar los sugeridos) los saldos al cierre del mes
$s = (Api Get '/api/v1/periodos/2026-10/saldos/sugeridos').posicion
$null = Api Put '/api/v1/periodos/2026-10/saldos' @{
    fechaSaldo = '2026-10-31'; procedencia = 'CONFIRMADO_USUARIO'
    activosTotales = $s.activosTotales; activosLiquidos = $s.activosLiquidos; inversiones = $s.inversiones
    reservaEmergencia = $s.reservaEmergencia; saldoDeudas = $s.saldoDeudas; pasivosRegistrados = $s.pasivosRegistrados
    cuotasPrevistas = $s.cuotasPrevistas }

# Analizar, repetir y consultar
$analisis = Api Post '/api/v1/periodos/2026-10/analisis'
$analisis | ConvertTo-Json -Depth 10
$segundo = Api Post '/api/v1/periodos/2026-10/analisis'                         # otra evaluación, otro id
(Api Get '/api/v1/periodos/2026-10/analisis?pagina=0&tamano=10').elementos      # lista paginada
Api Get "/api/v1/analisis/$($analisis.id)"                                      # detalle

# El usuario B no ve el análisis de A (404)
try { Api Get "/api/v1/analisis/$($analisis.id)" $null $b } catch { Mostrar-Error $_ }
```

Al terminar: detén la ventana del backend (Ctrl+C y responde `S` si lo pide) y elimina el contenedor desechable con
`docker rm -f finsana-verificacion`. Con las fechas de este ejemplo (octubre de 2026) el resultado es independiente de la fecha de hoy
mientras octubre ya haya terminado.

## 10. Ejemplo real de respuesta

Obtenido de la prueba `AnalisisApiTest` (PostgreSQL de Testcontainers, `Clock` fijo en 2026-11-03 12:00 `America/Mazatlan`,
motor jFuzzyLogic real) con un periodo válido (ingresos 3000, consumo 1500, pagos 900; cuotas 900; reserva 7200; historial de
julio a septiembre con gasto esencial promedio 1100). `POST /api/v1/periodos/2026-10/analisis` → `201`:

```json
{
  "id" : 4,
  "periodo" : "2026-10",
  "creadoEn" : "2026-11-03T19:00:00Z",
  "versionModelo" : "formulas=1;referencia=1;fcl=1;niveles=1;recomendaciones=1",
  "huellaModelo" : "d45f840a1c5356d7efa2b70be0101201aab098476e666826ba26eeb39a58edad",
  "resultado" : {
    "salud" : {
      "puntaje" : "50.00",
      "puntajeOriginal" : "50.000000",
      "nivel" : "MEDIA"
    },
    "riesgo" : {
      "puntaje" : "50.00",
      "puntajeOriginal" : "50.000000",
      "nivel" : "MEDIO"
    }
  },
  "hayAlertas" : false,
  "datos" : {
    "periodoCerradoEn" : "2026-11-03T19:00:00Z",
    "saldos" : {
      "fechaSaldo" : "2026-10-31",
      "capturadoEn" : "2026-11-03T19:00:00Z",
      "procedencia" : "CONFIRMADO_USUARIO"
    },
    "flujo" : {
      "ingresosNetos" : "3000.00",
      "gastosConsumo" : "1500.00",
      "pagosDeudaReales" : "900.00",
      "egresosTotales" : "2400.00",
      "excedente" : "600.00"
    },
    "patrimonio" : {
      "activosTotales" : "12200.00",
      "activosLiquidos" : "7200.00",
      "inversiones" : "5000.00",
      "reservaEmergencia" : "7200.00",
      "saldoDeudas" : "5000.00",
      "pasivosRegistrados" : "0.00",
      "pasivosTotales" : "5000.00",
      "patrimonio" : "7200.00",
      "cuotasPrevistas" : "900.00"
    },
    "referenciaGasto" : {
      "metodo" : "PROMEDIO_TRES_MESES_CERRADOS",
      "mesesUtilizados" : [ "2026-07", "2026-08", "2026-09" ],
      "gastoEsencialMensual" : "1100.00",
      "cuotasPrevistas" : "900.00",
      "gastoReferenciaMensual" : "2000.00"
    }
  },
  "indicadores" : {
    "tasaExcedente" : {
      "variableFcl" : "tasa_ahorro",
      "valorOriginal" : "20.00",
      "valorEvaluado" : "20.00",
      "recortado" : false
    },
    "cargaDeuda" : {
      "variableFcl" : "deuda_ingreso",
      "valorOriginal" : "30.00",
      "valorEvaluado" : "30.00",
      "recortado" : false
    },
    "coberturaEmergencia" : {
      "variableFcl" : "meses_emergencia",
      "valorOriginal" : "3.60",
      "valorEvaluado" : "3.60",
      "recortado" : false
    },
    "deudaActivos" : {
      "valor" : "40.98",
      "motivo" : null,
      "mensaje" : null
    }
  },
  "explicacion" : {
    "porIndicadores" : [ {
      "variableFcl" : "tasa_ahorro",
      "significado" : "Tasa de excedente: excedente / ingresos netos x 100 (flujo de caja del periodo, no ahorro contable ni saldo bancario).",
      "valorOriginal" : "20.00",
      "valorEvaluado" : "20.00",
      "universoMinimo" : "0.00",
      "universoMaximo" : "50.00",
      "recortado" : false,
      "nota" : "El valor está dentro del universo del modelo y se evaluó sin recorte."
    }, {
      "variableFcl" : "deuda_ingreso",
      "significado" : "Carga comprometida de deuda: cuotas previstas / ingresos netos x 100 (no los pagos reales del mes).",
      "valorOriginal" : "30.00",
      "valorEvaluado" : "30.00",
      "universoMinimo" : "0.00",
      "universoMaximo" : "100.00",
      "recortado" : false,
      "nota" : "El valor está dentro del universo del modelo y se evaluó sin recorte."
    }, {
      "variableFcl" : "meses_emergencia",
      "significado" : "Cobertura de emergencia: reserva de emergencia / gasto de referencia mensual, en meses.",
      "valorOriginal" : "3.60",
      "valorEvaluado" : "3.60",
      "universoMinimo" : "0.00",
      "universoMaximo" : "12.00",
      "recortado" : false,
      "nota" : "El valor está dentro del universo del modelo y se evaluó sin recorte."
    } ],
    "trazaInferencia" : {
      "origen" : "jFuzzyLogic",
      "descripcion" : "Reglas del archivo finsana.fcl con grado de soporte mayor que cero en esta evaluación (bloque 'salud' o 'riesgo' y número de regla). El grado es intensidad de activación, no probabilidad.",
      "reglas" : [ {
        "bloque" : "riesgo",
        "numero" : 41,
        "grado" : "1.000000"
      }, {
        "bloque" : "salud",
        "numero" : 14,
        "grado" : "1.000000"
      } ]
    },
    "limitaciones" : [ "Es un puntaje educativo calculado con reglas difusas y supuestos de modelado no calibrados con datos reales; no es una predicción financiera ni asesoría personalizada.", "El riesgo financiero NO es una probabilidad de incumplimiento ni de impago, y el nivel no es una calificación crediticia.", "El grado de activación de una regla es la intensidad con la que se activó, no una probabilidad ni un porcentaje de certeza. Reglas con distinta evidencia pueden producir el mismo puntaje.", "Los puntajes se muestran en una escala de 0 a 100, pero por construcción del modelo no alcanzan los extremos; cuando domina una sola regla, el puntaje coincide con el centro de su conjunto de salida.", "Los niveles se asignan con cortes fijos del proyecto (decisiones iniciales, no una escala validada) sobre el puntaje mostrado.", "Un puntaje bueno no elimina las alertas específicas: las alertas se evalúan sobre los indicadores originales.", "Solo considera movimientos del periodo, los saldos y cuotas previstas que declaraste y tu reserva de emergencia marcada. No conoce vencimientos ni el estado de tus pagos, ni evalúa tus inversiones." ]
  },
  "recomendaciones" : [ {
    "codigo" : "MANTENER_PLAN",
    "prioridad" : 1,
    "tipo" : "INFORMATIVA",
    "categoria" : "MANTENER_PLAN",
    "titulo" : "No se detectaron alertas dentro del alcance del modelo",
    "explicacion" : "No se detectaron alertas dentro del alcance limitado del modelo: solo considera el excedente, la carga de las cuotas previstas, la reserva de emergencia y los saldos que declaraste. Esto no garantiza seguridad financiera. Seguir registrando tus movimientos y cerrando cada mes te permitirá comparar periodos.",
    "evidencia" : {
      "condicion" : "sin alertas, acciones ni patrimonio negativo; salud >= MEDIA y riesgo distinto de ALTO",
      "nivelRiesgo" : "MEDIO",
      "nivelSalud" : "MEDIA"
    }
  } ]
}
```

Obsérvese que con esa entrada una sola regla domina cada bloque (la 14 de salud y la 41 de riesgo, con grado 1.0), por lo que
ambos puntajes coinciden con el centro de su conjunto de salida (50.00).

## 11. Limitaciones

- Los umbrales de niveles y de recomendaciones son decisiones iniciales y parámetros académicos, no una escala validada.
- Las funciones de pertenencia y las reglas del FCL son supuestos de modelado no calibrados con datos reales.
- Solo se analizan meses cerrados con saldos declarados al último día del mes; no hay análisis provisional del mes en curso.
- El análisis no conoce vencimientos ni pagos aplicados, no evalúa inversiones (ni su composición ni su rentabilidad), no hace
  predicciones y no cubre compras con tarjeta de crédito.
- Aunque el protocolo de bloqueo reduce los interbloqueos, no los descarta; no hay tiempo máximo de espera por bloqueo.
- Analizar crea (si faltan) las cabeceras abiertas de los tres meses anteriores.
- No hay detalle de inversiones ni comparación entre análisis de distintos periodos.
- La identidad es la de la sesión autenticada (Módulo 4, ver [seguridad.md](seguridad.md)); el análisis exige sesión y token CSRF.
