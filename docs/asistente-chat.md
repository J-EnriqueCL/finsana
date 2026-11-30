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
- **Telemetría del CLI de Supabase (aviso del usuario, 2026-11-29):** en la v3.4.0 la exclusión de telemetría **puede no cubrir todas las rutas**. Claude no lo verificó. **Se revisa antes de iniciar sesión** (`supabase login`): hasta entonces no se
  usa ningún comando del CLI que use la red. Hoy solo se ejecutó `supabase --version`, con `DO_NOT_TRACK=1`, el proxy apuntando a un puerto muerto y la carpeta de usuario redirigida a `.herramientas/`.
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
