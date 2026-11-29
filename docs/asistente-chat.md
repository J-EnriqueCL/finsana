# Asistente de chat: decisiones registradas (Etapa 0)

Estado: **decisiones del usuario incorporadas, pendiente de su revisión final**. Solo registra decisiones. No hay código ni
cambios de comportamiento, y nada de esto está implementado ni probado. Se redactó a partir del plan aprobado por etapas el
2026-11-29; el usuario revisó el borrador y fijó veinte decisiones (§10). Lo que sigue sin decidir va en §9.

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
| 2 en adelante | Proxy, integración en la app, variante local | Sin plan detallado ni autorización |

No se avanza de etapa sin aprobación. Cada etapa compila y pasa pruebas antes de seguir. Sin commit ni push hasta que se autorice.

## 8. Lo que este documento no cambia

Motor difuso, FCL, niveles, umbrales, textos de recomendaciones, `VersionModelo`, migraciones (esquema v6), derecho de compra,
backend y el comportamiento de la app personal.

## 9. Pendientes por decidir

- **Ubicación y nombre del extractor**: propuesta `ExtractorDeImportes.kt` en el núcleo (§4); no la fijó el usuario.
- Textos de avisos y del descargo («información educativa y general, no asesoría personalizada») y de las plantillas.
- Texto exacto de la respuesta del asistente guiado a preguntas fuera de lista y a importes no reconocidos (el comportamiento ya
  está decidido; falta la redacción, §5).
- Evaluación del riesgo de inyección de instrucciones desde el texto del usuario hacia las herramientas.
- Dónde se guardan los contadores de cuota y fallos (solo usuario, día y número) y cómo se reinician (etapa del proxy).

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
