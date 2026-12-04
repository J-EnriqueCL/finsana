# Personalización de FinSana: cuestionario de primer uso (alcance A)

> **Cambio posterior (2026-12-04), solo en `prueba`:** el cuestionario es obligatorio la primera vez y no hay «Configurar después»
> (`plan-rediseño-visual.md` §14 y §16). Lo que sigue describe el alcance A; la comercial lo conserva.

**Estado:** **implementado y verificado** (bloques B1 a B5, commits `17dccdb`, `69e09e1`, `442c1e1`, `2fcffd7`, `203329c` y
`417caef`, del 16 y 17 de noviembre de 2026; ver «Estado de implementación y verificación» al final del §14). Base de la
redacción de esta especificación: rama `chore/frontend-validado-laptop`, commit `7f690f0`, 2026-11-16.

## 0. Qué es y qué no es este documento

- Es la especificación del **alcance A: cuestionario de primer uso y personalización** de la variante `prueba`
  (`com.finsana.app.prueba`).
- **No** describe el sistema experto completo. Aporta una parte concreta: reglas explícitas de adaptación con motivos
  visibles. El resto del sistema experto, incluida la explicabilidad de las 54 reglas difusas, queda fuera (ver §13).
- **No** implementa ni afirma redes neuronales. Hoy no existe ninguna ni reconocimiento de patrones (ver §13).
- Suscripción, rediseño visual general y funciones neuronales son **alcances separados** (§3).

## 1. Objetivos del producto (expresados por el responsable del producto)

Son requisitos expresos, tomados de su aclaración de producto. No son decisiones de diseño.

| # | Objetivo |
|---|---|
| O1 | App de finanzas de suscripción que combine lógica tradicional, lógica difusa, sistema experto y redes neuronales **solo cuando cada técnica aporte un beneficio concreto** |
| O2 | Mantener los datos y el procesamiento financiero **localmente** para priorizar su protección |
| O3 | La relación entre funcionamiento local, autenticación y suscripción debe **diseñarse explícitamente** |
| O4 | Recorrido: iniciar sesión; en el primer uso, responder preguntas para adaptar la app; revisar la configuración propuesta; entrar a una experiencia ajustada |
| O5 | Las preguntas pueden incluir conocimiento financiero, necesidades, deudas, edad (si se justifica) y qué funciones quiere usar |
| O6 | Las respuestas tienen **consecuencias visibles**: qué funciones se muestran, qué orientación se ofrece y con qué nivel de detalle se explica |
| O7 | El funcionamiento general y los dashboards actuales están bien: **no reconstruirlos sin necesidad** |
| O8 | Proponer mejoras para una experiencia más intuitiva y visualmente atractiva (alcance C, separado) |
| O9 | Ocultar una función **no borra datos ni impide reactivarla** |
| O10 | El nivel de conocimiento puede **sugerir** ajustes, pero no imponerlos |
| O11 | Distinguir **activar un módulo** de **declarar que existen deudas o una reserva**; nunca generar datos financieros por una respuesta de personalización |
| O12 | Las contradicciones entre respuestas **no se resuelven en silencio**: se explican en la revisión y se pueden corregir |
| O13 | «Una acción a la vez» **no oculta alertas**; el usuario conserva acceso a todas las recomendaciones |

## 2. Decisiones de diseño

Decisiones confirmadas por el responsable del producto durante el diseño.

| # | Decisión |
|---|---|
| D1 | Se guarda **solo la configuración confirmada**. Las respuestas de conocimiento y situación no se almacenan y no se reconstruyen después |
| D2 | El recorrido se activa **solo en la variante `prueba`**, mediante una capacidad explícita del entorno (§8) |
| D3 | El cuestionario es **por cuenta y por dispositivo**. No se promete recuperación tras reinstalar |
| D4 | No cambia la **prioridad, el contenido ni el cálculo** de las recomendaciones: solo su presentación |
| D5 | Se audita el significado y el efecto actual de las preferencias antes de mapear preguntas. No se redefinen en silencio. Las etiquetas del estilo de orientación sí cambian (D12) |
| D6 | «No sé» y «Prefiero no decir» representan incertidumbre. No son una afirmación financiera y no activan ni desactivan nada |
| D7 | La explicabilidad de las 54 reglas difusas **queda fuera** de A |
| D8 | Sugerencias **preseleccionadas, identificadas («Sugerido») y revisables** |
| D9 | Tras otro inicio de sesión o la muerte del proceso, el cuestionario se **ofrece de nuevo solo si el perfil sigue sin configurar y la apertura actual no está pospuesta**. Un perfil confirmado y conservado en la base evita repetirlo |
| D10 | La capacidad se inyecta al abrir la WebView de la variante `prueba` (§8) |
| D11 | Se **conserva temporalmente** la dependencia actual Análisis → Deudas y Reserva, explicando que no es una exigencia del motor y que no crea datos |
| D12 | Etiquetas nuevas del estilo de orientación: «Destacar una acción», «Varias opciones», «Destacar solo lo importante» |
| D13 | Se aprueba la **intención** de los efectos visibles. Las ubicaciones exactas se confirman al planificar la implementación |
| D14 | Una **ruta explícita en memoria** para registrar «Configurar después» (§9). Usa el mismo control de acceso, validación y vigencia de la apertura. **No se autoriza un canal especial que omita el validador** |
| D15 | Los cambios del botón «Analizar» de Inicio y del acceso a análisis guardados quedan **bajo la capacidad** en este alcance. Corregir esas incoherencias en la app personal es un trabajo aparte |
| D16 | **Regla de congelación** (§6): las sugerencias nuevas no sobrescriben elecciones ni valores ya revisados |

## 3. Alcances

| Alcance | Contenido | Estado |
|---|---|---|
| **A. Cuestionario y personalización** | Este documento | Especificado, sin implementar |
| **B. Suscripción y política de acceso** | Qué ocurre sin suscripción; relación entre sesión, suscripción y uso local (O3) | **Separado.** Requiere diseño propio |
| **C. Mejoras visuales** | Propuestas de intuición y estética (O8) | **Separado.** Se presentan aparte |
| **D. Funciones neuronales futuras** | Caso candidato de §13 | **Separado.** Solo si una línea base lo justifica |

Ninguno de B, C o D entra en la implementación de A.

## 4. Estado actual verificado

Verificado por lectura del repositorio. Lo que no se ejecutó se indica expresamente.

| Hecho | Detalle |
|---|---|
| Perfil existente | Tabla `perfil_financiero` por cuenta (`Migraciones.kt`): `enfoque`, `vista`, `explicacion` y cinco módulos (Gastos, Deudas, Reserva, Inversiones, Análisis). `GET /perfil` devuelve `configurado` y `perfil`. Sin fila, la app se comporta como siempre |
| Reglas del perfil | Gastos siempre activo. Análisis exige Deudas y Reserva (núcleo y CHECK de SQLite) |
| `GET` y `PUT /perfil` | Están en `ControlRestrictivoPrueba.RUTAS_PERMITIDAS` (37 rutas) y las implementa `RutasPerfil.kt` |
| Guardado atómico | `PerfilService.reemplazar` usa `transacciones.escritura` (UPDATE si ya hay perfil, INSERT si no). Resultado esperado: perfil nuevo, **completo o ausente**; perfil existente, **versión anterior completa o versión nueva completa**; nunca un perfil parcialmente actualizado. Leído, no probado con una muerte real del proceso |
| `PUT` sin cuerpo en el frontend | Verificado por lectura (`http.ts`, `transporte.ts`, `ValidadorSolicitud.kt`): se envía con `cuerpo: null`, el validador lo acepta (solo `GET` y `DELETE` rechazan cuerpo) y la respuesta `204` se entrega sin cuerpo |
| `addDocumentStartJavaScript` | Existe en la dependencia actual `androidx.webkit:webkit:1.17.1` (se añadió en la 1.9.0), por lo que no hace falta actualizar nada. Exige `WebViewFeature.isFeatureSupported(DOCUMENT_START_SCRIPT)` antes de usarlo; la documentación oficial **no fija una versión mínima de WebView**. WebView del emulador de pruebas: 145.0.7632.218 (Android 17, API 37). No se ejecutó la comprobación de soporte en la app |
| Caso sin recomendaciones | Con el motor real y el `finsana.fcl` actual no se alcanzó: en un barrido de 28 044 puntos de la región sin alertas ni acciones posibles, y de 7 098 puntos del dominio completo (malla gruesa), ninguno produjo una lista vacía (salud mínima 43,3; riesgo máximo 50,0). Con niveles forzados a mano, el generador sí devuelve una lista vacía. Es un barrido y no una prueba exhaustiva |
| **`enfoque`, `vista`, `explicacion`** | **Ningún efecto visible hoy.** Solo se guardan y se editan en Mi perfil (búsqueda en todo `frontend/src`) |
| Módulos Deudas, Reserva, Inversiones | **No ocultan nada.** Solo condicionan el acceso a Análisis |
| Único efecto actual del perfil | La entrada «Análisis de mi situación» en Más (`accesoAnalisis`) |
| Dependencia Análisis → Deudas y Reserva | Es una regla del perfil. **El motor no la exige**: una reserva de 0 es una cobertura válida de 0 (`docs/analisis.md` §1) |
| Significado actual de las preferencias | Solo está en las etiquetas de `MiPerfil.tsx` |
| Capacidad de entorno | **No existe.** Solo existe `window.finsanaNativo`, que indica «estoy en Android» |
| Estado «pospuesto» | **No existe** |
| Inicio: botón «Analizar» | Siempre visible, aun con un perfil que desactiva el análisis. Es una incoherencia actual con Más |
| Más con Análisis apagado | Muestra «No disponible» **sin enlace a los análisis ya guardados**: por la interfaz quedan sin acceso |
| Ciclo de vida de la WebView | Una apertura de cuenta es una `generacion` de `ControladorDeSesion`. La WebView se recrea si cae el renderizador (`alFallarElRenderizador` llama a `recreate()`); la rotación no recrea la actividad (`configChanges`) |
| No auditado línea por línea | Periodos y el asistente de Analizar |

**Incompatibilidades con el modelo actual:**

- **I1.** Los documentos dicen que el perfil «solo cambia qué se muestra», pero hoy casi no cambia nada. Cumplir O6 exige construir los efectos.
- **I2.** Activar Deudas o Reserva solo desbloquea Análisis. Quien no tiene deudas y quiere analizar debe activar el módulo sin tener datos. Es compatible con O11 si la interfaz lo explica y no crea ninguna deuda.
- **I3.** El cuestionario necesita una capacidad de entorno y un estado «pospuesto» que hoy no existen.
- **I4.** La etiqueta «Una sola acción a la vez» sugiere ocultar el resto. Se renombra (D12).

## 5. Preguntas

Seis preguntas. Las de la Parte 1 solo sugieren; las de la Parte 2 son las decisiones y se guardan. No se pregunta la **edad**:
hoy ninguna regla la usaría, y se añadiría solo si una regla futura la necesita, con su motivo visible. Gastos siempre está activo
y no tiene pregunta.

**Parte 1: sobre ti (sugieren, no imponen)**

| # | Pregunta | Respuestas | Propósito | Sugiere |
|---|---|---|---|---|
| 1 | ¿Qué tanto conoces de finanzas personales? | Principiante / Intermedio / Avanzado / Prefiero no decir | Calibrar el vocabulario | Principiante → vista Sencilla y estilo «Destacar una acción». Avanzado → vista Detallada. Resto → sin sugerencia |
| 2 | ¿Qué te gustaría lograr primero? | Controlar mis gastos / Salir de deudas / Formar mi reserva / Ahorrar más / Ver todo | Dar foco | Se guarda como `enfoque`. Sugiere activar el módulo correspondiente |
| 3 | ¿Cuáles de estas situaciones aplican hoy? (varias) | Tengo deudas / Tengo dinero apartado para emergencias / Tengo inversiones / Ninguna / No sé | Orientar sin declarar nada | Sugiere activar módulos. **No crea datos y no se guarda** |

**Parte 2: cómo quieres usar la app (decisiones; se guardan)**

| # | Pregunta | Respuestas | Se guarda en |
|---|---|---|---|
| 4 | ¿Qué funciones quieres usar? | Casillas: Deudas, Reserva, Inversiones, Análisis. Gastos fijo y activo | `moduloDeudas`, `moduloReserva`, `moduloInversiones`, `moduloAnalisis` |
| 5 | ¿Cuánto detalle quieres ver? | Sencilla / Detallada | `vista` |
| 6 | ¿Cómo prefieres recibir la orientación? | Destacar una acción / Varias opciones / Destacar solo lo importante | `explicacion` |

- **Valores neutros** si las respuestas son «No sé» o «Prefiero no decir»: vista Sencilla, estilo «Varias opciones»; los módulos
  quedan como se elijan en la pregunta 4.
- **Módulos neutros apagados.** Un módulo que nadie sugirió ni eligió queda **desactivado**: sin ninguna indicación solo Gastos
  queda activo (enfoque «Ver todo», vista Sencilla, estilo «Varias opciones»). Es la propuesta mínima del cuestionario y difiere
  del borrador inicial del formulario de Mi perfil, que parte de «ver todo». Las sugerencias solo **activan** módulos, nunca
  desactivan. Un campo sin sugerencia se muestra como «valor neutro» y, una vez mostrado, queda congelado.
- **Nada se aplica sin confirmación.** Las sugerencias aparecen preseleccionadas con la etiqueta «Sugerido» (D8).

### Contradicciones

La revisión no resuelve ninguna en silencio. Cada una aparece marcada, con sus opciones, y «Confirmar» queda desactivado hasta
resolver todas.

| # | Contradicción | Opciones |
|---|---|---|
| C1 | Pide Análisis y no activa Deudas. Se explica que el análisis necesita el módulo activo, que puede activarse sin tener deudas, que no se crea ninguna y que no es una exigencia del motor | Activar Deudas y mantener Análisis / Quitar Análisis |
| C2 | Pide Análisis y no activa Reserva. Igual, y se añade que el análisis tomará 0 de reserva si no se marca una | Activar Reserva y mantener Análisis / Quitar Análisis |
| C3 | Enfoque «Salir de deudas» con Deudas desactivadas | Activar Deudas / Cambiar el enfoque |
| C4 | Enfoque «Formar mi reserva» con Reserva desactivada | Activar Reserva / Cambiar el enfoque |
| C5 | «Tengo deudas» con Deudas desactivadas | Activar Deudas / Mantenerlo desactivado (queda confirmado) |
| C6 | «Ninguna» junto con otra situación marcada | Corregir la pregunta |

Avanzado con vista Sencilla, o Principiante con vista Detallada, **no son contradicciones**: el conocimiento solo sugiere.

### Ejemplos de revisión

**Sin conflictos**

> Revisión de tu configuración
> - Enfoque: Controlar mis gastos. *Elegido por ti.* [Cambiar]
> - Funciones activas: Gastos (siempre), Reserva. *Elegido por ti.* [Cambiar]
> - Detalle: Sencilla. *Sugerido por tu respuesta de conocimiento. Puedes cambiarlo.* [Cambiar]
> - Orientación: Destacar una acción. *Elegido por ti.* [Cambiar]
>
> Ocultar una función no borra tus datos y puedes reactivarla en Más → Mi perfil. [Confirmar]

**Con conflicto C1**

> ⚠ Elegiste «Análisis de mi situación», pero no activaste Deudas. El análisis necesita ese módulo activo (el motor no lo
> exige: es una regla del perfil). Si lo activas aunque no tengas deudas, no se crea ninguna.
> ○ Activar Deudas y mantener el análisis ○ Quitar el análisis por ahora
> [Confirmar] (desactivado hasta elegir)

**Con respuestas «No sé»**

> - Funciones: Gastos (siempre). *No indicaste tus situaciones: no se activó ninguna por tu respuesta.* [Cambiar]
> - Detalle: Sencilla. *Valor neutro: no indicaste tu nivel.* [Cambiar]

## 6. Edición, sugerencias y repetición

**Origen de cada campo:** `ACTUAL` (viene del perfil vigente), `SUGERIDO` o `ELEGIDO`.

**Regla de congelación (D16).** Un campo ya mostrado al usuario no vuelve a cambiar por una respuesta anterior.
- Al cambiar una respuesta anterior se recalculan solo los campos **aún no visitados**, porque nadie los vio.
- Para un campo ya visto, la revisión muestra: «Tu nueva respuesta sugeriría X; mantienes Y», con «Usar la sugerencia».
- Una sugerencia nueva **nunca** sobrescribe en silencio una elección ni un valor ya revisado, incluso uno que se vio y se aceptó.

**Repetir el cuestionario:**
- Parte del **perfil vigente**: enfoque, módulos, vista y estilo aparecen con origen `ACTUAL`.
- Las preguntas de **conocimiento y situación** (1 y 3) pueden responderse de nuevo, pero son **opcionales y empiezan sin
  respuesta**. No se reconstruyen respuestas anteriores (D1). **Omitirlas conserva la configuración vigente.**
- Si se responden, sus sugerencias aparecen solo como **notas con «Aplicar»**; nunca se preseleccionan sobre el valor vigente.
- Si el resultado es idéntico al perfil vigente, **no se escribe**.
- Los conflictos C1 a C6 se aplican también al quitar Deudas o Reserva con Análisis activo: se muestran y exigen elegir.
- **Contradicciones heredadas (excepción precisa).** Si el perfil vigente ya contiene C3 (enfoque «Salir de deudas» con Deudas
  desactivadas) o C4 (enfoque «Formar mi reserva» con Reserva desactivada), que Mi perfil hoy permite, esa contradicción **no**
  bloquea ni cuenta como cambio **mientras los dos campos implicados conserven el origen `ACTUAL`**. Que el valor final
  coincida con el original no basta: si la persona elige de nuevo el enfoque o el módulo, aunque sea el mismo valor, o aplica una
  sugerencia sobre alguno, el campo deja de ser `ACTUAL` y rige la detección normal. C1, C2, C5 y C6 nunca son heredadas.
- **Preparar la revisión.** Antes de mostrar la revisión, una operación pura (`prepararRevision`) muestra todos los campos aún
  no visitados (toman la sugerencia vigente o quedan neutros) y devuelve el borrador actualizado. Desde ahí todo lo revisado
  queda congelado: cambiar después una respuesta anterior solo genera una sugerencia pendiente. `revisar()` no tiene efectos.
- **`prepararRevision` es requisito previo de `confirmar` en el primer uso.** `confirmar` comprueba que los siete campos del
  cuestionario estén mostrados. Si falta alguno, no devuelve «escribir» ni «sin cambios»: devuelve «bloqueado» con el motivo
  `REVISION_SIN_PREPARAR`, un mensaje y la lista de campos no vistos, sin lanzar error. Así nunca se escribe un valor neutro que la
  persona no haya visto. En una repetición todos los campos nacen vistos, por lo que el requisito no cambia ese caso. Un bloqueo
  por contradicciones lleva el motivo `CONFLICTOS`.

**Cancelar**, en cualquier pantalla incluida la revisión: no hay escritura, el perfil vigente queda intacto (también
`actualizado_en`) y el borrador se descarta.

## 7. Recorrido de pantallas

1. **Acceso** con Supabase (ya existe); abre la cuenta por UID.
2. **Comprobación de primer uso** (solo con la capacidad): `GET /perfil` de la base de la cuenta. Si `configurado = true`, va
   directo a Inicio. Si es `false` y la apertura no está pospuesta (§9), empieza el cuestionario.
3. **Bienvenida:** 6 preguntas cortas, los datos quedan en este teléfono, todo se puede cambiar. Botones «Empezar» y «Configurar después».
4. **Preguntas 1 a 6**, una por pantalla, con progreso y «Atrás».
5. **Revisión** de la configuración propuesta, con el motivo de cada ajuste, «Cambiar» en cada línea y resolución de conflictos.
6. **Confirmar:** un único `PUT /perfil`. Si falla, se permanece en la revisión sin perder el borrador.
7. **Inicio personalizado:** una nota indica qué se muestra y qué se ocultó, y cómo cambiarlo en Más → Mi perfil.

**Botón «Atrás» del sistema.** Cada paso del cuestionario es una entrada del historial, de modo que «Atrás» del sistema se comporta igual
que el botón «Atrás» de la pantalla:
- **Dentro del cuestionario**, retrocede un paso (de la revisión a la pregunta 6; de una pregunta a la anterior; de la pregunta 1 a la
  bienvenida), conservando el borrador mientras la pantalla siga montada.
- **Desde la bienvenida**, no hay paso anterior: deja la app en segundo plano, sin cancelar, escribir ni cerrar la sesión.
- **Tras cancelar, confirmar o posponer**, no vuelve a un paso cuyo borrador ya no existe: el historial del recorrido se limpia al salir.
- **Si se llegó desde Más**, «Atrás» desde la bienvenida regresa a Más.

## 8. Capacidad de personalización

`FinanzasPruebaActivity` inyecta, al inicio de cada documento y solo para el origen local, un objeto de solo lectura
`window.finsanaCapacidades = { personalizacion: true, personalizacionPospuesta: <booleano> }`. El valor de
`personalizacionPospuesta` se lee del estado de la apertura (§9) cada vez que se crea una WebView. Cada variante puede añadir
capacidades de nombre simple mediante `CapacidadesWeb.script(pospuesta, extras)`: la variante `prueba` añade `asistente`
(Etapa 4 del chat, 2026-12-01) y las comerciales `exportacion` y `derechos`. El lector del frontend solo interpreta las dos claves
de este documento e ignora las demás.

**Bajo la capacidad** (los siete cambios nuevos):
1. La oferta del cuestionario en primer uso.
2. La entrada «Personalizar mi app».
3. Las etiquetas nuevas del estilo de orientación en Mi perfil.
4. Los efectos de `vista`, `explicacion` y `enfoque`.
5. Plegar o retirar los accesos de **creación** según los módulos.
6. Condicionar el botón «Analizar» de Inicio al perfil (D15).
7. El enlace a los análisis guardados cuando el módulo Análisis está apagado (D15).

**Por defecto, sin capacidad** (app personal, web, navegador): el comportamiento actual del código, incluido el único efecto
actual del perfil (la entrada de Más).

**Aislamiento: lo que se puede prometer.** El frontend es compartido, así que el código nuevo viajará **inactivo** dentro del APK
personal y de la web. Lo que se promete es un comportamiento comprobado, no que los archivos no cambien: las pruebas actuales
(Vitest y los e2e de la app personal) más pruebas nuevas que renderizan cada componente tocado **sin capacidad** y verifican el
comportamiento de hoy.

**Requisitos de la inyección.** Se usa `WebViewCompat.addDocumentStartJavaScript(webView, script, setOf(MainActivity.ORIGEN))`:
- Requiere `androidx.webkit` 1.9.0 o superior; la dependencia actual es la 1.17.1.
- Se llama solo si `WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)` es verdadero (el mismo patrón
  que la actividad ya aplica a `WEB_MESSAGE_LISTENER`). Sin esa comprobación lanzaría `UnsupportedOperationException`.
- Se llama **antes** de `loadUrl()`, con las mismas reglas de origen que `addWebMessageListener`. El script debe ser corto,
  porque bloquea la carga de la página hasta terminar.

**Verificado en tiempo de ejecución (2026-12-02):** la WebView del emulador Pixel_9 (Android 17, SDK 37, Chrome/157.0.8103.50)
soporta `DOCUMENT_START_SCRIPT` y la capacidad existe tras la carga (`capacidades-prueba.mjs`, 10 de 10). La documentación
oficial no fija una versión mínima de WebView, así que en otros dispositivos solo se sabrá en tiempo de ejecución. Si no está
soportada, la capacidad queda ausente y rige el comportamiento por defecto (sin cuestionario). No es un error. En un teléfono
plegable Samsung con Android 17 (WebView 157.0.8103.50) `capacidades-prueba.mjs` también pasó 10 de 10 el 2026-12-02; otros
dispositivos siguen sin verificar.

## 9. Estado «pospuesto» y ciclo de vida

**Qué hace «Configurar después»:** no escribe nada en la base y no crea fila de perfil. Entra a Inicio con el comportamiento
actual. Durante la misma apertura de cuenta no se vuelve a ofrecer, aunque se recree la pantalla o la WebView. Siempre queda
visible «Personalizar mi app» en Más.

**Estado en memoria aislado por apertura.** Un objeto `EstadoDeApertura(generacion, pospuesto)` se crea junto con los
servicios de la cuenta, en `alAutenticar` (la `generacion` cambia en cada sesión), y se descarta en `olvidar` y
`finalizarCierre`. Vive solo en memoria: nunca en la base, `localStorage` ni `sessionStorage` (el origen de la interfaz es el
mismo para todas las cuentas, así que un `localStorage` filtraría la marca entre cuentas). Es accesible desde el hilo principal
(la inyección) y desde el hilo de datos (la ruta): usa un indicador atómico.

| Situación | Resultado |
|---|---|
| Recreación de la WebView, **pospuesto** en la misma apertura | No se vuelve a ofrecer |
| Recreación de la WebView, **sin posponer y perfil sin configurar** | Se ofrece desde el principio; el borrador se pierde |
| Recreación de la WebView durante la **repetición de un perfil ya configurado** | Se descarta el borrador y se conserva el perfil vigente. No se reabre el cuestionario |
| Cerrar sesión y volver a entrar (misma cuenta u otra) | Apertura nueva, con `pospuesto` en falso. El cuestionario se ofrece **solo si el perfil de esa cuenta sigue sin configurar**. Un perfil confirmado y conservado en la base evita repetirlo (D9) |
| Muerte del proceso | Se pierde todo el estado en memoria, incluido `pospuesto`. Al volver a entrar rige la misma regla: se ofrece solo si el perfil sigue sin configurar. Un perfil confirmado y conservado en la base evita repetirlo |
| Muerte durante el `PUT /perfil` (perfil nuevo) | Perfil completo o ausente (transacción). Si queda ausente, se ofrece de nuevo |
| Muerte durante el `PUT /perfil` (perfil existente) | Versión anterior completa o versión nueva completa; nunca un perfil parcialmente actualizado |
| Rotación de pantalla | No recrea la actividad; no cambia nada |

**Regla general de oferta.** El cuestionario se ofrece **solo cuando se cumplen las dos condiciones**: el perfil de la cuenta
sigue sin configurar (`configurado = false`) y la apertura actual no está pospuesta. En cualquier otro caso no se ofrece de
forma automática; «Personalizar mi app» sigue disponible.

**Cierre de cuenta.** El objeto se descarta, la WebView se destruye (el borrador y las respuestas mueren con ella) y las
respuestas tardías se descartan por el mecanismo actual (`SesionPrueba.vigente(generacion)`). Un `PUT /perfil` en curso termina
entero en la base de la cuenta anterior o no se ejecuta (la petición en cola recibe 401). La cuenta siguiente nace con un
estado limpio: nada del cuestionario, sus borradores o sus resultados tardíos se aplica a ella.

## 10. Ruta de «Configurar después»

| Aspecto | Definición |
|---|---|
| Método y ruta | `PUT /api/v1/personalizacion/pospuesto` (plantilla del router: `/personalizacion/pospuesto`) |
| Cuerpo y parámetros | **Ninguno.** Cualquier cuerpo o parámetro de consulta se rechaza con 400 (`CUERPO_INVALIDO` o `PARAMETRO_INVALIDO`) y no cambia el estado. Así el frontend **no puede enviar** un UID ni una generación |
| Respuesta | `204` sin contenido |
| Qué hace | Marca `pospuesto = true` en el `EstadoDeApertura` ligado a los servicios de la cuenta abierta. No escribe en SQLite |
| Repetida | **Idempotente**: siempre `204`, sin efecto adicional |
| Cuenta que afecta | La que selecciona el lado nativo. La ruta usa el `EstadoDeApertura` de los servicios por los que pasó la petición; **no** acepta un UID o una generación del frontend como autoridad |
| Sin sesión, sesión bloqueada o cuenta cerrada | `401 NO_AUTENTICADO` del despachador (`vigente()`), sin ejecutar la ruta |
| En cola cuando se cierra la cuenta | `401` y no se ejecuta (comprobación de vigencia en el hilo de datos) |
| Ya ejecutándose cuando se cierra | Termina (solo cambia una marca en memoria que se descarta con la apertura) |
| Respuesta tardía | Se descarta si la sesión ya no es vigente |
| Otros métodos | Los deniega el control de acceso (401), como cualquier ruta no listada |
| App personal | La ruta **no** se registra: responde 404 |

**Validación y control:** pasa por `ValidadorSolicitud`, `ControlRestrictivoPrueba` (se añade como ruta 38 de la lista
permitida) y `ApiLocal`. No hay canal especial.

**Cambio propuesto en `Servicios.kt`** (compartido con la app personal; cambio acotado en `main`):
- **Firma actual:** `Servicios(almacen, reloj, tokenCsrf, bytesFcl, contexto, archivos, verificarHilo, control)`.
- **Firma propuesta:** el mismo constructor con un parámetro nuevo **al final y con valor por omisión vacío**,
  `rutasAdicionales: List<Ruta> = emptyList()`. El router se construye como las rutas comunes más `rutasAdicionales`.
- **Quién suministra la ruta:** solo `FabricaServiciosDeCuenta.invoke` (variante `prueba`), que ya construye un `Servicios` por
  cuenta. Cada apertura crea un `EstadoDeApertura` nuevo y pasa `rutasAdicionales = listOf(rutaPospuesto(estado))`.
  `ServiciosDeCuenta` conserva ese estado y lo cierra junto con la guardia de la cuenta.
- **Cómo se evita registrarla en la app personal:** los demás constructores (`Composicion.kt` y la autoprueba `Marco.kt` de debug)
  no pasan el parámetro y toman la lista vacía. El código de la ruta y de `EstadoDeApertura` vive solo en `src/prueba/`.
- **Rutas duplicadas:** hoy `ApiLocal` toma en silencio la primera coincidencia. Se comprobó que las 43 rutas actuales no repiten
  ningún par (método, plantilla). `Ruta` expondría su plantilla (hoy es solo un parámetro del constructor) y `ApiLocal`
  rechazaría al construirse cualquier par repetido con `IllegalArgumentException` que lo nombre. Una cuenta con rutas duplicadas
  fallaría al abrirse, y eso lo detectan las pruebas antes de llegar a un usuario. La ruta nueva no se solapa con ninguna plantilla
  existente.
- **Pruebas de regresión del cambio:** JVM (`ApiLocal` rechaza un par repetido y acepta rutas sin duplicados; el manejador de la
  ruta con un estado simulado); autopruebas de la app personal (siguen en verde y un caso nuevo comprueba que
  `PUT /personalizacion/pospuesto` responde 404); autopruebas de la variante `prueba` (la lista de rutas pasa a 38 permitidas y
  6 denegadas); comprobación de que la cadena `personalizacion/pospuesto` no aparece en el APK personal; y mutaciones sembradas
  (registrar la ruta también en la app personal, no cerrar el estado con la cuenta, aceptar cuerpo, compartir el estado entre
  cuentas).
- **Dato a tener en cuenta:** la autoprueba `SuiteSesion` ensambla su propia lista de rutas (no usa la de `Servicios`). Debe
  actualizarse para incluir la ruta nueva; la que exige que cada ruta del router esté en la lista de permitidas o en la de
  denegadas a propósito debe contarla.

## 11. Efectos visibles

**Intención aprobada (D13).** Las ubicaciones concretas se confirman al planificar. Todo es presentación: ningún cálculo, prioridad
ni contenido cambia (D4). Todo está bajo la capacidad (§8).

| Preferencia | Efecto |
|---|---|
| `vista` Sencilla / Detallada | En Inicio, la tabla por categoría queda tras «Ver tabla» en Sencilla y abierta en Detallada. En el detalle de un análisis, «Datos usados», «Indicadores» y «Reglas activadas» quedan plegados en Sencilla y abiertos en Detallada. No se quita ningún dato |
| `explicacion` | Ver «Alertas» abajo |
| `enfoque` | Una tarjeta de acceso en Inicio hacia lo elegido. Solo es un atajo adicional. Destinos en «Atajo del enfoque» (abajo) |
| Módulos Deudas, Reserva, Inversiones apagados | Se retiran accesos de **creación**; ver la auditoría |

### Alertas: tres zonas

| Zona | Contenido | Regla |
|---|---|---|
| **Alertas** | Todas las de tipo ALERTA, completas (título, explicación, evidencia plegada como hoy) | Visibles y abiertas **en todos los estilos**. Nunca se reducen a un contador ni se pliegan. El aviso actual de alertas permanece |
| **Acción destacada** | La primera recomendación de tipo ACCION según la prioridad actual | Solo si hay al menos una acción. Etiqueta «Empieza por aquí» |
| **Resto** | Las demás acciones y las informativas | Pueden plegarse bajo «Otras recomendaciones (n)», con acceso total |

| Estilo | Alertas | Acción destacada | Resto |
|---|---|---|---|
| Destacar una acción | Abiertas | Sí | Plegado |
| Varias opciones | Lista actual, sin cambios | No | Lista actual |
| Destacar solo lo importante | Abiertas | No | Plegado solo cuando hay alertas. Sin alertas, las acciones e informativas se muestran abiertas |

Cada tarjeta conserva su número de prioridad original en cualquier agrupación.

| Caso | Qué se muestra |
|---|---|
| Alertas y acciones | Las tres zonas |
| Alertas, sin acciones | Alertas, y «Resto» solo si hay informativas. Sin acción destacada ni encabezados vacíos |
| Sin alertas, con acciones | Sin zona de alertas ni aviso de alertas. Acción destacada y resto |
| Sin alertas ni acciones, solo informativas | Se muestran abiertas, porque serían todo el contenido |
| Sin ninguna recomendación | «Este análisis no generó recomendaciones», con la nota de que su ausencia no garantiza seguridad financiera. El aviso aparece en **los tres estilos**, incluido «Varias opciones». Sin capacidad o sin perfil, la lista vacía sigue como hoy |

**El caso «sin ninguna recomendación» no se alcanzó con el motor real.** En una comprobación con el `finsana.fcl` actual y el
generador real, sin modificar ninguno de los dos (28 044 puntos de la región sin alertas ni acciones posibles y 7 098 puntos del
dominio completo con malla gruesa), ninguna combinación produjo una lista vacía: sin alertas ni acciones, la salud siempre llegó
al menos a MEDIA y el riesgo nunca llegó a ALTO, por lo que `MANTENER_PLAN` siempre se emitió. La rama existe en el generador
(con niveles forzados a mano devuelve una lista vacía), pero es un barrido y no una prueba exhaustiva: un cambio futuro del FCL
podría abrir el caso. Por eso la interfaz **conserva el estado vacío como caso defensivo**, y se prueba con una lista de
recomendaciones vacía simulada, no con un escenario real.

### Auditoría de Inicio y Mis cuentas (secciones y accesos que cambiarían)

**Inicio** (`Resumen.tsx`)

| Sección o acceso | Hoy | Cambio propuesto |
|---|---|---|
| Encabezado, selector de mes, «Resultado del mes», Ingresos y Salidas | Fijo | Ninguno |
| Movimientos recientes | Incluye pagos de deuda | Ninguno. Los registros existentes siguen visibles |
| «Ver detalle del mes» | Gastos, **Pagos de deuda reales**, tasa de excedente, categorías (gráfica y tabla), «Cierre y análisis» | Vista Sencilla: tabla por categoría tras «Ver tabla». Son cifras reales y no se quitan |
| «Cierre y análisis» y «Último análisis» | Muestra siempre el último análisis | Con Análisis apagado, una línea con acceso a «Análisis guardados» y a Mi perfil |
| Botón «Analizar {mes}» | **Siempre visible** | Condicionado a `accesoAnalisis`; si no está disponible, se explica y se ofrece activar (como Más) |
| Botón fijo «Registrar movimiento» | Fijo | Ninguno |
| Atajo del `enfoque` | No existe | Una tarjeta de acceso |

**Atajo del enfoque (destinos).** Una sola tarjeta en Inicio, solo con la capacidad y con perfil configurado. Es un acceso adicional:
no cambia ningún contenido ni cálculo.

| Enfoque | Destino de la tarjeta |
|---|---|
| Controlar mis gastos | Movimientos |
| Salir de deudas | Mis cuentas, pestaña «Deudas» |
| Formar mi reserva | Mis cuentas, pestaña «Activos y reserva» |
| Ahorrar más | Mis cuentas, pestaña «Activos y reserva» |
| Ver todo | Sin tarjeta |

Si el módulo al que apunta el enfoque está apagado («Salir de deudas» con Deudas apagado, «Formar mi reserva» con Reserva apagada), la
tarjeta lleva a «Funciones desactivadas» para reactivarlo, en lugar de a una función retirada. La pestaña pedida solo se selecciona si
está habilitada: una pestaña oculta nunca se selecciona (criterio 31).

**Mis cuentas** (`Patrimonio.tsx`)

| Sección o acceso | Hoy | Cambio propuesto |
|---|---|---|
| Pestaña inicial | Fija en «Deudas» | La primera pestaña habilitada; nunca una oculta |
| Pestaña «Deudas», «Nueva deuda» | Siempre | Con Deudas apagado se retira solo «Nueva deuda». **La lista, «Editar», «Actualizar saldo» y «Mostrar inactivas» permanecen** si hay deudas. Sin datos, la pestaña se pliega en «Funciones desactivadas» |
| «Marcar como reserva» | En activos líquidos | Con Reserva apagada se retira solo **marcar**. El distintivo y «Quitar de la reserva» permanecen en los ya marcados |
| «Nuevo activo» tipo Inversión | Siempre | Con Inversiones apagado se retira la opción al **crear**. Un activo de inversión existente conserva tipo, edición y visibilidad |
| Pestaña «Otros pasivos» | Siempre | Sin cambios; ningún módulo la controla |

**Otras pantallas**

| Pantalla | Hoy | Cambio propuesto |
|---|---|---|
| Formulario de movimiento | «Pago de deuda» siempre disponible | Con Deudas apagado se retira solo al **crear**. Al editar un pago existente se conserva |
| Lista y filtros de Movimientos | Tres tipos | Ninguno |
| Más | Con Análisis apagado: «No disponible», sin enlace a análisis guardados | Añadir «Ver análisis guardados»; «Personalizar mi app»; «Funciones desactivadas (n)» con reactivar. «Funciones desactivadas» **solo retira accesos de creación**: los registros existentes siguen **visibles, editables, consultables y contando en los cálculos**. Reactivar cambia solo la configuración del perfil, tras confirmar el conjunto completo de lo que se activará |
| Barra de navegación | Cuatro enlaces | Ninguno |
| Periodos y asistente de Analizar | No auditados línea por línea | Sin cambios en A |

**Principio común:** se retira solo un acceso de **creación**. Ningún registro existente deja de ser visible, editable ni
consultable, y los cálculos siguen contándolo.

## 12. Perfil local por cuenta y funciones ocultas

- El perfil vive en `perfil_financiero`, dentro de la base de la cuenta (una por UID). No sale del teléfono; Supabase solo autentica.
- Ocultar o reactivar un módulo **no modifica ningún dato financiero** (deudas, activos, pasivos, saldos, movimientos, periodos ni
  análisis) y no impide reactivar. Lo que sí puede cambiar es **la configuración del perfil**, y solo mediante una confirmación
  del usuario. Los datos ocultos siguen contando en los cálculos y la app lo avisa, como hoy.
- «Análisis de mi situación» nunca desaparece del todo: queda «No disponible» con el motivo y un acceso para activar lo que falta.
- Reinstalar o cambiar de teléfono vuelve a pedir el cuestionario; no se promete recuperar nada (D3).

## 13. Responsabilidad de cada técnica

| Técnica | Responsabilidad | Estado |
|---|---|---|
| Lógica tradicional | Fórmulas de indicadores, validaciones, umbrales y reglas de integridad | Existe |
| Lógica difusa | Diagnóstico gradual de salud y riesgo (54 reglas, Mamdani con COG) | Existe. Su explicabilidad (texto legible de cada regla activada) **queda fuera de A** (D7) |
| Sistema experto | Reglas explícitas de adaptación (respuestas → configuración) con motivo visible, y las 8 reglas de recomendación | Las 8 recomendaciones existen. Las reglas de adaptación son nuevas y entran en A. **No es la totalidad del sistema experto** |
| Redes neuronales | Ninguna responsabilidad en A | **No existen ni se afirma que reconozcamos patrones** |

**Caso candidato para redes neuronales (alcance D, futuro):** sugerir la categoría de un movimiento a partir de su descripción, con
un modelo pequeño que corra localmente. Validación: primero una línea base con reglas de palabras clave; medir cuántas sugerencias
acepta el usuario sin corregir; adoptar el modelo solo si supera la línea base por un margen fijado de antemano, con costo
aceptable de tamaño y batería. Se desconoce si habrá volumen suficiente de movimientos por cuenta: debe medirse antes.

## 14. Criterios de aceptación

**Respuestas y perfil**
1. Cada respuesta produce la propuesta esperada (una prueba por regla). El conteo de deudas, activos, saldos, movimientos y análisis es idéntico antes y después de cualquier recorrido, repetición o cancelación.
2. Las contradicciones C1 a C6 se detectan, se muestran con su motivo y bloquean «Confirmar» hasta resolverse; ninguna se resuelve en silencio.
3. «No sé» y «Prefiero no decir» no activan ni desactivan nada.
4. Dos cuentas no comparten perfil.
5. El `PUT /perfil` es atómico, probado con un fallo simulado en el medio del guardado: con un perfil nuevo queda **completo o ausente**; con un perfil existente queda la **versión anterior completa o la versión nueva completa**. Nunca un perfil parcialmente actualizado.
6. Ocultar y reactivar un módulo con datos existentes no modifica ningún dato financiero (deudas, activos, pasivos, saldos, movimientos, periodos ni análisis; se comparan los registros antes y después). La configuración del perfil cambia solo tras confirmar, y reactivar la restaura.
7. Los análisis y las recomendaciones son idénticos con cualquier perfil (se amplía la prueba existente).
8. Sin cambios de esquema, de backend ni del motor. Las pruebas actuales siguen en verde.

**Edición y sugerencias**
9. Cambiar una respuesta anterior no modifica un campo ya visitado; se muestra la nota y «Usar la sugerencia» lo aplica solo si se pulsa.
10. Repetir el cuestionario parte del perfil vigente. Las preguntas 1 y 3 empiezan sin respuesta y son opcionales; omitirlas conserva la configuración vigente.
11. Cancelar (en preguntas y en revisión) no produce escritura: la fila del perfil queda igual, incluido `actualizado_en`, y los datos financieros no cambian.
12. Repetir sin cambios no escribe.

**«Configurar después» y ciclo de vida**
13. «Configurar después» no escribe y deja la base sin fila de perfil ni cambios en los datos financieros.
14. Se conserva tras la recreación de la WebView en la misma apertura (se simula la caída del renderizador) y no se conserva tras cerrar sesión ni tras `am force-stop`. Tras cualquiera de los dos, el cuestionario se ofrece solo si el perfil sigue sin configurar; con un perfil confirmado y conservado en la base no se vuelve a ofrecer.
15. Recreación: pospuesto → no se ofrece; sin posponer y perfil sin configurar → se ofrece desde el principio; repetición de un perfil configurado → se descarta el borrador y se conserva el perfil vigente.
16. Cierre de cuenta: el cuestionario, su borrador y cualquier respuesta tardía quedan invalidados. Con Ana abierta, un `PUT /perfil` en curso al cerrar termina entero en la base de Ana o no se ejecuta, y la base de Beto queda sin cambios (ni su perfil ni sus datos financieros). `pospuesto` de Ana no se hereda a Beto.

**Ruta `PUT /personalizacion/pospuesto`**
17. Existe solo en la composición de la variante `prueba`; la app personal responde 404.
18. Figura en la lista de rutas permitidas (38). La prueba «cada ruta del router está en permitidas o denegadas» se actualiza y pasa. `/respaldo/*` y `POST /auth/logout` siguen denegados.
19. Sin cuerpo: `204` y marca `pospuesto`. Repetida: `204`, sin cambio adicional.
20. Cualquier cuerpo (incluido uno con UID o generación) o parámetro: `400` y sin cambio de estado.
21. Sin sesión, tras cerrar la cuenta o con la sesión bloqueada: `401` y sin efecto. Una petición en cola al cerrar no se ejecuta, y la respuesta tardía se descarta.
22. Otros métodos sobre la misma ruta quedan denegados por el control.

**Capacidad y presentación**
23. Capacidad ausente: Inicio, Mis cuentas, Más, el formulario de movimiento, Mi perfil y el detalle de análisis se comportan como hoy (pruebas de render sin capacidad, Vitest y los e2e actuales de la app personal).
24. El APK personal no inyecta la capacidad (se comprueba el script inyectado o el manifiesto).
25. Alertas: con cada estilo, todas las alertas aparecen completas y abiertas. Se prueban los cinco casos; el de cero recomendaciones se prueba con una lista vacía simulada, porque no se alcanzó con el motor real en los barridos realizados; no se demostró su imposibilidad (§11).
26. Cada recomendación conserva su número de prioridad original en cualquier agrupación.
27. Las tres preferencias (`vista`, `explicacion`, `enfoque`) tienen un efecto visible comprobado en la interfaz real.
28. Accesos de creación retirados: con cada módulo apagado y datos existentes, esos registros siguen visibles, editables y consultables (Deudas con deudas y pagos, Reserva con un activo marcado, Inversiones con un activo de inversión).
29. Con Análisis apagado, los análisis ya guardados siguen alcanzables desde Más.
30. El botón «Analizar» de Inicio respeta el perfil bajo la capacidad y queda como hoy sin ella.
31. La pestaña inicial de Mis cuentas es la primera habilitada, nunca una oculta.

### Estado de implementación y verificación

Verificado el 2026-12-02 en el emulador Pixel_9 (Android 17), con Supabase simulado y APK compilados del árbol de esa fecha.

| Bloque | Commit | Pruebas que lo cubren (resultado) |
|---|---|---|
| B1 reglas | `17dccdb` | Vitest `personalizacion.test.ts` (parte de 823 de 823) |
| B2 capacidad y «pospuesto» | `69e09e1` | `capacidades-prueba.mjs` 10 de 10; `capacidades-personal.mjs` 4 de 4; `SuitePerfil` 8 de 8; `SuiteSesion` 4 de 4 |
| B3 cuestionario | `442c1e1` | `cuestionario-prueba.mjs` 17 de 17; `cuestionario-atras.mjs` 5 de 5; `cuestionario-personal.mjs` 4 de 4 |
| B4a accesos | `2fcffd7` | `modulos-prueba.mjs` 17 de 17; `modulos-personal.mjs` 7 de 7 |
| B4b presentación | `203329c` | `presentacion-prueba.mjs` 10 de 10; `presentacion-personal.mjs` 5 de 5 |
| B5 regresión | `417caef` | `regresion-prueba.mjs` 11 de 11; `sesion-prueba.mjs` 15 de 15 |

Además, pruebas JVM (101 en depuración, 379 en `prueba`), Vitest 823 de 823 y `tsc` sin errores. El APK personal de depuración no
contiene las clases `EstadoDeApertura` ni `CapacidadesWeb`. La cadena de la ruta `personalizacion/pospuesto` aparece en un solo
archivo dex de ese APK, el mismo que contiene `SuitePerfil` y `AutopruebasActivity`; que sea el literal de la prueba negativa de
depuración (`SuitePerfil`) es una **inferencia por coincidencia de dex, no una comprobación símbolo a símbolo**. **Límites:** la tabla recoge un solo
emulador; después, el mismo día, siete guiones pasaron también en un teléfono real (ver `docs/ESTADO.md`). Sin APK `release`;
no se probó la muerte real del proceso durante el guardado del perfil.

## 15. Restricciones temporales y pendientes

**Restricciones temporales (se mantienen por decisión):**
- Dependencia Análisis → Deudas y Reserva (D11). Relajarla afectaría al núcleo, a SQLite y a PostgreSQL, y sería un alcance aparte.
- Cuestionario por cuenta y dispositivo, sin recuperación tras reinstalar (D3).
- Sin sincronización, respaldo ni persistencia de sesión: se vuelve a ofrecer el cuestionario en cada inicio de sesión **mientras el perfil siga sin configurar** y la apertura no esté pospuesta (D9). Un perfil confirmado y conservado en la base evita repetirlo.

**Pendientes y riesgos:**
- ~~Confirmar al planificar la implementación las ubicaciones concretas de los efectos (D13) y los detalles de §10.~~ Implementado en B2 a B4 (commits `69e09e1`, `442c1e1`, `2fcffd7` y `203329c`); no se contrastó D13 ni §10 línea a línea.
- ~~Verificar en tiempo de ejecución que la WebView soporte `addDocumentStartJavaScript` (§8).~~ Cerrado para el emulador Pixel_9 (ver §8). El envío de un `PUT` sin cuerpo desde `http.ts` ya tiene su prueba Vitest (`frontend/src/api/capacidades.test.ts:109`) y su e2e (`capacidades-prueba.mjs`, paso «PUT /personalizacion/pospuesto sin cuerpo: 204»).
- El frontend compartido llevará código inactivo en el APK personal y la web (§8).
- Si se añaden preferencias con efecto real que hoy no existen, es diseño nuevo, aquí acotado a la presentación.
- La interfaz compartida no tiene revisión de textos legales.
- **Fuera de este alcance:** corregir en la app personal el botón «Analizar» de Inicio y el acceso a análisis guardados (D15); la suscripción; el rediseño visual general; las funciones neuronales; la explicabilidad de las 54 reglas; respaldo, sincronización y persistencia de sesión.
- **No verificado:** muerte real del proceso durante el guardado del perfil; comportamiento en otros teléfonos y versiones de Android; los guiones de la app personal en un teléfono real.

## 16. Referencias

- `docs/ESTADO.md`: «Perfil financiero, Etapa 1» y etapas 3 y 4 de FinSana Prueba.
- `docs/analisis.md`: precondiciones, recomendaciones y explicación del análisis.
- `docs/modelo-financiero.md`: conceptos y fórmulas.
- `android/app/src/prueba/kotlin/com/finsana/app/cuentas/ControlRestrictivo.kt`: lista de rutas permitidas.
- `android/app/src/prueba/kotlin/com/finsana/app/sesion/`: sesión, despachador y actividad de la variante `prueba`.
- `frontend/src/util/perfil.ts` y `frontend/src/pages/MiPerfil.tsx`: reglas y edición actuales del perfil.
