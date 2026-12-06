# Asistente: plan para cambiar la función `asistente` de Supabase

> **Plan sin ejecutar** (2026-12-05). Cada despliegue requiere permiso expreso del titular. Antecedente: la **versión 4 falló en una pregunta y la
> causa no se conoce** (`asistente-chat.md` §18.6).

## 1. Punto de partida

| Hecho | Cómo se sabe |
|---|---|
| Activa la **versión 5**, con el código de `6eb019e` | `asistente-chat.md` §18.6; no se volvió a consultar |
| El código de la función en esta rama es **idéntico al de la versión 4** (`f4e84d3`) | `git diff` sin diferencias en `servicio-asistente/supabase` |
| Frente a `6eb019e` solo cambian `prompt.ts` y `propuesta.ts` | `git diff --stat` |
| Ese prompt se midió después con Gemini real: 18 de 18 puntuables, **una repetición**, en local con Node | Medición del 2026-12-05 |
| No se sabe si los secretos desplegados usan el mismo modelo y razonamiento que la medición | No comprobado |

**Consecuencia:** desplegar desde esta rama (o desde `main` tras fusionar el PR) vuelve a subir el código de la versión 4. Los cambios A y B deben
prepararse **sobre `6eb019e`**, en una rama aparte.

## 2. Separar «respuesta no entendida» de «servicio caído»: no necesita tocar la función

La versión 5 **ya envía** el dato: `502 {codigo: "FALLO_DEL_PROVEEDOR", fallo: "RESPUESTA_INVALIDA" | "PROVEEDOR" | "TIEMPO_AGOTADO"}`. La app hoy
ignora `fallo`.

- **Cambio (solo app):** `ClienteDelProxyHttp` lee `fallo`; con `RESPUESTA_INVALIDA` muestra «No pude entender bien tu pregunta» con el modo guiado.
  Lo demás sigue como «no está disponible».
- **Riesgo:** bajo. Un valor desconocido o ausente debe caer en «no está disponible».
- **Pruebas:** JUnit del cliente (cada valor, ausente, desconocido y de otro tipo) y del orquestador.
- **Vuelta atrás:** reinstalar el APK anterior, sin desinstalar.

Recomiendo hacerlo con los cambios de la app, antes de cualquier despliegue.

## 3. Cambios en la función

Un solo cambio por despliegue, en este orden.

### A. Registrar la causa de cada fallo (primero)

- **Cambio:** además de `ASISTENTE_FALLO_<tipo>`, registrar códigos **fijos**: el estado HTTP del proveedor y, para respuestas rechazadas, una
  categoría (`JSON`, `CORTADA_O_BLOQUEADA`, `HERRAMIENTA`, `CLAVE_NO_PERMITIDA`, `VALOR_IMPORTE`, `VALOR_MESES`, `FALTA_PARAMETRO`). Nunca valores,
  preguntas ni respuestas.
- **Por qué primero:** con esto el fallo de la versión 4 habría dejado una pista.
- **Riesgo:** bajo en conducta; hay que cuidar la privacidad (que ningún texto del modelo llegue al registro).
- **Pruebas:** una por categoría; las de privacidad con contenido marcado que no debe aparecer; respuestas HTTP idénticas a las de hoy.

### B. No cobrarle al usuario los fallos del servidor

- **Cambio:** en `servicio.ts`, con `PROVEEDOR` o `TIEMPO_AGOTADO` usar `devolverConsulta` (no gasta consulta ni fallo), como ya se hace con el 429.
  `RESPUESTA_INVALIDA` sigue sumando un fallo. El `500` interno se revisa aparte: si falla la base, quizá no se pueda devolver la consulta.
- **Riesgo principal:** desaparece el tope durante una caída o con una clave mala. Cada intento vuelve a llamar a Gemini, sin límite diario. No
  comprobado si una llamada que agota el tiempo se cobra.

| Opción | Ventaja | Inconveniente |
|---|---|---|
| **a. Sin tope** (recomendada mientras solo se use `prueba`) | Sin migración | Reintentos ilimitados |
| b. Contador aparte de fallos del servidor, con tope | Limita el abuso | Migración nueva en la base alojada y más cosas que pueden fallar |
| c. Tope en memoria de la función | Sin migración | Poco fiable: las instancias no comparten memoria |

  Antes de abrir el uso a más personas habría que pasar a **b**. También conviene confirmar que el registro de cuentas en Supabase esté restringido.
- **Decisión pendiente:** ¿una respuesta no entendida es culpa del servidor? Recomiendo seguir contándola, porque sí consumió una llamada.
- **Pruebas:** por cada tipo de fallo, contadores antes y después, con PostgreSQL en memoria; concurrencia; que 429 y respuesta inválida no cambien;
  prueba de contrato de cuotas; pila local con Gemini falso que devuelva 401, 500 y que tarde más de 10 s.

### C. Desplegar el prompt con `viabilidad_gasto` (el código de la versión 4)

- **Cambio:** ya está en la rama. Se combina con A y B.
- **Riesgo:** **alto**, es lo que se revirtió. Hipótesis sin comprobar: el modelo envía `importe` vacío o sin forma de marcador y el proxy rechaza
  todo. En la medición local no ocurrió. **No cambiar la validación por esta hipótesis** sin verla en los registros de A.
- **Orden:** primero la app, después el proxy. La app anterior a esta rama rechaza `viabilidad_gasto`.

## 4. Qué medir antes de desplegar

| Dato | Cómo | Criterio propuesto |
|---|---|---|
| Aciertos del prompt | Los 19 casos, 5 repeticiones: **95 consultas** | Cada caso 5/5; cualquier fallo se analiza antes de seguir |
| Casos nuevos | Simulación sin fecha, dos importes, «el mes pasado», «en Navidad»: 4 × 5 = **20 consultas** | Observación; el teléfono debe proteger los de fecha |
| Respuestas rechazadas por el proxy | La misma pasada | Cero |
| Duración de cada llamada | Añadirla a `medir-prompt.ts` (hoy no la guarda) | Todas muy por debajo de 10 s; la app deja de esperar a los 15 s |
| Modelo y razonamiento desplegados | El titular los confirma en el panel, sin copiar la clave | Iguales a los medidos |
| `ASISTENTE_EXPERIMENTOS` y `GEMINI_URL_BASE` | Lista de nombres de secretos | Ausentes |
| La función en Deno | Pila local con Gemini falso, como en §17 | Las pruebas del proxy hoy omitidas (26) pasan |
| Registros de la versión 4 (07:17 a 07:41 UTC del 2026-12-05) | Panel, si aún se conservan (no comprobado) | Anotar lo que haya |

Total de consultas nuevas: **115**, que requieren aprobación. El acumulado hoy es 20.

## 5. Despliegue y vuelta atrás

**Antes de cada despliegue**
1. Copia **nueva** de lo desplegado, en una carpeta con fecha. No sobrescribir `finsana-proxy-respaldo` (copia de la versión 3).
2. Comprobar que los archivos están en disco (una vez dijo «Respaldo listo» sin estarlo) y compararlos con el commit esperado.
3. Anotar versión activa y hora UTC. Tener escrito el comando de vuelta atrás.

**Prueba después** (con una cuenta ficticia o el titular; gasta consultas reales): viabilidad sin y con costo, simulación, fecha, clima y una pregunta
sin fecha. Anotar hora UTC, pregunta y mensaje de cada una.

**Si algo falla:** (1) anotar hora, pregunta y mensaje; (2) **copiar los registros de la función antes de volver atrás**, con un máximo de 10 minutos;
(3) desplegar la copia; (4) repetir la pregunta; (5) no volver a desplegar sin causa identificada.

**Vuelta atrás:** `functions deploy asistente` con `--workdir` apuntando a la copia. Crea una versión nueva con el código anterior. El agente necesita
autorización expresa para `--yes`. Con las opciones A, B-a y C no hay migraciones ni secretos que revertir. Con B-b, la migración quedaría aplicada: la
columna nueva debe tener valor por omisión para que el código anterior siga funcionando.

## 6. Orden recomendado

1. Cambios de app (§2 y lo ya hecho), con sus pruebas y el emulador.
2. A sobre `6eb019e`: pruebas, permiso, despliegue, observación.
3. B-a: igual.
4. Medición del §4.
5. C, solo con la app nueva instalada.
