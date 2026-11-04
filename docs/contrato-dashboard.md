# Contrato de datos del dashboard

**Estado: PROPUESTA pendiente de aprobación.** No hay pantallas. Define qué datos expone la API y con qué
significado, para que backend y frontend no discrepen. Complementa [frontend-pwa.md](frontend-pwa.md).

**Relación con lo implementado (Módulo 2, ver [api.md](api.md)):** los bloques 1 y 2 se sirven hoy en endpoints
separados, no en un único `GET /dashboard`:
`GET /periodos/{mes}/resumen` (bloque 1: ingresos, consumo, pagos, egresos, excedente, `tasaExcedente` como
`{ valor, motivo, mensaje }`, `porCategoria`, `parcial`), y `GET /periodos/{mes}` más
`GET /periodos/{mes}/saldos/sugeridos` (bloque 2, con los importes anidados en `posicion`). La carga de deuda, la
cobertura de emergencia del dashboard siguen sin un endpoint agrupado. El bloque 3 (evaluación difusa) **sí está implementado**
con otra forma: `POST/GET /periodos/{mes}/analisis` y `GET /analisis/{id}` (ver [analisis.md](analisis.md)), donde la carga,
la cobertura y los datos usados forman parte de la fotografía del análisis. Un endpoint de dashboard que agrupe los tres
bloques queda como decisión pendiente.

## Principios

1. **Tres bloques independientes.** No se mezclan: (1) movimientos y resumen del periodo, (2) saldos
   patrimoniales con fecha, (3) evaluación difusa.
2. **Nada sin origen y fecha.** Todo dato derivado indica de dónde sale y a qué fecha corresponde.
3. **No se inventa historial.** Si no hay dato para el periodo, el campo es `null` con un motivo; nunca se
   sustituye por un valor actual presentado como histórico.
4. **Conceptos separados.** `gastosConsumo`, `pagosDeudaReales` y `egresosTotales` son campos distintos en
   todas las capas. No existe un campo genérico `gastos`.
5. **Decimales como cadenas** (`"1234.50"`) para evitar errores de coma flotante en el navegador.
   Fechas `YYYY-MM-DD`; periodos `YYYY-MM`.

## Bloque 1: `resumenPeriodo` (cualquier mes, calculado al consultar)

Fuente: suma de `movimiento` del mes. No se almacena. Cambia al instante con cada alta, edición o baja.

| Campo | Significado |
|---|---|
| `mes` | Periodo consultado. |
| `estadoPeriodo` | `ABIERTO` o `CERRADO`. |
| `parcial` | `true` si el mes no ha terminado o sigue abierto: las cifras son "hasta hoy". |
| `ingresosNetos` | Suma de movimientos `INGRESO`. |
| `gastosConsumo` | Suma de movimientos `GASTO`. |
| `pagosDeudaReales` | Suma de movimientos `PAGO_DEUDA`. Pagos efectuados, no cuotas previstas. |
| `egresosTotales` | `gastosConsumo + pagosDeudaReales`. |
| `excedente` | `ingresosNetos − egresosTotales`. Puede ser negativo. |
| `tasaExcedente` | `excedente / ingresosNetos × 100`. `null` si `ingresosNetos = 0`. |
| `porCategoria[]` | Gasto e ingreso por categoría, con la bandera `esencial`. |
| `movimientos` | Cantidad de movimientos y fecha del último. Indica qué tan completa está la captura. |

## Bloque 2: `patrimonio` (saldos con fecha)

Fuente: `activo`, `deuda` y `pasivo`, que guardan el valor actual y su `actualizado_en`, **sin historial**.
El único historial son los saldos que el usuario **declara o confirma** para un periodo (`saldo_periodo`); nunca
se rellenan solos con los saldos actuales.

| Campo | Significado |
|---|---|
| `origen` | `ACTUAL` (tablas vivas, solo ayuda de captura) o `DECLARADO` (saldos que el usuario declaró o confirmó para el periodo). |
| `fechaSaldo` | Fecha a la que corresponden los valores. En `ACTUAL`, la fecha de negocio de hoy. En `DECLARADO`, la que declaró el usuario; para un análisis definitivo debe ser el último día del mes. |
| `capturadoEn` | Solo en `DECLARADO`: momento en que el usuario los registró o confirmó. Distinto de `fechaSaldo`. |
| `procedencia` | Solo en `DECLARADO`: `DECLARADO_USUARIO` o `CONFIRMADO_USUARIO` (aceptó los valores ofrecidos). |
| `requiereReconfirmacion` | Solo en `DECLARADO`: `true` tras reabrir el periodo; los valores se conservan pero no habilitan un análisis definitivo hasta volver a declararlos. |
| `datoMasAntiguo` | Solo en `ACTUAL`: fecha de actualización más vieja entre los activos y deudas incluidos. Indica obsolescencia. |
| `suficiencia` | `SUFICIENTE`, o `INSUFICIENTE` con motivos: periodo sin cerrar, saldos no declarados, saldos que no son del cierre del mes, o reconfirmación pendiente. Un periodo insuficiente sigue siendo consultable. |
| `activosTotales` | Suma de todos los activos. |
| `activosLiquidos` | Activos de tipo `LIQUIDO`. |
| `inversiones` | Activos de tipo `INVERSION`. |
| `reservaEmergencia` | Suma de los activos líquidos **marcados** como reserva. Está **dentro** de `activosTotales`, no se suma otra vez. |
| `saldoDeudas` | Saldo de deudas activas. |
| `pasivosRegistrados` | Pasivos que no son deudas. |
| `pasivosTotales` | `saldoDeudas + pasivosRegistrados`. |
| `patrimonio` | `activosTotales − pasivosTotales`. Puede ser negativo. |
| `cuotasPrevistas` | Suma de la cuota mensual prevista de las deudas activas. **No** son pagos reales. |
| `cargaDeuda` | `cuotasPrevistas / ingresosNetos × 100`, con los ingresos del periodo. `null` si no hay ingresos. |
| `deudaActivos` | `pasivosTotales / activosTotales × 100`. `null` si no hay activos. |
| `cobertura` | Objeto con `mesesCobertura = reservaEmergencia / gastoReferenciaMensual`, el `gastoReferenciaMensual` (= `gastoEsencialMensual + cuotasPrevistas`), el `metodo` (`PROMEDIO_TRES_MESES_CERRADOS` o `ESTIMADO_USUARIO`) y los `mesesUtilizados`. `null` con motivo si no hay referencia. |

Para un mes **abierto**: `origen = ACTUAL`; `tasaExcedente` y `cargaDeuda` no se calculan
(`estado = NO_CALCULADO_PERIODO_ABIERTO`); `cobertura` se muestra como `PROVISIONAL`, porque usa la reserva
actual y la referencia de meses cerrados, no los gastos incompletos del mes en curso.

## Bloque 3: `evaluacion` (difusa, solo meses cerrados)

Fuente: la tabla `analisis_financiero`, una **fotografía inmutable**. Cada cálculo crea un registro nuevo con
su propio `id`.

| Campo | Significado |
|---|---|
| `id`, `calculadoEn`, `versionModelo` | Identifican la evaluación concreta. |
| `periodo` | Mes evaluado (siempre `CERRADO`). |
| `salud` | `{ puntaje, nivel }`: `CRITICA`, `BAJA`, `MEDIA`, `BUENA`, `EXCELENTE`. |
| `riesgo` | `{ puntaje, nivel }`: `BAJO`, `MEDIO`, `ALTO`. |
| `entradas` | Los tres valores recibidos por el motor: tasa de excedente, carga comprometida de deuda y cobertura de emergencia, con el valor original y el valor **recortado** realmente evaluado. |
| `datosUsados` | Copia de los montos usados y sus fechas: `fechaSaldo`, `capturadoEn`, `procedencia`, método y meses utilizados del gasto de referencia. |
| `recomendaciones[]` | Educativas y generales, priorizadas. |

Un mes abierto no produce evaluación (`409`). Un análisis guardado **no cambia** si después se editan movimientos
o saldos. Para reflejar los cambios hay que calcular otra evaluación.

## Estados de un dato derivado

| Estado | Significado |
|---|---|
| `DEFINITIVO` | Calculado sobre un periodo cerrado con datos del propio periodo. |
| `PROVISIONAL` | Calculado con datos actuales o con un periodo incompleto. Se rotula así en pantalla. |
| `NO_CALCULADO` | Falta un dato o un divisor es cero. Va acompañado de un `motivo` legible. |

## Ejemplo ilustrativo (cifras inventadas solo para mostrar la forma)

```json
{
  "resumenPeriodo": {
    "mes": "2026-10", "estadoPeriodo": "CERRADO", "parcial": false,
    "ingresosNetos": "3000.00", "gastosConsumo": "1500.00", "pagosDeudaReales": "900.00",
    "egresosTotales": "2400.00", "excedente": "600.00", "tasaExcedente": "20.00"
  },
  "patrimonio": {
    "origen": "DECLARADO", "fechaSaldo": "2026-10-31", "capturadoEn": "2026-11-03T19:00:00Z",
    "procedencia": "CONFIRMADO_USUARIO", "requiereReconfirmacion": false,
    "activosTotales": "100000.00", "reservaEmergencia": "7200.00",
    "pasivosTotales": "25000.00", "patrimonio": "75000.00",
    "cuotasPrevistas": "900.00", "cargaDeuda": "30.00",
    "cobertura": { "mesesCobertura": "3.43", "gastoReferenciaMensual": "2100.00",
                   "metodo": "PROMEDIO_TRES_MESES_CERRADOS", "mesesUtilizados": ["2026-07", "2026-08", "2026-09"] }
  },
  "evaluacion": null
}
```
