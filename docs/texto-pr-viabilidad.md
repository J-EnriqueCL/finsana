# Texto del PR: `feat/chat-viabilidad` → `main`

**Título:** Asistente: viabilidad de un gasto (núcleo y chat de `prueba`); el prompt nuevo del proxy queda sin desplegar

---

> [!WARNING]
> **Fusionar este PR no despliega el prompt nuevo.** La función alojada `asistente` solo cambia con un despliegue manual.
> **No debe desplegarse sin medirlo antes con Gemini real.** Se desplegó una vez (versión 4), falló en una pregunta y se revirtió.
> Hoy está activa la **versión 5**, con el código anterior (`6eb019e`, el actual de `main`).

## Qué cambia

- **Núcleo:** herramienta `viabilidad_gasto(fecha, importe opcional)`. Estima, con los meses cerrados y los saldos declarados, si un gasto
  o un plan cabría en un mes: lo disponible fuera de la reserva y, «con ajustes», un recorte de como máximo el 50 % del gasto no esencial
  estimado. Los parámetros son **académicos**, no una escala validada. Datos faltantes no cuentan como cero.
- **Chat (solo variante `prueba`):** opción «¿Cabe un gasto?» en el modo guiado, petición del costo si falta, la advertencia de que es una
  estimación siempre visible y la respuesta mostrada desde su primera línea. Mensajes de «fuera de lista» y «no pude entender» actualizados.
- **Proxy (código, sin desplegar):** `propuesta.ts` y `prompt.ts` aceptan y describen `viabilidad_gasto`.
- **Pruebas y documentos:** pruebas del dominio, de la app, del frontend y del proxy; guion `viabilidad-prueba.mjs`; corrección de
  `comercial-depuracion.mjs` (el respaldo es de esquema 5).

Sin migraciones, dependencias ni secretos nuevos. No cambian los cálculos existentes ni el motor difuso. Las respuestas son educativas y
generales, no asesoría personalizada. La app personal no usa el proxy.

## Qué pasa al fusionar

| Parte | Efecto |
|---|---|
| Modo guiado «¿Cabe un gasto?» | Disponible en `prueba` compilada desde el código; no depende del proxy |
| Pregunta escrita sobre viabilidad | **No funciona** con la función alojada actual |
| App nueva con la función actual | El asistente en línea respondió la pregunta repetida tras la vuelta atrás (reportado) |
| App anterior a este PR con el prompt nuevo | Rechazaría `viabilidad_gasto`. Si algún día se despliega: primero la app, después el proxy |

## El despliegue que se revirtió

- 2026-12-05 07:17 UTC: versión 4 desplegada. En una pregunta, el chat mostró «El asistente en línea no está disponible por ahora».
- 07:41 UTC: vuelta atrás desde una copia comprobada de la versión anterior (versión 5). La pregunta, repetida una vez, respondió.
- **La causa no está confirmada.** No se revisaron los registros de la función. Una hipótesis sin comprobar: el proxy rechaza toda la
  respuesta si el modelo envía `importe` vacío o sin forma de marcador en `viabilidad_gasto`.

Detalle: `docs/asistente-chat.md` §18.6.

## Pruebas

Ejecutadas por Claude con datos ficticios.

| Prueba | Resultado | Sobre qué |
|---|---|---|
| Proxy (`npm test`) | 204: 178 aprobadas, 26 omitidas, 0 fallos | Repetida el 2026-12-05 |
| Frontend: `typecheck` y Vitest | 930/930 | Repetida el 2026-12-05 |
| Dominio del asistente (`backend`) | 146/146 | Repetida el 2026-12-05 |
| JVM `prueba` / `debug` / `comercial` / `comercialDepuracion` | 397 / 105 / 435 / 432, sin fallos | Repetidas el 2026-12-05 |
| `backend` completo con Testcontainers | 873, 0 fallos, 1 omitida (exportador de vectores) | Código de `6a73160`; después solo cambiaron un guion del emulador y documentos |
| Emulador, `prueba` (15 guiones además del de viabilidad) | Aprobados | Mismo código |
| Emulador, `viabilidad-prueba` | 12/12 con letra 1.0 y 1.5, contra un proxy simulado (una pasada anterior, recién arrancado el emulador, falló en el primer paso; causa sin confirmar) | Código de `b4bf350`, último cambio de producto |
| Emulador, app personal (19 guiones) | Aprobados; `patrimonio.mjs` falló una vez y pasó 3 repeticiones (intermitente del guion; causa exacta sin confirmar) | `6a73160` |
| Emulador, comercial y compatibilidad | Aprobados; `comercial-depuracion` 13/13 tras su corrección | `6a73160` y `819b136` |
| Teléfono: instalación de `prueba` | Correcta; 21 bases antes y después; app personal sin cambios | 2026-12-04 |

## No comprobado

- El prompt nuevo con Gemini real. La medición anterior no vale para este texto.
- La viabilidad con los datos y pantallas de un teléfono real, y TalkBack.
- Las 26 pruebas del proxy que se omiten sin la pila local.
- Historiales de 6 meses o más en el emulador (solo en pruebas JVM).
- `restaurar-v3` (falta un respaldo v3 real).
- Si las estimaciones se parecen a la realidad de alguna persona.

## Pendiente

- [ ] Medir el prompt nuevo con Gemini real, incluidas preguntas de viabilidad sin importe, **antes de cualquier despliegue**.
- [ ] Revisar los registros de la versión 4 (aplazado).
- [ ] Aprobar la introducción nueva del chat (provisional): «Pregunta si un gasto o un plan cabría en un mes, qué pasa si gastas un
  importe, o qué mes será dentro de unos meses. Es educativo y general: no es asesoría financiera personalizada.»

🤖 Generated with [Claude Code](https://claude.com/claude-code)
