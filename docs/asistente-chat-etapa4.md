# Plan de la Etapa 4: el asistente de chat en la variante `prueba` (2026-12-01)

Estado: **borrador para aprobación del usuario. No hay código ni cambios de comportamiento; nada de esto está implementado ni probado.**
Alcance: solo la variante `com.finsana.app.prueba`, con una cuenta de Supabase nueva y un proyecto desechable, datos ficticios y sin Play Store.
La app personal (`com.finsana.app`) no se toca. Contexto y decisiones previas: `docs/asistente-chat.md` (en especial §3, §5, §10 y §17.21).

Leyenda de lo que sigue: **[L]** = verificado leyendo el código o la ayuda local en esta sesión (no ejecutado); **[S]** = suposición o diseño propuesto, sin verificar.

## 0. Hechos de partida

- **[L]** Hoy no existe nada del chat en Android: no hay cliente del proxy, ni rutas del puente, ni pantalla. Existen en el núcleo `ExtractorDeImportes`, `InterpreteDeLlamadaPropuesta`, `ResolutorDeFechas`, `SimuladorDeGasto`, `HerramientasDeLectura`, `PlantillasDeRespuesta` y `AsistenteGuiado`. El proxy (`servicio-asistente/`) está probado en local con un Gemini real, pero no desplegado.
- **[L]** La variante `prueba` es un tipo de compilación (`create("prueba")` en `android/app/build.gradle.kts`) que compila `src/main` (compartido con la personal) más `src/cuentas`, `src/prueba` y `src/simulacion`. **`src/cuentas` también lo compilan `comercial` y `comercialDepuracion`**: el código solo de `prueba` debe ir en **`src/prueba`** (pruebas en `src/testPrueba`), no en `src/cuentas`.
- **[L]** El manifiesto de `src/main` **no** declara `INTERNET`; sí lo declaran `prueba`, `comercial` y `comercialDepuracion`. La URL del proyecto y la clave publicable ya llegan a `prueba` por `BuildConfig` (`SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY`); no hace falta un campo nuevo: la URL del proxy es `SUPABASE_URL` + `/functions/v1/asistente`.
- **[L]** Puntos de enganche que permiten **cero archivos en `src/main` de Android**:
  - `VarianteDeCuentas.complementos(...)` devuelve un `ComplementosDeCuenta` con `rutas` adicionales (el router las suma en `FabricaServiciosDeCuenta`). `VariantePrueba` (en `src/prueba`) hoy no lo sobrescribe.
  - `VarianteDeCuentas.capacidades` (lista de nombres) llega a `CapacidadesWeb.script(...)`, que inyecta `window.finsanaCapacidades`.
  - `ControlRestrictivoPrueba.RUTAS_PERMITIDAS` (en `src/prueba`) es la lista de rutas nativas permitidas; una prueba del emulador exige que cada ruta del router esté en la lista de permitidas o de denegadas.
  - El transporte HTTP es una interfaz (`TransporteHttp`, con `TransporteUrlConnection` real y simulaciones), así que el cliente del proxy se prueba sin red.
- **[L]** En el frontend, una pantalla condicionada se hace con `tieneCapacidad('...')` (patrón de `mi-acceso` en `App.tsx` con `'derechos'`). Ese tipo es `CapacidadDeCuenta = 'exportacion' | 'derechos'` en `frontend/src/api/capacidades.ts`: **añadir `'asistente'` exige editar ese archivo compartido** (cambio mínimo). La capacidad solo vale dentro de un objeto que declare `personalizacion: true`.
- **[L]** El frontend es **un solo paquete** (`dist` copiado a `main/assets/www`, ignorado por Git) que usan todas las variantes. Cualquier página de chat viajaría en la personal salvo que se excluya al construir (ver decisión D2).
- **[L]** `FuenteDePosicionActual` (lo que `HerramientasDeLectura` necesita para simular un gasto) **no tiene implementación en Android**: solo existe la interfaz en el núcleo y una de prueba en el backend. Hay que escribirla.
- **[L]** Las rutas del puente son síncronas (`Ruta.manejador: (Peticion) -> Respuesta`) y el despachador las ejecuta en el hilo de datos de la cuenta; el cierre de cuenta espera a la petición en curso. **Una llamada de red de hasta 15 s dentro de un manejador bloquearía todas las demás peticiones y el cierre de la cuenta.** El plan lo resuelve con tareas asíncronas (§3).
- **[L]** Contrato real del proxy (`servicio-asistente/.../manejador.ts`): ver §3.B.

## 1. Bloques, orden, dependencias y prueba de cierre

Cada bloque termina con parada y aprobación. «T3» es el tramo 3 (proxy alojado), previo a esta etapa y con su propio plan en `docs/asistente-chat.md` §17.21.

| Bloque | Qué se construye | Depende de | Prueba que lo cierra |
|---|---|---|---|
| **4.1** | `FuentePosicionDeCuenta` (lee los saldos declarados de la cuenta, solo lectura) y el **orquestador** puro: texto → extractor → (rechazo local \| proxy) → intérprete → herramientas → plantillas. Con un `ClienteDelProxy` falso | Nada de T3 | Pruebas unitarias en `testPrueba`: cada fila de la tabla de §3.B tiene una prueba; rechazos locales no llaman al cliente; propuesta inválida → plantilla «respuesta inválida del modelo» |
| **4.2** | `ClienteDelProxyHttp` sobre `TransporteHttp`: cabeceras, tiempo límite de 15 s, mapeo de respuestas HTTP a resultados tipados, renovación de sesión una vez ante 401 | 4.1 | Pruebas con transporte falso: tabla de §3.B completa; **ningún cuerpo enviado contiene el importe original** en 30 preguntas con los 5 formatos; ningún registro contiene texto de la pregunta |
| **4.3** | `ComplementosAsistente` con las rutas del puente y las **tareas asíncronas** (§3.A), `capacidades = ["asistente"]` en `VariantePrueba`, rutas añadidas a `ControlRestrictivoPrueba` | 4.1, 4.2 | Pruebas de ruta con `ApiLocal`; la prueba existente de «cada ruta del router está en una lista» sigue verde; sin sesión → 401; una respuesta tardía tras cerrar la cuenta se descarta |
| **4.4** | Página de chat en React, gated por `tieneCapacidad('asistente')`, y su entrada en la página «Más» | 4.3 (contrato) y Node para `vitest` | `vitest`: sin capacidad no hay ruta ni enlace; con capacidad sí; envío, espera con consulta periódica, errores y modo local |
| **4.5** | Modo guiado en la pantalla (formularios de «Simular un gasto» y «Resolver una fecha») y sus rutas | 4.3, 4.4 | `vitest` y pruebas de ruta: el modo guiado no usa red (transporte falso sin llamadas) |
| **4.6** | Textos que faltan (ver D5): sesión vencida, sin conexión, servicio no disponible, carácter no permitido | Aprobación del usuario | Prueba que fija cada texto; sigue marcado «provisional» |
| **4.7** | Pruebas de extremo a extremo en dispositivo con el proxy alojado y datos ficticios (escenarios de §5) | T3 terminado, 4.1 a 4.6 | Los escenarios de §5 con evidencia (sin imprimir tokens ni preguntas reales) |
| **4.8** | No regresión de la app personal (§4.C), que se puede **adelantar** a 4.3 y 4.4 y se repite al final | 4.3 | Los controles medibles de §4.C |
| **4.9** | `docs/ESTADO.md`, cierre: borrar el proyecto de Supabase, revocar el token, rotar la clave de Gemini | 4.7, 4.8 | Lista de cierre firmada por el usuario |

Orden recomendado: 4.1 → 4.2 → 4.3 → 4.8 (primera pasada) → 4.4 → 4.5 → 4.6 → (T3 si aún no) → 4.7 → 4.8 (segunda pasada) → 4.9. Los bloques 4.1 a 4.6 no necesitan red ni Supabase; solo 4.7 lo necesita.

## 2. Archivos por bloque

Marcas: **[MAIN]** = `android/app/src/main` (compartido con la personal); **[FRONT]** = `frontend/src`, un solo paquete para todas las variantes; **[PRUEBA]** = `src/prueba` o `src/testPrueba` (solo esa variante). **Objetivo: cero [MAIN].**

- **4.1** (todo [PRUEBA], rutas nuevas): `android/app/src/prueba/kotlin/com/finsana/app/asistente/` → `FuentePosicionDeCuenta.kt`, `OrquestadorDeConsulta.kt`, `ClienteDelProxy.kt` (interfaz y tipos de resultado). Pruebas en `android/app/src/testPrueba/kotlin/com/finsana/app/asistente/`. **Lee** clases de `main` (repositorios de patrimonio) sin editarlas.
- **4.2** ([PRUEBA]): `ClienteDelProxyHttp.kt` y sus pruebas. Reutiliza `TransporteHttp` (en `src/cuentas`, solo se lee).
- **4.3** ([PRUEBA]): `ComplementosAsistente.kt`, `TareasDelAsistente.kt`; **ediciones** en `prueba/.../sesion/VariantePrueba.kt` (sobrescribir `capacidades` y `complementos`) y en `prueba/.../cuentas/ControlRestrictivo.kt` (rutas nuevas). Se confirma que `src/cuentas` y `src/main` no cambian.
- **4.4** ([FRONT], inevitable): nuevos `pages/Asistente.tsx`, `api/asistente.ts` y pruebas; **ediciones mínimas** en `api/capacidades.ts` (añadir `'asistente'` al tipo), `App.tsx` (una ruta) y `pages/Mas.tsx` (un enlace condicionado).
- **4.5** ([FRONT] y [PRUEBA]): componentes del modo guiado en `pages/Asistente.tsx` o un componente nuevo; rutas del modo guiado en `ComplementosAsistente.kt`.
- **4.6**: textos en un archivo nuevo de `src/prueba` (los de las plantillas del núcleo no se tocan salvo que el usuario decida D5).
- **4.7**: solo scripts de prueba (fuera del repositorio) y documentación.
- **4.8**: ninguno (solo mide). Si D2 = opción B, `android/compilar.ps1` y la configuración de construcción del frontend cambian para entregar el chat solo en `prueba` (no es `src/main`, pero sí un archivo compartido de construcción).
- **Archivos compartidos que este plan SÍ toca**: `frontend/src/api/capacidades.ts`, `frontend/src/App.tsx`, `frontend/src/pages/Mas.tsx` y, según D2, el script de construcción. **Ninguno en `android/app/src/main`.**

## 3. Contrato

### A. Pantalla de chat ↔ puente nativo (rutas locales bajo `/api/v1`, solo con la capacidad)

El puente es de petición y respuesta; como la llamada al proxy puede tardar hasta 15 s, **se usa una tarea asíncrona** (propuesta [S]):

- `POST /asistente/mensajes` — cuerpo `{"texto": string}` (máx. 500 caracteres). El teléfono extrae los importes y valida; responde de inmediato:
  - `200` `{"estado":"LISTA","modo":"LOCAL","aviso":"MENSAJE_RECHAZADO","respuesta":{...}}` si el mensaje se rechaza en el teléfono (palabras, formato no reconocido, llaves, vacío, largo): **no sale nada a la red**.
  - `202` `{"tarea":"<id>"}` si salió a consulta: el trabajo corre en un hilo de red propio, no en el hilo de datos.
- `GET /asistente/mensajes/{tarea}` — `200` `{"estado":"PENDIENTE"}` o `{"estado":"LISTA","modo":"MODELO"|"LOCAL","aviso":null|"CUOTA_CONSULTAS"|"CUOTA_FALLOS"|"SIN_RED"|"SESION"|"SERVICIO_NO_DISPONIBLE"|"RESPUESTA_INVALIDA"|"MENSAJE_RECHAZADO","respuesta":{"lineas":[...],"supuestos":[...],"descargo":"..."},"consultasRestantes":int|null,"fallosRestantes":int|null}`; `404` si la tarea no existe o es de otra cuenta. La pantalla consulta cada ~500 ms con un tope.
- `GET /asistente/menu` — `{"opciones":[{"codigo":"SIMULAR_GASTO","titulo":"Simular un gasto"},{"codigo":"RESOLVER_FECHA","titulo":"Resolver una fecha"}]}` (de `AsistenteGuiado.menu()`).
- `POST /asistente/guiado` — `{"opcion":"SIMULAR_GASTO","importe":"5000.00","fecha":{"meses":4}}` o con `{"anio":2027,"mes":3}`; el importe va como **cadena decimal** (regla del proyecto). Respuesta `200` `{"modo":"LOCAL","respuesta":{...}}`. No usa red.
- Errores del puente con la forma ya vigente `{codigo, mensaje, detalles}`: `401 NO_AUTENTICADO` (sin sesión), `400 CUERPO_INVALIDO`, `404`. **Los resultados de negocio (cuota, mensaje rechazado, servicio caído) NO son errores HTTP del puente:** son `200` con `aviso`, porque siempre hay un texto de plantilla que mostrar (decisión D4).
- Si la cuenta se cierra mientras la tarea corre, su resultado **se descarta** (principio ya vigente del despachador).

### B. Teléfono ↔ proxy (hecho, **[L]** en `manejador.ts`; no probado contra el alojado)

Petición: `POST {SUPABASE_URL}/functions/v1/asistente`, `Authorization: Bearer <token de acceso>`, `Content-Type: application/json`, cuerpo **exactamente** `{"pregunta": "<texto con marcadores {IMPORTE_n}>"}` (una sola clave; el proxy rechaza cualquier otra con 400; la **pregunta** admite como máximo 500 caracteres, `LONGITUD_MAXIMA` en `pregunta.ts` → 422 `DEMASIADO_LARGA`; el **cuerpo** completo, 4096, `CUERPO_MAXIMO` en `manejador.ts` → 413 `CUERPO_DEMASIADO_GRANDE`; medido en el 4.7). Si el proyecto alojado exige la cabecera `apikey` **no está verificado** (se mide en T3).

| Respuesta del proxy | Significado | Acción del teléfono |
|---|---|---|
| `200` `{herramienta, parametros, consultasRestantes, fallosRestantes}` | Propuesta válida (el proxy ya normalizó: solo `meses`, o `anio`+`mes` para fechas de calendario) | Intérprete → herramientas → plantillas |
| `401 NO_AUTENTICADO` | Token vencido o inválido | Renovar la sesión **una vez** y reintentar **una vez**; si falla, `aviso: SESION` |
| `400 CUERPO_INVALIDO`, `413 CUERPO_DEMASIADO_GRANDE`, `405 METODO_NO_PERMITIDO` | Error del cliente (un defecto nuestro) | `aviso: SERVICIO_NO_DISPONIBLE`; registrar solo el código |
| `422 PREGUNTA_INVALIDA` + `motivo` ∈ {`NO_ES_TEXTO`, `VACIA`, `DEMASIADO_LARGA`, `CARACTERES_NO_PERMITIDOS`, `LLAVES_NO_PERMITIDAS`, `CONTIENE_IMPORTE`} | El proxy rechaza lo que el teléfono debió filtrar (defensa doble) | Mapear a `MotivoRechazoMensaje`: `VACIA`/`NO_ES_TEXTO`→`MENSAJE_VACIO`, `DEMASIADO_LARGA`→`MENSAJE_DEMASIADO_LARGO`, `LLAVES_NO_PERMITIDAS`→`MARCADOR_EN_TEXTO`, `CONTIENE_IMPORTE`→`FORMATO_NO_RECONOCIDO`. **`CARACTERES_NO_PERMITIDOS` no tiene texto**: falta (D5). No cuenta como fallo |
| `429 CUOTA_AGOTADA` + `motivo` ∈ {`CONSULTAS`, `FALLOS`} | 20 consultas o 5 fallos del día (día de `America/Mazatlan`) | `AsistenteGuiado.cuotaAgotada(motivo)` y **modo local** sin más llamadas ese día |
| `503 PROVEEDOR_SATURADO` | Límite de la clave compartida del proveedor; no gasta cuota | `aviso: SERVICIO_NO_DISPONIBLE`; sin reintento automático (D6); ofrecer modo local |
| `502 FALLO_DEL_PROVEEDOR` + `fallo` | Error del proveedor, tiempo agotado o respuesta inválida; **suma un fallo** | Igual que 503, y avisar que quedan `fallosRestantes` si se conoce |
| `500 ERROR_INTERNO` | Fallo del proxy | `aviso: SERVICIO_NO_DISPONIBLE` |
| Sin respuesta (tiempo de 15 s, sin red) | No se sabe qué contó el proxy | `aviso: SIN_RED` y modo local; no se reintenta solo |

Reglas del cliente: nunca se envía una cifra real ni un texto sin enmascarar; el teléfono revalida el largo (500) antes de salir; si el modelo propone un marcador que no existe, o una herramienta fuera de lista, **el teléfono lo rechaza** con la plantilla de respuesta inválida (el proxy ya lo contó como correcto: limitación aceptada y documentada).

## 4. Activación solo con la capacidad `asistente` y comprobación de la app personal

### A. Cómo se activa
1. `VariantePrueba.capacidades = listOf("asistente")` → `CapacidadesWeb.script(...)` añade `asistente:true` dentro del objeto congelado `finsanaCapacidades` (que ya declara `personalizacion:true`).
2. `frontend/src/api/capacidades.ts`: `CapacidadDeCuenta` pasa a incluir `'asistente'`.
3. `App.tsx`: `<Route path="asistente" element={tieneCapacidad('asistente') ? <Asistente /> : <Navigate to="/" replace />} />` y en `Mas.tsx` el enlace aparece solo con la capacidad.
4. En el lado nativo la **autoridad** son las rutas: solo existen en el router de `prueba` y están en `RUTAS_PERMITIDAS`. La interfaz oculta o muestra por comodidad, no por seguridad.

### B. Por qué la personal no puede usarla aunque el paquete web fuera el mismo
- Sin script de capacidades no hay `finsanaCapacidades`, así que `tieneCapacidad('asistente')` es falso.
- El router de la personal no tiene rutas `/asistente/*` (el código vive en `src/prueba`).
- La personal no tiene permiso `INTERNET` en el manifiesto.

### C. Controles medibles de no regresión (4.8; medido el 2026-12-02 sobre la base `d66283f` y `8afd355`: controles 1 y 2, en `debug` y `release`; del 3, la prueba añadida en `c8819e2`; del 4, `chatActivo.test.ts` 9 de 9, sin renderizar la ruta ni el enlace; del 5, el listado del paquete web; del 6, `testDebugUnitTest` da 101 pruebas en la base y en `8afd355` y la de `prueba` 379 sin recuento de la base, 0 fallos; detalle en §13)
1. **Permisos:** el conjunto de permisos del manifiesto fusionado de la personal (`debug` y `release`) es **idéntico antes y después**, y sigue sin `INTERNET`.
2. **Clases y paquete:** el APK personal después del cambio **no contiene clases del paquete `com.finsana.app.asistente`** (`src/prueba` no se compila en la personal), **ni archivos `Chat-*.js`, ni marcas del chat** en `assets/www`, y su lista de clases coincide con la de antes. El núcleo compartido aporta tres clases con «Asistente» en el nombre (`AsistenteGuiado`, `CuotasDelAsistente` y `ParametrosAsistente`), que ya estaban en la base publicada (`d66283f`) y se quedan.
3. **Rutas:** una prueba en `src/test` confirma que la lista de rutas del router de la personal no contiene `/asistente`.
4. **Frontend:** `vitest` confirma que sin `finsanaCapacidades`, o sin `personalizacion:true`, no hay ruta ni enlace del asistente.
5. **Paquete web:** con la opción A de D2 el APK personal **sí contendrá el código de la página** (inalcanzable); con la B no. Se mide listando los archivos del APK.
6. **Pruebas:** la suite de Android de la personal (`testDebugUnitTest`) y la de `prueba` pasan igual que antes. Hoy solo se ejecutó una clase de Android (33 de 33).
Herramientas para medir: `aapt2` se usó el 2026-12-02 (permisos y datos del manifiesto); `apkanalyzer` **no se comprobó** (al buscarlo después en el SDK no se encontró).

## 5. Criterios de aceptación medibles

- **Pruebas automáticas:** las 202 del proxy en Node y las 9 de `ProxyYTelefonoFechasTest` siguen pasando; cada fila de la tabla de §3.B y cada ruta de §3.A tiene al menos una prueba; mutaciones sobre el orquestador y el cliente: todas detectadas (se reporta el número).
- **Privacidad:** (a) en 30 preguntas con importes en los 5 formatos ningún cuerpo enviado al proxy contiene el importe real (prueba con transporte falso); (b) tras la prueba E2E, **0 coincidencias** de un marcador conocido en los registros del proyecto (ventana de 1 día del plan gratuito; se mide justo después); (c) cero registros del teléfono con texto de preguntas.
- **Extremo a extremo (4.7), todo con datos ficticios, 12 escenarios, todos deben dar el resultado esperado:** simular gasto con «dentro de N meses»; con «marzo de 2027»; «¿qué mes es dentro de 3 meses?»; fuera de lista (clima); importe con palabras (rechazo local, **sin llamada de red**); formato no reconocido; mes pasado; más de 24 meses; la consulta número 21 (modo local, **cero llamadas de red a partir de ahí**); 5 fallos provocados; sesión vencida; sin conexión.
- **Cuota y costo:** 20 consultas del día consumidas exactamente; gasto de Gemini de la prueba por debajo del límite que fije el usuario (D8); costo estimado por consulta comparado con los 0,184 USD por 1000 de §17.18 (no es criterio de aprobación, es un dato).
- **No regresión:** los seis controles de §4.C cumplidos.
- **Documentación:** cada resultado se anota en `docs/ESTADO.md` diferenciando lo que ejecutó Claude de lo que reportó el usuario.

### Qué NO se ha verificado al escribir este plan
- No se compiló ni ejecutó nada de Android ni de frontend en esta sesión (solo lectura).
- **[S]** Cómo obtiene el complemento el token de acceso vigente y cómo renueva la sesión (`SesionPrueba`/`ControladorDeSesion`): se leyó que existen, no su interfaz.
- **[S]** Si el proyecto alojado exige `apikey` o si `verify_jwt` rechaza los tokens de usuario (se mide en T3).
- **[S]** Si la conexión de la función alojada a la base funciona con `SUPABASE_DB_URL` y `postgres.js` sin `prepare:false`.
- **[S]** Que `FuentePosicionDeCuenta` pueda construirse solo con clases de `main` sin editarlas.
- **[S]** Que existan `aapt2` y `apkanalyzer` y que Node esté instalado (el frontend se valida con `vitest`).
- **[S]** Que un emulador o teléfono físico esté disponible y que el WebView soporte la consulta periódica sin problemas de energía.

## 6. Decisiones del usuario que faltan

- **D1.** Proyecto y cuenta de Supabase: cuenta nueva u organización aparte, región y quién crea el usuario de prueba con correo y contraseña (pendiente desde §17.21).
- **D2.** Paquete web: **A)** el código del chat viaja en el paquete único y se oculta por capacidad (simple; la personal lleva código inalcanzable), o **B)** el chat se construye como un trozo aparte que solo se entrega a `prueba` (la personal no lo incluye de verdad; cambia `compilar.ps1` y la construcción del frontend). Recomiendo B si «no la incluye» debe cumplirse literalmente.
- **D3.** Dispositivo para 4.7: emulador o teléfono físico; versión de Node instalada.
- **D4.** Tratar cuota agotada, mensaje rechazado y servicio caído como `200` con `aviso` (propuesto) o como errores HTTP del puente.
- **D5.** Textos nuevos o provisionales: sesión vencida, sin conexión, servicio no disponible y `CARACTERES_NO_PERMITIDOS`, que hoy **no tiene plantilla**; confirmar que el resto de textos de §13 sigue provisional para la prueba (decidido: sí).
- **D6.** ¿Reintento automático ante `503 PROVEEDOR_SATURADO`? (propuesto: no).
- **D7.** Diseño asíncrono del puente (propuesto en §3.A) frente a ampliar el tiempo de la petición del puente.
- **D8.** Límite de gasto de la clave de Gemini nueva y si se rota al terminar.
- **D9.** Dónde enlazar la pantalla en la interfaz (propuesto: página «Más») y el nombre en pantalla (hoy «Asistente» ya nombra a «Analizar mes»; propongo «Chat financiero» o similar).
- **D10.** Si se adelanta la primera pasada de 4.8 (no regresión) justo tras 4.3, como se propone.

## 7. Notas de implementación del bloque 4.3 (2026-12-01)

Leído en el código y comprobado con pruebas de JVM (nada se ejecutó en un teléfono ni contra el proxy alojado).

### Los hilos: el orquestador se parte en tres pasos
- **[L]** Todo acceso a SQLite exige estar en el único hilo de datos (`EjecutorDatos.exigirHilo`, la comprobación que usa `Almacen`). Las herramientas del asistente leen la base, y la llamada al proxy puede tardar decenas de segundos.
- Por eso `OrquestadorDeConsulta` quedó en tres pasos (`PasosDeConsulta`): `preparar` (hilo de datos: extrae importes; un mensaje rechazado se responde sin red), `consultarProxy` (hilo de red: **no toca la base**) y `completar` (hilo de datos: intérprete, herramientas y plantillas). `TareasDelAsistente` los reparte; `consultar(texto)` los ejecuta seguidos para las pruebas.
- Una consulta es una **tarea**: `POST /asistente/mensajes` responde `202` con un `tarea` (o `200` con la respuesta si el mensaje se rechaza en el teléfono) y la pantalla pregunta con `GET /asistente/mensajes/{tarea}`; `completar` corre en esa pregunta, nunca en la red.

### Tiempos de espera (a tener en cuenta en la pantalla, bloque 4.4)
- **[L]** `TransporteUrlConnection` usa 10 s de conexión más 15 s de lectura: una sola llamada puede tardar **unos 25 s** (no los 15 s que suponía el plan).
- **[L]** Ante un `401` el cliente renueva la sesión una vez y reintenta una vez: hasta **dos envíos más la renovación, del orden de 50 s** en el peor caso.
- El cliente no tiene un límite global por consulta; la pantalla debe esperar **más que ese peor caso** (propuesta: un tope de 60 s con aviso de «sigue consultando») y ofrecer el modo guiado mientras tanto. **[S]** No se midió ningún tiempo real.

### Limitación de la sesión en `prueba`
- **[L]** En `prueba` la sesión solo vive en memoria (`SoloEnMemoria`, `persistente = false`) y `SesionPrueba.accesoParaElServicio(renovar = true)` devuelve **el mismo token** en ese caso: no hay renovación real.
- Consecuencia: pasado el vencimiento del token de acceso (**[S]** en Supabase suele ser 1 h; no verificado en este proyecto) el chat responde «sesión vencida» y hay que cerrar sesión y volver a entrar. Se acepta como limitación de la variante de prueba; arreglarlo exigiría editar `SesionPrueba` en `src/cuentas`, que también compilan las variantes comerciales, y no se hizo.

### Otras reglas del 4.3
- Una sola consulta en la red por cuenta (`409 ASISTENTE_OCUPADO`); hasta 20 tareas por cuenta, caducan a los 10 minutos y se descartan al cerrar la cuenta; el identificador es un UUID aleatorio.
- Una respuesta del proxy que llega con la cuenta cerrada o con otra generación de sesión **se descarta sin ejecutar `completar`**; se comprueba al llegar y otra vez al consultar. Una tarea terminada solo conserva el resultado (se suelta la extracción con los importes reales).
- Rutas nuevas en esta etapa: `POST /asistente/mensajes` y `GET /asistente/mensajes/{tarea}` (el modo guiado del bloque 4.5 añadirá `GET /asistente/menu` y `POST /asistente/guiado`). Van en `ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE`, **aparte** de las 38 de `RUTAS_PERMITIDAS` (que siguen siendo exactamente las mismas, con las 6 denegadas): el control de `prueba` permite 40.
- `AvisosProvisionales` (sesión vencida, sin conexión, servicio no disponible y carácter no permitido) existe solo para que el cableado funcione; los textos se revisan y se fijan en el bloque 4.6.
- La zona de negocio del asistente es una constante duplicada (`America/Mazatlan`) porque `Composicion.ZONA` es privada.
- **No hay prueba de unidad de `VariantePrueba.complementos(...)`** (necesita un `Almacen` de Android): su cableado real queda para la prueba de extremo a extremo (4.7).

### Cuidado con las pruebas de mutación en PowerShell 5.1
Al preparar este bloque se descubrió que `Start-Process -PassThru` seguido de `WaitForExit(tiempo)` deja `ExitCode` vacío, y que un veredicto basado en `ExitCode -ne 0` marcaba «detectada» sin que ninguna prueba fallara. El veredicto correcto se toma del texto `BUILD SUCCESSFUL` / `BUILD FAILED`. Con ese método se **repitieron** las mutaciones del bloque 4.2 (13 de las 14 originales más 2 reescritas, todas detectadas) y se hicieron las del 4.3.

## 8. Notas de implementación del bloque 4.4 (2026-12-01): la pantalla del chat y la opción B

Medido con Node 26, Vitest 4.1.12 y Vite 6.4.5 en `finsana-tramo3` (`npm ci` hecho por el usuario; esbuild 0.25.12 funciona sin aprobar su postinstall).

### Corrección a lo dicho antes
- Se dijo que no se podían probar componentes sin `jsdom`. **No era del todo cierto:** las pruebas existentes renderizan en el servidor con `renderToStaticMarkup`. Por eso `Chat.tsx` se divide en `ChatVista` (sin estado ni red, probada así) y `Chat` (los hooks). Lo que **no** se prueba es el contenedor `Chat` (estado, sondeo en un WebView), solo su tipado.

### La opción B (D2)
- **Dos construcciones** del frontend. `npm run build` (la normal) y `npm run build:prueba` (`--mode prueba --outDir dist-prueba`). `CON_CHAT = import.meta.env.MODE === 'prueba'` (`util/chatActivo.ts`) se resuelve al construir y Rollup elimina el chat de la normal.
- **`compilar.ps1`:** tras copiar la construcción normal a `main/assets/www` **escanea** esa copia y **falla** si aparece alguna marca del chat (`/asistente/mensajes`, `Chat financiero`, `ASISTENTE_OCUPADO`). Si una tarea de Gradle nombra «Prueba», construye además `dist-prueba` y la copia a `app/src/prueba/assets/www` (ignorada por Git; Android la entrega solo al APK de prueba) y comprueba que **sí** lleve el chat. `-SinFrontend` no cambia.
- **Medido en los paquetes:** normal = 11 archivos, 0 marcas, sin `path:"chat"` ni trozo `Chat-*.js`, unos 50 bytes más que antes (el cableado de la puerta). Prueba = 13 archivos, con `Chat-*.js` y las marcas.
- **Medido en los APK (leyendo el zip, `aapt2` y bytes del dex):** la personal (`assembleDebug`) tiene `assets/www` de 11 archivos, 0 marcas, ninguna clase `com/finsana/app/asistente/` en los 12 dex y ningún permiso. La de prueba (`assemblePrueba`) tiene 15 archivos en `assets/www`, las marcas, esas clases (en 2 de 17 dex) y `INTERNET`. El `index.html` de la APK de prueba es **el de la superposición** y el de la personal el de `main`.
- **Cosa a saber:** la APK de prueba contiene **también** el JS de la construcción normal (`index-*.js`, `TendenciaDelMes-*.js`), que ya no usa: Android mezcla ambas carpetas y solo el mismo nombre se sobrescribe. No contiene nada del chat que no tenga ya la de prueba; solo pesa de más.
- **Cobertura del detector:** si alguien importara el chat siempre (mutación V27), el escaneo de `compilar.ps1` lo detecta (3 marcas en la base). Una ruta `chat` suelta (sin marcas de texto) la detecta una prueba estática de `App.tsx`.

### Archivos
- **Nuevos (`frontend/src`):** `util/chatActivo.ts` (la puerta; **lo único** del chat que importan `App.tsx` y `Mas.tsx`), `util/chat.ts`, `api/chat.ts`, `pages/Chat.tsx`, `pages/chat.css`, y 5 archivos de pruebas.
- **Editados:** `api/capacidades.ts` (tipo `'asistente'`), `App.tsx` (carga dinámica y ruta, solo con `CON_CHAT`), `pages/Mas.tsx` (enlace, solo con `CON_CHAT` y la capacidad), `api/capacidades.test.ts`, `frontend/package.json` (`build:prueba`), `.gitignore` (`dist-prueba/`), `android/.gitignore` (la copia de prueba) y `android/compilar.ps1`. **Nada en `android/app/src/main`.**
- Se usa `Chat`/`chat`/«Chat financiero» en pantalla y archivos para no chocar con `util/asistente.ts` («Analizar mes»); la capacidad y las rutas siguen llamándose `asistente`.

### Pruebas (medidas por mí)
- `tsc --noEmit`: sin errores. Vitest: **44 archivos y 785 pruebas, todas pasan** (antes 39 y 734).
- Mutaciones sobre lo nuevo: **27 de 27 detectadas** (la V3, un intervalo de sondeo distinto, sobrevivió al principio y se fijó con una aserción).
- Contrato leído del Kotlin: el límite de 500 caracteres de la pantalla coincide con `LONGITUD_MAXIMA_MENSAJE` del núcleo (una prueba lee el archivo). El `202` del `POST` pasa sin cambios por el puente (`ProcesadorPuente` y `transporte.ts` conservan el estado entre 200 y 599).

### No probado
- La pantalla en un WebView o teléfono real, el sondeo contra el puente real, ni la apariencia (tema claro y oscuro, tamaños de texto).
- El contenedor `Chat` (hooks y temporizadores): solo su tipado.
- Una prueba de extremo a extremo con el proxy alojado (bloque 4.7).
- **Pendiente para el 4.5:** el modo guiado. Los textos provisionales de aviso hablan de «usa el modo guiado», que **todavía no existe en la pantalla**.

### Un error mío de método que conviene no repetir
La lectura del código de salida con `%errorlevel%` dentro de `cmd /c "... & echo %errorlevel%"` se expande **antes** de ejecutar y da siempre 0 (con `tsc` fallando, imprimía 0). Se usa `&& echo 0 || echo 1`. Las conclusiones de la línea base (`tsc` sin errores y 734 pruebas) no dependían de ese número: salían del texto de la ejecución y de que `vite build` (que encadena `tsc` con `&&`) terminó.

## 9. Notas de implementación del bloque 4.5a (2026-12-01): el modo guiado en el teléfono (sin pantalla todavía)

Solo Kotlin en `src/prueba` y `src/testPrueba`; los formularios de la pantalla (4.5b) son el siguiente commit. Comprobado con pruebas de JVM; nada se ejecutó en un teléfono.

### Las dos rutas nuevas (bajo `/api/v1`)
- `GET /asistente/menu`: `{"opciones":[{"codigo":"SIMULAR_GASTO","titulo":"Simular un gasto"},{"codigo":"RESOLVER_FECHA","titulo":"Resolver una fecha"}]}`. Cualquier parámetro de consulta es `400 PARAMETRO_INVALIDO`.
- `POST /asistente/guiado`: `{"opcion":"SIMULAR_GASTO","importe":"5000.00","fecha":{...}}` o `{"opcion":"RESOLVER_FECHA","fecha":{...}}`, con `fecha` = `{"meses":N}` o `{"anio":A,"mes":M}`. Responde `200` con la misma forma que el chat (`modo` siempre `LOCAL`, `aviso` nulo, sin contadores).
- **`400 CUERPO_INVALIDO`** (con el campo en `detalles`, sin llegar a las herramientas ni cambiar nada): cuerpo ausente o con claves de más (también dentro de `fecha`); `opcion` ausente, nula, no textual, en minúsculas o desconocida; `importe` ausente al simular, presente al resolver, que no sea cadena, o que no cumpla `[0-9]{1,12}(\.[0-9]{1,2})?` y sea mayor que cero (fuera quedan negativos, cero, `+5`, `5,000`, `5k`, espacios, exponentes y más de 2 decimales); `fecha` ausente, vacía, con las dos formas mezcladas o incompleta; `meses` que no sea un entero de 0 a 9999; `anio` que no sea un entero de 1 a 9999; `mes` que no sea un entero de 1 a 12.
- **`200` con el texto del núcleo (no son errores de forma):** un mes pasado, más de 24 meses y «sin saldos declarados».

### Garantías (todas con prueba)
- Corre en el hilo de datos y **nunca** usa el transporte, el cliente del proxy, las tareas ni el hilo de red: funciona con la cuota agotada o sin conexión. Es de solo lectura (el repositorio de posición solo tiene `actual()`); solo las simulaciones leen la base. Una prueba lee el código fuente (sin comentarios) y exige que no mencione red, hilos, tareas ni almacenamiento.
- Las rutas nuevas van en `ControlRestrictivoPrueba.RUTAS_DEL_ASISTENTE` (ahora 4), **aparte** de las 38 de `RUTAS_PERMITIDAS`, que siguen siendo exactamente las mismas junto a las 6 denegadas. El control de `prueba` permite **42**. Ninguna ruta del asistente aparece en `ControlRestrictivoComercial`, `src/main`, `src/cuentas` ni `src/comercial*`.

### Pruebas (medidas por mí)
- Suite completa de `prueba` (`testPruebaUnitTest --offline`): **35 clases, 372 pruebas, 0 fallos** (antes 34 y 358). `compileComercialUnitTestKotlin` y `compileComercialDepuracionUnitTestKotlin` compilan.
- Entradas inválidas: **45 casos**, cada uno da `400` y deja intactos el transporte, el repositorio, el hilo de red y las tareas.
- Mutaciones (veredicto por el texto `BUILD SUCCESSFUL/FAILED`, con ruta absoluta del worktree): **18 de 18 detectadas**.

### No probado
- La pantalla del modo guiado (bloque 4.5b), un teléfono real y el sondeo real. Los textos provisionales de aviso del chat hablan de «usa el modo guiado»: **ya existe en el teléfono, pero la pantalla todavía no lo ofrece**.

## 10. Notas de implementación del bloque 4.5b (2026-12-01): el modo guiado en la pantalla

Solo frontend (`frontend/src`) y `android/compilar.ps1`; **nada en `android/app/src`**. Medido con Node 26 y Vitest 4.1.12; no se ejecutó en un WebView ni en un teléfono.

### Qué hay
- La pantalla «Chat financiero» tiene dos pestañas: **Preguntar** (con el servicio, como en el 4.4) y **Modo guiado** (un formulario que usa `GET /asistente/menu` y `POST /asistente/guiado`, sin red).
- El formulario: opciones del menú (las da el teléfono), importe (solo al simular), y la fecha como «dentro de N meses» o «un mes concreto» (mes y año). Las respuestas entran en la misma conversación.
- `util/chatGuiado.ts` (lógica pura, nueva), `api/chat.ts` (menú y modo guiado), `pages/Chat.tsx` (`GuiadoVista` y las pestañas), `pages/chat.css`. Todo cuelga de `pages/Chat.tsx`, que solo existe en la construcción de prueba.

### Las reglas del cliente son las del servidor (comprobado leyendo el Kotlin)
- El importe es una cadena decimal: la expresión `^[0-9]{1,12}(\.[0-9]{1,2})?$` **es idéntica** a `FORMA_DE_IMPORTE` de `GuiadoDelAsistente.kt` (una prueba extrae el literal del Kotlin y lo compara), y además debe ser mayor que cero. Sobre una colección de 39 importes, el cliente acepta exactamente lo que acepta una implementación independiente de la regla del servidor.
- Los límites de la fecha (meses 0 a 9999, año 1 a 9999, mes 1 a 12) también se leen del Kotlin y se comparan. El cliente recorta los espacios de los extremos antes de validar y envía el valor ya recortado.
- El importe viaja siempre como **cadena**; meses, año y mes, como enteros JSON. Una prueba fija el JSON exacto.

### Privacidad
- Ningún archivo del chat ni del modo guiado menciona `localStorage`, `sessionStorage`, `indexedDB` ni `document.cookie` (la misma comprobación del 4.4, ahora con 4 archivos), ni escribe en la consola (comprobación estática y, además, espías de `console` durante un error simulado).
- Los errores de validación son textos fijos que **no repiten lo escrito** (probado con importes y números de 5 o más cifras). Un error de la consulta devuelve solo el código del teléfono o `DESCONOCIDO`, nunca su mensaje.
- Una limitación a saber: la burbuja de la conversación sí muestra el importe que la persona pidió (por ejemplo «Simular un gasto de 5000.00 dentro de 4 meses»); vive solo en la memoria de la pantalla.

### Los textos «usa el modo guiado» llevan a algo real
- En Kotlin hay exactamente **6** menciones: sesión vencida, sin conexión y servicio no disponible (`AvisosProvisionales.kt`, 3) y cuota de consultas, cuota de fallos y respuesta inválida del modelo (`PlantillasDeRespuesta.kt`, 3). Una prueba cuenta esas menciones en los dos archivos y exige que coincidan con los 6 avisos que ofrecen el botón **«Usar el modo guiado»** (que cambia a la pestaña del modo guiado) y que el nombre en pantalla sea el mismo que el de los textos. Si alguien añade un texto que lo mencione, la prueba falla y obliga a revisarlo.
- Las respuestas normales y el mensaje rechazado no ofrecen el botón. El botón solo sale tras la última respuesta y en la pestaña «Preguntar».

### La opción B sigue intacta (medido)
- `compilar.ps1` busca ahora **5 marcas**: `/asistente/mensajes`, `/asistente/guiado`, `/asistente/menu`, `Chat financiero` y `ASISTENTE_OCUPADO`. La función real extraída del script detecta cada una por separado en una carpeta de prueba (1 hallazgo por marca) y no da ninguno en una carpeta limpia.
- Construcción normal: 11 archivos, **0** apariciones de marcas, sin `Chat-*.js`. Construcción de prueba: 13 archivos, **7** apariciones: en `Chat-*.js` (`/asistente/mensajes` ×2, `/asistente/guiado` ×1, `/asistente/menu` ×1, `Chat financiero` ×1, `ASISTENTE_OCUPADO` ×1) y en el `index` (`Chat financiero` ×1).
- APK personal (`assembleDebug`): `assets/www` de 11 archivos, **0** marcas, ninguna clase `com/finsana/app/asistente/` en los 12 dex y ningún permiso; salió **idéntico** al anterior (2,090,803 bytes: Gradle lo dio por actualizado porque el paquete base no cambió). APK de prueba (`assemblePrueba`): 15 archivos, 7 apariciones, clases del asistente en 2 de 17 dex y `INTERNET`.

### Pruebas (medidas por mí)
- `tsc --noEmit`: sin errores. Vitest: **45 archivos y 822 pruebas**, todas pasan (antes 44 y 785).
- Mutaciones sobre lo nuevo: **24 de 24 detectadas**, con ruta absoluta del worktree y guarda. La W8 (aceptar signo en los enteros) sobrevivía porque el rango ya frena los negativos, salvo `-0`; se añadió ese caso.

### No probado
- La pantalla en un WebView o teléfono real (apariencia, teclado, tema claro y oscuro).
- El contenedor `Chat` (estado, la carga del menú, los temporizadores): solo su tipado; la vista y la lógica sí están probadas.
- La integración con el puente real de extremo a extremo (bloque 4.7) y el proxy alojado.

## 11. Notas de implementación del bloque 4.6 (2026-12-01): textos de los avisos

Tocan `src/prueba` (el texto) y `src/testPrueba` (su prueba), más una prueba del frontend; **nada en `src/main`, `src/cuentas` ni `src/comercial*`**. Los textos siguen siendo **provisionales** para la prueba (decisión del usuario), pero ya están fijados por pruebas.

- Cambian los 4 textos de `AvisosProvisionales.kt` (los 3 de canal y el de caracteres). Los 3 textos de cuota y respuesta inválida viven en `PlantillasDeRespuesta.kt` (núcleo) y **no se tocaron** (D5: solo si el usuario lo decide).
- Regla de diseño: sesión, conexión y servicio remiten al modo guiado (una mención cada uno, que la pantalla convierte en el botón); caracteres no permitidos **no** lo menciona, porque lo que se corrige es el texto de la persona.
- `AvisosProvisionalesTest` (7 pruebas): cada texto exacto, una mención en los tres de canal y ninguna en el de caracteres, descargo exacto, sin supuestos, sin cifras.
- La prueba de «6 avisos» del frontend ahora cuenta solo textos (no comentarios del código) y comprueba **aviso por aviso** que la función de Kotlin menciona el modo guiado si y solo si el aviso ofrece el botón.

## 12. Notas del bloque 4.7 (2026-12-01): extremo a extremo con el proxy alojado

Proyecto de Supabase **desechable** en West US (North California), creado por la usuaria; usuarios ficticios A y B (`@example.com`); preguntas y saldos ficticios. Las contraseñas, el token del CLI y la clave de Gemini las manejó la usuaria; ninguna aparece en el repo, en el historial de Git ni en estos documentos. Lo marcado **(usuaria)** lo hizo o lo reportó ella; todo lo demás lo ejecuté yo y lo medí.

### Qué se hizo
- **(usuaria)** Crear el proyecto, aplicar la migración `cuota_asistente` en el editor SQL (las tres comprobaciones —tabla existente, seguridad por fila activa y forzada, sin permisos para `anon` ni `authenticated`— se vieron en sus capturas), fijar `GEMINI_API_KEY`, `GEMINI_MODELO` y `GEMINI_RAZONAMIENTO`, desplegar la función y desactivar «Confirm email» mientras se creaban A y B.
- Usuarios A y B por el registro público con la clave publicable; inicio de sesión; consultas autenticadas; casos negativos; cuota y aislamiento; APK de `prueba` en el emulador `Pixel_9`.

### Servicio alojado (HTTP, ejecutado por mí)
- **Autenticación:** sin cabecera, firma manipulada y JWT con `exp` pasada y firma falsa (simulado, no un token realmente caducado) → 401 de la plataforma (`verify_jwt`); solo `apikey`, Bearer vacío o Bearer = clave publicable → 401 `NO_AUTENTICADO` de la propia función (es la prueba de que arranca y recibe sus secretos).
- **Métodos:** GET, PUT, DELETE, PATCH y OPTIONS → 405 `METODO_NO_PERMITIDO`.
- **Cuerpos:** no JSON, `{}` y arreglo → 400 `CUERPO_INVALIDO`; clave extra → 400; pregunta no textual, vacía, con importe real, con llaves o con carácter de control → 422 con su motivo; pregunta de 501 caracteres → 422 `DEMASIADO_LARGA`; cuerpo de 4097 caracteres, de ~150 KB y de ~2 MB → 413. Ninguno gastó cuota.
- **Cuota:** A consumió exactamente 20 consultas (restantes 18 → 0, fallos 5/5) y la 21 recibió 429 `CUOTA_AGOTADA` motivo `CONSULTAS`; sigue rechazada aunque B consuma. **Aislamiento:** B empezó en 19 con A agotada. **Reinicio diario:** pasada la medianoche de Mazatlán, A (que estaba en 0) respondió la llamada 12 con 19 restantes.
- **Fallos:** con un nombre de modelo inexistente (cambio hecho por la usuaria), 5 llamadas de B → 502 `FALLO_DEL_PROVEEDOR` con estado del proveedor 404 (cuenta como fallo, no es un 429); la sexta → 429 `CUOTA_AGOTADA` motivo `FALLOS`.

### Emulador con el APK de `prueba` (ejecutado por mí; evidencia: árbol de accesibilidad, porque la ventana usa FLAG_SECURE y las capturas salen negras)
- **Hallazgo grave (corregido en `101f80a`):** la app se cerraba justo al abrir la cuenta, con `PatternSyntaxException` en `\{IMPORTE_\d{1,2}}` (`InterpreteDeLlamadaPropuesta.kt`): la JVM acepta una llave de cierre literal sin escapar, el motor de Android (ICU) no. Las pruebas JVM no podían verlo. Se escapó la llave y se añadió `RegexCompatiblesConAndroidTest` (busca llaves sin escapar en el núcleo y en la variante `prueba`; falló con el código anterior señalando solo esa línea; 5 mutaciones detectadas). **Limitación:** solo cubre llaves; otras diferencias entre ICU y la JVM no están cubiertas. Tras el arreglo B inicia sesión y la app sigue viva.
- **Escenarios en el dispositivo (todos con el resultado esperado):** chat normal; modo guiado con y sin red; sin conexión (aviso y botón «Usar el modo guiado»); sesión vencida (se revocaron las sesiones de B en el servidor; aviso y botón); consulta 21 con A agotada (aviso de cuota y botón, sin llamada a Gemini); 5 fallos (aviso «tuvo 5 fallos hoy y se pausó hasta mañana» y botón).
- **Con saldos declarados** (B, un activo líquido ficticio de 20,000.00): simular dentro de 2 meses (de 20,000.00 a 15,000.00 en febrero de 2027), «marzo de 2027» (con aviso de horizonte), «¿qué mes es dentro de 3 meses?» (hoy es 1 de diciembre de 2026), fuera de lista (clima), mes pasado, más de 24 meses. **Sin red:** importe con palabras y formato no reconocido se rechazan localmente (no apareció «sin conexión»).
- Las bases de A y B en el dispositivo son distintas (identificadores técnicos diferentes).

### Consumo y límites
- Llamadas reales a Gemini: 23 en la primera pasada y 7 con éxito más 5 fallidas (404, sin coste) en la segunda; la llamada 12 de esa pasada (contador 12 de 15) es una de las 7 con éxito. Coste **estimado** (no medido): unos 0,0055 USD en total (30 llamadas con éxito) con 0,184 USD por 1000 consultas (§17.18 de `asistente-chat.md`); la llamada 12 por sí sola, unos 0,0002 USD. Topes que me fijé: 40 y 15 llamadas.
- Cambios de configuración alojada durante las pruebas: todos de la usuaria (secretos, «Confirm email», nombre del modelo). El nombre del modelo se cambió a uno inexistente para provocar los fallos y la usuaria lo restauró a `gemini-3.5-flash-lite`: la huella que ella reporta (`37a58c167b3b`) coincide con el SHA-256 de ese nombre, que calculé yo en local, y el uso real **se verificó con la llamada 12**: con A, el 2026-12-02 a las 00:15:45 hora de Mazatlán (07:15:45 UTC), respondió 200 con `herramienta=simular_gasto`, `consultasRestantes=19` y `fallosRestantes=5`, en 2602 ms (medido por mí). Yo solo revoqué las sesiones de B (estado de un usuario de prueba, no configuración de Auth).
- AVD `Pixel_9`: `hw.ramSize` de 2048 a 3072 (autorizado por la usuaria; copia del `config.ini` fuera del repo). Con 2 GB el sistema cerraba la app por memoria y el teclado se atascaba; no es un fallo del producto.

### No verificado (queda abierto)
- **Registros de la función: solo se vio la invocación de la llamada 12; los registros de las pruebas de ayer no se pudieron ver.** Por CLI no pude leerlos (el token de la usuaria no tiene `analytics_logs_read`). Lo siguiente lo reporta la usuaria desde el panel (no lo ejecuté yo; no pegó filas). *Primer intento:* la consulta `from logs where source = 'function_edge_logs'` funcionó pero devolvió 0 filas; se ejecutó sin modificar el selector de rango (valor desconocido). *A las 00:19 hora de Mazatlán del 2026-12-02, tras la llamada 12 (00:15:45):* la consulta de `function_edge_logs` devolvió 1 fila (2026-12-02T07:15:49 UTC), que corresponde a esa llamada; la de `function_logs` devolvió 3 filas: `booted` (28 ms) a las 07:15:47, `{"evento":"ASISTENTE_OK"}` a las 07:15:49 y `shutdown` a las 07:17:02. La usuaria vio las tres líneas completas en pantalla y reporta que no contienen pregunta, saldos, token ni claves. **Alcance:** eso cubre una sola invocación. No se vieron registros de las pruebas de ayer y no se determinó si fue por el rango del panel o por la retención. En la vista Logs, con el selector en 24 horas y el filtro Edge Function, el panel no muestra registros de ayer (reportado por la usuaria). Por eso **no se afirma nada** sobre el contenido de los registros de esas pruebas: «los registros no contienen secretos ni datos personales» **no está demostrado** para ellas, ni a favor ni en contra. El único evento que la función escribe es `{"evento":"<código>"}` (`entorno.ts`); códigos posibles en `manejador.ts`.
- Un token realmente caducado; el teléfono real; el estado final de «Confirm email» (el inicio de sesión de A y B funcionó con la sesión nueva, pero eso no distingue si está activado); el gasto real en AI Studio. (Lo que se avanzó después está en §13.)

## 13. Registro del 2026-12-02: teléfono real, token caducado, APK `release` y pendientes

Fechas y horas de Mazatlán. Lo marcado **(usuaria)** lo hizo o lo reportó ella; lo demás lo ejecuté yo.

### Chat real en el teléfono (usuario A, app `prueba` con el proyecto de pruebas)
- **Medido:** APK de `prueba` (SHA-256 `02E51C79D1CBFB09…`, 558 entradas revisadas: del proyecto solo la URL y la clave publicable) instalado con `install -r --user 0` a las 12:45:05 en un teléfono plegable Samsung con Android 17; la app personal no cambió. Después `adb` dejó de ver el teléfono y **no se revisó** el proceso de la app `prueba` que estaba en marcha tras instalar.
- **(usuaria)** Prueba manual, sin capturas porque la app las bloquea; no la ejecuté ni la observé. En este orden: gasto de 5000 en 2 meses sin saldos (respondió bien); la misma con un activo líquido ficticio de 20,000 (de 20,000 a 15,000, con aviso de reserva no marcada y supuestos); 3000 en marzo de 2027 (bien); «hola» (texto de fuera de lista). Son 4 llamadas: el contador pasó de 19 a 15. En modo avión apareció «No hay conexión…» con la oferta del modo guiado, sin consumir consulta.
- **No probado en el teléfono:** el token caducado.

### Token realmente caducado (petición HTTP desde la PC)
- **Medido:** inicio de sesión de A a las 13:04:25 (200, `expires_in` 3600); el campo `exp` del token marcaba las 14:04:25. Una consulta a las **17:41:09**, 13 005 s después de caducar: **401**, `code` `UNAUTHORIZED_ASYMMETRIC_JWT`, `message` `Invalid JWT`.
- La consulta salió a las 17:41, unas 3 h 37 min después de caducar el token, no a las 14:07 como estaba previsto. **No se comprobó la causa del retraso.**
- El 401 `UNAUTHORIZED_ASYMMETRIC_JWT` / `Invalid JWT` **no dice por sí mismo que fue por caducidad**. Lo sabemos por el campo `exp`.
- **El caso de token caducado sigue sin probarse en el teléfono**: no se sabe qué muestra la app ni si renueva la sesión en ese caso.

### 429 de Gemini (leído en el código; no ejecutado contra un 429 real)
- La función responde 503 `PROVEEDOR_SATURADO` y devuelve la consulta sin sumar fallo (`manejador.ts`, `servicio.ts`); el teléfono lo clasifica como `ServicioNoDisponible` (`ClienteDelProxyHttp.kt`) y muestra el aviso genérico de servicio no disponible con «Usar el modo guiado». No dice que sea un límite ni cuándo se restablece.
- **Mejora pendiente antes de publicar:** el aviso debe decir que se alcanzó un límite de uso y que se vuelva a intentar más tarde.

### Gasto y riesgo del nivel gratuito
- **(usuaria)** En AI Studio no hay cuenta de facturación: nivel gratuito, 0 USD. *Usage* muestra 499 solicitudes en total (incluye días anteriores); no hay valor anterior, así que no se conoce la diferencia.
- **Riesgo pendiente:** el nivel gratuito de Gemini permite a Google usar lo enviado para mejorar sus productos (según la usuaria y mi conocimiento general; **no verifiqué los términos vigentes**). Antes de usar datos reales: clave de pago con tope de gasto.

### APK `release` y la diferencia de ~122 KB (medido; copias exportadas con `git archive`)
- **122 KB:** una compilación limpia de `8afd355` da 2,090,803 bytes en `debug` (la cifra antigua). Frente al APK incremental del árbol de trabajo (2,213,150), las 69 entradas tienen contenido idéntico por SHA-256; los 122,347 bytes son huecos del contenedor ZIP que dejó el empaquetado incremental.
- **Tamaños, base `d66283f` → `8afd355`:** `release` 1,500,606 → 1,500,542 bytes; `debug` 2,090,695 → 2,090,803. Ningún permiso en los cuatro APK. Listas de clases idénticas (`release` 2441, `debug` 2651). 0 clases del paquete `com.finsana.app.asistente`, 0 `Chat-*.js` y 0 marcas del chat. Entre los dos `release` solo cambian `classes.dex` y el paquete web.
- El `release` no es depurable, está firmado con la clave de depuración y no usa minificación. En el emulador se instaló sobre el `debug`, arrancó sin caídas y sin chat ni personalización; después se reinstaló el `debug`.

### Controles 3, 4 y 6 de §4.C (medido)
- **3:** `RutasPersonalSinAsistenteTest` (4 pruebas, commit `c8819e2`) arma la lista de rutas con las mismas funciones que `Servicios.kt`, **no construyendo `Servicios`**. Con ella: `testDebugUnitTest` 105, `testPruebaUnitTest` 383, `testComercialUnitTest` 433 y `testComercialDepuracionUnitTest` 430 pruebas, 0 fallos, 4 de 4 de la nueva en cada una. Tres mutaciones sembradas en una copia exportada se detectaron. Además, no aparece la cadena `/asistente` en el código ni en el paquete web de los APK personales `debug` y `release`.
- **4:** `chatActivo.test.ts`, 9 de 9: comprueba la puerta con distintos modos y capacidades, y el texto de `App.tsx` y `Mas.tsx`. No renderiza la ruta ni el enlace.
- **6:** `testDebugUnitTest`, 101 pruebas y 0 fallos tanto en `d66283f` como en `8afd355`. La suite de `prueba` de la base no se ejecutó.

### Llamadas a Gemini de esta fase
Tope de 10; 5 comprometidas (4 del teléfono y 1 reservada para la consulta del token caducado, que fue rechazada con 401; deduzco que no llegó a Gemini, sin comprobarlo en los paneles).

### Limpieza pendiente (cierre 4.9; aplazada por decisión de la usuaria, no se ha borrado nada)
- **En las consolas:** tokens de Supabase, clave de Gemini, topes, proyecto de pruebas y usuarios A y B.
- **En la PC:** `android/local.properties` del árbol de trabajo, el archivo privado `usuarios-e2e.txt` (fuera del repo), variables de PowerShell y `%TEMP%\fs-ab` (copias exportadas del código, `node_modules` y `local.properties` sin claves).
- **En el teléfono:** la app `prueba` (la desinstala la usuaria).

## 14. Aviso propio ante el límite de uso del proveedor (2026-12-02, commit `7ad57f3`)

Sustituye a la «mejora pendiente» del aviso del 429 anotada en §13.

### Qué cambió
- Cuando el proxy responde `503 PROVEEDOR_SATURADO`, la variante `prueba` muestra: «El asistente en línea alcanzó un límite de uso. / Vuelve a intentarlo más tarde. Mientras tanto, el modo guiado sigue disponible.», sin hora de restablecimiento. El tipo de aviso sigue siendo `SERVICIO_NO_DISPONIBLE`, con el botón «Usar el modo guiado».
- El único código de producto que cambia está en `src/prueba`; lo demás son pruebas. No se tocó ni se desplegó el servicio alojado.
- **Leído en el código del repositorio:** el proxy emite `PROVEEDOR_SATURADO` solo cuando Gemini responde 429 (`gemini.ts`, `manejador.ts`).

### Pruebas (medidas por mí)
- `testPruebaUnitTest` 384 pruebas y `testDebugUnitTest` 105, 0 fallos; Vitest 823 de 823; `npm run typecheck` sin errores.
- Cuatro mutaciones en una copia exportada, todas detectadas: volver al texto genérico, usar el nuevo para todos los fallos, cambiar el texto y quitarle la mención del modo guiado.
- En `chatGuiado.test.ts`, la comprobación entre menciones de «modo guiado» y avisos con botón **admite ahora exactamente un texto compartido**; la pareja (`servicioNoDisponible` y `limiteDeUso`) la fija la tabla de la propia prueba.

### Límites
- **No se probó contra un 429 real ni en el teléfono.**
- **Un 429 de la plataforma de Supabase seguirá mostrando el aviso genérico**, y ahora hay una prueba que lo fija (`OrquestadorDeConsultaTest`, caso `HTTP_429`).
- **No se comprobó que la función desplegada sea idéntica al código.**
- **No se ejecutaron las variantes comerciales.**

### Limpieza de consolas
**La limpieza de consolas depende de la prueba del token caducado en el teléfono** (que necesita el proyecto de pruebas activo) **o de que la usuaria decida saltársela.** A la lista de §13 se suma la copia de las mutaciones, `%TEMP%\fs-ab\mut429`.
