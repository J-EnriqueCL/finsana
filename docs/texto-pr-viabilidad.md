# Texto del PR: `feat/chat-viabilidad` → `main`

**Título:** Asistente: viabilidad de un gasto y «Entendí» con el mes calculado en el teléfono (núcleo y chat de `prueba`); la función no se despliega desde esta rama

---

> [!WARNING]
> **La función de Supabase está en la versión 5** (código de `6eb019e`, el actual de `main`). **El código del proxy de esta rama es equivalente al de la
> versión 4** (`servicio-asistente` es idéntico al de `f4e84d3`, el que se desplegó, falló en una pregunta y se revirtió). **No desplegar desde aquí.**
> Fusionar este PR no despliega nada: la función solo cambia con un despliegue manual, y cualquier cambio futuro debe partir de `6eb019e`.
> No se debe desplegar sin medir antes el prompt con Gemini real. **Consultas de Claude a Gemini: 20** (sin cambios en este trabajo).

## Qué cambia

- **Núcleo:** herramienta `viabilidad_gasto(fecha, importe opcional)`. Estima, con los meses cerrados y los saldos declarados, si un gasto
  o un plan cabría en un mes: lo disponible fuera de la reserva y, «con ajustes», un recorte de como máximo el 50 % del gasto no esencial
  estimado. Los parámetros son **académicos**, no una escala validada. Datos faltantes no cuentan como cero.
- **Chat (solo variante `prueba`):** opción «¿Cabe un gasto?» en el modo guiado, petición del costo si falta, la advertencia de que es una
  estimación siempre visible y la respuesta mostrada desde su primera línea. Mensajes de «fuera de lista» y «no pude entender» actualizados.
- **Chat, «Entendí» (solo `prueba`; `docs/asistente-entendi-propuesta.md`):** el teléfono reconoce la fecha escrita y calcula el mes (si hay uno solo,
  manda sobre el que proponga el modelo; sin fecha o con dos meses distintos pide el mes con botones, sin gastar otra consulta). «Entendí» muestra siempre el
  importe y el mes; «Corregir» abre el modo guiado con los datos; ayuda sobre «pesos» o `$`; «en 2027» y «para 2027» ya no se toman por un importe. Proxy
  simulado solo en `prueba`, con pruebas que impiden que llegue a la app personal o a la comercial. Los atajos «Otro importe/Otro mes» solo salen tras un
  resultado real (**cambio sin confirmar por el titular**, igual que el resto de cambios listados en el §10 del documento). Textos: borradores aprobados provisionalmente.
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

Ejecutadas por Claude con datos ficticios. **Verificación por commit omitida: solo se comprobó el conjunto** (los commits de este PR no se compilaron ni probaron uno a uno).

| Prueba | Resultado | Sobre qué |
|---|---|---|
| Proxy (`npm test`) | 204: 178 aprobadas, 26 omitidas, 0 fallos | Repetida el 2026-12-05 |
| Frontend: `typecheck` y Vitest | 941/941 | Con «Entendí», 2026-12-05 |
| Dominio (`backend`, sin Docker, 26 clases) | 353/353 | Con «Entendí», 2026-12-05 |
| JVM `prueba` / `debug` / `comercial` / `comercialDepuracion` | 410 / 106 / 437 / 433, sin fallos | Con «Entendí», 2026-12-05 |
| `backend` completo con Testcontainers | 906, 0 fallos, 1 omitida (exportador de vectores) | Con «Entendí», 2026-12-05 |
| Emulador, `prueba`: `fecha-prueba` 13/13, `viabilidad-prueba` 12/12, `rediseno-ronda1` 9/9, `rediseno-ronda2` 12/12 y `rediseno-ronda2-verificacion` 6/6 (letras 1.0 y 1.5; verificación en claro, oscuro y sin animaciones) | Aprobados contra un proxy simulado | Con «Entendí», 2026-12-05. Los demás guiones de `prueba` **no** se repitieron con este código |
| Emulador, app personal: `capacidades-personal` 5/5 y `cuestionario-personal` 4/4 (solo observan); sin pestaña de chat | Aprobados | Con «Entendí», 2026-12-05. Los otros guiones personales **no** se repitieron |
| Emulador, gemelo comercial (con `pm clear` solo en ese paquete): `comercial-depuracion` 13/13, `borrado-cuenta` 6/6, `compra-comercial` 11/11, `libre-sin-red` 4/4, `revocacion-comercial` 5/5, `sesion-persistente` 6/6, `tema-comercial` 4/4 | Aprobados | Con «Entendí», 2026-12-05. `compatibilidad-respaldo` **no** se repitió |
| Teléfono: instalación de `prueba` | Correcta; 21 bases antes y después; app personal sin cambios | 2026-12-04 |

## No comprobado

- **Verificación por commit:** omitida; solo se comprobó el conjunto.
- **TalkBack** y el teléfono real.
- **Botones para fechas incompletas** («en 2027», «en marzo»): pendientes, fase aparte.
- El prompt nuevo con Gemini real. La medición anterior no vale para este texto.
- La viabilidad con los datos y pantallas de un teléfono real, y TalkBack.
- Las 26 pruebas del proxy que se omiten sin la pila local.
- Historiales de 6 meses o más en el emulador (solo en pruebas JVM).
- `restaurar-v3` (falta un respaldo v3 real).
- Si las estimaciones se parecen a la realidad de alguna persona.

## Pendiente

- [ ] Medir el prompt nuevo con Gemini real, incluidas preguntas de viabilidad sin importe, **antes de cualquier despliegue**.
- [ ] Revisar los registros de la versión 4 (aplazado).
- [ ] Botones para fechas incompletas («en 2027», «en marzo»): fase aparte.
- [ ] Confirmar los cambios de «Entendí» marcados como «sin confirmar» y revisar sus textos en el teléfono (aprobados provisionalmente como borradores).
- [ ] Aprobar la introducción nueva del chat (provisional): «Pregunta si un gasto o un plan cabría en un mes, qué pasa si gastas un
  importe, o qué mes será dentro de unos meses. Es educativo y general: no es asesoría financiera personalizada.»

🤖 Generated with [Claude Code](https://claude.com/claude-code)
