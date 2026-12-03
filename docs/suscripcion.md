# FinSana: suscripción y política de acceso (alcance B)

**Estado:** S0 aprobado con ajustes (A1 a A11 resueltos, ver §9). Es una especificación: no hay código, esquema ni configuración cambiados por este documento.
**Alcance anterior:** el alcance A (personalización por cuenta) está implementado y publicado (`docs/personalizacion.md`).
**Fuera de este alcance:** funciones neuronales, rediseño visual general, sincronización entre teléfonos, y cualquier envío de datos financieros a un servidor.

---

## 0. Qué es y qué no es

FinSana procesa los datos financieros **solo en el teléfono**. El alcance B añade una **variante comercial** con un modelo de cobro mixto:
una compra inicial que incluye 365 días de acceso a las funciones completas y, después, una suscripción anual para mantener el acceso a
**crear análisis nuevos con el motor**, a las actualizaciones y al soporte.

- **No** es un candado sobre los datos: lo ya creado se puede ver, editar y exportar siempre, con o sin derecho, con o sin red, con o sin Google.
- **No** cambia la app personal, que sigue igual y gratuita.
- **No** envía datos financieros a ningún lado.

---

## 1. Reglas que no cambian

1. Los datos financieros nunca salen del teléfono.
2. La exportación y el acceso a lo ya creado funcionan sin derecho, sin red y sin Google.
3. El derecho vigente solo gobierna **un acto**: crear análisis nuevos con el motor.
4. La app personal no cambia y sigue gratuita.
5. El servicio de derechos no registra ni copia el correo.
6. El token de renovación de la sesión no se guarda en la base financiera.
7. La compra inicial dura **365 días desde la compra**.
8. La renovación se comunica como acceso continuo a análisis nuevos, actualizaciones y soporte; **nunca** como requisito para conservar o exportar los datos ya creados.
9. Nada se borra, ni se cifra de forma irreversible, ni se bloquea el acceso a lo ya creado por caducidad, cancelación o reembolso.

---

## 2. Estado verificado en el código (punto de partida)

| Hecho | Consecuencia para el diseño |
|---|---|
| La sesión de Supabase de la variante `prueba` vive solo en memoria (`SesionEnMemoria`); cada arranque en frío exige iniciar sesión y, por tanto, red | La sesión persistente (D13) es un cambio real de comportamiento, que solo debe aplicar a la variante comercial |
| Los datos de cada cuenta están en un SQLite propio (`finsana-<SHA-256 del UID>.db`) con una marca de propiedad (`propiedad_cuenta`) que no forma parte de las tablas del respaldo | Restaurar un respaldo en otra cuenta no rompe la marca (a comprobar con una prueba en S2) |
| El respaldo existe en la app personal: formato `finsana-respaldo` versión 1, esquema 4, **sin cifrar**, tope de 32 MB, con validación completa y confirmación explícita antes de restaurar | Es la base de la exportación (D18) |
| El respaldo incluye `usuario`, `deuda`, `activo`, `pasivo`, `registro_mensual`, `saldo_periodo`, `movimiento`, `analisis_financiero`, `recomendacion` y `perfil_financiero` | El JSON legible debe cubrir las mismas tablas |
| En la variante de cuentas el respaldo está denegado (`/respaldo/*`) y los archivos se rechazan | S2 lo rehabilita solo en la variante comercial |
| El manifiesto principal declara `allowBackup=false` y las reglas de extracción excluyen las copias en la nube y la transferencia entre teléfonos | El token y el derecho no viajan en copias automáticas; se mantiene así |
| La app personal no declara el permiso de internet; `prueba` sí | La variante comercial lo declara en su propio manifiesto |
| El control de acceso nativo permite 38 rutas, niega 6 a propósito y responde `401 NO_AUTENTICADO` | La puerta de derecho no puede ser ese control (significaría «inicia sesión»); es una puerta aparte con `403 DERECHO_REQUERIDO` |
| Tipos de compilación actuales: `debug`, `release` (app personal) y `prueba` (depurable, firma de depuración) | La comercial necesita su propio tipo, de release, más un gemelo depurable solo para pruebas |
| El frontend es compartido y se activa por capacidades (`window.finsanaCapacidades`) que solo inyecta la variante `prueba` | Una capacidad nueva `derechos` solo la inyecta la comercial |

---

## 3. Decisiones aprobadas

### Modelo y oferta
| # | Decisión |
|---|---|
| D1 | **Modelo mixto.** Compra inicial que incluye 12 meses de funciones completas; después, suscripción para mantener las funciones que justifiquen costo continuo |
| D2 | **Oferta inicial: compra única** que incluye 12 meses de funciones recurrentes. La vigencia es de **365 días desde la compra**, no desde el primer análisis |
| D3 | **Renovación anual.** Se comunica como acceso continuo a análisis nuevos, actualizaciones y soporte. El soporte es un canal de correo con respuesta en días hábiles; no se prometen plazos que no podamos cumplir. El precio exacto es una decisión de negocio posterior |

### Qué es gratis y qué requiere derecho
| # | Decisión |
|---|---|
| D4 | **Gratis, siempre:** crear, consultar, editar y exportar movimientos, deudas, activos, pasivos, periodos y análisis ya guardados |
| D5 | **Con derecho vigente:** crear análisis nuevos con el motor |
| D6 | **Al caducar:** solo se detiene la creación de análisis nuevos. El registro básico y la consulta siguen disponibles |
| D7 | **Respuesta de bloqueo:** `403 DERECHO_REQUERIDO`, con el estado del derecho para que la interfaz explique el motivo |

### Cómo se decide el derecho
| # | Decisión |
|---|---|
| D8 | **Comprobación en tres capas:** local (la que decide), servicio mínimo (respaldo y recuperación) y Google Play (fuente de verdad del pago) |
| D9 | **Gracia sin red de 7 días:** se conserva el último estado conocido del derecho y su vencimiento durante 7 días desde la última confirmación. Después, nivel gratuito, sin bloquear la lectura, edición ni exportación |
| D10 | **Qué cuenta como confirmación:** respuesta del servicio, o lectura de Google Play **con red** |
| D11 | **Defensa local:** el estado del derecho se firma con el Android Keystore y lleva un ancla de tiempo monótona, para detectar ediciones y cambios de reloj |
| D12 | **Reembolso o revocación:** vuelve al nivel gratuito sin tocar datos, con aviso y acceso a la exportación. Si el servicio no responde al comprar, se mantiene el derecho provisional y se corrige al sincronizar |

### Sesión, cuenta y servicio
| # | Decisión |
|---|---|
| D13 | **Sesión persistida:** se guarda el token de renovación cifrado con el Keystore para poder abrir sin red. Nunca dentro de la base financiera. Solo la **última cuenta activa** |
| D14 | **Clave del Keystore sin exigir desbloqueo del dispositivo.** Si el token se pierde, se vuelve a iniciar sesión. No se castiga a quien quita el bloqueo de pantalla |
| D15 | **El derecho se ata a la cuenta de Supabase**, mediante un identificador ofuscado. Nunca se envía el correo ni datos financieros. Cada cuenta tiene su propio derecho, y en un teléfono nuevo sigue a la cuenta por el servicio, aunque la cuenta de Google sea otra |
| D16 | **Servicio de derechos:** una función en el mismo proyecto Supabase (el de producción propio). No registra ni copia el correo. Recibe las notificaciones de Google. Guarda solo: identificador ofuscado, estado, vencimiento y la huella del token de compra |
| D17 | **Una compra, una cuenta.** Sin transferencia automática |
| D18 | **Borrado de cuenta desde la app:** lo hace una función del servicio (borrar un usuario exige privilegios de servidor; no se puede con la clave pública). Elimina la cuenta de Supabase y su fila de derechos. **No cancela la suscripción de Play**: la app lo avisa y explica que se cancela aparte. No borra datos financieros locales sin confirmación explícita |

### Exportación y respaldo
| # | Decisión |
|---|---|
| D19 | **Exportación doble:** rehabilitar el respaldo actual y ofrecer un archivo legible en **un JSON único** que incluye análisis y recomendaciones |
| D20 | **Restaurar un respaldo** en cualquier cuenta, con aviso explícito. El respaldo interno **no se cifra** (conserva el formato actual) y la app lo muestra con claridad como «en claro». El cifrado **opcional**, con contraseña propia y reversible, aplica **solo al JSON legible** (resolución de A1) |
| D21 | **Compatibilidad:** el respaldo interno sin cifrar de la variante comercial puede restaurarse en la app personal y viceversa, en ambas direcciones. Para la app personal basta su resumen y confirmación actuales; no se modifica (resolución de A3). La versión del esquema se versiona de forma conjunta entre las dos apps (resolución de A4) |
| D22 | **Recordatorio de exportar:** al primer acceso, en Más y cada 90 días sin exportar |
| D23 | **Reinstalar:** restaurar el derecho y avisar antes de desinstalar que los datos son locales, ofreciendo exportar |

### Variante y código
| # | Decisión |
|---|---|
| D24 | **Variante comercial nueva**, con su propio identificador de aplicación y su propio proyecto Supabase de producción. La app personal no cambia |
| D25 | **Código compartido:** un conjunto de fuentes común para `prueba` y `comercial`, sin cambiar el comportamiento de `prueba` |
| D26 | **Play Billing:** sí. Se incorpora la dependencia cuando llegue la implementación (S8) |
| D27 | **Primer acceso:** cuenta, cuestionario y después oferta. La oferta se puede posponer sin perder nada |
| D28 | **Pruebas de pago:** con una cuenta de Google dedicada **exclusivamente** a pruebas. Nunca la cuenta personal |
| D29 | **Identificadores provisionales (S1):** `…comercial` para la comercial y `…comercial.depuracion` para el gemelo de depuración. El identificador definitivo se decide antes de la primera subida a Play |
| D30 | **Configuración de Supabase:** propiedades `supabase.comercial.*` para la comercial (proyecto de producción). `comercialDepuracion` apunta al proyecto técnico actual. Las claves de producción no entran al repositorio ni a los registros. Durante S1 su ausencia produce un aviso; antes de publicar debe producir error |
| D31 | **Clave de firma propia** para la variante comercial, distinta de la de la app personal. La clave no entra al repositorio ni a `local.properties` |

---

## 4. Arquitectura (resumen)

```
Google Play ─► compras y suscripciones (fuente de verdad del pago)
     ├─► app comercial
     │     ├─ Billing: lee compras y lanza la compra
     │     ├─ Almacén local del derecho (archivo aparte, firmado, con ancla de tiempo)
     │     └─ Puerta de derecho en UNA ruta (crear análisis)
     └─► servicio mínimo (función en el proyecto Supabase de producción)
           └─ verifica con Google; guarda: id ofuscado · estado · vencimiento · huella del token
```

**Rutas.** Solo `POST /periodos/{mes}/analisis` requiere derecho. Todo lo demás es libre: lecturas de análisis, requisitos, saldos, cierre y
reapertura de periodos, movimientos, deudas, activos, pasivos, perfil, posponer y la exportación. Rutas nuevas, libres: `GET /derecho`,
`POST /derecho/comprar`, `POST /derecho/restaurar`. La puerta se inyecta con un parámetro de valor por omisión «siempre abierta» (como
`rutasAdicionales` en B2), de modo que la app personal queda idéntica.

**Estado local.** Un archivo por cuenta, **fuera de la base financiera y de cualquier respaldo**, con la versión del formato, el identificador
ofuscado, la fuente (compra o suscripción), el vencimiento (UTC), la última confirmación y el último estado de renovación. No guarda el
correo, ni datos financieros, ni el token de compra.

**Gracia.** Vigente por fecha y confirmado hace 7 días o menos: con derecho. Vigente por fecha pero sin confirmar hace más de 7 días: nivel
gratuito con aviso «conéctate para confirmar». Fecha vencida: nivel gratuito, sin gracia extra. Se confirma de nuevo: con derecho al instante.
La gracia sin red no es la gracia por pago fallido, que gestiona Google.

**Ciclo de vida.**

| Evento | Qué ocurre |
|---|---|
| Compra inicial | Se lanza con el identificador ofuscado, se valida la firma localmente, se verifica y ata en el servicio, se escribe el derecho local (365 días desde la hora de compra que informa Google) y se reconoce la compra dentro del plazo de Play. Una compra pendiente no da derecho |
| Servicio no disponible al comprar | Derecho provisional por la compra validada; se reconoce la compra; se corrige al sincronizar |
| Restauración | Al iniciar sesión y con un botón: se consulta el servicio y se lee Play. Una compra aún sin atar se ata a esta cuenta; una atada a otra cuenta se rechaza con un mensaje |
| Caducidad de los 365 días | Nivel gratuito sin tocar datos. Avisos previos propuestos a 30, 7 y 1 día, con la oferta de la renovación |
| Suscripción | Concede derecho hasta el vencimiento que informe Google. El derecho efectivo es el mayor entre la compra inicial y la suscripción |
| Cancelación | El acceso sigue hasta el fin del periodo ya pagado |
| Reembolso o revocación | En la siguiente sincronización (al abrir la app, como mucho una vez al día con un acceso ya confirmado) pasa a gratuito, **sin gracia**, con aviso y acceso a la exportación. La gracia de 7 días cubre solo la falta de red o un fallo temporal |
| Contracargo en revisión | La cuenta no concede derecho mientras Google lo revisa (se pregunta al servicio en cada apertura); se libera solo si Google confirma que la compra sigue válida |
| Pago fallido | Gracia y retención según el estado que informe Google |

**Asociación a la cuenta sin exponer el correo.** El identificador ofuscado es una huella SHA-256 del UID con una etiqueta fija de la app
(64 caracteres). Es seudonimización, no anonimato. El servicio **deriva el identificador desde la sesión** que recibe y nunca confía en el que
envíe el cliente. Guarda una huella del token de compra con restricción de unicidad: una compra no puede ligarse a dos cuentas. El token de
sesión lleva el correo dentro como dato interno; por eso el servicio debe vivir en el mismo proyecto Supabase y no registrarlo ni copiarlo.

**Qué sale del teléfono.**

| Sale | A quién |
|---|---|
| Datos de la compra (los habituales de Play) y el identificador ofuscado | Google |
| Sesión de Supabase (de la que el servicio toma solo el UID), token de compra (transitorio), producto, estado y vencimiento | Servicio mínimo |
| Huella del token de compra | Servicio mínimo (persistida) |

**No sale nunca:** datos financieros (movimientos, saldos, análisis, perfil, respuestas del cuestionario), el correo como campo, el UID en claro
hacia Google, ni telemetría de uso.

**Primer acceso.** Cuenta, cuestionario y revisión, oferta (se puede posponer con «Ahora no»), Inicio. Después, el estado del derecho, la compra
y la restauración viven en una entrada de Más. El aviso de que los datos son locales aparece en el primer acceso y en la pantalla de exportación;
Android no permite detectar una desinstalación, así que el aviso «antes de desinstalar» es informativo, más el recordatorio periódico.

**Exportación.** Se rehabilita el respaldo y se añade el JSON legible con deudas, activos, pasivos, movimientos, periodos, saldos y análisis
(resultado y recomendaciones). El respaldo actual no está cifrado y contiene todo en claro, y así se avisa. Funciona sin red, sin derecho y sin
Google.

**Variante comercial.** Un tipo de compilación `comercial` (sin depuración, firma de release, identificador propio) y un gemelo
`comercialDepuracion` para pruebas, que nunca se publica y es el único que lleva clientes falsos y autopruebas. Los conjuntos de fuentes
compartidos salen de `src/prueba`. Lista de rutas propia: la de `prueba`, más las de respaldo, las de derecho y la puerta en una ruta.

---

## 5. Criterios de aceptación

**Derecho y acceso**
1. Sin derecho, todo lo libre funciona y `POST /periodos/{mes}/analisis` responde `403 DERECHO_REQUERIDO`, sin tocar datos.
2. Con derecho, el análisis es idéntico al de la app personal con los mismos datos.
3. La compra inicial dura exactamente 365 días desde la compra.
4. Sin red hay 7 días de gracia desde la última confirmación; después, nivel gratuito; reconectar lo restablece.
5. Al caducar nada se borra y todo se puede exportar.
6. Cancelar la suscripción conserva el acceso hasta el fin del periodo pagado.
7. Un reembolso lleva a gratuito en la siguiente confirmación, con aviso y acceso a la exportación.
8. En un teléfono nuevo, incluso con otra cuenta de Google, el derecho vuelve por el servicio mediante la cuenta de Supabase.
9. Una compra, una cuenta: una segunda cuenta es rechazada.

**Privacidad y estado local**
10. El servicio no recibe ni registra el correo ni datos financieros (verificado por inspección del tráfico y de los registros).
11. Con la sesión persistente: se abre sin red; el token cifrado está fuera de la base financiera, de los respaldos y de las copias; solo se guarda la última cuenta activa; cerrar sesión lo borra.
12. El derecho local está firmado y tiene ancla de tiempo: editarlo o mover el reloj hace que se trate como «sin confirmar».
13. El almacén del derecho está fuera de la base y de cualquier respaldo.

**Exportación, primer acceso y avisos**
14. La exportación (respaldo y JSON legible) funciona sin derecho, sin red y sin Google. El respaldo interno va sin cifrar, se muestra claramente como «en claro» y es compatible entre la app comercial y la personal en ambas direcciones; el cifrado, opcional y reversible, es solo del JSON legible. Restaurar en cualquier cuenta pide aviso explícito.
15. Recordatorio de exportar: al primer acceso, en Más y cada 90 días sin exportar.
16. Primer acceso: cuenta, cuestionario y oferta; la oferta se puede posponer sin perder nada.
17. Avisos de caducidad previos (propuesta: 30, 7 y 1 día).

**La app personal, la variante comercial y la cuenta**
18. La app personal no cambia: sin ruta nueva, sin capacidad, sin Billing en su código y sin permisos nuevos.
19. La variante comercial de release no lleva depuración, actividades de prueba ni ganchos de simulación.
20. Borrado de cuenta desde la app: elimina la cuenta de Supabase y su fila de derechos; no borra datos financieros sin confirmación explícita; avisa de que la suscripción de Play se cancela aparte.

---

## 6. Registro de confirmaciones antes de S8 (y antes de S2, S6 y S7 donde se indica)

Todo está **pendiente**: lo escribí de memoria y hay que contrastarlo con la documentación vigente en la fecha de implementación.

### Google Play
| # | Qué confirmar | Bloquea |
|---|---|---|
| G1 | Versión actual de Play Billing y requisitos mínimos de Android | S8 |
| G2 | Cómo se declara hoy un producto de compra única y sus opciones | S8 |
| G3 | Plazo y regla de reconocimiento de compras, y qué pasa si no se reconocen | S8 |
| G4 | Límite y comportamiento del identificador ofuscado de cuenta (hoy se asume 64 caracteres) y cómo se devuelve en la API | S6, S8 |
| G5 | Endpoints de la API para compras, suscripciones y compras anuladas, y permisos de la cuenta de servicio | S6 |
| G6 | Notificaciones en tiempo real: formato, autenticación del envío, reintentos y orden de entrega | S6 |
| G7 | Estados de suscripción y duración de la gracia y la retención | S3, S6 |
| G8 | Reembolsos, contracargos y cómo aparecen en la API | S3, S6 |
| G9 | Si «compra única que incluye 12 meses y luego renovación anual opcional» cumple las políticas de pagos, y qué avisos de renovación exigen | S0, S9 |
| G10 | Comisiones vigentes por tipo de producto | negocio |
| G11 | Formulario de seguridad de datos, política de privacidad y declaraciones para apps financieras | S0 |
| G12 | Comportamiento de las consultas de compras sin red (caché de Play) | S3, S8 |
| G13 | Testers de licencia, métodos de pago de prueba y renovaciones aceleradas | S8 |
| G14 | Si exigen una vía de borrado de cuenta (dentro de la app y por web) para apps que permiten crearla | S6, S9 |

### Supabase
| # | Qué confirmar | Bloquea |
|---|---|---|
| SB1 | Si la plataforma registra encabezados de las funciones (el token de sesión lleva el correo) y cómo evitarlo | S6 |
| SB2 | Rotación del token de renovación, ventana de reutilización y errores de renovación | S7 |
| SB3 | Gestión de secretos y límites de invocaciones de las funciones | S6 |
| SB4 | Cómo se borra un usuario de forma segura desde una función (requiere privilegio de servidor) | S6 |
| SB5 | Proveedores de acceso (correo y Google), URLs de redirección y configuración del proyecto de producción | S1, S7 |

### Android
| # | Qué confirmar | Bloquea |
|---|---|---|
| AN1 | Comportamiento del Keystore sin exigir desbloqueo (D14): invalidación de claves tras cambios del sistema | S4, S7 |
| AN2 | Disponibilidad del Keystore respaldado por hardware y qué hacer si no está | S4 |
| AN3 | Derivación de clave por contraseña disponible sin dependencias nuevas (para el cifrado opcional) | S2 |
| AN4 | Reloj de arranque e identificador de arranque para el ancla monótona | S4 |
| AN5 | Que `allowBackup=false` y las reglas de extracción siguen cubriendo los archivos nuevos (token y derecho) | S4, S7 |

---

### Confirmaciones realizadas al implementar S6 y S7 (2026-11-18)

Contrastadas con la documentación vigente de Google Play y Supabase en esa fecha. Lo que **no** figura aquí sigue **pendiente**.

| # | Resultado |
|---|---|
| G5 | **Confirmado.** `purchases.subscriptionsv2.get` y `purchases.products.get` de androidpublisher v3, alcance `https://www.googleapis.com/auth/androidpublisher`. Las páginas de referencia no listan los valores de `subscriptionState` ni de `purchaseState`; el servicio los traduce con una tabla y trata todo valor desconocido como **sin derecho**. Queda por probar contra la API real. |
| G6 | **Confirmado en parte.** El mensaje de Pub/Sub trae `message.data` (base64) y `messageId`; la documentación recomienda deduplicar por `messageId` y volver a consultar la API tras cada notificación. La autenticación push usa un token OIDC (`Authorization: Bearer`): se comprueban firma, `aud`, `iss`, `email` y `email_verified`. **Confirmado después (2026-11-18, Pub/Sub push):** se acusa con 102, 200, 201, 202 o 204; cualquier otro código es un rechazo y Pub/Sub reenvía el mensaje; entre reintentos aplica un retroceso exponencial de 100 ms a 60 s. La documentación consultada **no promete orden de entrega** ni descarta duplicados (un reenvío los produce): el receptor no depende del orden (siempre vuelve a consultar a Google) y es idempotente por `messageId`. El plazo de acuse es una propiedad de la suscripción (no se fija por mensaje). |
| G7 | **Confirmado.** Tipos de notificación de suscripción (renovada, cancelada, en gracia, en retención, pausada, revocada, vencida…) y estados traducidos en `servicio-derechos/supabase/functions/_compartido/google.ts`. La duración de la gracia y la retención las configura y las informa Google: el servicio usa la fecha que devuelve. |
| G8 | **Confirmado en parte.** Existe `voidedPurchaseNotification` (suscripción o compra única, reembolso total o parcial) y `oneTimeProductNotification` de cancelación. **Contracargos (confirmado después):** llegan como `pendingRefundReviewNotification` (solo motivo `CHARGEBACK`) y piden una sugerencia con `orders.reviewrefund` **en 24 horas**. **Implementado después (2026-11-19, `docs/preparacion-publicacion.md` §5):** el aviso NO trae token de compra, pero sí el identificador ofuscado de la cuenta y el pedido; la cuenta pasa a **«en revisión»** y no concede derecho; se le responde a Google con `orders.reviewrefund` (preferencia configurable, por omisión sin preferencia); solo se libera si `orders.get` confirma el pedido como procesado y han pasado al menos 24 horas, y si Google lo reembolsó la fuente deja de dar derecho. Un contracargo **sí** se puede provocar en pruebas con la tarjeta de prueba «approves then charges back» de los testers de licencia. La revocación automática de compras que no pasan la verificación **no** se implementó (ver `docs/preparacion-publicacion.md` §5.2): hoy el servicio se niega a atarlas y no las reconoce, y Google las reembolsa sola a los 3 días. |
| G4 | **Confirmado (2026-11-18).** `setObfuscatedAccountId` está limitado a **64 caracteres** y no debe contener datos personales (un correo en claro bloquea la compra); Google recomienda un hash de un solo sentido. El identificador es SHA-256 en hexadecimal: 64 caracteres exactos. |
| G3 | **Confirmado en parte.** Google exige reconocer la compra y la reembolsa sola si no se reconoce en 3 días; recomienda hacerlo **en el servidor**. La app la reconoce desde el cliente, después de la verificación del servicio (o, si el servicio cae, tras validar la firma localmente); reconocerla desde el servidor queda como mejora. |
| SB1 | **Confirmado en parte (2026-11-18).** La documentación consultada no dice que las funciones registren cabeceras: los registros de una función contienen lo que su código escribe (más metadatos de ejecución), y los registros de la API aplican una **lista permitida** de cabeceras (no se confirmó si `Authorization` está en ella). Si se activan «log drains», esos registros salen a un tercero. Mitigación: el servicio no escribe nunca una cabecera ni el correo, solo códigos fijos (una prueba estática lo vigila). **Pendiente:** confirmar la lista permitida de cabeceras del proyecto real. |
| SB2 | **Confirmado.** Cada token de renovación sirve una vez; ventana de reutilización de 10 s por omisión; reutilizar fuera de ella revoca toda la sesión. La app guarda el token nuevo **antes** de usarlo. El caso «la respuesta se perdió y el proceso murió» queda dentro de la ventana de 10 s o exige iniciar sesión de nuevo. |
| SB3 | **Confirmado en parte.** Secretos con `supabase secrets set` (no pueden empezar por `SUPABASE_`); variables `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` y `SUPABASE_DB_URL` predefinidas. **Límites (confirmado 2026-11-18):** 256 MB de memoria, 2 s de CPU por solicitud (sin contar E/S asíncrona), 150 s (gratis) o 400 s (de pago) de reloj, 100 secretos de hasta 48 KiB, 100 funciones en el plan gratuito, registros de 10 000 caracteres y 100 eventos cada 10 s. **No figuran** el tamaño máximo de la solicitud ni cuotas de invocaciones por plan: el servicio limita por su cuenta los cuerpos (16 KiB las del usuario, 64 KiB las de Pub/Sub). Las operaciones del servicio (firmar un JWT RS256, verificar uno y unas consultas) caben con holgura en 2 s de CPU. |
| SB4 | **Confirmado.** Borrar un usuario exige la clave de servidor (`auth.admin.deleteUser`, con `shouldSoftDelete` opcional); por eso es una función del servicio. |
| AN1, AN5 | **Probado en emulador** (no es documentación): la clave del Keystore sin exigir desbloqueo funciona y, si se pierde, la sesión y el derecho se tratan como ilegibles sin tocar datos; `allowBackup=false` y las reglas de extracción excluyen el dominio de archivos. Falta probar en teléfonos físicos y tras cambios del sistema. |

---

## 7. Requisitos previos de Play Console y del proyecto de producción

Todo a confirmar y casi todo con trámites, costo o espera, por lo que conviene empezar pronto:
- Cuenta de desarrollador de Play, con verificación de identidad y la cuota de registro.
- Perfil de pagos para vender (compra y suscripción).
- Un identificador de aplicación definitivo para la comercial y la firma de apps de Play, con su paquete de publicación.
- Los dos productos: la compra única con 12 meses incluidos y la suscripción anual, con sus precios por país (decisión de negocio posterior).
- Política de privacidad en una URL pública, formulario de seguridad de datos, clasificación de contenido, público objetivo y las declaraciones para apps financieras que correspondan.
- Canal de pruebas internas y testers de licencia con la **cuenta de Google dedicada a pruebas** (D28).
- Acceso a la API de Play para una cuenta de servicio, y el tema de notificaciones en tiempo real hacia el servicio.
- Vía de borrado de cuenta (dentro de la app y un enlace web), si Play lo exige.
- Dirección pública de soporte (ver A5).
- Proyecto Supabase de producción propio, con sus proveedores de acceso, sus URLs de redirección y sus secretos.

---

## 8. Estructura prevista (S1 a S10)

| Bloque | Qué entrega | Depende de | Toca la app personal |
|---|---|---|---|
| S0 | Este documento y las confirmaciones | n/a | No |
| S1 | Variante comercial y conjunto de fuentes común, sin cambiar `prueba` | S0 | Solo mueve fuentes y añade el tipo de compilación |
| S2 | Exportación: respaldo rehabilitado, JSON legible, cifrado opcional y recordatorios | S1 | No |
| S3 | Dominio de derechos, puro | S1 | No |
| S4 | Almacén local firmado con ancla monótona | S3 | No |
| S5 | Puerta de derecho y `GET /derecho` | S4 y S2 | Un parámetro con valor por omisión en `RutasAnalisis.kt` |
| S6 | Servicio de derechos en Supabase, con notificaciones y borrado de cuenta | S3 | No (carpeta nueva) |
| S7 | Sesión persistente con el Keystore | S1 | No |
| S8 | Play Billing y cliente del servicio | S4, S6, S7 | No |
| S9 | Interfaz: primer acceso, oferta, estado y avisos | S5, S8 | Mínimo, inactivo sin capacidad |
| S10 | Regresión final del alcance B | todos | No |

**Orden de seguridad:** S5, el único bloque que puede negar algo, no se entrega antes de S2. La salida de los datos existe antes de que exista el cobro.

**Cada bloque** se entrega, como en el alcance A, con sus pruebas (unitarias, JVM, autopruebas y e2e), sus mutaciones sembradas y la comprobación de que la app personal no cambió, y no se hace commit hasta que lo apruebes.

**Cómo se prueba Play Billing sin una cuenta real de pago:** (1) un cliente de compras falso que cubre todos los estados y errores, solo en el gemelo de depuración; (2) respuestas de Google grabadas para el servicio; (3) el canal de pruebas internas con testers de licencia, que no cobran; (4) el emulador con Play Store, con la cuenta de pruebas dedicada.

---

## 9. Abiertos: resoluciones, pendientes y riesgos

### Conflictos resueltos al aprobar S0
| # | Tema | Resolución |
|---|---|---|
| **A1** | Cifrado opcional frente a compatibilidad del respaldo | **B.** El respaldo interno no se cifra y es compatible comercial↔personal en ambas direcciones, mostrando claramente que está en claro. El cifrado opcional con contraseña propia aplica solo al JSON legible (D20, D21) |
| **A2** | Borrado de cuenta de Supabase | **A.** Función del servicio; se avisa de que la suscripción de Play se cancela aparte; los datos locales solo se borran con confirmación explícita (D18) |
| **A3** | Aviso al restaurar en la app personal | **A.** El resumen y la confirmación actuales bastan; la app personal no se modifica (D21) |
| **A4** | Versión de esquema entre las dos apps | **A.** Versionado conjunto del esquema. Las reglas concretas se fijan en S2 |

### Preguntas resueltas y pendientes
| # | Estado | Resolución o pendiente |
|---|---|---|
| A5 | Pendiente (dato) | Dirección pública de soporte dedicada y distinta de la personal. La dirección exacta está pendiente y **no se escribe en este documento ni en el repositorio** |
| A6 | Pendiente (negocio) | Precio anual y moneda de la renovación, y de la compra inicial. Decisión de negocio posterior |
| A7 | Resuelto | El servicio de derechos vive en `servicio-derechos/`, en la raíz del repositorio |
| A8 | Resuelto | Se aprueba una cuenta de desarrollador de Play dedicada (presupuesto y trámites son requisitos previos, §7) |
| A9 | Aceptado | Persistencia de la sesión y muerte del proceso, como se describe: la sesión se restaura sola; «pospuesto» sigue en memoria y se pierde, y el cuestionario se vuelve a ofrecer si el perfil no está configurado |
| A10 | Aceptado | Una sola sesión persistida: se reemplaza al iniciar con otra cuenta; los datos locales de la anterior se conservan y vuelven a abrirse al iniciar sesión con ella |
| A11 | Resuelto | «Respuesta en días hábiles», sin plazo numérico. Si Play o la ley exigen uno, se fija solo con lo que de verdad pueda cumplirse |

### Riesgos
| Riesgo | Detalle |
|---|---|
| **Valor recurrente** | Lo único de pago es «crear análisis nuevos», que corre en el teléfono, más actualizaciones y soporte. Si esas dos promesas no son reales y visibles, es el punto más expuesto a reseñas negativas y contracargos. |
| **Derecho provisional** | Se concede al comprar sin respuesta del servicio. Mientras tanto, hay una ventana de abuso por reembolso, que se corrige al sincronizar (D12). |
| **Fraude local** | Root, reloj del teléfono y APK modificado. El impacto es solo ganar análisis nuevos, no acceso a datos de otras personas. |
| **Cumplimiento** | Avisos de renovación y cancelación fáciles, transparencia de lo que incluye la compra inicial, declaración de datos y política de privacidad (en México, la LFPDPPP; conviene asesoría legal). |
| **Costos** | Comisión de Google en la compra y en cada renovación; invocaciones del servicio y de las notificaciones; operar y vigilar una pieza más. |
| **Disponibilidad** | Si Google o Supabase caen, la gracia de 7 días lo cubre; los datos no se ven afectados. |
| **Complejidad de pruebas** | Billing exige canales de Play y cuentas de prueba; no se puede probar solo con el emulador y los guiones actuales. |
| **Sesión persistente** | Cambia el modelo de seguridad de la variante comercial: un token de renovación en el teléfono. Se mitiga con el cifrado del Keystore, el cierre de sesión que lo borra y la exclusión de copias. |

---

## 10. Cómo se cierra S0

S0 quedó cerrado con la aprobación de este documento y las resoluciones de §9. Las confirmaciones de §6 se hacen antes del
bloque que cada una bloquea, no antes de S1. S1 se autoriza por separado.

---

## 11. Cierre de S10 (regresión final del alcance B)

Resultado sobre el árbol final (sin push, sin cambios remotos). S10 añadió dos correcciones: el **borrado de cuenta** (criterio 20: `POST /cuenta/borrar` solo en la comercial con capacidad `derechos`, sección en «Mi acceso» con confirmación, aviso de que Google Play se cancela aparte, datos locales solo si la persona lo elige, cierre de sesión y borrado del token) y la **prueba de equivalencia del análisis** (criterio 2).

### Suites
| Suite | Resultado |
|---|---|
| Compilación limpia de las 5 variantes + APK | correcta |
| Vitest / `tsc -b` | 451 de 451 / sin errores |
| JVM personal (debug) / prueba / comercial / gemelo de depuración | 91 / 260 / 390 / 387, 0 fallos |
| Servicio de derechos (Node) | 62 de 62 |
| Autopruebas en emulador: personal / prueba / gemelo | 74 de 74 / 38 de 38 / 8 de 8 |
| e2e (29 guiones sobre los APK finales) | todos aprobados; `cuestionario-atras`, `inicio` y `modulos-personal` fallaron una vez por la interfaz del emulador y pasaron al repetir; ver límites |
| Verificador de APK | 0 fallos |
| Mutaciones S1 a S10 (incluidas Z13 y Z15) | todas detectadas; el árbol quedó idéntico antes y después |

### Criterios y evidencia
| # | Evidencia | Alcance |
|---|---|---|
| 1 | `PuertaDeDerechoTest`; e2e `comercial-depuracion`, `libre-sin-red` (403 `DERECHO_REQUERIDO`, lo demás libre) | local |
| 2 | `EquivalenciaDeAnalisisTest` (servicio real, mismos datos, cuerpos iguales personal y comercial; con la puerta cerrada no se toca nada); mutaciones Q1 y Q2 | local |
| 3, 4, 5, 6, 7 | `DerechoTest` y `CicloDeVidaTest` (compra, 365 días, gracia de 7 días, cancelación, reembolso); mutaciones M24 a M27, Q3 | local, con reloj simulado |
| 8 | `CicloDeVidaTest` (teléfono nuevo, otra cuenta de Google, también sin red); Q5 | local con servicio simulado |
| 9 | `ComprasTest`, pruebas del servicio (huella de compra clave primaria); X2, X3, X11, Z2 | local; el servicio real no se ha desplegado |
| 10 | `privacidad.test.ts`, `ClienteDelServicio` sin correo en `ComprasTest` y `BorradoDeCuentaTest`; X14, X15, Z6, B6 | local, por inspección de código y pruebas; no hay tráfico real |
| 11 | `AlmacenDeSesionTest`; e2e `sesion-persistente` y `libre-sin-red` (el token no está en la base financiera, la exportación ni el respaldo, con sesión guardada); Y1 a Y13 | local |
| 12, 13 | `AlmacenDeDerechoTest` (firma y ancla); `allowBackup=false` y reglas de extracción; M28 a M31 | local |
| 14 | `ExportacionTest`; e2e `libre-sin-red` (modo avión real, servicio caído, Play apagado, cero llamadas de red); EL1 | local |
| 15, 16, 17 | Pruebas de `RecordatorioExportacion`; Vitest `derechos.test.ts`; e2e `compra-comercial`; W1 a W7, E4 | local |
| 18, 19 | Verificador de APK, `git diff` vacío de `main`, `debug`, `release`, `test`, `backend` y `nucleo`; M4, M5, M7, M13, M38, R3 | local |
| 20 | `BorradoDeCuentaTest`, Vitest, e2e `borrado-cuenta`; B1 a B13, EB1 a EB5, F1 a F5 | local con servicio simulado |

### Qué está verificado localmente y qué requiere algo más
- **Verificado localmente:** toda la lógica de derecho, la puerta, el almacén firmado, la sesión persistente, la exportación sin derecho ni red, el borrado de cuenta, la separación de variantes y la privacidad por inspección de código.
- **Requiere despliegue o credenciales:** el servicio de derechos real (Supabase de producción, `borrar-cuenta`, notificaciones de Google), la clave de licencia de Play (`play.licenseKey`), la firma comercial, y la ejecución de las funciones en Deno y Supabase.
- **Requiere cuenta de Play:** `ClienteDePlayBilling` solo compila y nunca se ejecutó contra Google Play real; compra, renovación, cancelación y reembolso reales; la cancelación de la suscripción tras borrar la cuenta se hace en Google Play.
- **Límites declarados:** la comprobación `release` de datos del build anterior no se pudo repetir (cambia la firma entre debug y release; el resto del guion pasó: no depurable, sin red, sin puerto de depuración); `restaurar-v3` exige un respaldo como argumento y no forma parte de la batería; la revocación explícita en servidor de compras fallidas y la revisión de contracargos siguen pendientes; la librería Billing añade `com.android.vending.BILLING` y `ACCESS_NETWORK_STATE` a la comercial (sin permisos biométricos nuevos); `SesionPrueba.kt`, compartido con `prueba`, recibió una función y un gancho que allí no se usan; los textos son provisionales.
