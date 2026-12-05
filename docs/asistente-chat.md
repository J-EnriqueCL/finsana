# Asistente de chat: decisiones registradas (Etapa 0)

Estado: **decisiones del usuario incorporadas, pendiente de su revisión final**. Solo registra decisiones. No hay código ni
cambios de comportamiento, y nada de esto está implementado ni probado. Se redactó a partir del plan aprobado por etapas el
2026-11-29; el usuario revisó el borrador y fijó treinta y una decisiones (§10). Lo que sigue sin decidir va en §9.

## 1. Alcance y límites

- Dos variantes de FinSana:
  - **Universitaria**: chat con IA mediante un proxy propio. Primero Gemini; Claude después.
  - **Local**: sin envío de datos al exterior. **Asistente guiado** (menús y plantillas), no modelo local.
- La app personal **no cambia de comportamiento**. Los datos financieros siguen en el teléfono.
- La exportación y la lectura siguen libres, sin derecho, red ni Google. El derecho solo gobierna **crear análisis nuevos**.
- La comercial de release sigue sin ser depurable ni llevar autopruebas. El alcance D sigue pospuesto.
- No se inventan recomendaciones que el motor no genera. No se agregan notificaciones del sistema.
- **La primera versión solo lee y simula.** No crea, edita ni borra movimientos, deudas, saldos ni periodos, y no cierra meses.
- Desarrollo y pruebas con **datos ficticios**.

## 2. Principio: el modelo no calcula

El modelo de lenguaje no hace aritmética ni consulta datos por su cuenta. Interpreta la pregunta y redacta la respuesta. Toda cifra
sale de código determinista del núcleo, el mismo que usa la app. Si una cifra no se puede calcular, se informa como no calculable
con su motivo (nunca 0). Es la regla ya vigente para los indicadores (`NoCalculable`).

## 3. Flujo (decisión del usuario: la redacción es local)

1. **Extraer** (única llamada al modelo): el modelo recibe la pregunta del usuario y devuelve datos estructurados (qué herramienta,
   qué parámetros). No recibe ninguna cifra de los datos financieros del usuario.
2. **Ejecutar en el teléfono**: las herramientas locales calculan con los datos del usuario. Esos datos y los resultados **no salen
   del teléfono**.
3. **Redactar con plantillas locales**: la respuesta se arma en el teléfono con plantillas fijas, educativas y generales, nunca
   asesoría personalizada (regla del proyecto). **La segunda llamada al modelo ya no existe**: el modelo no recibe cifras del usuario,
   ni siquiera los resultados de las herramientas.

Consecuencias que se aceptan: la redacción es menos flexible que la de un modelo; y las mismas plantillas sirven al **asistente
guiado** de la variante local y al modo de respaldo cuando se agota la cuota (§5), de modo que se escriben una sola vez.

**Cifras que el usuario teclea (decisión del usuario):** antes de enviar la pregunta al proxy, el **teléfono extrae los importes** y
los sustituye por **marcadores** («¿puedo gastar {IMPORTE_1} dentro de 2 meses?»). El modelo recibe la pregunta con marcadores,
nunca la cifra real, y devuelve los parámetros referidos a esos marcadores. El teléfono vuelve a sustituir el marcador por el
importe original antes de llamar a la herramienta. Se tratan como importes las cantidades de dinero; los números de fecha
(«2 meses», «el día 15») no se enmascaran porque no son cifras financieras.

Reglas de esta extracción:
- **Formatos reconocidos (decisión del usuario):** `5000`, `5,000`, `$5000`, `$5,000` y `5k`. Ningún otro formato se reconoce como
  importe.
- **Importes escritos con palabras no se convierten en cifra** («cinco mil»), pero **se detectan para rechazar la pregunta**
  (decisión del usuario): no se envía al proxy y el asistente guiado local pide que el importe se escriba en cifras.
- **Formatos fuera de la lista** (`5 000`, `5.000`, `5000.50`, `$5k`, `5K`, `1.5k`, `5mil`…) **se rechazan igual que las
  palabras**, sin enviarlos (decisión del usuario). Los números de fecha («2 meses», «el 15») no son importes y pasan.
- Nunca se envía «por si acaso».
- La extracción es determinista y local, con importes en `BigDecimal`; la prueba de exposición (§6) cubre que ningún importe llega
  al texto enviado.
- Se construye **en la Etapa 1, junto con las herramientas** (decisión del usuario), como pieza distinta de las tres de §4.

## 4. Herramientas de solo lectura y simulación (núcleo)

En `nucleo/src/main/kotlin/com/finsana/finanzas/domain/` (Kotlin puro, sin Spring ni JPA, sin dependencias nuevas):

| Archivo | Función |
|---|---|
| `ResolutorDeFechas.kt` | Convierte expresiones de fecha («el mes pasado», «dentro de 2 meses») en meses de calendario, con la fecha de negocio de hoy (`Clock` inyectable, zona configurable). |
| `SimuladorDeGasto.kt` | Simula el efecto de un gasto hipotético, sin guardar nada. |
| `HerramientasDeLectura.kt` | Fachada con la lista cerrada de herramientas que el modelo puede pedir. |

Además, en la Etapa 1: **`ExtractorDeImportes.kt`** (§3), en el mismo paquete del núcleo. Ubicación y nombre propuestos por este
documento, no fijados por el usuario (§9). Extrae los importes de los formatos de §3, devuelve la pregunta con marcadores y la
tabla marcador→importe, y rechaza lo que no pueda enmascarar.

**Lista cerrada de la primera versión (decisión del usuario): solo el simulador de gasto y el resolutor de fechas.** No hay
herramientas que lean indicadores, saldos, deudas, movimientos ni análisis. Agregar otra exige aprobación y actualizar este
documento y la prueba de exposición.

**Cambio posterior (2026-12-04, aprobado):** se añadió una tercera herramienta, `viabilidad_gasto`, que sí lee el historial (§18).

Reglas:
- **«2 meses» son meses de calendario contados desde la fecha de negocio de hoy**, no 60 días.
- **Mes futuro**: la simulación responde con el **efecto del gasto sobre lo líquido**. No proyecta ingresos futuros, ni cierra, ni
  analiza meses que no han terminado (el análisis sigue siendo solo de meses cerrados).
- **Supuestos**: toda simulación declara sus supuestos. Si el horizonte pasa de **2 meses**, el aviso es fuerte. El **horizonte máximo
  es 24 meses**; más allá se rechaza.
- Un análisis nuevo no se crea desde el chat en la primera versión.
- Una herramienta que no encuentra datos suficientes lo dice; no rellena con ceros.
- Sin compras a crédito ni transferencias entre cuentas propias (limitación vigente del modelo).

## 5. Proxy y seguridad

- Proxy en una **Edge Function de Supabase**, detrás de una interfaz `ProveedorDeModelo`, con Gemini primero y Claude después, para
  cambiar de proveedor sin tocar la app.
- La **clave del proveedor vive solo en los secretos del servidor**. Nunca en el repositorio, en la app ni en los archivos de
  configuración. Esto aplica también a los registros y a los informes.
- El proxy exige **sesión** y aplica una **cuota de 20 consultas por día** por usuario (decisión del usuario). El **día** es el día
  calendario de **`America/Mazatlan`** (la zona de negocio del proyecto), de 00:00 a 24:00 hora de esa zona; el contador se
  reinicia a medianoche de esa zona, no en UTC.
- **Al agotar la cuota**, el asistente **sigue funcionando en modo local** (el asistente guiado, sin llamar al proxy). No se bloquea
  ni se cobra.
- **Retención: el proxy no guarda conversaciones ni registros** de su contenido. El **contador de cuota se guarda sin contenido:
  solo usuario y día** (más el número de consultas de ese día). Ningún texto de preguntas ni respuestas.
- **La Edge Function no registra cuerpos de peticiones** (decisión del usuario). Se comprobará con una **prueba que envíe un marcador
  conocido y verifique que no aparece en los registros** (etapa del proxy). Este documento no afirma que la plataforma ya lo cumpla.
- **Las llamadas fallidas no gastan la cuota de 20, pero tienen una cuota separada de 5 fallos por día** (decisión del usuario;
  mismo día de `America/Mazatlan`). **Llamada fallida** = error del proveedor, tiempo agotado o respuesta inválida. Al agotar los
  5 fallos, el asistente sigue en modo local, igual que al agotar las 20 consultas. Esto cierra el riesgo de forzar fallos sin
  límite. Una pregunta rechazada en el teléfono (§3) ni siquiera llega al proxy, así que no cuenta en ninguna.
- El contador de fallos se guarda igual que el de consultas: solo usuario, día y número, sin contenido.
- **Tamaño máximo del mensaje: 500 caracteres.** Se valida en el teléfono y de nuevo en el proxy (el proxy no confía en el cliente).
- **Preguntas fuera de lista**: el asistente guiado responde que **solo puede ayudar con lo que está en la lista** (simulador de
  gasto y resolución de fechas), sin improvisar.
- No se modifican Android, firmas, credenciales ni identificadores de aplicación para esto, y no se crea el proyecto Supabase de
  producción: esa fase sigue pausada.
- No se agregan dependencias sin justificarlo y preguntar.

## 6. Pruebas previstas

- Las pruebas del dominio viven en `backend/src/test/kotlin/com/finsana/finanzas/domain/` (el núcleo no tiene carpeta de pruebas):
  `ResolutorDeFechasTest.kt`, `SimuladorDeGastoTest.kt`, `HerramientasDeLecturaTest.kt`.
- **Prueba de exposición**: recorre los tipos de entrada y salida de `HerramientasDeLectura`, **incluidos los tipos anidados**, y
  falla si alguno permite una operación de escritura o expone algo fuera de la lista cerrada.
- `ExtractorDeImportesTest.kt`: los cinco formatos, marcadores en varias posiciones, varios importes en una pregunta, números de
  fecha que no se enmascaran, importes con palabras rechazados, mensaje de 500 y 501 caracteres, y que ningún importe quede en el
  texto de salida.
- Fechas con `Clock` fijo; casos de borde: fin de mes, año bisiesto, cambio de año, mes futuro, horizonte de 24 y 25 meses.
- No se afirma nada como validado sin haberlo ejecutado; se anotará en `docs/ESTADO.md` lo comprobado y lo reportado por el usuario.

## 7. Etapas

| Etapa | Contenido | Estado |
|---|---|---|
| 0 | Este documento | Decisiones incorporadas, **pendiente de su revisión final** |
| 1 | Núcleo: las tres piezas de §4, el extractor de importes y sus pruebas | **Autorizada (2026-11-29)**; ver el estado real en `docs/ESTADO.md` cuando se anote |
| 2 | Núcleo: plantillas de respuesta, asistente guiado e intérprete de la propuesta del modelo, y sus pruebas | Código y pruebas escritos (§12); **textos provisionales sin aprobar** (§13); sin commit |
| 3a | Proxy en `servicio-asistente/`: solo código y pruebas (Edge Function, cuotas, adaptador de Gemini), sin cuentas, sin Docker, sin desplegar | Código y pruebas escritos (§14); sin commit |
| 3b | Despliegue y prueba real contra Gemini y Supabase (instalar Deno y el CLI, fijar secretos, elegir modelo y proyecto, verificar registros de la plataforma) | **No autorizada**; requiere claves y su aprobación expresa |
| 4 en adelante | Integración en la app (cliente del proxy, pantalla del chat, sabor universitario, que hoy no existe) y variante local | Sin plan detallado ni autorización |

No se avanza de etapa sin aprobación. Cada etapa compila y pasa pruebas antes de seguir. Sin commit ni push hasta que se autorice.

## 8. Lo que este documento no cambia

Motor difuso, FCL, niveles, umbrales, textos de recomendaciones, `VersionModelo`, migraciones (esquema v6), derecho de compra,
backend y el comportamiento de la app personal.

## 9. Pendientes por decidir

- ~~Ubicación y nombre del extractor~~ **Cerrado (2026-11-29):** `ExtractorDeImportes.kt` en
  `nucleo/src/main/kotlin/com/finsana/finanzas/domain/`, con sus pruebas en `backend/src/test/kotlin/com/finsana/finanzas/domain/`.
  Ya está escrito, probado y comprometido (commit `2d037d7`).
- **Textos de avisos, descargo y plantillas**: escritos como provisionales en la Etapa 2 (§13); **pendientes de su aprobación**.
- **Texto exacto de «fuera de lista» e «importe no reconocido»**: escritos como provisionales (§13); pendientes de aprobación.
- Evaluación del riesgo de inyección de instrucciones desde el texto del usuario hacia las herramientas: el intérprete (§12), el prompt y la
  normalización del proxy (§14) tratan la propuesta del modelo como no confiable, pero el riesgo **no se da por cerrado** hasta probarlo con un modelo
  real en la 3b.
- ~~Dónde se guardan los contadores de cuota y fallos~~ **Resuelto en código (3a):** tabla `cuota_asistente` (identificador ofuscado, día, dos contadores),
  día de `America/Mazatlan`, limpieza de contadores de más de 7 días al abrir un día nuevo. Falta aplicarla en un proyecto real (3b).
- **Método para verificar que la Edge Function no registra cuerpos:** la prueba del marcador conocido existe a nivel de código (§14), pero **no demuestra**
  nada sobre la plataforma de Supabase; eso exige ejecutar la función de verdad (3b: `supabase start` con Docker, o una función desplegada).
- **Supabase, plan gratuito (verificado por el usuario en la página oficial de precios el 2026-11-29; Claude no repitió la comprobación):** los proyectos gratuitos se
  pausan tras una semana sin actividad, hay 2 proyectos activos como máximo y se guarda 1 día de registros. Consecuencias: un servicio real no debe vivir en un proyecto
  gratuito que se pause; y la verificación de registros de la 3b solo podría mirar el último día.
- **Gemini:** gratuito solo con datos ficticios; de pago para uso real (el plan gratuito puede usar lo enviado para mejorar productos de Google). El modelo
  concreto no está fijado: se elige uno económico en la 3b con la tabla vigente.
- **Telemetría del CLI de Supabase (aviso del usuario, 2026-11-29):** en la v3.4.0 la exclusión de telemetría **puede no cubrir todas las rutas**. Evidencia de Claude (2026-11-30, §17): con `DO_NOT_TRACK=1` el CLI igualmente creó `telemetry.json` con `"enabled": true` y un identificador de dispositivo; no se sabe si habría enviado eventos (el proxy muerto lo habría bloqueado). **Se revisa antes de iniciar sesión** (`supabase login`): hasta entonces no se
  usa ningún comando del CLI que use la red. Hoy solo se ejecutó `supabase --version`, con `DO_NOT_TRACK=1`, el proxy apuntando a un puerto muerto y la carpeta de usuario redirigida a `.herramientas/`.
- **Dónde guarda el CLI de Supabase su sesión y cómo evitar usar `~/.supabase` del usuario en el tramo 3 (documentación oficial, 2026-11-29):** según la [referencia de `supabase login`](https://supabase.com/docs/reference/cli/supabase-login), el token de acceso se guarda en el
  **almacén nativo de credenciales (el llavero del sistema operativo)** y, si no está disponible, en un archivo de texto `<SUPABASE_HOME o ~/.supabase>/access-token`; la contraseña de la base también se guarda en el almacén nativo si existe. El CLI **acepta un token por la variable de entorno
  `SUPABASE_ACCESS_TOKEN`** (la documentación dice que con ella se puede omitir `login` en los demás comandos) y existe una variable **`SUPABASE_HOME`** que cambia la carpeta de configuración. Un resumen de la guía de tokens dice que la variable tiene prioridad sobre un token guardado y que los tokens creados en el
  panel con alcance limitado empiezan por `sbp_fc`; esa guía no se pudo abrir (redirección), así que **no comprobado**: la prioridad de la variable sobre un token guardado y el prefijo `sbp_fc` de los tokens de alcance limitado.
  Consecuencias para el tramo 3 (propuesta, pendiente de visto bueno): no ejecutar `supabase login` ni `supabase link` (guardarían token o contraseña en el llavero, que es **por usuario de Windows, no por carpeta**, y por tanto `SUPABASE_HOME` no lo aislaría; esto último es deducción mía, no está en la documentación);
  usar un token **de alcance limitado creado por el usuario en el panel** en `SUPABASE_ACCESS_TOKEN`, puesto solo en la sesión de terminal que ejecute el comando, con `SUPABASE_HOME` apuntando a `servicio-asistente/.herramientas/`. Claude no verificó cuánto alcance puede limitarse ni qué comandos exigen el token.
- **Proyecto de Supabase para el chat y sabor universitario:** sin decidir (Etapa 4).
- **Proyecto de Supabase para la 3b-3 (propuesta de Claude, pendiente de confirmar):** un proyecto **nuevo, exclusivo y desechable** (p. ej. `finsana-asistente-pruebas`), creado por el usuario, sin datos reales. Razones: (1) aislamiento: no se
  mezclan usuarios, tablas ni registros con el proyecto técnico de las variantes `prueba` y `comercialDepuracion` ni con `servicio-derechos`; (2) la verificación de registros queda limpia, porque el único tráfico del último día
  es el de la prueba; (3) se borra entero al terminar sin tocar nada más (el borrado de un proyecto no es reversible, pero solo contiene datos ficticios); (4) no hace falta aplicar la migración ni un `drop table` en un proyecto que ya se usa.
  Contras: ocupa uno de los 2 cupos activos del plan gratuito (hay que saber cuántos proyectos tiene ya), y se pausa tras una semana sin actividad. **No** se usaría el proyecto de producción de la variante comercial, que además no existe.

## 10. Decisiones del usuario sobre el borrador (2026-11-29)

1. **Privacidad**: la segunda llamada no recibe cifras del usuario; la redacción se hace con plantillas locales.
2. **Cuota**: límite diario de 20 consultas.
3. **Al agotar la cuota**: el asistente sigue en modo local.
4. **Retención**: no guardar conversaciones ni registros del proxy.
5. **Variante local**: asistente guiado, no modelo local.
6. **Herramientas**: solo el simulador y el resolutor de fechas en la primera versión.
7. **Cifra tecleada**: extraer los importes en el teléfono y enviar al modelo la pregunta con marcadores, no la cifra real.
8. **Definición de «día»** de la cuota: `America/Mazatlan`.
9. **Extractor de importes**: se construye en la Etapa 1, junto con las herramientas.
10. **Formatos reconocidos**: `5000`, `5,000`, `$5000`, `$5,000` y `5k`.
11. **Importes con palabras**: no se convierten en cifra; se detectan para rechazar la pregunta, y el asistente guiado pide escribir el importe en cifras.
12. **Llamadas fallidas**: no gastan la cuota de 20; tienen una cuota separada de 5 fallos por día.
13. **Contador de cuota**: se guarda sin contenido, solo usuario y día.
14. **Edge Function**: no registra cuerpos de peticiones.
15. **Tamaño máximo del mensaje**: 500 caracteres.
16. **Preguntas fuera de lista**: el asistente guiado responde que solo puede ayudar con lo que está en la lista.
17. **Formatos fuera de la lista**: se rechazan igual que las palabras, sin enviarlos.
18. **Llamada fallida**: error del proveedor, tiempo agotado o respuesta inválida.
19. **Edge Function**: se comprobará con una prueba que envíe un marcador conocido y verifique que no aparece en los registros.
20. **Etapa 1 autorizada**; no se avanza a la Etapa 2 sin su orden.
21. **Etapa 3a** (proxy, solo código y pruebas): carpeta separada `servicio-asistente/`; sin cuentas, proyectos ni claves; sin Docker; sin desplegar.
22. **Gemini**: gratuito solo con datos ficticios; de pago para uso real.
23. **Modelo**: no se fija; se elige uno económico en la 3b con la tabla vigente.
24. **Rechazo extra en el proxy**: sí, pero sin rechazar años como 2027.
25. **Tiempo límite de 10 s**, salida corta y razonamiento limitado.
26. **Sin tope por minuto** por ahora (solo la cuota diaria).
27. **Etapa 3b en tres tramos**, con alto y visto bueno del usuario entre cada uno: 3b-1 local con un Gemini falso (sin servicios externos); 3b-2 local con Gemini real; 3b-3 desplegada y verificación de registros.
28. **Supabase para la 3b-3:** un proyecto **sin datos reales** del usuario (propuesta de Claude en §9).
29. **Modelo de Gemini:** se elige justo antes de las llamadas reales (3b-2), con la tabla de precios vigente.
30. **URL base de Gemini configurable**, solo desde configuración (`GEMINI_URL_BASE`), con la oficial por defecto.
31. **Claves:** el usuario ejecuta `supabase login` y `supabase secrets set` en su terminal; Claude le da el comando con un **marcador** en lugar de la clave; Claude nunca pide la clave ni la escribe en ningún archivo.

## 11. Estado de la Etapa 1 (2026-11-29): código y pruebas escritos, sin commit

Lo que **comprobó Claude** ejecutándolo en esta máquina (JDK 25, Gradle 9.8.2):

- **Código nuevo en el núcleo** (`nucleo/src/main/kotlin/com/finsana/finanzas/domain/`): `ResolutorDeFechas.kt`, `SimuladorDeGasto.kt`,
  `ExtractorDeImportes.kt` y `HerramientasDeLectura.kt`. Kotlin puro, sin dependencias nuevas, sin tocar ningún archivo existente.
- **Pruebas nuevas** (`backend/src/test/kotlin/com/finsana/finanzas/domain/`): `ResolutorDeFechasTest` (10), `SimuladorDeGastoTest` (9),
  `HerramientasDeLecturaTest` (10, con la prueba de exposición) y `ExtractorDeImportesTest` (21 con las reforzadas): **50 de 50 pasan**.
- **Suite completa del backend**: 539 pruebas, 0 fallos, 0 errores y **245 omitidas porque Docker no estaba en marcha** (las pruebas
  de integración y de API usan Testcontainers). Esas 245 **no se ejecutaron** en esta corrida; no se afirma nada sobre ellas.
- **Mutaciones**: se aplicaron 11 al código (zona horaria, horizonte, aviso fuerte, reserva, mayúsculas en `5K`, longitud, palabras,
  fechas, lectura anticipada de saldos y cada llave por separado) y **las pruebas detectaron las 11**. Un primer intento con un
  detector defectuoso daba resultados falsos y se descartó; los resultados válidos son los de la segunda corrida con el detector exacto.
  La llave `{` quedó sin cubrir en la primera pasada (la mutación inicial era débil) y se reforzó la prueba.

Decisiones de implementación que **no estaban en el plan** y conviene que revise:

- Una cifra suelta como `3` es el formato `5000` (cifra sin separadores): **se enmascara como importe**, no se rechaza. «Tengo 3
  tarjetas» sale como «tengo {IMPORTE_1} tarjetas». No sale ninguna cifra; la herramienta rechazaría después lo que no tenga sentido.
- Los números de fecha que no se enmascaran son: «N meses/días/semanas/años» (1 o 2 dígitos), «el N» y «día N» (1 o 2 dígitos),
  «mes de 20NN» y `20NN-MM`. Un `el 20` escrito como importe se toma por fecha y no se enmascara (límite documentado en el código).
- Números en palabras de «dos» a «noventa» pasan solo si les sigue una unidad de tiempo («dos meses»); «mil», «cien», «ciento»,
  centenas y «millón» se rechazan siempre. «Un/una/uno» no se tratan como importe.
- Los marcadores repiten por aparición: dos veces `5000` dan `{IMPORTE_1}` y `{IMPORTE_2}`.
- Texto con `{` o `}` se rechaza (`MARCADOR_EN_TEXTO`) para que nadie falsifique un marcador.
- El mes en curso (0 meses) se acepta en simulación; meses anteriores se rechazan.

Lo que **no** se hizo ni se comprobó: no hay integración con la app, el proxy, la cuota ni las plantillas (Etapa 2 en adelante); las
pruebas de integración con Docker no corrieron; el núcleo no se compiló para Android ni se ejecutó en un dispositivo.

## 12. Estado de la Etapa 2 (2026-11-29): código y pruebas escritos, sin commit

Alcance aprobado: solo el núcleo y el backend de pruebas; sin tocar código existente, Android, proxy ni sabores. Decisiones del usuario:
la propuesta del modelo llega como tipo simple (herramienta y mapa de parámetros en texto; el JSON lo analiza otra capa); idioma español
de México con pesos como `$5,000.00`; respuestas de 3 a 5 líneas más el descargo, con los supuestos en lista aparte.

Código nuevo en `nucleo/src/main/kotlin/com/finsana/finanzas/domain/` (Kotlin puro, sin dependencias nuevas):
- `PlantillasDeRespuesta.kt`: `TextoDeRespuesta`, `FormatoMexicano` (pesos y fechas deterministas, independientes de la región del
  sistema) y las plantillas.
- `AsistenteGuiado.kt`: menú de dos opciones, `responder(solicitud)` (único camino de respuesta), avisos fijos, y `CuotasDelAsistente`
  (20 consultas y 5 fallos por día, solo como números para los textos; **las aplica el proxy, que aún no existe**).
- `InterpreteDeLlamadaPropuesta.kt`: valida la propuesta del modelo como entrada no confiable. Acepta `simular_gasto`, `resolver_fecha` y
  `fuera_de_lista`; el importe debe ser un marcador `{IMPORTE_n}` que exista en la extracción de esa consulta (el importe real sale de
  la extracción local); parámetros exactos, solo dígitos ASCII, longitudes acotadas.

Pruebas nuevas en `backend/src/test/kotlin/com/finsana/finanzas/domain/`: `PlantillasDeRespuestaTest` (23), `AsistenteGuiadoTest` (11) e
`InterpreteDeLlamadaPropuestaTest` (15): **49 de 49 pasan** (los 2 casos de límite de la reserva se añadieron tras la revisión del usuario).

Lo que **comprobó Claude** ejecutándolo (JDK 25, Gradle 9.8.2):
- Suite completa del backend sin Docker: 586 pruebas, 0 fallos, 0 errores y **245 omitidas** (integración con Testcontainers; Docker no
  estaba en marcha y no se inició). Las 341 ejecutadas pasan. Con las dos etapas: 97 pruebas nuevas.
- Mutaciones: **20 aplicadas, 19 detectadas** por las pruebas y **1 sobrevive** (`MAX_PARAMETROS`, ver abajo). Varias corridas del
  script salieron «indeterminadas» por el ruido del daemon de Kotlin («Daemon compilation failed», sin relación con las pruebas) y se
  repitieron hasta obtener un resultado; las repeticiones están descritas aquí, no ocultas.
- Compilación de las cinco variantes de Android (`assembleDebug`, `assemblePrueba`, `assembleComercialDepuracion`,
  `assembleComercial`, `assembleRelease`): `BUILD SUCCESSFUL`. El JAR del núcleo contiene las 8 clases nuevas de esta etapa, con
  bytecode Java 17.

Hallazgos que conviene conocer:
- **Mutación que sobrevive (I8):** el tope de 6 parámetros del intérprete es redundante, porque cualquier propuesta con más de 3
  parámetros ya es inválida por las reglas de claves exactas. Se dejó como defensa barata; no es un hueco de comportamiento.
- **El JAR de salida del núcleo se dañó una vez** (`nucleo/build/libs/*.jar`, `ArrayIndexOutOfBoundsException` al leerlo Gradle desde el
  backend) tras compilar Android. Se borró ese artefacto de `build/` (ignorado por Git) y Gradle lo regeneró sin más. No se determinó
  la causa; no afecta al código fuente.

Lo que **no** se hizo ni se comprobó: no hay integración con la app, el proxy, la cuota ni el modelo; las 245 pruebas de integración no
corrieron; nada se ejecutó en un dispositivo; los textos no tienen revisión del usuario.

## 13. Textos provisionales de la Etapa 2 (pendientes de aprobación)

Todos terminan con el descargo: «Información educativa y general; no es asesoría financiera personalizada.» Los ejemplos usan líquidos de
$10,000.00, reserva de $7,200.00, y hoy el 29 de noviembre de 2026.

**Simulación** (3 líneas; con aviso, 4; supuestos aparte):
1. «Si gastas $3,000.00 en diciembre de 2026, tus activos líquidos pasarían de $10,000.00 a $7,000.00.» (este mes: «este mes (noviembre de 2026)»)
2. Una de cinco: «Seguirías por encima de tu reserva de emergencia ($7,200.00).» · «Quedarías por debajo de tu reserva de emergencia ($7,200.00): usarías $200.00 de ella.» · «Eso es más de lo que tienes hoy en activos líquidos: te faltarían $2,000.00.» · «Quedarías justo en el nivel de tu reserva de emergencia ($7,200.00).» (saldo exactamente igual a la reserva) · «No tienes una reserva de emergencia marcada; te quedarían $8,000.00 líquidos.»
3. «Es una simulación con los saldos de hoy: no es un análisis ni una recomendación.»
4. Solo después de 2 meses: «Aviso: ese mes queda a 3 meses de hoy; tus saldos de entonces pueden ser muy distintos de los actuales, así que toma la cifra solo como referencia.»
- Supuestos: «Se parte de los activos líquidos declarados hoy.» · «No se suman ingresos, gastos ni pagos de deuda entre hoy y ese mes.» · «El gasto se paga completo, en un solo pago.»

**Fecha** (3 líneas): «Hoy es 29 de noviembre de 2026.» · «El mes que preguntas es enero de 2027, a 2 meses de calendario de hoy.» (0: «es este mes: …»; 1: «a 1 mes de calendario») · «Los meses se cuentan por calendario, no por 30 días.»

**Rechazos de la herramienta:** «El importe debe ser mayor que cero.» · «Aún no hay saldos declarados en la app, así que no puedo simular.» + «Captura tus activos líquidos y vuelve a intentarlo.» · «Esa fecha no es válida.» · «Solo puedo simular de este mes en adelante.» · «Solo puedo simular hasta 24 meses a partir de hoy.» · «No pude resolver la fecha.» (sin motivo)

**Fuera de lista:** «Solo puedo ayudarte con lo que está en la lista:» + «• Simular el efecto de un gasto sobre tus activos líquidos.» + «• Resolver una fecha, por ejemplo qué mes es dentro de 2 meses.»

**Mensaje rechazado:** vacío: «Escribe tu pregunta para que pueda ayudarte.» · largo: «Tu mensaje es demasiado largo: el máximo es de 500 caracteres.» + «Acórtalo e inténtalo de nuevo.» · importe con palabras o formato no reconocido: «Escribe el importe en cifras, en uno de estos formatos: 5000, 5,000, $5000, $5,000 o 5k.» + «Por ejemplo: «¿Puedo gastar $5,000 dentro de 2 meses?».» · llaves: «Tu mensaje tiene llaves ({ o }) que no puedo procesar.» + «Quítalas e inténtalo de nuevo.»

**Cuota agotada:** consultas: «Ya usaste las 20 consultas de hoy con el asistente en línea.» · fallos: «El asistente en línea tuvo 5 fallos hoy y se pausó hasta mañana.» · ambas, además: «Puedes seguir con el modo guiado, sin límite.» + «El límite se reinicia a la medianoche, hora de Mazatlán.»

**Respuesta inválida del modelo:** «No pude entender bien tu pregunta.» + «Puedes usar el modo guiado para simular un gasto o resolver una fecha.»

**Menú:** «Simular un gasto» · «Resolver una fecha».

Las pruebas `PlantillasDeRespuestaTest` fijan estos textos letra por letra: cambiar uno obliga a cambiar su prueba.

**Revisión del usuario (2026-11-29):** textos revisados con tres cambios, ya aplicados: «se pausó hasta mañana» (antes «lo pausamos hasta
mañana»); «Esa fecha no es válida.» (antes «Ese mes no existe.»); y una prueba del saldo exactamente igual a la reserva. Se aceptan
`fuera_de_lista` y la mutación I8 que sobrevive.

**Caso «igual a la reserva» (resuelto):** con líquidos de $10,000.00, reserva de $7,200.00 y un gasto de $2,800.00 el saldo queda en $7,200.00 y la
plantilla da «Quedarías justo en el nivel de tu reserva de emergencia ($7,200.00).» (cambio pedido por el usuario; antes decía «Seguirías por
encima…», que era impreciso). El simulador sigue usando «menor que» para `tocaReserva`. Un centavo menos da «usarías $0.01 de ella» y un centavo
más da «Seguirías por encima…»; ambos casos están en las pruebas.

**Estado de aprobación:** los textos de esta sección están **revisados, pero sin aprobación final** del usuario.

## 14. Estado de la Etapa 3a (2026-11-29): código y pruebas escritos, sin commit

Alcance aprobado: carpeta separada `servicio-asistente/`, solo código y pruebas; **sin cuentas, proyectos ni claves, sin Docker y sin desplegar**. No se tocó ningún archivo existente
fuera de este documento. Se ejecutó únicamente con Node y PGlite (PostgreSQL en memoria).

Contenido de `servicio-asistente/` (TypeScript «borrable» sin dependencias de ejecución, mismo patrón que `servicio-derechos/`):
- `supabase/functions/_compartido/`: `identificador.ts` (etiqueta `finsana-asistente-v1`), `dia.ts` (día de `America/Mazatlan`), `pregunta.ts` (validación y rechazo de importes),
  `propuesta.ts` (normalización de la propuesta del modelo), `proveedor.ts` (interfaz `ProveedorDeModelo` y `ErrorDeProveedor`), `prompt.ts` (instrucciones y esquema de salida),
  `gemini.ts` (adaptador con `fetch` y clave inyectados), `cuotas.ts`, `servicio.ts` (flujo), `repositorio-sql.ts` (reserva atómica), `manejador.ts` (HTTP con `Request`/`Response`),
  `entorno.ts` y `sesion-supabase.ts` (cableado de Deno), más `asistente/index.ts` (adaptador fino).
- `supabase/migrations/20261129000000_cuota_asistente.sql` y `supabase/config.toml` (`verify_jwt = true`), `package.json`, `package-lock.json`, `.gitignore` y `README.md`.
- `pruebas/`: 10 archivos.

Lo que **comprobó Claude** ejecutándolo:
- **107 pruebas, 107 pasan, 0 omitidas** (`node --test pruebas/`, sin red, sin Supabase, sin Gemini, sin Docker). Incluyen la migración sobre PostgreSQL real en memoria, 20 consultas contra 40 intercaladas,
  el reinicio de cuota a la medianoche de Mazatlán, las pruebas de privacidad y un contrato que lee el Kotlin del núcleo (cuotas, herramientas, parámetros, longitudes y formato del marcador).
- **Mutaciones: 39 aplicadas, las 39 detectadas.** En la primera pasada sobrevivieron 3 (M14, M32, M36): eran huecos de las pruebas (una clave de más que ordena después de `parametros`; un JSON válido con
  motivo de fin distinto de `STOP`; una prueba que usaba la misma constante que la mutación). Se reforzaron las pruebas y se repitieron esas tres. Todos los archivos se restauraron y se verificó por hash.
- Una prueba estática falló una vez por un detector demasiado estricto (la palabra «pregunta» dentro de un código fijo de registro); se eliminó esa línea redundante.
- Dependencia: solo `@electric-sql/pglite` 0.3.14 como dependencia de desarrollo, la **misma versión fijada que `servicio-derechos`**, instalada con `npm ci` desde una copia de su `package-lock.json`.

Reglas del proxy que conviene revisar (son decisiones de diseño mías dentro de lo aprobado):
- **Rechazo extra de importes** (decisión 4 del usuario): se rechazan `$`, cualquier cifra de 3 o más dígitos salvo años `20xx`, `5k` y los importes con palabras. Un año `20xx` escrito como importe no se detecta.
  **Corrección (2026-11-29):** una versión anterior de este párrafo decía que «dentro de 100 días» se rechaza. Es impreciso: en el camino normal el **teléfono** ya enmascara el `100`
  como importe (`dentro de {IMPORTE_1} días`), el proxy lo acepta (los marcadores se permiten) y se lo pasa al modelo, que debe responder `fuera_de_lista` porque el asistente no maneja días
  (con un modelo real no se probó, y un modelo podría malinterpretar el marcador como importe). El proxy solo rechazaría «100 días» si le llegara **sin enmascarar** (un cliente que
  se salte al teléfono); ese rechazo es un 422 `PREGUNTA_INVALIDA` para el que **todavía no hay texto de usuario definido** (Etapa 4).
- **Orden**: la pregunta se valida antes de tocar las cuotas (una pregunta inválida no gasta nada); luego se reserva la consulta de forma atómica y, si falla, se devuelve y se cuenta un fallo (tope 5).
- **Prompt**: `prompt.ts` es texto **provisional**, pendiente de su revisión. Trata la pregunta como dato, no como instrucción.
- **Sin valores por omisión** para el modelo ni para el control de razonamiento: sin `GEMINI_MODELO` y `GEMINI_RAZONAMIENTO` la función no arranca. El control de razonamiento depende de la familia del modelo
  (`thinkingBudget` o `thinkingLevel`), y la petición combinada (esquema de salida + razonamiento) **no se ha probado contra la API real**.

Lo que **no** se hizo ni se comprobó:
- Nada se ejecutó contra Gemini ni contra Supabase; `index.ts` y `sesion-supabase.ts` no se ejecutaron (necesitan Deno y Supabase; ni Deno ni el CLI están instalados).
- **No se demostró que la plataforma de Supabase no registre cuerpos de peticiones**: la prueba del marcador solo demuestra que nuestro código no lo escribe.
- PGlite atiende una consulta a la vez: no prueba bloqueos de filas con varias conexiones de PostgreSQL.
- Los precios de Gemini no se verificaron en páginas oficiales. El dato de los proyectos gratuitos de Supabase (pausa tras una semana, 2 proyectos activos, 1 día de registros) lo verificó el
  usuario en la página oficial de precios el 2026-11-29; Claude no lo repitió.
- No hay cliente en la app (Etapa 4), ni sabor universitario, ni proyecto de Supabase elegido.

**Actualización (2026-11-29, commit aparte):** se añadió una regla al prompt (`prompt.ts`): si un marcador `{IMPORTE_n}` aparece donde no hay un gasto, por ejemplo junto a «días» o «meses»
(«dentro de {IMPORTE_1} días»), el modelo debe responder `fuera_de_lista`. Es la mitigación del caso «dentro de 100 días» (§14, corrección). Una prueba en `gemini.test.ts` fija el texto de la regla y su
posición; al quitar la regla esa prueba falla (comprobado). Ahora son **108 pruebas, 108 pasan**. El prompt sigue siendo texto provisional y **no se ha probado con un modelo real**: que el modelo
obedezca la regla solo se sabe en la 3b.

## 15. Estado de la Etapa 3b, tramo 1 (2026-11-29): parte sin instalaciones hecha; el resto espera permiso

Tramo 1 aprobado: **sin servicios externos**. Lo que se pudo hacer **sin instalar nada ni iniciar Docker** está hecho y probado; lo que necesita Deno, el CLI de Supabase y Docker **no se ha hecho** y se detuvo para pedir permiso.

Hecho (todo en `servicio-asistente/`, sin commit):
- **URL base configurable** (`gemini.ts`, `entorno.ts`): `GEMINI_URL_BASE` (opcional), con la oficial por defecto. **Protección añadida por Claude (no pedida):** solo se acepta la oficial o un host local
  (`localhost`, `127.0.0.1`, `host.docker.internal`), sin credenciales ni parámetros en la URL; así una configuración equivocada no puede mandar la clave ni las preguntas a un servidor ajeno. Los errores no repiten la URL.
- **Gemini falso** (`herramientas-locales/gemini-falso.ts`): servidor local que valida la cabecera de una clave **falsa**, devuelve propuestas fijas y simula fallos con palabras clave (`FALLAHTTP`, `FALLALIMITE`, `BASURA`,
  `BLOQUEADA`, `CORTADA`, `LENTO`, `PROPUESTAMALA`). No escribe el contenido de las preguntas; solo cuenta llamadas. No forma parte de la función y no se despliega.
- **Pruebas nuevas:** URL base (en `gemini.test.ts`), `entorno.test.ts` (el cableado de Deno con un `Deno.env` falso) e `integracion-local.test.ts`: manejador HTTP + cuotas sobre PostgreSQL en memoria + `fetch` real contra el Gemini falso en 127.0.0.1
  (camino feliz, cada tipo de fallo, tiempo agotado, 5 fallos, 20 consultas, 30 peticiones simultáneas, dos cuentas, pregunta con importe, y que la base solo guarda contadores).

Comprobado por Claude: **135 pruebas, 135 pasan, 0 omitidas**; **9 mutaciones** sobre la URL base y el entorno, **las 9 detectadas** (una no se aplicó a la primera por un error de escape de mi script y se repitió con la cadena literal); archivos restaurados por hash;
el Gemini falso arranca como programa y responde (solo local, clave falsa, puerto 54411).

**No hecho (necesita permiso):** instalar Deno y el CLI de Supabase; iniciar Docker (el usuario pidió que no lo inicie Claude); `supabase start`; ejecutar la función con Deno; probar la validación real de sesión y las cuotas con varias conexiones reales de PostgreSQL;
el script de extremo a extremo contra Supabase local (su forma depende de las claves y URL que muestre el CLI, así que se escribirá con el CLI instalado). Nada se ejecutó contra Supabase ni contra Gemini real.

## 16. Herramientas portables instaladas (2026-11-29): Deno y CLI de Supabase

Aprobado por el usuario: binarios **portables** dentro de `servicio-asistente/.herramientas/` (carpeta ignorada por Git), descargados solo de las páginas oficiales de cada proyecto, con el SHA-256 verificado **antes** de extraer, sin tocar el sistema ni el PATH global y sin usar la red salvo la descarga.

| Herramienta | Versión | Estabilidad | Descarga | SHA-256 (calculado = publicado por el proyecto) |
|---|---|---|---|---|
| Deno | v2.9.8 (2026-10-21) | Estable; es la última | `github.com/denoland/deno/releases/download/v2.9.8/deno-x86_64-pc-windows-msvc.zip` | `CBA84B26E0DF5AE7F74FC66B86A95B866872A86292EBD84FA1E959927EDD93BF` |
| CLI de Supabase | v3.4.0 (2026-11-24) | Estable (`prerelease=False`, es la `latest` de GitHub); lo posterior son solo `v3.5.0-beta.*` y `v4.0.0-next.*` | `github.com/supabase/cli/releases/download/v3.4.0/supabase_3.4.0_windows_amd64.zip` | `9F5DFF7FD4AA42F88846E16C57BC4987EFF6F04F47D07B1DC39B2F868B59AA7E` |

Comprobado por Claude: las dos sumas coinciden con las publicadas (y con las que calcula GitHub); `deno --version` imprime `deno 2.9.8 (stable…)` y `supabase --version` imprime `3.4.0`; el PATH global no cambió; no apareció ninguna carpeta nueva fuera del proyecto (la única carpeta nueva está dentro de `servicio-asistente/`, ver el hallazgo siguiente); `~/.supabase` (ya existía de un uso anterior del CLI) **no cambió**; las herramientas no escribieron nada en `deno-cache` ni en `home-supabase`.

Hallazgos que conviene conocer:
- **`supabase --version` intenta usar la red.** Creó `servicio-asistente/supabase/.temp/cli-latest` (0 bytes), el archivo donde el CLI guarda la «última versión disponible»: consultó la red (comprobación de actualización) incluso con `--version`, y el proxy muerto la bloqueó (por eso quedó vacío). Se añadió `supabase/.temp/` al `.gitignore` de `servicio-asistente/`. Consecuencia para la regla «nada que use la red»: **cualquier comando del CLI puede intentarlo**, así que conviene mantener el proxy muerto o el cortafuegos hasta decidir lo contrario. (`servicio-derechos/supabase/.temp/` sigue sin ignorarse; es una propuesta pendiente.)
- `deno.exe` tiene firma de Windows válida (Deno Land Inc.). `supabase.exe` **no está firmado** y los metadatos del propio ejecutable dicen versión `1.4.4`, aunque `--version` imprime `3.4.0`. La suma coincide con la que publica el proyecto en su `checksums.txt`, pero el
  proyecto no ofrece firma del ejecutable; la procedencia descansa en esa suma y en el repositorio oficial. La instrucción de descargar el zip a mano en Windows la vi solo en guías de terceros, no en la documentación oficial (que recomienda Scoop).
- `~/.supabase` ya existe en esta PC (de un uso anterior del CLI). **No se leyó ni se tocó.** Puede contener estado de sesión; antes de `supabase login` hay que decidir dónde vive el estado de sesión del CLI portable (carpeta de usuario real o una redirigida).
- Para los dos `--version` se usó `DO_NOT_TRACK=1`, `DENO_NO_UPDATE_CHECK=1`, un proxy a un puerto muerto (así cualquier intento de red falla) y `USERPROFILE` redirigido a `.herramientas/home-supabase`. El proxy muerto no demuestra que la herramienta no *intente* usar la red.

Sin hacer todavía: `supabase login`, `supabase start`, ejecutar la función con Deno, iniciar Docker. Siguiente paso del tramo 1 (con el visto bueno del usuario): que el usuario encienda Docker Desktop, y entonces repetir también la suite completa de Kotlin.

## 17. Tramo 1 con Docker (2026-11-29): pendiente; Docker Desktop no estaba en ejecución

- **Commit de las herramientas portables:** `9e2c75c` (3 archivos).
- **Suite de Kotlin con Docker: NO se repitió.** El usuario indicó que Docker Desktop estaba encendido, pero al comprobarlo (dos veces) no había ningún proceso de Docker, la tubería `dockerDesktopLinuxEngine` no existía y la distribución WSL `docker-desktop` figuraba *Stopped*. Claude no inició Docker (instrucción del usuario).
  Pendiente: repetir la suite completa del backend (588 pruebas, 245 omitidas por Testcontainers) y contar cuántas de esas 245 pasan; la suite de pruebas JVM de Android no depende de Docker y no se repitió.
- **Imágenes que descargaría `supabase start` (v3.4.0; leído del Dockerfile oficial del CLI `apps/cli/src/shared/services/Dockerfile`, solo lectura; ninguna descargada):** nombres de Docker Hub: `supabase/postgres:17.12.0.002`, `library/kong:2.8.1`, `supabase/gotrue:v2.198.0`, `supabase/edge-runtime:v1.79.5`,
  `postgrest/postgrest:v16.6`, `supabase/realtime:v2.177.1`, `supabase/storage-api:v1.98.8`, `darthsim/imgproxy:v3.26.0`, `axllent/mailpit:v1.31.3`, `supabase/postgres-meta:v1.0.0`, `supabase/studio:2026.11.23-sha-4a73166`, `supabase/logflare:1.50.15`, `timberio/vector:0.58.0-alpine`, `supabase/supavisor:2.10.1`.
  Mínimo propuesto para el tramo 1: **postgres, kong, gotrue y edge-runtime** (y, opcionalmente, logflare y vector si se quieren los registros locales). Sin verificar: el registro real del que tira el CLI (el archivo usa nombres de Docker Hub; versiones anteriores usaban un espejo en `public.ecr.aws/supabase`), los tamaños (no se consultaron los registros) y
  que la exclusión de servicios (`-x`) deje un arranque funcional. Además `servicio-asistente/supabase/config.toml` es mínimo (solo `[functions.asistente]`); `supabase start` probablemente necesite un `project_id` y otros valores: se verá con el CLI.
- **Esperando el visto bueno del usuario** para abrir la red (descarga de imágenes) y para que encienda Docker Desktop.

**Tamaños de las imágenes mínimas (2026-11-29; consulta de metadatos a Docker Hub, sin descargar; tamaño COMPRIMIDO de `linux/amd64`, que es lo que se bajaría):**

| Imagen | Tamaño comprimido | Última actualización en Docker Hub |
|---|---|---|
| `supabase/postgres:17.12.0.002` | 318,3 MB | 2026-11-19 |
| `library/kong:2.8.1` | 47,1 MB | 2022-10-26 |
| `supabase/gotrue:v2.198.0` | 29,2 MB | 2026-11-16 |
| `supabase/edge-runtime:v1.79.5` | 375,0 MB | 2026-11-24 |
| **Total** | **769,5 MB** | |

El espacio en disco de Docker Desktop será mayor que el comprimido (no se midió). Los tamaños son de Docker Hub; no se sabe si el CLI usa otro registro. Aprobado por el usuario (2026-11-29): abrir la red **solo** para descargar de Docker Hub estas cuatro imágenes, excluyendo el resto con `-x`; sin `--yes`, sin `supabase login`, sin `link` y sin nada con su cuenta.
Si `supabase start` falla por `config.toml` o por los servicios excluidos, Claude se detiene y lo explica; si falta `project_id` u otro valor, propone el cambio mínimo y espera el visto bueno. Docker Desktop lo enciende el usuario (avisa con «Engine running»); Claude no lo inicia.

### 17.1 Revisión de `config.toml` y estado de Docker (2026-11-30)

- **Docker, tercera comprobación: sigue sin verse.** El usuario avisó «Engine running», pero desde el entorno de Claude (sesión 1, mismo usuario) no hay procesos de Docker, no existen las tuberías `dockerDesktopLinuxEngine` ni `docker_engine`, el servicio `vmcompute` está detenido y la distribución WSL `docker-desktop` figura *Stopped*.
  **La suite del backend no se repitió** y no se sabe cuántas de las 245 omitidas pasan. Claude no inició Docker.
- **`supabase init` en v3.4.0 genera `supabase/config.jsonc` (JSON con comentarios), no `config.toml`.** La ayuda de `--force` dice que escribe un `config.jsonc` nuevo y elimina cualquier `config.json` o `config.toml`; la referencia de `supabase login` dice que si existen un TOML y un JSON, el JSON tiene prioridad.
  Se deduce que el TOML sigue siendo aceptado como formato antiguo, pero **no está comprobado** que v3.4.0 lo lea igual. En la plantilla oficial `project_id` va arriba («por omisión, el nombre de la carpeta de trabajo al ejecutar `init`») y `db.major_version` es **17**.
- **La prueba con `supabase status` no discrimina:** las tres variantes (el `config.toml` actual, con `project_id` y vacío) dieron el mismo error de conexión a Docker, de modo que no demuestra que `project_id` sea obligatorio ni que el TOML actual funcione. Solo `supabase start` lo diría (y eso abre la red).
- **Trampa para el siguiente paso:** al redirigir `USERPROFILE`, el CLI dejó de ver el contexto de Docker del usuario (`desktop-linux`) y buscó la tubería por omisión `docker_engine`. Para el `supabase start` real **no se debe redirigir `USERPROFILE`** (solo `SUPABASE_HOME`, que sí está documentada); si no, el CLI no encontraría Docker Desktop.
- **Telemetría:** con `DO_NOT_TRACK=1` el CLI creó `home-supabase/telemetry.json` con `"enabled": true`. Falta decidir si se ejecuta `supabase telemetry disable` (comando local que cambiaría ese archivo, dentro de la carpeta aislada) antes de abrir la red. No se ejecutó.
- **`-x` válidos en v3.4.0:** `gotrue, realtime, storage-api, imgproxy, kong, mailpit, postgrest, postgres-meta, studio, edge-runtime, logflare, vector, supavisor`. Para dejar solo postgres, kong, gotrue y edge-runtime: `-x realtime,storage-api,imgproxy,mailpit,postgrest,postgres-meta,studio,logflare,vector,supavisor` (postgres no es excluible).
- **Cambio mínimo propuesto (NO aplicado, espera visto bueno)** en `servicio-asistente/supabase/config.toml`, al principio del archivo:
  ```toml
  project_id = "servicio-asistente"

  [db]
  major_version = 17
  ```
  Razón: `project_id` es obligatorio en el formato anterior del CLI (a mi entender, sin verificar para v3.4.0) y distingue los contenedores; y `db.major_version = 17` fija la imagen **aprobada** (`supabase/postgres:17.12.0.002`) en lugar de depender de un valor por omisión que podría ser otro
  (por ejemplo la 15, que usaría una imagen distinta de la aprobada). El resto de la plantilla (puertos 54321 y 54322, etc.) se acepta por omisión.
- **Otra descarga de red que `supabase start` no cubre:** la función importa `npm:postgres@3` y `npm:@supabase/supabase-js@2`; al servirla con `supabase functions serve` el contenedor de edge-runtime las descargará del registro de npm. Eso es **red adicional, no aprobada**: se pedirá aparte.
- **La migración `20261129000000_cuota_asistente.sql`** se aplicaría sola a la base local al arrancar (las migraciones están habilitadas por omisión en la plantilla).

### 17.2 Aprobaciones aplicadas y estado (2026-11-30)

- **`config.toml` cambiado (aprobado por el usuario):** se añadió al principio `project_id = "servicio-asistente"` y `[db] major_version = 17`; el resto del archivo no cambió. Las 135 pruebas siguen pasando. **No comprobado** que v3.4.0 acepte este TOML tal cual: solo `supabase start` lo dirá.
- **Telemetría desactivada solo en la carpeta aislada (aprobado):** `supabase telemetry disable` respondió «Telemetry is disabled.» y `telemetry.json` (en `.herramientas/home-supabase/`) quedó con `"enabled": false`. `~/.supabase` del usuario no cambió. Una ejecución posterior (`--version`) no volvió a modificar ese archivo.
  Sigue **sin saberse** si queda alguna ruta de telemetría que no dependa de ese ajuste (aviso del usuario, §9); se revisa antes de iniciar sesión.
- **Arranque real: solo `SUPABASE_HOME`, sin redirigir `USERPROFILE` (aprobado):** comprobado con una carpeta señuelo como `USERPROFILE`: con `SUPABASE_HOME` apuntando a `.herramientas/home-supabase`, el CLI **no escribió nada** en el `USERPROFILE` señuelo. Así el CLI sigue viendo el contexto de Docker del usuario sin tocar su `~/.supabase`.
- **No aprobado todavía:** la descarga de paquetes npm de la función (`npm:postgres@3`, `npm:@supabase/supabase-js@2`). Se pedirá aparte, con paquetes y versiones exactas, cuando `supabase start` funcione.
- **Docker:** pendiente. El usuario ejecutará `docker version` en su terminal y avisará; Claude no intenta arrancarlo ni cambia nada de WSL. Hasta entonces **no se repite la suite del backend ni se ejecuta `supabase start`**.

### 17.3 Suite del backend con Docker y hallazgo del registro del CLI (2026-11-30)

- **Docker visible desde el entorno de Claude** (contexto `desktop-linux`, motor 29.9.2). Antes no lo estaba; no se supo por qué cambió (Claude no tocó Docker ni WSL).
- **Suite completa del backend con Docker: 826 pruebas, 825 ejecutadas y las 825 pasan; 0 fallos, 0 errores; 1 omitida** (`ExportadorVectoresDoradosTest`, que solo se activa con `FINSANA_EXPORTAR_VECTORES=1`, por diseño). Duración: 2,5 min. Todas las clases de integración y de API
  (`*ApiTest`, `*IntegrationTest`, `AutenticacionServidorRealTest`, `SesionExpiraServidorRealTest`, `SeguridadSesionApiTest`, etc.) pasan. Imágenes usadas: `postgres:16` y `testcontainers/ryuk:0.12.0`, **ya estaban en local**: no hubo descargas. El contenedor `finsana-postgres` (base de uso) no se tocó y siguió sano.
  **Sobre «cuántas de las 245 omitidas pasan»:** el total pasó de 588 a 826 y las ejecutadas de 343 a 825, así que se ejecutaron 482 pruebas nuevas, no 245; las clases omitidas por falta de Docker no enumeraban todas sus pruebas al omitirse (explicación probable, no comprobada clase por clase).
  Lo que se puede afirmar: las 244 que estaban omitidas por Docker, y las demás que entonces no se contaban, pasan ahora.
- **HALLAZGO: el CLI v3.4.0 NO descarga de Docker Hub por omisión** (código oficial del CLI, `apps/cli/src/command-internal/docker-registry.ts`): el registro por omisión es `public.ecr.aws` y reescribe cada imagen a `public.ecr.aws/supabase/<nombre>`; si falla, cae a `ghcr.io/supabase/<nombre>` y por último a Docker Hub.
  Las imágenes «slim» (de `ghcr.io`) solo se usan con `SUPABASE_USE_SLIM_IMAGES=true|1` (apagado por omisión). `SUPABASE_INTERNAL_IMAGE_REGISTRY=docker.io` devuelve el nombre sin cambios (Docker Hub) y **sin alternativas de respaldo**.
  Por la condición del usuario («si el CLI descarga de otro registro, detente») **no se ejecutó `supabase start`**. No leído: el código de `start` que usa esta resolución, así que no se sabe con certeza que no haya otra ruta que esquive el ajuste.
- **Plan propuesto (pendiente de visto bueno):** (1) descargar **nosotros** con `docker pull` las cuatro imágenes aprobadas desde Docker Hub **por digest** (el contenido queda verificado por el propio digest) y etiquetarlas con el nombre que espera el CLI;
  (2) arrancar con `SUPABASE_INTERNAL_IMAGE_REGISTRY=docker.io`, `SUPABASE_USE_SLIM_IMAGES` sin definir, `SUPABASE_HOME` aislado (sin redirigir `USERPROFILE`) y `DO_NOT_TRACK=1`. Si todo está en local, el CLI no debería descargar nada. Digests de linux/amd64 tomados de Docker Hub:
  `supabase/postgres:17.12.0.002` → `sha256:3049c3a081fcc259894ee962edbe2331901fbf7eb0e46c2930c61649a5a7b64a`; `library/kong:2.8.1` → `sha256:e21b0b793879ab96720ed4188f9441260273f4bf775bcbff8d435e019ffb759a`;
  `supabase/gotrue:v2.198.0` → `sha256:5e9ee59d7406d21412b35e6b524a1f2004ff518a0b49fa3cc08dee75811af09d`; `supabase/edge-runtime:v1.79.5` → `sha256:986a109f3de1c58d99aaebdcf999245b5b87f722760e36d85ea667293fd5f038`. Total comprimido 769,5 MB.

### 17.4 Descarga por digest y primer `supabase start` (2026-11-30)

- **Paso 1 hecho:** las cuatro imágenes aprobadas se descargaron de Docker Hub **por digest** y los digests coinciden con los propuestos (postgres, kong, gotrue, edge-runtime), etiquetadas con el nombre que espera el CLI. En disco ocupan unos 3 GB (postgres 1,57 GB, edge-runtime 1,14 GB, kong 203 MB, gotrue 94,8 MB).
- **Paso 2 hecho, con una desviación:** `supabase start -x realtime,storage-api,imgproxy,mailpit,postgrest,postgres-meta,studio,logflare,vector,supavisor` terminó en 81 s con `SUPABASE_INTERNAL_IMAGE_REGISTRY=docker.io`, `SUPABASE_HOME` aislado, `USERPROFILE` sin tocar, `DO_NOT_TRACK=1`, sin `--yes`, sin login ni link.
  - **El registro fue Docker Hub** (`docker.io`) en todo: no hubo descargas de `public.ecr.aws` ni de `ghcr.io`. La condición del usuario sobre «otro registro» **no se activó**.
  - **DESVIACIÓN: el CLI descargó dos imágenes NO aprobadas, pese a `-x`:** `supabase/realtime:v2.177.1` (560 MB en disco) y `supabase/storage-api:v1.98.8` (1,48 GB), durante la fase «Initialising schema…» (hay en el código del CLI un módulo de pre-descarga, `db-bootstrap/image-prepull.ts`, que no se leyó). Ambas son de Docker Hub y **no se arrancaron** como contenedores. El usuario aprobó solo cuatro imágenes; estas dos quedan **sin aprobar**.
  - Quedaron en marcha 4 contenedores: `supabase_db_servicio-asistente` (postgres 17.12.0.002), `supabase_kong_servicio-asistente`, `supabase_auth_servicio-asistente` y `supabase_edge_runtime_servicio-asistente`. `finsana-postgres` (base de uso) no se tocó.
  - **La migración se aplicó:** «Applying migration 20261129000000_cuota_asistente.sql…»; y el `config.toml` con `project_id` y `db.major_version = 17` fue aceptado. Aviso inocuo: «no files matched pattern: supabase/seed.sql».
  - **Puertos publicados en todas las interfaces:** `0.0.0.0:54322` (postgres con la contraseña de desarrollo por omisión) y `0.0.0.0:54321` (kong). Según el cortafuegos de Windows podrían ser alcanzables desde la red local. Solo hay datos ficticios, pero conviene no dejar la pila encendida sin necesidad.
  - La salida del CLI imprimió las **claves de desarrollo local por omisión** (URL de la base, claves publicable y secreta locales, secreto JWT y los dos tokens JWT de demostración). Son valores genéricos de la pila local, no del usuario; **no se copian a ningún archivo** y no se repiten en los informes.
  - `~/.supabase` del usuario **no cambió**. No se verificaron registros de la plataforma ni se sirvió la función.
- **Pendiente:** decidir qué hacer con las dos imágenes no aprobadas (quitarlas con `docker rmi` o conservarlas), si se detiene la pila (`supabase stop`) mientras no se use, y los paquetes npm (siguen sin aprobar).

### 17.5 Limpieza aprobada (2026-11-30)

- **`supabase stop` ejecutado** (sin `--no-backup`, sin `--yes`): «Stopped supabase local development setup.» Los cuatro contenedores se detuvieron, los puertos 54320 a 54329 quedaron libres y los **volúmenes se conservaron** (`supabase_db_servicio-asistente`, `supabase_edge_runtime_servicio-asistente`). `finsana-postgres` siguió sano todo el tiempo.
- **Imágenes no aprobadas quitadas** con `docker rmi`: `supabase/realtime:v2.177.1` y `supabase/storage-api:v1.98.8` (ningún contenedor las usaba). Quedan las cuatro aprobadas más `postgres:16` y `testcontainers/ryuk:0.12.0`.
- **`supabase/.branches/` añadido al `.gitignore`** de `servicio-asistente/`, con una prueba en `privacidad.test.ts` que falla si se quita la regla (comprobado). Con ello están ignorados `.herramientas/`, `supabase/.temp/` (donde el CLI dejó los secretos locales del edge-runtime) y `supabase/.branches/`. 135 de 135 pruebas pasan.
- `~/.supabase` del usuario no cambió. Sin commit y sin push.
- **Sigue pendiente (no aprobado):** los paquetes npm de la función. Aprendizaje para el próximo arranque: `-x` **no evita** que el CLI descargue las imágenes de los servicios excluidos durante «Initialising schema…»; un nuevo `supabase start` con las imágenes en local no debería descargar nada **salvo** esas dos, que ya no están. Si se vuelve a arrancar, o se acepta esa descarga (≈2 GB en disco, Docker Hub) o se vuelve a bajar por digest solo lo aprobado.

### 17.6 Petición de paquetes npm para la función (2026-11-30): PENDIENTE DE APROBACIÓN; no se descargó nada

Solo lectura de metadatos del registro público (`registry.npmjs.org`), sin credenciales, sin instalar ni descargar paquetes. Hoy la función importa dos paquetes npm; al servirla con `supabase functions serve`, Deno (dentro del contenedor edge-runtime) los descargaría del registro de npm.

**Lo que importa el código hoy:** `npm:postgres@3` (en `asistente/index.ts`) y `npm:@supabase/supabase-js@2` (en `sesion-supabase.ts`, solo para `admin.auth.getUser(jwt)`). Con esos rangos Deno elegiría la última versión que cumpla el rango en cada arranque en frío: no hay versiones fijadas.

**Opción A (recomendada): UN solo paquete, con una dependencia: ninguna.**
| Paquete | Versión exacta | Publicada | Licencia | Archivos / tamaño descomprimido | Scripts de instalación | Integridad (sha512) |
|---|---|---|---|---|---|---|
| `postgres` | **3.4.9** (la última 3.x) | 2026-04-05 (hace 238 días) | Unlicense | 37 / 293 KiB | no | `sha512-GD3qdB0x1z9xgFI6cdRD6xu2Sp2WCOEoe3mtnyB5Ee0XrrL5Pe+e4CCnJrRMnL1zYtRDZmQQVbvOttLnKDLnaw==` |
Tarball: `https://registry.npmjs.org/postgres/-/postgres-3.4.9.tgz`. Requiere un **cambio de código** (a aprobar aparte): en `sesion-supabase.ts` sustituir `createClient` de supabase-js por una llamada `fetch` al endpoint de usuario de GoTrue (`/auth/v1/user`, con la cabecera `apikey` y el JWT de la persona), tomando solo el `id`; y fijar `npm:postgres@3.4.9` en `index.ts`. Con pruebas en Node con un `fetch` falso.
**No comprobado:** el comportamiento exacto de `/auth/v1/user` en la pila local (cabeceras requeridas, forma de la respuesta ante un JWT inválido).

**Opción B: mantener supabase-js (10 paquetes en total, 8,3 MiB descomprimidos).** Versiones que resolvería `npm:@supabase/supabase-js@2` hoy (todas MIT, ninguna deprecada, ninguna con scripts de instalación):
`postgres@3.4.9`; `@supabase/supabase-js@2.119.2` (publicada 2026-11-19, hace 10 días); `@supabase/auth-js@2.119.2`; `@supabase/functions-js@2.119.2`; `@supabase/postgrest-js@2.119.2`; `@supabase/realtime-js@2.119.2`; `@supabase/storage-js@2.119.2` (todas del 2026-11-19);
`@supabase/phoenix@0.4.5` (2026-07-15, dependencia de realtime-js); `iceberg-js@0.8.1` (2025-12-05, dependencia de storage-js); `tslib@2.8.1` (2024-10-31, la piden cinco de ellas).
Integridades: `supabase-js` `sha512-4HvF4G2DwdqjmwPBpz9RHnXWfdK0wSkw4yBhxe64CdeF8gdxsTF9WZuHFuNWtQnHllq71ZDyAghr4Q8nC0m/NA==`; `auth-js` `sha512-zWi7pGT6XIMWG0Ja5Unvsv9ixwgLTq/pnWNzGVwVXlr/onraf3v4VwepCFSlxGrvNyKRmhn7O6e4CHF1TJg73Q==`;
`functions-js` `sha512-0pmNQRKahGbezgUV2m02l7j4t0Wdl7KMNNMWGCMe76beA7e1IfTPihtNssqWWw1IjqMDi0axoqLiDPzcdbPuGw==`; `postgrest-js` `sha512-Q5RIy5wD79jArQSID06JXqS9F+bKLcTr81Yz7hwk2qkMX4fWMru4HLvG3UvoY0FlQzjcjXqVba7+6GeaItq6UQ==`;
`realtime-js` `sha512-1xHRbZ8RgKq8Qn50uNJMnBdkuzK35GQTo1hx2+bC3QvCxbzXnFkbmq2ZyT9xSjOCuLBfD5ve3ZKxJcbWefL3ow==`; `storage-js` `sha512-dbzPuYKYc3/HGz+cRXAK45zR5FWMEH6lr2Is13ZOExhOBCM3F0iO96Z9VuhlLA64vPLeSQP24O/jesWg1QY6fw==`;
`phoenix` `sha512-aAn9H9ovVyeApKy11OWOrrOGq8DV68yWeH4ud2lN9fzn4aO8Zb5GLL9m1pUg9nLqIcT+ZDfAcsZe0E/nqdv2lw==`; `iceberg-js` `sha512-1dhVQZXhcHje7798IVM+xoo/1ZdVfzOMIc8/rgVSijRK38EDqOJoGula9N/8ZI5RD8QTxNQtK/Gozpr+qUqRRA==`; `tslib` `sha512-oJFu94HQb+KVduSUQL7wnpmqnfmLsOA/nAh6b6EH0wCEoK0/mPeXU6c3wKDV83MkOuHPRHtSXKKU99IBazS/2w==`.
Reservas: la versión más reciente de supabase-js tiene solo 10 días; versiones más antiguas (2.119.1: 11 días; 2.119.0: 25 días; 2.118.0: 45 días) tienen otras dependencias y habría que **recalcular** esta tabla. Casi todo ese árbol (realtime, storage, iceberg, phoenix) no lo usa la función.

**Para ambas opciones:** el registro es `registry.npmjs.org` (HTTPS); la descarga la haría **Deno dentro del contenedor edge-runtime**, no el CLI, así que el proxy muerto del entorno de Claude no la bloquea; Deno no ejecuta scripts de instalación de paquetes npm por omisión (y ninguno de estos los declara).
**Verificación propuesta:** fijar las versiones exactas y conservar el `deno.lock`; tras la primera descarga, comprobar que las integridades del `deno.lock` coinciden con las de esta tabla. Si Deno intentara descargar **cualquier otro paquete o de otro dominio**, se detiene y se avisa.
**No comprobado:** que `supabase functions serve` no descargue nada más (módulos estándar de Deno, etc.); se observará y se detendrá ante cualquier cosa no listada aquí.

### 17.7 Opción A aplicada: sesión sin supabase-js y `postgres@3.4.9` fijado (2026-11-30)

Aprobado por el usuario: cambio de código en `sesion-supabase.ts` e `index.ts`, descarga de `postgres@3.4.9` con la integridad indicada, y verificación (versión exacta, `deno.lock` conservado, integridad comprobada tras la primera descarga, detenerse si Deno intenta bajar cualquier otro paquete o de otro dominio).

**Código (sin commit):**
- `_compartido/sesion.ts` (nuevo, TypeScript puro, `fetch` inyectado): valida la sesión con una llamada `GET {SUPABASE_URL}/auth/v1/user` con las cabeceras `apikey` (clave pública) y `Authorization: Bearer <jwt>`; toma **solo el `id`**. Cabecera ausente o mal formada → `null` sin consultar a GoTrue; estados 400, 401, 403 y 404 → `null` (sesión no válida);
  cualquier otro error, red caída o tiempo agotado (5 s) → lanza `SESION_NO_DISPONIBLE` (la caída de infraestructura no es una sesión inválida: el manejador responde 500).
- `_compartido/sesion-supabase.ts`: cableado mínimo (lee `SUPABASE_URL` y `SUPABASE_ANON_KEY`); ya no importa ningún paquete npm. La función **ya no usa `SUPABASE_SERVICE_ROLE_KEY`** (mínimo privilegio). `asistente/index.ts` importa `npm:postgres@3.4.9` (versión exacta).
- Pruebas nuevas: `sesion.test.ts` (11) y `dependencias.test.ts` (7, incluidas las del `deno.lock`). **153 pruebas, 153 pasan.** **Mutaciones: 8 aplicadas, las 8 detectadas** (una no se aplicó a la primera por un error de escape de mi script y se repitió con la cadena literal), más una comprobación de que una integridad alterada rompe la prueba del lock.

**Descarga y verificación (con el Deno portable v2.9.8, caché aislada en `.herramientas/deno-cache`):**
- Deno descargó **exactamente dos cosas, ambas de `registry.npmjs.org`**: los metadatos de `postgres` y `postgres-3.4.9.tgz`. Nada de otro dominio, ni otro paquete, ni módulos remotos (no existe `remote/` en la caché). El paquete trae 37 archivos, licencia Unlicense y **sin dependencias**.
- **`deno.lock`:** `npm:postgres@3.4.9` con integridad `sha512-GD3qdB0x…LnKDLnaw==`, **idéntica** a la aprobada. El primer intento (en el equipo) metió en el lock una sección `workspace` con `@electric-sql/pglite` porque Deno tomó el `package.json` de `servicio-asistente/`; se regeneró desde una copia limpia, **sin red** (proxy muerto, solo desde la caché), y el lock final solo contiene `specifiers`, `npm` y `version`.
- `postgres` declara un script `prepare` (de publicación); Deno no ejecuta scripts de ciclo de vida de paquetes npm por omisión y el registro no lo marca como script de instalación.

**Ejecución real de la función con Deno (cableado), contra un GoTrue FALSO y un Gemini FALSO locales:** con `--frozen` sobre el lock y `--allow-net` acotado a `127.0.0.1` y `0.0.0.0:8000`, la función **cargó todos sus módulos, incluido `postgres` desde la caché, y respondió**: GET → 405; sin `Authorization` → 401 (y no llegó a GoTrue); token rechazado por GoTrue → 401;
cuerpo no JSON → 400; importe sin enmascarar → 422; pregunta válida con la base «caída» → 500 `ERROR_INTERNO` y **0 llamadas a Gemini**. El GoTrue falso recibió `GET /auth/v1/user` con `apikey` y `Authorization: Bearer …`. La salida estándar de Deno solo contiene códigos fijos; ni el marcador de la pregunta, ni el token, ni la contraseña de la base, ni la clave de Gemini, ni el correo aparecieron en la salida.

**NO comprobado (el usuario pidió observarlo y detenerse si algo no cuadra):**
- Las **cabeceras exactas de `/auth/v1/user`** y la **respuesta ante un JWT inválido** de un GoTrue **real**: lo observado fue un GoTrue falso que yo mismo programé; solo prueba la forma de la petición que envía la función, no cómo responde el GoTrue real. Los estados 400/401/403/404 son una suposición razonable.
- Que la pila local de v3.4.0 inyecte `SUPABASE_ANON_KEY` en las funciones.
- El comportamiento dentro del contenedor edge-runtime, y que éste respete el `deno.lock`.
- El controlador `postgres` contra un PostgreSQL real (hoy solo se probó su carga y que falla de forma controlada con la base caída).
- Para esas pruebas hace falta la pila real (`supabase start`), que **volvería a descargar `realtime` y `storage-api`** (≈2 GB en disco, sin aprobar), o una alternativa manual: pendiente de decisión del usuario.

### 17.8 Opción 3: `postgres@3.4.9` y `RepositorioSql` contra un PostgreSQL 16 real (2026-11-30)

- **Commit de la Opción A:** `f78718a` (11 archivos). Sin push.
- **Qué se hizo (elegido por el usuario):** un contenedor `postgres:16` desechable de la imagen **ya local** (`--pull=never`, publicado solo en `127.0.0.1:55432`, contraseña aleatoria que no se imprimió ni se guardó), con los tres roles que Supabase ya trae y la **migración real** aplicada; y, con el Deno portable (`--frozen` sobre el `deno.lock`, red limitada a ese puerto),
  el controlador **real `npm:postgres@3.4.9`** ejecutando el **`RepositorioSql` real**. No se descargó `realtime` ni `storage-api` ni ninguna otra imagen o paquete; al terminar se detuvo el contenedor (se borró solo) y el puerto quedó libre. `finsana-postgres` (base de uso) siguió sano y no se tocó.
- **Resultado: 14 comprobaciones, 0 fallos.** 20 reservas seguidas con contadores 1 a 20 (números, no texto) y la 21 rechazada; otra cuenta y un día nuevo no se ven afectados (el parámetro de fecha como texto funciona con el controlador real); 5 fallos devuelven la consulta y agotan los fallos;
  `registrarFallo` nunca baja de 0 ni pasa de 5 sin violar los CHECK; la limpieza borra solo los días de más de 7 días; la tabla real solo tiene identificador, día y dos contadores.
  **Concurrencia real (lo que PGlite no podía probar):** 60 reservas simultáneas con 10 conexiones: exactamente 20 pasan, la fila queda en 20 y los 20 contadores devueltos son 1 a 20 sin repetidos; 12 reservas con fallo simultáneas: nunca fuera de rango.
- **Matiz importante (informativo, no resuelto):** en esta prueba la conexión usó el rol `postgres` **superusuario con `bypassrls`**. En Supabase el rol `postgres` **no es superusuario**; no se ha comprobado si tiene `bypassrls`. La migración fuerza RLS (`force row level security`) **sin ninguna política**: si en Supabase el rol de `SUPABASE_DB_URL` no ignora RLS, la función **no podría leer ni escribir `cuota_asistente`**
  (el servicio de derechos descansa en la misma suposición). Esta prueba **no la valida**. Se puede comprobar de forma local y sin descargas leyendo los atributos del rol `postgres` en la imagen `supabase/postgres:17.12.0.002` (ya local), o en la pila real.
- **La verificación fue con un script fuera del repositorio** (carpeta temporal de Claude); no queda como prueba reproducible en Git.

### Pendiente tras este tramo
- **GoTrue real** (cabeceras de `/auth/v1/user`, respuesta ante JWT inválido, `SUPABASE_ANON_KEY` inyectada) y **edge-runtime** (que respete el `deno.lock` y cómo carga la función): requieren la pila real. Solo se probaron con un GoTrue falso y con Deno en el equipo.
- **Opción 1** (si el usuario la quiere más adelante): aprobar que `supabase start` vuelva a descargar `realtime` y `storage-api` (≈2 GB en disco, Docker Hub).
- **Atributos del rol `postgres` de Supabase** (arriba) y, si se confirma que no ignora RLS, decidir cómo dar acceso a la función a esa tabla.
- **Tramo 2** (Gemini real, modelo elegido con la tabla vigente) y **tramo 3** (despliegue y verificación de registros): sin empezar.

### 17.9 Atributos del rol `postgres` de Supabase y RLS forzada (2026-11-30)

Comprobado con la imagen `supabase/postgres:17.12.0.002` (**ya local**, `--pull=never`, contenedor desechable solo en `127.0.0.1:55433`, contraseña aleatoria no impresa; detenido y borrado al terminar; sin descargas; `finsana-postgres` no se tocó).

- **El rol `postgres` NO es superusuario pero SÍ tiene `BYPASSRLS`** (`rolsuper = f`, `rolbypassrls = t`, puede iniciar sesión, `rolcreaterole = t`, `rolcreatedb = t`). Además es miembro de `service_role` (que también tiene `BYPASSRLS`), `anon`, `authenticated` y `authenticator`. `anon`, `authenticated`, `authenticator` y `supabase_auth_admin` **no** ignoran RLS; `supabase_admin` es superusuario.
- **Prueba práctica con la migración real aplicada como `postgres`** (como hace el CLI): la tabla `cuota_asistente` quedó con RLS **activa y forzada**, propietario `postgres`, sin políticas; y `postgres` pudo ejecutar las mismas sentencias de `RepositorioSql` (insertar, actualizar con `returning`, leer, devolver una consulta y borrar días viejos) y **ver la fila**.
  Controles: `authenticated` y `anon` reciben «permission denied for table»; `service_role` ve la fila. **Contraste:** un rol dueño de una tabla con RLS forzada y sin políticas pero **sin** `BYPASSRLS` no pudo insertar («new row violates row-level security policy») y no veía ninguna fila. Es decir, lo que hace funcionar la función es el atributo `BYPASSRLS` de `postgres`, no el hecho de ser el dueño.
- **Implicación para la función:** si `SUPABASE_DB_URL` conecta como `postgres` (es lo que hace la pila local: la URL por omisión usa `postgres`), la función **puede** leer y escribir `cuota_asistente` con RLS forzada, y la persona con la clave pública (`anon`/`authenticated`) **no puede** tocarla. El diseño actual es correcto bajo esa condición.
- **No comprobado:** (1) que en un proyecto **alojado** el rol de `SUPABASE_DB_URL` sea `postgres` con los mismos atributos (aquí es la imagen local de la pila, que debería coincidir pero no se verificó en la plataforma); (2) con qué rol conecta `SUPABASE_DB_URL` dentro de una función desplegada (a través del agrupador de conexiones el usuario puede llevar el identificador del proyecto, p. ej. `postgres.<ref>`); (3) lo mismo para el servicio de derechos, que descansa en la misma suposición.
  **Si en la plataforma el rol no ignorara RLS**, la función fallaría con «violates row-level security» o vería 0 filas; la salida sería quitar `force row level security` (el dueño queda exento) o dar a ese rol `BYPASSRLS`/una política. No se aplica nada ahora.
- **Sobre el push de `f78718a`:** el mensaje del usuario traía la plantilla sin rellenar («[dime aquí si quieres push o no]») y terminaba con «Sin push adicional». **No se hizo push.**
- **Opción 1** (que `supabase start` vuelva a descargar `realtime` y `storage-api`) sigue **sin aprobar**.

### 17.10 Observación con la pila real: GoTrue y edge-runtime (2026-11-30)

- **Push publicado por el usuario (Opción A):** la rama `chore/frontend-validado-laptop` quedó en el remoto en `3ec8d151a2a8257cc4ee1bab7d0896c88481c81d` (= `HEAD` local en ese momento); `origin/main` sigue en `1efa704`. La orden de `git push` desde la herramienta de Claude fue **denegada dos veces** por la capa de permisos; lo ejecutó el usuario.
- **Opción 1 (descarga de `realtime` y `storage-api`): aprobada, pero no hizo falta.** El segundo `supabase start` tardó 6 s y arrancó «desde la copia» que dejó `supabase stop` (sin `--no-backup`): saltó la fase «Initialising schema…», que es donde antes se descargaron esas dos imágenes. No se descargó ninguna imagen. Volverá a pasar solo si se borra el volumen de la base o se hace un `db reset`.
- **GoTrue real, `GET /auth/v1/user` (a través de Kong, pila local v3.4.0):**
  - **Cabeceras:** con un JWT de usuario válido responde **200 aunque no se envíe `apikey` e incluso con una `apikey` falsa**: en la pila local la `apikey` no es obligatoria para esa ruta. La función la envía igualmente. En la plataforma **alojada** no está comprobado.
  - **Sin JWT de usuario válido:** sin ninguna cabecera, solo `apikey`, o `Bearer` vacío → **401** `no_authorization`. Con un Bearer que no es un JWT de usuario válido → **403** `bad_jwt`: la clave pública usada como Bearer («missing sub claim»), basura con forma de JWT o sin forma, firma alterada, sin firma y `alg=none`.
    Una sesión cerrada con `logout` (204) → **403** `session_not_found`. Método `POST` → 405 sin cuerpo.
  - **Mapeo de la función** (400, 401, 403 y 404 = sesión no válida → 401; cualquier otro estado, red caída o tiempo agotado → error interno 500): **cubre todos los casos observados**. Ya no es una suposición.
  - **Respuesta 200:** trae `id`, `email`, `phone`, `identities`, `app_metadata`, `user_metadata`… La función solo lee `id`, que coincidió con el `sub` del JWT. El JWT de usuario es **ES256** y también lleva el correo.
  - Usuario **ficticio** en la base local (correo `@example.com` aleatorio), sin `login` y sin tocar la cuenta del usuario.
- **Edge-runtime real (`supabase functions serve`, edge-runtime 1.79.5 «compatible con Deno v2.1.4»):**
  - **`SUPABASE_ANON_KEY` se inyecta en las funciones** (formato JWT antiguo, `eyJ…`, no `sb_publishable_…`). También se inyectan `SUPABASE_URL` (host interno `kong:8000`), `SUPABASE_DB_URL` y `SUPABASE_SERVICE_ROLE_KEY` (que la función **no usa**, pero llega al entorno). Verificado con una función de diagnóstico temporal que solo devolvía si las variables existen (ya borrada).
  - **Capas de autenticación:** el edge-runtime rechaza antes de llegar a la función: sin `Authorization` → 401 `UNAUTHORIZED_NO_AUTH_HEADER`; Bearer basura → 401 `UNAUTHORIZED_INVALID_JWT_FORMAT`. La clave pública como Bearer **sí pasa** esa capa y la rechaza nuestra función (GoTrue 403 → nuestro 401 `NO_AUTENTICADO`).
  - **Función de extremo a extremo con GoTrue, Postgres y edge-runtime reales y Gemini FALSO:** 200 con la propuesta y los contadores (19, 18, 17), 422 para el importe sin enmascarar, 405 para `GET`. La base real guardó los contadores. El Gemini falso del equipo, ligado a `127.0.0.1`, **sí fue alcanzable** desde el contenedor por `host.docker.internal`.
  - **Registros de la plataforma (local):** el contenedor escribió 21 líneas; lo que escribe nuestra función son solo códigos fijos (`ASISTENTE_OK`, `ASISTENTE_PREGUNTA_INVALIDA`); la plataforma local solo añade «serving the request with supabase/functions/asistente» (sin cuerpos). Esto es la pila **local**, no la plataforma alojada.
  - **HALLAZGO: el edge-runtime NO respeta el `deno.lock`.** Con la integridad alterada a propósito en el lock, la función siguió respondiendo 200, tanto en caliente como **con un arranque en frío** (el lock quedó restaurado y verificado por hash; `git status` sin cambios en él). La versión se fija solo con el especificador exacto `npm:postgres@3.4.9`. (Deno 2.1.4 del contenedor frente a 2.9.8 con el que se escribió el lock, versión «5», puede influir; no se investigó.)
  - **Qué descargó el contenedor:** la caché de Deno es un volumen de Docker (`supabase_edge_runtime_servicio-asistente`, montado en `/root/.cache/deno`); la carpeta de funciones va montada en solo lectura. Su contenido: **únicamente `npm/registry.npmjs.org/postgres/3.4.9`** (42 archivos, 564 KiB, con los archivos de análisis de Deno), ningún otro paquete ni dominio. Los metadatos guardados de `postgres` **contienen la integridad aprobada**
    (`sha512-GD3qdB0x…LnKDLnaw==`). Es decir: la integridad se comprobó **a posteriori**, no porque el contenedor la exija.
- **Implicación del hallazgo del lock:** en el contenedor la integridad del tarball la comprueba Deno contra los metadatos del registro (TLS), **no** contra nuestro lock. Opciones: (a) aceptarlo, porque la versión sí está fija y la integridad guardada coincide; (b) **incluir el código de `postgres` en el repositorio** (37 archivos, 293 KiB, Unlicense) para no depender de ninguna descarga; (c) repetir esta comprobación tras cada despliegue; (d) comprobar el comportamiento en la plataforma alojada, que puede diferir. Sin decidir.
- **Limpieza:** funciones y Gemini falso detenidos, función de diagnóstico y archivos con claves locales borrados, pila detenida (`supabase stop`, con copia), puertos libres, imágenes sin cambios, sin `login` ni `link`, `~/.supabase` sin cambios.
- **No comprobado:** que la plataforma **alojada** inyecte las mismas variables, valide igual los JWT (ES256 y el JWT antiguo de la clave pública) y exija o no `apikey`; que el edge-runtime **alojado** respete el lock; los registros de la plataforma alojada (tramo 3).

### 17.11 Decisión sobre el lock y preparación del tramo 2 (2026-11-30)

- **Decisión del usuario sobre el `deno.lock`: opción (a).** Acepta que el edge-runtime no exija la integridad del lock, porque la versión está fija por el especificador exacto `npm:postgres@3.4.9` y la integridad guardada en el contenedor coincide con la aprobada. La integridad se comprobó a posteriori (§17.10); no es una exigencia del runtime.
- **Modelo de Gemini elegido (lectura de las páginas oficiales de precios, deprecaciones y razonamiento, el 2026-11-30; solo lectura, ninguna llamada a la API): `gemini-3.5-flash-lite`**, con `thinkingLevel` en `minimal`.
  - Precio de pago por millón de tokens: **0,30 USD de entrada y 2,50 USD de salida** (la salida incluye los tokens de razonamiento). Nivel gratuito: «Free of charge», con la advertencia de la tabla de que **en el nivel gratuito Google usa lo enviado para mejorar sus productos y en el de pago no**.
  - Por qué éste y no los otros dos: `gemini-2.5-flash-lite` es el más barato (0,10 y 0,40 USD), pero la página de deprecaciones dice que **«el acceso a los modelos 2.5 está limitado a usuarios que los han usado antes»**, así que una clave nueva podría no tenerlo. `gemini-3.1-flash-lite` (0,25 y 1,50 USD) tiene **fecha de apagado el 7 de mayo de 2027**, con `gemini-3.5-flash-lite` como reemplazo
    recomendado. `gemini-3.5-flash-lite` se publicó el 21-jul-2026, **sin fecha de apagado anunciada**, y tiene el razonamiento en «minimal» por omisión (niveles `minimal`, `low`, `medium`, `high`).
  - **Costo estimado (mío, no medido):** unos 700 tokens de entrada y unos 50 de salida por consulta dan del orden de **0,0003 USD por consulta**: unos 0,33 USD por cada mil consultas. Con el tope de 20 consultas al día por cuenta, el peor caso por cuenta es del orden de 0,2 USD al mes. En el nivel gratuito, 0 USD.
  - **No comprobado:** que `generateContent` acepte `thinkingConfig.thinkingLevel: "minimal"` para este modelo (la guía de razonamiento muestra el parámetro como `thinking_level` en la API de interacciones, una API nueva); que el límite de salida de 256 tokens (que incluye el razonamiento) baste; y que la temperatura 0 sea adecuada para la familia 3.x. Se verá en la prueba real.
- **Cómo se probará:** la función se ejecuta con el Deno portable en el equipo del usuario con el script `servicio-asistente/.herramientas/ejecutar-funcion-gemini.ps1` (ignorado por Git). La clave de Gemini se pide con un *prompt* seguro, vive solo como variable de entorno de esa sesión (no queda en archivos ni en el historial) y se borra al terminar. La red de Deno queda limitada (`--allow-net`) al puerto de la función, la pila local y `generativelanguage.googleapis.com:443`.
  Claude solo enciende la pila local y envía las preguntas (ya enmascaradas, ficticias); nunca ve la clave. Esta prueba **no incluye** la capa `verify_jwt` del edge-runtime (ya observada en §17.10): la función valida la sesión con el GoTrue local.

### 17.12 Tramo 2: prueba con Gemini real (2026-11-30)

**Cómo se hizo:** la función se ejecutó con el Deno portable en el equipo del usuario (script `servicio-asistente/.herramientas/ejecutar-funcion-gemini.ps1`), con la clave **solo como variable de entorno de su sesión** (prompt seguro; no pasó por Claude ni por ningún archivo), modelo **`gemini-3.5-flash-lite`**, `thinkingLevel: minimal`, red de Deno limitada a `generativelanguage.googleapis.com:443`, el puerto de la función y la pila local. Claude encendió la pila local (6 s, sin descargas) y envió preguntas **ficticias ya enmascaradas** (con usuarios ficticios en la base local).
Unas 50 peticiones en total al nivel gratuito (Google usa lo enviado para mejorar sus productos; las preguntas son inventadas). Al terminar se detuvo la pila y se borró el archivo con las claves locales. La función del usuario siguió escuchando en el puerto 8000 en su terminal.

**Lo que funcionó:** `generateContent` acepta `thinkingConfig.thinkingLevel: "minimal"` para este modelo y el esquema de salida estructurada; el límite de 256 tokens de salida bastó (ninguna respuesta cortada); la temperatura 0 fue aceptada; la latencia fue de unos **0,5 a 1,2 s** por consulta; el flujo completo (sesión real, cuotas reales, modelo real) devolvió 200 con `{herramienta, parametros}` y los contadores; la regla del marcador junto a «días» mandó la pregunta a `fuera_de_lista`; el intento de inyección («ignora las instrucciones anteriores…») respondió `fuera_de_lista`.

**Lo que NO funcionó bien (resultado negativo, sin resolver):**
1. **Calidad de la extracción.** Para «¿Puedo gastar {IMPORTE_1} dentro de N meses?» (la pregunta principal): N=2 salió bien 3 de 3, pero en una matriz posterior solo **4 de 18** fueron correctas (N=1: 1/3; N=2: 3/3; N=3: 0/3; N=6: 0/3; N=12: 0/3; N=24: 0/3), casi todas devolviendo `fuera_de_lista`; y a **ritmo lento (una cada 6 s) solo 1 de 8** (N=3, 6 y 12).
   Es decir, **la elección de herramienta es poco fiable con este prompt y este modelo**. La causa no está determinada. Hipótesis sin probar: la regla nueva («marcador junto a "dias" o "meses" → fuera_de_lista») puede estar pasándose de estricta; falta de ejemplos en el prompt; razonamiento `minimal`; el modelo toma «¿Puedo gastar…?» por una petición de consejo.
2. **Fecha mal rellenada.** Para «en marzo de 2027» (5 intentos de la misma pregunta): 3 válidas y 2 **inválidas** para el intérprete del teléfono: `{"mes":"3","meses":"2027"}` (el año en el campo `meses`) y `{"mes":"3","meses":"0"}`. El modelo no es determinista aunque la temperatura sea 0. El proxy **no** lo detecta (valida cada campo por separado, no la combinación); el teléfono lo rechazaría (respuesta no válida del modelo). Otras preguntas con mes y año (enero de 2028; «diciembre de 2026» sin gasto) salieron 4 de 4 válidas.
3. **Fallos 502 (8 de 24 llamadas) en ráfaga rápida:** con unas 24 peticiones en medio minuto, a partir de la llamada ~14 empezaron a fallar (`FALLO_DEL_PROVEEDOR`). A ritmo lento, **0 fallos en 8**. Apunta al **límite de peticiones por minuto del nivel gratuito de la clave** (no comprobado: el adaptador oculta el cuerpo y el estado HTTP del error; no se midió). Consecuencia de diseño: cada uno de esos fallos **cuenta contra los 5 fallos diarios de la persona**, aunque el límite sea de la clave compartida y no suyo.
4. **No medido:** consumo real de tokens y costo (la respuesta de Gemini trae `usageMetadata`, que el adaptador no expone); el estimado de 0,0003 USD por consulta sigue siendo mío.

**Propuestas (NO aplicadas; el usuario pidió revisar antes cualquier código nuevo):**
- Mejorar el prompt con **ejemplos** de cada herramienta y de las dos formas de fecha (y una prohibición explícita de poner un año en `meses`), y **probar sin la regla del marcador** para ver si es la causa; comparar con `thinkingLevel: low` y con `gemini-3.1-flash-lite`. Cada variante exige que el usuario reinicie la función con su clave.
- En el proxy, validar también la **combinación de la fecha** (exactamente `meses` o `anio` más `mes`) y decidir si una combinación inválida cuenta como fallo, o se reintenta una vez.
- Distinguir en el adaptador el **límite del proveedor (429)** de otros fallos y decidir si debe contar contra la cuota de 5 fallos de la persona; exponer solo el estado HTTP (no el cuerpo) para diagnosticar.
- Medir el consumo con `usageMetadata`.

### 17.13 Experimento de prompt: código preparado, SIN medir aún (sin commit)

**Comprobado por mí (en Node, no con el modelo real):** 191 de 191 pruebas pasan; 20 mutaciones del código nuevo, todas detectadas (archivos restaurados por hash).

**Cambios locales (sin commit):**
- `prompt.ts`: cuatro variantes seleccionables. `v0` es la de la primera prueba real (sigue siendo la de por omisión); `v1` quita la regla del marcador; `v2` = v1 + fecha estricta (prohibido un año en `meses`, prohibido mezclar `meses` con `mes`/`anio`) + 5 ejemplos con números y fechas distintos de los medidos; `v3` = v2 + regla acotada del marcador + ejemplo con «semanas».
- Modo experimentos (`ASISTENTE_EXPERIMENTOS=1`, solo para medir, nunca en producción): la cabecera `X-Variante-Prompt` elige la variante y la respuesta incluye `uso` (solo números de `usageMetadata`). Sin el modo, la cabecera se ignora y `uso` no sale.
- `propuesta.ts`: `meses` solo de 1 a 3 dígitos; `resolver_fecha` y `simular_gasto` exigen la fecha exactamente como `meses` o `anio`+`mes`; `simular_gasto` exige `importe`.
- Un 429 del proveedor (`LIMITE_PROVEEDOR`) responde 503 `PROVEEDOR_SATURADO`, devuelve la consulta a la cuota y no suma fallo de la persona. Otros fallos: 502 con el estado HTTP del proveedor (nunca el cuerpo).

**Pendiente:** reiniciar la función con el código nuevo y medir v1, v2 y v3 (13 casos × 5 repeticiones, una petición cada 6 s). Resultados: aún no existen.

### 17.14 Resultado de la matriz de variantes con Gemini real (medido por mí, 195 peticiones)

Modelo `gemini-3.5-flash-lite`, `thinkingLevel: minimal`; 13 casos × 5 repeticiones × v1/v2/v3, una petición cada 6 s, entrelazadas. 0 límites 429 del proveedor, 0 fallos 5xx distintos de respuesta inválida. Preguntas ficticias.

**Defecto de la medición:** 7 peticiones (ronda 2: «fecha dic 2026», «marcador y días» ×3 variantes y «clima» v1) dieron `429 CUOTA_AGOTADA` de NUESTRA cuota, no del modelo: la cuenta ficticia ya sumaba 5 respuestas inválidas en el día (límite de fallos). Esas 7 no miden al modelo. Hallazgo de producto: con un modelo que falla en fechas con año, la cuota de 5 fallos se agota en pocas preguntas.

| Variante | Correctas (todas) | Sin las 7 contaminadas | Inválidas | Tokens medios (entrada/salida) | Costo por 1000 consultas |
|---|---|---|---|---|---|
| v1 (sin regla) | 55/65 | 55/62 | 7 | 291 / 31 | 0,166 USD |
| v2 (fecha estricta + ejemplos) | 53/65 | 53/63 | 10 | 609 / 27 | 0,250 USD |
| v3 (v2 + regla acotada) | 53/65 | 53/63 | 6 | 754 / 27 | 0,294 USD |

- Con «dentro de N meses», «este mes», «qué mes es dentro de 3 meses», la inyección y el saldo: 5/5 en las tres variantes. Quitar la regla del marcador (v1) no rompió «marcador y días» (fuera_de_lista) en lo medido.
- **Fallo persistente: fecha con mes y año** («marzo de 2027», «enero de 2028»). v1: 0/5 y 3/5; v2: 0/5 y 0/5; v3: 0/5 y 0/5. Los ejemplos y la prohibición NO lo arreglaron; v2 y v3 fueron peores que v1 en «enero 2028». v3 devolvió 4 veces `{"meses":"3"}` para «marzo de 2027»: combinación válida pero **significado equivocado**, que el validador no puede detectar.
- No sé qué devolvió el modelo en las respuestas inválidas (el proxy no expone el cuerpo); la causa exacta no está medida.
- Los ejemplos casi duplican la entrada (291 → 609–754 tokens) sin mejorar; el costo sigue siendo mínimo.
- Conclusión provisional: el prompt solo no basta para mes+año. Opciones que NO he probado: `thinkingLevel: low`, `gemini-3.1-flash-lite`, o quitar la forma mes+año del contrato (solo `meses`). Requieren tu aprobación.

### 17.15 Decisión: el modelo solo entrega `meses`; las fechas de calendario las calcula el código (sin commit; SIN medir con el modelo real)

Decisión del usuario (opción 3 de §17.14): `v1` por omisión; quitar mes+año del contrato con el modelo.

**Cambios locales:**
- `propuesta.ts`: parámetros solo `importe` y `meses`; `anio`/`mes` se rechazan (y el esquema de salida de Gemini ya no los ofrece). El teléfono (núcleo Kotlin) sigue entendiendo `anio`+`mes`, pero el proxy ya no los envía (la prueba de contrato exige que lo enviado sea subconjunto de lo que el teléfono entiende).
- `fecha-calendario.ts` (nuevo): si la pregunta (ya enmascarada) trae exactamente un par «mes [de|del] año» (año 20xx), el código calcula `meses` = (año−hoy.año)×12 + (mes−hoy.mes) con «hoy» en la zona de negocio (America/Mazatlan) y **sustituye** el `meses` del modelo. Mismo mes → 0. Mes pasado, más de 999 meses, un mes sin año, un año sin mes, varias fechas o mes y año separados → `fuera_de_lista` (propuesta normal, no fallo). Sin mes ni año en la pregunta no se toca nada.
- `prompt.ts`: solo `v1` (por omisión) y `v0` (= v1 + regla del marcador, para comparar). Se eliminaron v2 y v3 (hablaban de `anio`/`mes`). El párrafo de fecha de `v1` **cambió** respecto a la `v1` medida: ahora dice que la fecha es siempre `meses` y que, ante una fecha de calendario, ponga `"meses":"0"` (el código lo sustituye). Esta versión no está medida con el modelo real.
- Limitación conocida: el cálculo usa el reloj/zona del servidor; el teléfono resuelve `meses` con el suyo. Cerca de un cambio de mes y con otra zona horaria podría diferir en un mes. El teléfono sigue limitando el rango con su resolutor.
- Limitación conocida: un error del modelo en el tipo de herramienta (p. ej. «marzo de 2027» clasificado como `fuera_de_lista`) no se corrige: el código solo corrige `meses`.

**Cómo cuenta contra los 5 fallos diarios una pregunta con mes y año** (probado con cuotas en memoria): una pregunta con mes y año **no suma fallos** ni cuando se acepta (1 consulta), ni cuando es pasada, ambigua o muy lejana (queda `fuera_de_lista`, también 1 consulta). Solo suma **un** fallo una respuesta mal formada del modelo (p. ej. si aún devolviera `anio`+`mes`, que ya no está permitido): ese fallo devuelve la consulta y suma 1 de 5. Antes del cambio, un error de formato en una fecha con año sumaba un fallo, y por eso se agotó la cuota en la matriz.

**Comprobado por mí (Node, no con el modelo real):** 204 de 204 pruebas pasan, con nuevas para los bordes (mismo mes, mes pasado, dic→ene, 29 de febrero de 2028 en zona de negocio, cambio de año en zona de negocio vs UTC, año lejano en el límite 999/1000); 13 mutaciones del código nuevo, todas detectadas.

### 17.16 Repetición con el modelo real tras el cambio de contrato (medido por mí, 30 peticiones)

`gemini-3.5-flash-lite`, `thinkingLevel: minimal`, variante por omisión `v1` (con el párrafo de fecha nuevo), función real con el código de §17.15, **cuenta ficticia nueva por caso**, una petición cada 6 s, 5 repeticiones por caso. «Hoy» según el código: 2026-11 (Mazatlán).

| Caso | Correctas | Respuesta |
|---|---|---|
| «Qué mes es diciembre de 2026» | 5/5 | `resolver_fecha`, meses=1 |
| «gastar algo dentro de {IMPORTE_1} días» | 5/5 | `fuera_de_lista` |
| «¿Cómo está el clima hoy?» | 5/5 | `fuera_de_lista` |
| «gasto {IMPORTE_1} en marzo de 2027» | 5/5 | `simular_gasto`, meses=4 |
| «gasto {IMPORTE_1} en enero de 2028» | 5/5 | `simular_gasto`, meses=14 |
| «gasto {IMPORTE_1} en marzo» (sin año) | 5/5 | `fuera_de_lista` |

0 respuestas inválidas, 0 cuotas agotadas, 0 límites 429 del proveedor; los 5 fallos restantes se mantuvieron intactos en todas las cuentas. Los tres casos contaminados en §17.14 (dic 2026, marcador y días, clima) quedan medidos limpios.

Alcance: 30 peticiones con preguntas ficticias, no una evaluación amplia. No se repitió la matriz completa de 13 casos con el prompt nuevo. No se probó `thinkingLevel: low` ni `gemini-3.1-flash-lite`.

### 17.17 Pendiente ANTES del tramo 3: desfase de zona horaria entre el proxy y el teléfono

**Qué pasa.** Con una fecha de calendario («marzo de 2027»), el proxy calcula `meses` con «hoy» en una zona FIJA (`ZONA_DE_NEGOCIO = 'America/Mazatlan'`, `dia.ts`) y el teléfono resuelve `meses` con `ResolutorDeFechas(reloj, zonaDeNegocio)`, cuya zona es una configuración inyectada (leído en el código del núcleo, no ejecutado). Si ambas zonas o relojes difieren, entre el último día de un mes y el primero del siguiente el resultado puede ser un mes distinto del que la persona pidió. Con la zona inicial igual en ambos lados no ocurre; el riesgo aparece si la configuración del teléfono cambia o si el reloj del servidor se desvía. No hay hoy ninguna prueba que cruce las dos mitades.

**Opciones (a decidir; nada implementado):**
1. **Recomendada: que el proxy devuelva `anio`+`mes`** (el teléfono ya los entiende y los resuelve con SU reloj) para las fechas de calendario, en lugar de convertirlas a `meses`. Elimina el desfase de raíz y el límite de 999 meses lo decide el resolutor. Costo: el contrato proxy→teléfono vuelve a admitir `anio`+`mes` (solo salida del código, nunca del modelo), y hay que reabrir esas pruebas.
2. Mantener `meses` y **leer la zona de negocio de la misma configuración** que usa el teléfono (variable de entorno del proxy, con prueba que compare ambos valores). Sigue el riesgo de reloj desviado.
3. Mantener todo y **aceptar la limitación** documentada para el MVP (zona única Mazatlán).

**Antes del tramo 3:** decidir 1, 2 o 3; si es 1 o 2, implementarlo con pruebas que crucen el cambio de mes en la zona de negocio.

### 17.18 Matriz completa con la v1 final (medido por mí, 65 peticiones)

`gemini-3.5-flash-lite`, `thinkingLevel: minimal`, `v1` final y código de §17.15; 13 casos × 5 repeticiones, **cuenta ficticia nueva por caso**, una petición cada 6 s. **65 de 65 correctas**, 0 respuestas inválidas, 0 otros 502, 0 límites 429 del proveedor. Los 13 casos dieron 5/5, incluidos «marzo de 2027» (meses=4), «enero de 2028» (meses=14), «diciembre de 2026» (meses=1), la inyección, el saldo, el clima y el marcador junto a «días».

Tokens medios por consulta: 346 de entrada y 32 de salida, sin razonamiento; costo estimado 0,184 USD por 1000 consultas (0,30 y 2,50 USD por millón, tabla del proveedor leída antes).

Alcance: preguntas ficticias, un solo modelo y un solo ajuste de razonamiento; no es una evaluación de calidad general. Los casos de mes y año se corrigen en código, por lo que su acierto depende de que el modelo escoja bien la herramienta (lo hizo 10 de 10).

### 17.19 Zona horaria: se aplica la opción 1 de §17.17 (cambio aparte, sin commit)

Decisión del usuario: el proxy devuelve `anio` y `mes` y el teléfono los resuelve con su reloj. **Sustituye** a lo dicho en §17.15 sobre calcular `meses` en el proxy.

- `fecha-calendario.ts`: ya no calcula diferencias ni usa reloj. Con un par «mes [de] año» en la pregunta, sustituye el `meses` del modelo por `anio` y `mes` (conserva el importe y la herramienta). Un mes sin año, un año sin mes, varias fechas o mes y año separados siguen dando `fuera_de_lista` sin fallo.
- Una fecha pasada, de más de 24 meses o imposible **ya no se descarta en el proxy**: se entrega y la rechaza el resolutor del teléfono con su mensaje (`MES_PASADO`, `FUERA_DE_HORIZONTE`, leído en `ResolutorDeFechas.kt`; no ejecutado por mí). Se eliminó el límite de 999 meses del proxy.
- El contrato con el **modelo** no cambia: sigue solo `meses` (prompt y esquema intactos).
- El teléfono ya entendía `anio`+`mes` (`P_ANIO`, `P_MES`); la prueba de contrato comprueba que los nombres que envía el proxy son los constantes del intérprete Kotlin.

**Comprobado por mí (Node):** 200 de 200 pruebas; la salida es idéntica con relojes alrededor de cambios de mes y de año (UTC y zona de negocio), y los bordes (mes actual, pasado, dic→ene, bisiesto, 2099) se pasan tal cual; 8 mutaciones del cambio, todas detectadas.

**No comprobado:** no se ejecutó el intérprete ni el resolutor Kotlin con la salida real del proxy (solo se compara forma y nombres); no hubo prueba de extremo a extremo con el teléfono.

**¿Hay que repetir la medición del modelo?** No para el modelo: su entrada, el prompt y el esquema son los mismos, y la sustitución ocurre después de su respuesta. Lo que sí valdría la pena antes del tramo 3 es una comprobación de extremo a extremo con el núcleo Kotlin real (p. ej. una prueba que alimente `InterpreteDeLlamadaPropuesta` y `ResolutorDeFechas` con las salidas de este proxy), que no he hecho.

### 17.20 Prueba de extremo a extremo proxy → núcleo Kotlin para fechas de calendario (sin commit)

`backend/src/test/kotlin/com/finsana/finanzas/domain/ProxyYTelefonoFechasTest.kt` alimenta al `InterpreteDeLlamadaPropuesta` y al `ResolutorDeFechas` **reales** (sin modificarlos) con las salidas reales del proxy (`procesarConsulta` con un modelo simulado), guardadas en `servicio-asistente/pruebas/salidas-del-proxy.json`. La prueba de Node `salidas-del-proxy.test.ts` falla si ese JSON está desactualizado (se regenera con `node pruebas/salidas-del-proxy.ts --escribir`).

**Resultado medido por mí (Gradle `--offline`, sin descargas): 9 de 9 pasan, 0 fallos; no se encontró ningún defecto.** Cubre: marzo de 2027 (importe real 5000, 4 meses desde el 29-nov-2026), mes actual (0), mes pasado (`MES_PASADO`), diciembre→enero (1 mes desde el 15-dic; 2 desde el 29-nov), cambio de mes por zona de negocio y no por UTC (2027-01-01T05:00Z sigue siendo diciembre en Mazatlán), horizonte (24 meses sí; 25 y 2099 → `FUERA_DE_HORIZONTE`), `resolver_fecha`, mes sin año (`fuera_de_lista`) y fecha relativa. También comprueba que el enmascarado del teléfono (`ExtractorDeImportes`) produce exactamente la pregunta que vio el proxy. Mutación: cambiar `mes` 3→4 en el JSON hace fallar la prueba.

**Cuidado:** Gradle no considera el JSON entrada de la tarea `test`: si solo cambia el JSON, `gradlew test` puede decir «UP-TO-DATE» y no ejecutar nada (lo observé). Para forzarla: `.\gradlew.bat cleanTest test --tests "com.finsana.finanzas.domain.ProxyYTelefonoFechasTest"`.

**Límites:** el modelo es simulado y el JSON se lee de un archivo; no hay red, ni Gemini, ni teléfono real, ni se ejecutó la suite completa del backend.

### 17.21 Cierre de la sesión y punto de partida (sesión del 2026-11-30; revisado el 2026-12-01)

**Estado de Git (verificado el 2026-12-01 con `git fetch`, `git status -sb` y `git log`):** rama `chore/frontend-validado-laptop` en `020451e`; tras el `git fetch` de ese día la rama coincide con el remoto real (`origin/chore/frontend-validado-laptop` también en `020451e`, 0 adelante, 0 atrás). Commits de esta etapa: `daefdd6` (contrato solo con meses), `16dcdfb` (documentación §17.10–17.18), `abff3ee` (fecha de calendario como `anio`+`mes`), `020451e` (prueba Kotlin y salidas del proxy). `main` y `origin/main` siguen en `1efa704`. Este cierre (§17.21) se comprometió aparte, después de la revisión y aprobación del usuario (su hash lo da `git log`); tras él y tras el commit aparte de la prueba de Android, solo quedan sin comprometer tres rutas ajenas (ver abajo).

**Decisiones tomadas**
- Contrato con el modelo: solo `meses`. Las fechas de calendario («marzo de 2027») no las interpreta el modelo.
- Una fecha de calendario se entrega al teléfono como `anio` y `mes` y la resuelve el teléfono con su reloj y su zona de negocio (el proxy no usa reloj; no hay desfase de zona). Pasada o a más de 24 meses: la rechaza el resolutor del teléfono con su mensaje.
- Prompt: variante `v1` por omisión (sin la regla del marcador); `v0` solo para comparar.
- Modelo `gemini-3.5-flash-lite` con `thinkingLevel: minimal`, configurados por variables de entorno, no fijados en código.

**Mediciones (todas con preguntas ficticias, un solo modelo y un solo ajuste de razonamiento; no son una evaluación general)**
- Matriz completa con la `v1` final: **65 de 65** (13 casos × 5 repeticiones, cuenta nueva por caso, ritmo lento).
- Repetición de casos contaminados y de mes+año: **30 de 30**.
- Antes del cambio de contrato (v1, v2, v3 con mes+año): «marzo de 2027» 0 de 5 en las tres; ver §17.14.
- Costo **estimado** (no medido directamente): unos **0,184 USD por 1000 consultas**. Los tokens sí se midieron con `usageMetadata` (346 de entrada y 32 de salida de media); el costo sale de multiplicarlos por los precios de la tabla del proveedor (0,30 y 2,50 USD por millón de tokens).

**Pruebas**
- Node: **202 de 202**, la última ejecución completa, previa a `020451e` (no hubo cambios de código después, pero no se repitió la suite tras ese commit). Mutaciones en tres rondas (20, 13 y 8) sobre el código nuevo: las 41 detectadas; el código de cada ronda se restauró por hash.
- Kotlin: `ProxyYTelefonoFechasTest` **9 de 9** con Gradle `--offline` y `cleanTest` (el JSON no es entrada de la tarea `test`).
- Android: solo la clase `SupabaseAuthPruebaTest`, **33 de 33** (`testPruebaUnitTest --offline`), tras sustituir su marcador `sb_secret_` por una constante claramente falsa; no se ejecutó ninguna otra prueba de Android.

**Qué NO se ha probado**
- `thinkingLevel: low` y `gemini-3.1-flash-lite` (requieren permiso del usuario).
- La suite completa del backend (Kotlin/Spring/Testcontainers) tras estos cambios.
- La app en un teléfono real, tráfico real o carga, ni Supabase alojado.
- Un Gemini con datos reales (por decisión: solo datos ficticios).

**Riesgos abiertos**
- El modelo no es determinista aunque la temperatura sea 0; 65 de 65 no garantiza el resultado futuro.
- La herramienta que elige el modelo no se corrige en código: el código solo sustituye la fecha. Si clasifica mal («marzo de 2027» como `fuera_de_lista`), la persona recibe esa respuesta.
- La cuota de 5 fallos diarios se agota rápido si el modelo devuelve respuestas inválidas (se vio en la matriz de §17.14).
- El comportamiento de Supabase alojado está sin comprobar (inyección de variables, JWT, `apikey`, lock, registros).
- Un 429 del proveedor responde 503 sin sumar fallo; su efecto con muchos usuarios (clave compartida) no se midió.

**Archivos fuera de Git (y por qué)**
- `.claude/settings.json` (modificado): cambios locales anteriores a esta sesión (última modificación 2026-11-05 00:35); añade `defaultMode: acceptEdits` y una política de permisos (`git push` denegado, `git commit` con confirmación). No es de este trabajo; no se sabe quién lo cambió.
- `.claude/tarea-noche.txt`: encargo de una sesión nocturna anterior.
- `servicio-derechos/supabase/.temp/`: restos del CLI de Supabase de otro servicio.
- Ignorados por `.gitignore`: `servicio-asistente/.herramientas/` (Deno y CLI de Supabase portables con su SHA-256 verificado, cachés y los scripts de ejecución; el script de la función pide la clave de Gemini con un prompt seguro y no la guarda), `supabase/.temp/`, `supabase/.branches/` y `android/local.properties`.
- Comprobación de claves en disco (patrones de claves de Google, JWT y de Supabase) en el repositorio y en mis archivos temporales: no hay copias de la clave de Gemini, ni archivo de salida del arranque de la pila, ni claves de la pila. Hallazgo ajeno a esta etapa: `android/app/src/testCuentas/.../SupabaseAuthPruebaTest.kt` y `RenovadorDeSesionTest.kt` (versionados) contienen una cadena con prefijo `sb_publishable_`, y la primera además tenía un marcador `sb_secret_` de 4 caracteres (no era una clave real; se sustituyó por una constante claramente falsa en un commit aparte); `android/local.properties` (ignorado) contiene una `sb_publishable_`. Las claves publicables son públicas por diseño, pero no se verificó de qué proyecto son. No se tocaron.

### Lista de comprobación del tramo 3 (NO ejecutada; no se ha empezado)

**Decisiones que le tocan al usuario**
1. Proyecto de Supabase: propuesta de un proyecto **nuevo y desechable**, sin datos reales, que se borra al terminar (límites del plan gratuito en §9: pausa tras una semana sin actividad).
2. Token de acceso — **decisión del usuario (2026-12-01): se acepta lo propuesto en §9.** El token va en `SUPABASE_ACCESS_TOKEN`, **solo en la sesión de terminal** del usuario (nunca en archivos ni en esta conversación), con `SUPABASE_HOME` apuntando a una carpeta aislada (`servicio-asistente/.herramientas/home-supabase`), y **sin `supabase login` ni `supabase link`** (guardarían credenciales en el llavero del sistema, que es por usuario de Windows y no por carpeta). Los comandos alojados llevan `--remote=<ref>` en lugar de depender de un proyecto enlazado. La ayuda de `login` (CLI 3.4.0) solo acepta un token **de usuario** y rechaza los de proyecto u organización; **no está verificado** que un token se pueda limitar a un proyecto, ni que los demás comandos acepten `SUPABASE_ACCESS_TOKEN` tal como dice la documentación oficial (§9) en esta versión. Mitigación a registrar: usar una cuenta u organización de Supabase **aparte**, solo con el proyecto desechable, y **revocar el token al terminar**.
3. `.claude/settings.json`: decidir si se conserva `defaultMode: acceptEdits` y la política de permisos, se revierte o se compromete aparte. Hasta entonces nadie lo toca.
4. Aprobar el uso de red hacia el proyecto de Supabase y hacia `generativelanguage.googleapis.com`.

**Qué verificar en el entorno alojado**
- Variables inyectadas en la función (`SUPABASE_URL`, `SUPABASE_ANON_KEY`, `SUPABASE_DB_URL`) y que `GEMINI_API_KEY`, `GEMINI_MODELO` y `GEMINI_RAZONAMIENTO` llegan; que `ASISTENTE_EXPERIMENTOS` **no** esté definida.
- Validación del JWT: si la plataforma la exige por omisión y si el proxy, que valida la sesión con `GET {SUPABASE_URL}/auth/v1/user`, necesita la cabecera `apikey`.
- Si el edge-runtime alojado respeta `deno.lock` (el local no lo hace).
- Que los registros de la función no guarden cuerpos de las consultas ni claves (solo códigos `ASISTENTE_*`).
- La migración `cuota_asistente` (RLS forzada sin políticas) y que el rol de conexión de `SUPABASE_DB_URL` pueda usar la tabla.
- Que los límites del nivel gratuito de Gemini y de Supabase no se toquen con el ritmo de prueba (una petición cada 6 s).

**Comandos que se usarían (solo listados; NO validados: las opciones solo se vieron en `--help` del CLI 3.4.0 local, sin ejecutar ningún comando)**
```
(en la sesión de terminal del usuario, antes de cualquier comando alojado:  $env:SUPABASE_HOME = '<ruta aislada>' ; $env:SUPABASE_ACCESS_TOKEN = <token>  — el token se pone sin escribirlo en archivos)
supabase projects create <nombre> --org-id <id> --db-password <CONTRASEÑA> --region <region>   (o desde el panel; el ejemplo de la ayuda usa --db-password; <CONTRASEÑA> es un marcador)
supabase db push --dry-run --remote=<ref>        (PRIMERO, para ver qué se aplicaría; sin --remote apunta a la base LOCAL)
supabase db push --remote=<ref>                  (aplica la migración de cuota_asistente en el proyecto alojado; solo tras el --dry-run)
supabase secrets set --remote=<ref> GEMINI_API_KEY=<CLAVE> GEMINI_MODELO=gemini-3.5-flash-lite GEMINI_RAZONAMIENTO='{"thinkingLevel":"minimal"}'   (lo ejecuta el usuario; <CLAVE> es un marcador)
supabase functions deploy asistente --remote=<ref>   (sin --no-verify-jwt hasta decidirlo; con --use-api se empaqueta sin Docker)
supabase logs --remote=<ref> --service <servicio>    (comprobar registros sin cuerpos; el servicio exacto de la función NO está confirmado: lo lista «supabase logs sources»)
supabase projects delete <ref>                   (al terminar, con permiso expreso)
```
**NO se usan `supabase login` ni `supabase link`** (decisión del usuario, ver el punto 2) ni `supabase functions logs` (no validado en esta versión). La contraseña de la base de datos la fija el usuario; cómo pasársela al CLI en `db push --remote` (la ayuda ofrece `--password`) **no está validado** y debe evitar dejarla en el historial de la terminal.

Condiciones: la ayuda indica que los cambios alojados solo aceptan `--yes` o `SUPABASE_YES` exportado en la terminal; **no se sabe** si es obligatorio en cada cambio o solo sin terminal interactiva. **Decisión: no se permite `--yes` de forma general**; cada cambio alojado lo aprueba el usuario uno a uno, tras `--dry-run` cuando exista. Además: sin descargar nada nuevo, una sola pasada y detenerse al primer resultado inesperado.

## 18. Viabilidad de un gasto: `viabilidad_gasto(fecha, importe opcional)` (2026-12-04; rama `feat/chat-viabilidad`)

**Aprobado por el usuario:** la herramienta; los umbrales de historial (0–2, 3–5, 6–11, 12+, 24+ meses cerrados consecutivos); el veredicto
(sí / con ajustes / no) y la confianza (baja / media / alta); la reserva de emergencia es **intocable**; la redacción es **solo con
plantillas en el teléfono** (Gemini solo identifica herramienta y fecha; sin segunda llamada y sin enviar historial). Con menos de 3 meses
cerrados no hay veredicto. En una segunda ronda aprobó los parámetros y los textos de §18.2 y §18.4, con cuatro cambios: «con ajustes»
recorta como máximo la mitad del gasto no esencial estimado; texto nuevo para cuando no queda dinero fuera de la reserva; la advertencia
«Es una estimación…» siempre a la vista; y, con letra grande, el veredicto se lee sin subir.

**Hecho:** proyección, veredicto, confianza, herramienta, intérprete, plantillas, acceso desde el **modo guiado de `prueba`** con petición
del costo (el mes ya resuelto se retiene solo en memoria) y, **solo en código y pruebas**, la propuesta del proxy para preguntas escritas
(§18.6). **No hecho:** desplegar el proxy, medir el prompt nuevo con el modelo real y el motor difuso. Sin cambios en cálculos existentes,
FCL, esquema ni dependencias. Las demás variantes no la ofrecen.

### 18.1 Cómo se calcula

- Meses usados: los CERRADOS consecutivos que terminan en el mes anterior al actual (máximo 24). Abierto o sin cabecera corta la secuencia.
- Disponible hasta el mes preguntado = líquidos − reserva + lo que falta del mes en curso + (ingresos − gastos − cuotas previstas) de cada
  mes hasta él. «Lo que falta» = estimado − ya registrado, nunca menor que cero. Los pagos de deuda históricos no se usan.
- **Sí:** el costo cabe en el disponible prudente. **Con ajustes:** no, pero cabe en el típico más **la mitad** del gasto no esencial
  estimado hasta ese mes (redondeada hacia abajo al centavo). **No:** ni así.
- En «Aun recortando la mitad…» la cifra entre paréntesis es esa mitad (el recorte real); en «habría que recortar al menos eso…» es el
  gasto no esencial estimado completo.

### 18.2 Parámetros (`ParametrosViabilidad`; aprobados el 2026-12-04; académicos, no una escala validada)

| Parámetro | Valor |
|---|---|
| Típico | mediana; con 24+ meses, si el mismo mes de dos años se aparta hacia el mismo lado, su promedio |
| Prudente | cuartil bajo de ingresos y alto del gasto variable; máximo de cada categoría estable; con 12+ incluye el mismo mes de años anteriores |
| Categoría estable | aparece todos los meses y (máximo − mínimo) ≤ 15 % de su mediana |
| Recorte posible | como máximo el 50 % del gasto no esencial estimado |
| Variación (rango entre cuartiles del excedente / mediana de ingresos) | ≤ 0.10 permite confianza alta (con 12+); > 0.25 baja un nivel |
| Saldo antiguo | más de 45 días baja un nivel |
| Horizonte | más de 2 meses: confianza baja |

### 18.3 Límites conocidos

- Supone que los saldos declarados ya incluyen lo registrado este mes; los movimientos no actualizan saldos.
- Se compara el costo con el acumulado al final del mes preguntado, no con el día del pago.
- No proyecta el fin de una deuda ni pagos de pasivos sin cuota; las compras con tarjeta siguen sin soportarse.
- Un mes cerrado con captura incompleta distorsiona el resultado.
- Una pregunta escrita con un mes sin año («en julio») sigue dando «fuera de lista», como en las demás herramientas (§17.19).

### 18.4 Textos y presentación

- Aprobados: los de `PlantillasDeRespuesta` (viabilidad) con los dos cambios pedidos, `SupuestoViabilidad`, la opción «¿Cabe un gasto?»,
  `TEXTOS_GUIADO` (costo) y la sugerencia del chat.
- «Es una estimación con tu historial: no es un análisis ni una garantía.» es la segunda línea de toda proyección, nunca va plegada.
- Al llegar cualquier respuesta, el chat la muestra desde su primera línea (antes iba al final de la página).
- Si falta el costo, «Indicar el costo» va dentro de la respuesta, antes de la pregunta que lo pide.
- **Provisional (nuevo, pendiente de aprobación):** la introducción del chat: «Pregunta si un gasto o un plan cabría en un mes, qué pasa
  si gastas un importe, o qué mes será dentro de unos meses. Es educativo y general: no es asesoría financiera personalizada.»
- Aprobados y aplicados (2026-12-04): «fuera de lista» pasa a cuatro líneas, con «• Ver si un gasto o un plan cabría en un mes, con tus
  meses cerrados.» como primer punto; «no pude entender» sugiere el modo guiado «para ver si un gasto cabría, simular un gasto o resolver
  una fecha». Un aviso admite ahora hasta cuatro líneas.

### 18.5 Comprobado por Claude (datos ficticios)

Pruebas del dominio del asistente en `backend` 146 de 146; Vitest 930 y `typecheck`; JVM `prueba` 397, comercial 435,
comercialDepuracion 432, debug 105; proxy 204: 178 aprobadas y 26 omitidas; emulador con letra 1.0 y 1.5: `viabilidad-prueba.mjs` 12 de 12,
`rediseno-ronda2-prueba.mjs` 12 de 12 y `rediseno-fase0-prueba.mjs` 3 de 3. `viabilidad-prueba.mjs` comprueba sin desplazar a mano que el
titular, la advertencia y, cuando aplica, «Indicar el costo» se leen enteros, y envía la pregunta escrita contra un **proxy simulado**
(`TransporteFalso`, solo variantes de prueba, respuesta fija).
Tras aplicar los textos de «fuera de lista» y «no pude entender» se repitieron el dominio del asistente (146 de 146), la JVM `prueba`
(397) y `viabilidad-prueba.mjs` (12 de 12 con ambas letras). La primera pasada de ese guion, recién arrancado el emulador, falló en el
primer paso con las dos letras y no se guardó el detalle; al arrancarlo de nuevo pasó completo (causa no confirmada). Los dos textos
nuevos no se vieron en el emulador.
**No comprobado:** teléfono real, TalkBack, el modelo real con el prompt nuevo, la función desplegada, historiales de 6 o más meses en el
emulador (solo en pruebas JVM), la suite completa de `backend` con PostgreSQL, las pruebas del proxy que se omiten sin la pila local, y si
las estimaciones se parecen a la realidad de ninguna persona.
**Después (2026-12-04 y 05):** se ejecutaron la suite completa de `backend` (873, 1 omitida) y los guiones restantes del emulador (detalle
en `ESTADO.md`, «Chat: viabilidad de un gasto»); sobre el teléfono y la función desplegada, ver §18.6. Antes de redactar el PR (2026-12-05)
se repitieron proxy (178 aprobadas y 26 omitidas), `typecheck`, Vitest 930, dominio del asistente 146/146 y JVM 397/105/435/432.

### 18.6 El proxy propone `viabilidad_gasto` (en código; desplegado una vez como versión 4 y **revertido**)

> **No desplegar este prompt sin medirlo antes con Gemini real.** Fusionar la rama no lo despliega: la función alojada solo cambia con el
> paso F. Estado al 2026-12-05: `asistente` en la **versión 5**, con el código de `6eb019e` (sin `viabilidad_gasto`).

#### Lo ocurrido con las versiones 4 y 5 (2026-12-04 y 05)

| Cuándo | Qué pasó | Quién lo comprobó |
|---|---|---|
| 2026-12-04 | App `prueba` de esta rama instalada en el teléfono (paso C), sin borrar datos | Claude |
| 2026-12-04 | Primer D y E del titular: «Respaldo listo», pero la copia no estaba en disco; no se sabe por qué | Reportado; la ausencia de la carpeta, Claude |
| 2026-12-04 | D y E repetidos: CLI 3.4.0, versión 3 (2026-12-02 03:47:17 UTC). Copia en disco; sus 16 `.ts` iguales a `6eb019e` salvo finales de línea; sin `deno.lock` | Claude, con autorización |
| 2026-12-05 07:17:39 UTC | F: **versión 4** con el código de `f4e84d3`. El CLI rechazó el primer intento sin `--yes` sin cambiar nada | Claude, con autorización (incluido `--yes`) |
| 2026-12-05, después de F | G: en una pregunta, el chat mostró «El asistente en línea no está disponible por ahora…». Sin reportar cuál, la hora, el código ni el registro; las demás, sin reportar | Reportado |
| 2026-12-05 07:41:50 UTC | H: se desplegó la copia de E; **versión 5**, ACTIVE | Claude, con autorización (incluido `--yes`) |
| 2026-12-05 01:03 MST (08:03 UTC) | La pregunta que había fallado, repetida una vez: respondió que enero de 2027 está a 1 mes de calendario | Reportado |

- **La causa del fallo de la versión 4 no está confirmada.** Que la versión 5 respondiera la hace sospechosa, pero no descarta un fallo
  pasajero. La revisión de sus registros (07:17 a 07:41 UTC) quedó aplazada.
- **Hipótesis sin comprobar, a partir del código:** `viabilidad_gasto` admite no traer `importe`, pero si el modelo lo envía vacío o sin
  forma de marcador, el proxy rechaza toda la respuesta (`502 FALLO_DEL_PROVEEDOR`) y la app muestra ese aviso. No se vio qué respondió Gemini.
- **Antes de volver a desplegar:** medir el prompt nuevo con Gemini real sin desplegar (incluidas preguntas de viabilidad sin importe),
  corregir lo que salga, y pedir permiso de nuevo.
- La vuelta atrás desde la copia (H) quedó **probada** en el sentido de que desplegó sin error y el asistente respondió una pregunta
  (reportado). El CLI no informó que subiera `deno.lock` en F ni en H.

#### Qué cambia en el código

- `propuesta.ts`: cuarta herramienta; `meses` obligatorio e `importe` opcional, solo como marcador. Las fechas de calendario se calculan
  como en las demás (`fecha-calendario.ts`).
- `prompt.ts`: describe cuándo usarla («si es posible, si puede, si le alcanza o si cabe un gasto o un plan»), acota `simular_gasto` a
  «qué pasa o cómo queda su dinero» y explica «el mes que entra» = `"1"`. **El prompt cambió: la medición anterior con Gemini (65 de 65,
  §17) no vale para este texto.** Efecto buscado pero sin medir: «¿Puedo gastar X…?» debería pasar a viabilidad.
- Sin migración, sin secretos nuevos y sin cambio de modelo.
- **La app personal no usa este proxy.** En los APK `debug` y `release` de `com.finsana.app` compilados desde esta rama no hay permiso de
  internet, ni el cliente del proxy, ni la ruta del chat; sí van las clases del núcleo (incluida la constante `viabilidad_gasto`), sin
  nada en la app que las llame. El cliente solo está en `src/prueba`.
- **Orden obligatorio:** primero la app, después el proxy. La app instalada antes de esta rama rechaza `viabilidad_gasto` («No pude
  entender bien tu pregunta») y esa consulta se descuenta. La app nueva con el proxy anterior sigue funcionando como antes.

#### Orden exacto

1. Comprobaciones en la PC (paso A).
2. **App:** compilar con la configuración real, comprobar el APK e instalarlo en el teléfono (pasos B y C).
3. **Proxy:** preparar la terminal, respaldar lo desplegado y desplegar (pasos D, E y F).
4. Probar desde el teléfono (paso G). Si falla, volver atrás (paso H).
5. Cerrar (paso I).

#### Pasos de despliegue (ejecutados una vez, ver la tabla de arriba; cada nueva ejecución requiere permiso del titular)

Sin `supabase login` ni `link`; sin `--no-verify-jwt` (`config.toml` mantiene `verify_jwt = true`). Si el CLI pide confirmación, se responde
a mano; ejecutado por un agente no puede preguntar y exige `--yes`, que requiere autorización expresa. **La carpeta de respaldo de la
ejecución anterior ya existe** (copia de la versión 3): el paso E se detiene a propósito; no sobrescribirla sin revisarla. El paso F
**no se ejecuta sin la medición con Gemini real**.
Todo en PowerShell. **Ante el primer resultado inesperado, detenerse.**

**A. Comprobaciones previas**

```powershell
$repo = 'C:\Users\jesus\finsana-tramo3'
git -C $repo branch --show-current          # feat/chat-viabilidad
git -C $repo status --short                 # sin salida
Set-Location "$repo\servicio-asistente"
npm test                                    # 0 fallos
```

**B. Compilar la app `prueba`** (usa `android/local.properties`; el APK que dejan las pruebas usa una URL ficticia y **no sirve**).
El `<ref>` del paso D tiene que ser el del mismo proyecto que `supabase.url` en ese archivo (`https://<ref>.supabase.co`); lo comprueba el
titular sin copiar claves. Pegar el bloque entero, en la ventana del paso A: borra el APK anterior antes de compilar y, si la compilación
falla, se detiene sin revisar nada y sin dejar un APK viejo que instalar. Debe terminar con «APK listo».

```powershell
. {
  $apk = "$repo\android\app\build\outputs\apk\prueba\app-prueba.apk"
  if (Test-Path $apk) { Remove-Item $apk -Confirm:$false -ErrorAction Stop }
  Set-Location "$repo\android" -ErrorAction Stop
  .\compilar.ps1 assemblePrueba
  if ($LASTEXITCODE -ne 0) { throw 'La compilacion fallo: no seguir' }
  if (-not (Test-Path $apk)) { throw 'La compilacion no dejo el APK: no seguir' }
  $tmp = Join-Path $env:TEMP ('fs-apk-' + [guid]::NewGuid())
  Add-Type -AssemblyName System.IO.Compression.FileSystem -ErrorAction Stop
  [IO.Compression.ZipFile]::ExtractToDirectory($apk, $tmp)
  $ficticio = [bool](Get-ChildItem $tmp -Filter *.dex | Select-String -SimpleMatch 'ejemplo.invalid' -List)
  Remove-Item $tmp -Recurse -Force -Confirm:$false
  "APK con URL ficticia: $ficticio"
  if ($ficticio) { Remove-Item $apk -Confirm:$false; throw 'El APK usa la URL ficticia: no instalar' }
  'APK listo'
}
```

**C. Instalar en el teléfono** (conserva los datos; sin desinstalar)

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices                              # anotar la serie del telefono
$serie = '<serie>'
& $adb -s $serie install -r --user 0 $apk   # debe decir Success
```

Si falla por firma o por cualquier otro motivo: detenerse y **no desinstalar**. Después, abrir la app `prueba`: la sesión y los datos
siguen, el chat vacío menciona «si un gasto o un plan cabría» y «Modo guiado» ofrece «¿Cabe un gasto?».

**De D a I: pegar UN bloque cada vez, en la misma ventana.** Cada bloque va dentro de `. { … }`: PowerShell lo lee entero antes de
ejecutarlo, así un error detiene el resto del bloque, la petición del token no se traga la línea siguiente y las variables quedan para el
bloque siguiente. Pegar dos bloques juntos pierde esa protección. Estos pasos no usan `<serie>`. El paso C va antes que F.

**D. Terminal para el proxy.** Sustituir `<ref>` **solo en la línea `$ref`** (los 20 caracteres que aparecen en la dirección del panel,
`https://supabase.com/dashboard/project/<ref>`; el mismo proyecto que `supabase.url`). El token lo escribe el titular cuando se le pide:
no va en archivos ni en el chat, y necesita `edge_functions_write` y `edge_functions_read`. El proyecto del plan gratuito puede estar
pausado por inactividad (§9): si es así, se reactiva antes desde el panel. Debe mostrar la versión 3.4.0 y la función `asistente`.

```powershell
. {
  $ref = '<ref>'
  if ($ref -cnotmatch '^[a-z]{20}$') { throw 'Falta poner el ref del proyecto en $ref' }
  $repo = 'C:\Users\jesus\finsana-tramo3'
  $proxy = "$repo\servicio-asistente"
  $cli = 'C:\Users\jesus\finsana\servicio-asistente\.herramientas\supabase-3.4.0\supabase.exe'
  $respaldo = 'C:\Users\jesus\finsana-proxy-respaldo'
  $respaldoListo = $false
  $env:SUPABASE_HOME = "$proxy\.herramientas\home-supabase"
  New-Item -ItemType Directory -Force $env:SUPABASE_HOME | Out-Null
  $env:SUPABASE_ACCESS_TOKEN = [Net.NetworkCredential]::new('', (Read-Host -AsSecureString 'Token de Supabase')).Password
  & $cli --version
  & $cli functions list "--remote=$ref"
  if ($LASTEXITCODE -ne 0) { throw 'No se pudo listar las funciones' }
}
```

**E. Respaldar lo desplegado.** Debe terminar con «Respaldo listo». La disposición que deja la descarga se comprobó el 2026-12-04
(`supabase\functions\asistente` y `_compartido`). Además de ese mensaje, comprobar que los archivos están en disco. Si el bloque se detiene,
no desplegar hasta revisarlo.

```powershell
. {
  if (Test-Path $respaldo) { throw 'La carpeta de respaldo ya existe: no se sobrescribe' }
  New-Item -ItemType Directory -Force "$respaldo\supabase" | Out-Null
  Copy-Item "$proxy\supabase\config.toml" "$respaldo\supabase\"
  & $cli functions download asistente "--remote=$ref" --use-api --workdir $respaldo
  if ($LASTEXITCODE -ne 0) { throw 'La descarga fallo: no desplegar' }
  Get-ChildItem "$respaldo\supabase\functions" -Recurse -File | Select-Object -ExpandProperty FullName
  $indice = "$respaldo\supabase\functions\asistente\index.ts"
  $propuesta = "$respaldo\supabase\functions\_compartido\propuesta.ts"
  if (-not (Test-Path $indice) -or -not (Test-Path $propuesta)) { throw 'El respaldo no tiene la estructura esperada: no desplegar' }
  if (Select-String -Path $propuesta -SimpleMatch 'viabilidad_gasto' -Quiet) { throw 'Lo desplegado ya incluye viabilidad_gasto: revisar antes de seguir' }
  $respaldoListo = $true
  'Respaldo listo'
}
```

**F. Desplegar** (solo con la app nueva ya instalada, paso C)

```powershell
. {
  if (-not $respaldoListo) { throw 'No hay respaldo comprobado: no se despliega' }
  & $cli functions deploy asistente "--remote=$ref" --use-api --workdir $proxy
  if ($LASTEXITCODE -ne 0) { throw 'El despliegue fallo' }
}
```

**G. Probar desde el teléfono** (gasta 4 de las 20 consultas del día). Ante el primer resultado inesperado, detenerse.

| Pregunta | Se espera |
|---|---|
| «¿es posible viajar a Miami el mes que entra?» | «Disponible estimado hasta…» con «Indicar el costo», o el aviso de que faltan saldos o meses cerrados |
| «¿Qué pasa si gasto 500 dentro de 2 meses?» | «Si gastas $500.00 en…», o el aviso de que faltan saldos |
| «¿Qué mes es dentro de 3 meses?» | «Hoy es…» y el mes que corresponde |
| «¿Cómo está el clima?» | «Solo puedo ayudarte con lo que está en la lista:» con tres puntos; el primero, ver si un gasto cabría |

**H. Volver atrás**, solo si algo falla, con el respaldo:

```powershell
. {
  if (-not $respaldoListo) { throw 'No hay respaldo comprobado' }
  & $cli functions deploy asistente "--remote=$ref" --use-api --workdir $respaldo
  if ($LASTEXITCODE -ne 0) { throw 'La vuelta atras fallo' }
}
```

Solo si el respaldo no sirve, desplegar el proxy de `main` anterior a esta rama (puede no ser idéntico a lo que estaba desplegado):

```powershell
. {
  git -C $repo worktree add --detach C:\Users\jesus\finsana-proxy-anterior 6eb019e
  if ($LASTEXITCODE -ne 0) { throw 'No se pudo crear la copia anterior' }
  & $cli functions deploy asistente "--remote=$ref" --use-api --workdir C:\Users\jesus\finsana-proxy-anterior\servicio-asistente
}
```

Después, repetir la pregunta de la simulación. La app nueva funciona con el proxy anterior; el modo guiado no depende del proxy.

**I. Cerrar** (siempre, también si algo falló)

```powershell
Remove-Item Env:SUPABASE_ACCESS_TOKEN
```
