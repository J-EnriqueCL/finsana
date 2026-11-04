# Modelo financiero (Módulo 1)

Describe lo **implementado** en el Módulo 1, sus reglas y sus limitaciones. Estado de verificación en
[ESTADO.md](ESTADO.md). Contrato de datos del dashboard en [contrato-dashboard.md](contrato-dashboard.md).

## Conceptos y fórmulas

| Concepto | Definición |
|---|---|
| `ingresosNetos` | Suma de movimientos `INGRESO` del mes (el usuario anota el neto). |
| `gastosConsumo` | Suma de movimientos `GASTO`: consumo pagado con dinero disponible. |
| `pagosDeudaReales` | Suma de movimientos `PAGO_DEUDA`: pagos efectuados, no cuotas previstas. |
| `egresosTotales` | `gastosConsumo + pagosDeudaReales` |
| `excedente` | `ingresosNetos − egresosTotales` (puede ser negativo) |
| **Tasa de excedente** | `excedente / ingresosNetos × 100`. Entrada `tasa_ahorro` del FCL. Es una tasa de flujo de caja, no ahorro contable ni saldo bancario. |
| **Carga comprometida de deuda** | `cuotasPrevistas / ingresosNetos × 100`. Entrada `deuda_ingreso`. Usa cuotas previstas, no los pagos reales. |
| **Cobertura de emergencia** | `reservaEmergencia / gastoReferenciaMensual`, en meses. Entrada `meses_emergencia`. |
| `gastoReferenciaMensual` | `gastoEsencialMensual + cuotasPrevistas`, componentes separados |
| `pasivosTotales` / `patrimonio` | `saldoDeudas + pasivosRegistrados` / `activosTotales − pasivosTotales` |

Si un divisor es cero, el indicador es `NoCalculable` con su motivo; nunca 0 ni una excepción.

## Fuente única de los totales

Los totales de un mes **se calculan siempre desde `movimiento`** (suma sobre `usuario_id` y rango de fechas,
`desde <= fecha < primer día del mes siguiente`). No existen totales mensuales manuales: `registro_mensual`
perdió `ingreso_neto` y `gastos` en V5 y quedó como cabecera del periodo (`usuario_id`, `periodo`, `estado`,
`cerrado_en`). Un mes sin fila equivale a `ABIERTO`.

## Fechas

Una zona horaria de negocio configurable (`finsana.negocio.zona-horaria`, por defecto `America/Mazatlan`) define
"hoy" y los límites de mes. Los servicios reciben un `Clock` inyectado. Un movimiento no puede tener fecha
posterior a hoy (sin tolerancia) ni anterior a 2000-01-01. No hay preferencias de zona por usuario.

## Periodos: cerrar, reabrir y bloqueo

- Solo se cierran **meses terminados**. Cerrar bloquea crear, editar, borrar y mover movimientos de ese mes
  (`PERIODO_CERRADO`). Cerrar no exige saldos.
- **Reabrir** es explícito. Conserva los saldos (nunca los borra) y los marca `requiere_reconfirmacion`.
- Cada escritura de movimiento y cada cierre bloquean la **misma fila** de la cabecera del mes dentro de su
  transacción, así que un cierre y una escritura concurrentes se serializan. Al editar entre dos meses, se
  bloquean en orden cronológico.
- No se calcula un análisis definitivo de un mes abierto.

## Saldos del periodo

`saldo_periodo` guarda valores que el usuario **declara o confirma**:

| Campo | Significado |
|---|---|
| `fecha_saldo` | Fecha a la que corresponden los valores. Para un análisis definitivo debe ser el último día del mes. |
| `capturado_en` | Momento en que el usuario los registró o confirmó. |
| `procedencia` | `DECLARADO_USUARIO` o `CONFIRMADO_USUARIO`. |
| `requiere_reconfirmacion` | `true` tras reabrir. |

Los saldos **actuales** (`activo`, `deuda`, `pasivo`, sin historial) solo se *ofrecen* como ayuda de captura;
nunca se guardan solos como históricos. Si el usuario no conoce los saldos de un periodo, el periodo se puede
consultar y cerrar, pero queda **sin datos suficientes** para el análisis completo.

Un periodo es suficiente para un análisis definitivo solo si: está cerrado, tiene saldos declarados, su
`fecha_saldo` es el último día del mes y no hay reconfirmación pendiente.

## Gasto de referencia para la cobertura de emergencia

1. Se toman los **tres meses calendario inmediatamente anteriores** al periodo analizado.
2. Solo se usa su promedio si los tres están `CERRADO` (el usuario confirmó que su captura está completa).
   Un mes cerrado sin gastos esenciales cuenta como **cero confirmado**; un mes abierto o sin cabecera es
   **ausencia de dato**, no cero.
3. Si falta alguno, se usa el **gasto esencial estimado** que el usuario declaró para el periodo.
4. Si tampoco hay estimado, no se calcula y se devuelve `SIN_REFERENCIA_DE_GASTO`.

El método (`PROMEDIO_TRES_MESES_CERRADOS` o `ESTIMADO_USUARIO`) y los meses utilizados forman parte del
resultado y se guardarán en la fotografía del análisis (Módulo 3).

## Pagos de deuda

Un `PAGO_DEUDA` referencia una deuda del mismo usuario pero **no modifica su saldo**: un pago mezcla capital,
intereses y comisiones que el MVP no distingue. El saldo se actualiza en una operación explícita
(`DeudaService.actualizarSaldo`).

## Limitaciones conocidas del MVP

- **Compras con tarjeta de crédito: no soportadas.** Si el usuario anota la compra como `GASTO` y luego el
  pago de la tarjeta como `PAGO_DEUDA`, el mismo dinero cuenta dos veces. El modelo no lo detecta ni lo evita.
  Un `GASTO` es solo consumo pagado con dinero disponible. Un pago de hipoteca o préstamo debe registrarse
  como `PAGO_DEUDA`, no como `GASTO` de vivienda, para no contarlo también en el gasto esencial.
- **Transferencias entre cuentas propias:** no existe ese tipo y no deben registrarse.
- **Pagos sin desglose** de capital, intereses y comisiones. El saldo se actualiza aparte, a mano.
- **Movimientos y activos desconectados:** un ingreso o un gasto no cambia `activo.valor`. No hay
  conciliación bancaria; puede haber diferencias entre ambos.
- **Reserva de emergencia: la marca aplica al valor completo del activo** y solo a activos `LIQUIDO`. Si un
  saldo está reservado solo en parte, se registran **dos activos no superpuestos**. La reserva es parte de
  los activos totales, nunca un activo adicional; la base de datos y el dominio impiden que reserva, líquidos
  e inversiones sumen más que el total.
- **Categorías esenciales: aproximación del MVP.** `VIVIENDA`, `ALIMENTACION`, `TRANSPORTE`, `SERVICIOS`,
  `SALUD` y `EDUCACION` se consideran esenciales; `ENTRETENIMIENTO` y `OTROS_GASTOS`, no. No se pide al
  usuario clasificar al capturar, y el catálogo es fijo.
- Sin saldos por activo individual en el historial: `saldo_periodo` guarda agregados.
- Una sola moneda; sin movimientos recurrentes ni adjuntos.
- Edición concurrente de un mismo movimiento desde dos dispositivos: gana la última escritura.
- Con menos de tres meses de historial confirmado, la cobertura depende del estimado del usuario.
- **Otros módulos:** la API (Módulo 2) y el análisis difuso con su fotografía y recomendaciones (Módulo 3, ver
  [analisis.md](analisis.md)) ya existen; la autenticación (sesión + cookie, sin JWT) está en [seguridad.md](seguridad.md).
