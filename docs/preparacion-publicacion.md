# FinSana: preparación para publicar (propuestas para revisión)

**Estado: borrador para revisión. No implementa nada.** No se creó ninguna cuenta, producto, precio ni proyecto, y no se tocó código. Las partes marcadas «Verificar» dependen de documentación o consolas externas que hay que contrastar el día que se ejecuten.

Decisiones ya tomadas que este documento respeta: identificador `com.finsana.app.comercial`; primera versión comercial `versionName 1.0.0` y `versionCode 1`; cuenta de Play a nombre personal; firma de Play Console con clave de subida propia; precio y moneda pendientes de decisión de negocio; alcance D pospuesto.

---

## 1. Propuesta de dirección pública de soporte

Requisito: dedicada, distinta de la personal, que se pueda escribir en la ficha de Play, en la política de privacidad y en la app («soporte por correo con respuesta en días hábiles»).

| Opción | Costo | Ventajas | Inconvenientes |
|---|---|---|---|
| **A. Cuenta de correo nueva y dedicada** (por ejemplo, una cuenta gratuita con nombre tipo `finsana.soporte`, sujeta a que esté libre) | Gratis | Inmediata; sin dominio; se separa de lo personal | Menos profesional; si se pierde el acceso se pierde el soporte; el nombre exacto hay que comprobar que esté disponible |
| **B. Alias en un dominio propio** (por ejemplo, `soporte@` de un dominio de FinSana) | Costo anual del dominio y, quizá, del correo | Profesional; el alias puede reenviarse a cualquier buzón y cambiarse sin tocar la app | Requiere comprar y configurar un dominio |

**Recomendación:** empezar con la opción A para el canal interno y las pruebas, y pasar a B antes de producción si se compra un dominio. Como la dirección va escrita en la app y en la ficha, cambiarla después obliga a publicar una versión nueva; por eso conviene decidirla antes de la primera subida pública.

La dirección exacta **no se escribe en el repositorio** (decisión A5 de [suscripcion.md](suscripcion.md)): se pondrá como configuración o texto de la ficha al ejecutarse.

---

## 2. Borrador de política de privacidad

Es un borrador técnico basado en lo que el código hace hoy. **No es asesoría legal.** Antes de publicar conviene que lo lea alguien con criterio legal para su país, y debe coincidir exactamente con la ficha de Play (formulario de seguridad de datos).

Marcadores entre `[ ]` los completa usted.

> **Política de privacidad de FinSana**
> Última actualización: `[fecha]`
>
> **Quién es responsable.** FinSana es una app de finanzas personales con fines educativos. Responsable: `[nombre completo]`. Contacto: `[dirección de soporte]`.
>
> **Tus datos financieros se quedan en tu teléfono.** Los movimientos, deudas, activos, pasivos, periodos, saldos y análisis que registras o calculas se guardan solo en este teléfono. FinSana no los envía a ningún servidor, no los sincroniza y no los comparte. El análisis se calcula en el propio teléfono.
>
> **Qué se envía fuera del teléfono (solo en la versión con cuenta y compra).**
> 1. *Tu cuenta.* Para iniciar sesión se usa un servicio de acceso de terceros (Supabase). Ese servicio guarda los datos propios de una cuenta, como tu correo y el método con el que entras (correo y contraseña, o tu cuenta de Google si eliges esa opción). `[Completar con lo que el proveedor indique.]`
> 2. *Tu acceso para crear análisis nuevos.* Nuestro servicio de derechos guarda únicamente: un identificador derivado de tu cuenta que no contiene tu correo, si tu compra o suscripción está vigente y hasta cuándo, y una huella (no el token) de tu compra y, solo mientras Google revisa un cargo de tu compra, el identificador de ese pedido. No recibe ni guarda tu correo, tus datos financieros ni datos de uso.
> 3. *Tus compras.* Los pagos los procesa Google Play. FinSana no ve ni guarda datos de tu tarjeta. Google nos informa del estado de la compra o la suscripción (activa, cancelada, reembolsada).
>
> **Qué no hace FinSana.** No tiene publicidad, no usa herramientas de análisis de uso ni rastreo, no vende datos y no usa tus datos financieros para entrenar modelos.
>
> **Tus archivos de respaldo y exportación.** Los archivos que exportas los guardas tú. El respaldo no está cifrado; la exportación legible puede cifrarse con una contraseña propia. Guárdalos en un lugar que controles.
>
> **Conservación y borrado.** Puedes borrar tu cuenta desde la app: se elimina tu cuenta y tu acceso en nuestro servicio. Tus datos financieros del teléfono se conservan, salvo que elijas borrarlos también. Borrar la cuenta no cancela una renovación de Google Play: se cancela aparte desde Google Play. Si desinstalas la app, los datos del teléfono se eliminan con ella.
>
> **Menores.** FinSana no está dirigida a menores de `[edad]`.
>
> **Cambios.** Si esta política cambia, se actualizará la fecha y, si el cambio es importante, se avisará en la app.
>
> **Contacto.** `[dirección de soporte]`. Respuesta en días hábiles.

**Puntos que debe decidir o verificar antes de publicar:**
- Nombre de la persona responsable y país (cambia la ley aplicable y los derechos de acceso o supresión que haya que mencionar).
- Si el proveedor de acceso o Google conservan datos por su cuenta (se describe, no se controla).
- Dónde alojar la política en una URL pública y estable (Play la exige).
- Que cada frase siga siendo cierta: si en el futuro se añade telemetría, el alcance D o cualquier envío de datos, esta política debe cambiar primero.
- Declaraciones de «seguridad de datos» y «apps financieras» de la consola de Play.

---

## 3. Textos definitivos que requieren su aprobación

Hoy están como provisionales o fueron escritos antes de la decisión de publicar. Los de derechos y legales no se cambian sin su aprobación.

| # | Dónde | Texto actual (resumen) | Qué decidir |
|---|---|---|---|
| T1 | Garantía de datos (`GARANTIA_DE_DATOS`) | «Tus datos son tuyos y están solo en este teléfono. Ver, editar y exportar … funciona siempre …» | Aprobar tal cual; debe coincidir con la política |
| T2 | Qué incluye la compra (`QUE_INCLUYE_LA_COMPRA`) | «12 meses de acceso para crear análisis nuevos … Registrar, consultar y exportar es gratis …» | Aprobar; puede necesitar precio |
| T3 | Promesa de renovación (`PROMESA_DE_RENOVACION`) | Acceso continuo a análisis nuevos, actualizaciones y soporte por correo en días hábiles | Aprobar; depende de la dirección de soporte |
| T4 | Nota de precio (`NOTA_DE_PRECIO`) | «El precio y la moneda los muestra Google Play al comprar» | Aprobar (no se fija precio en la app) |
| T5 | Restaurar (`NOTA_DE_RESTAURAR`) | «Si ya compraste … se recupera con tu cuenta: no se cobra otra vez» | Aprobar |
| T6 | Borrar cuenta (`BORRAR_CUENTA_*`, `CUENTA_BORRADA`) | Aclara que no cancela la renovación de Google Play y que los datos locales se conservan salvo elección | Aprobar |
| T7 | Estado «compra reembolsada» | «Ya no tienes acceso para crear análisis nuevos. Tus datos y tus análisis guardados siguen disponibles y puedes exportarlos» | Aprobar; **hay que añadir** textos para «en revisión» (ver §5) |
| T8 | Aviso al restaurar en otra cuenta y avisos de caducidad (30, 7 y 1 día) | Ver `util/exportacion.ts` y `util/derechos.ts` | Aprobar |
| T9 | Avisos de respaldo sin cifrar y de exportación | «El archivo de respaldo NO está cifrado …» | Aprobar (ya están congelados) |
| T10 | Textos del alcance C (provisionales) | Panorama, ingresos contra gastos, bienvenida breve, etapas, «Tu app», «Tu acceso», «Tu mes y tus datos» | Aprobar definitivamente o ajustar |
| T11 | Nombre y descripción de la ficha de Play, capturas | Por redactar | Redactar para su revisión |
| T12 | Descargo educativo («no es asesoría personalizada», el riesgo no es una calificación crediticia) | Ya en la app | Confirmar que alcanza para las declaraciones de «apps financieras» |

---

## 4. Plan de preparación de Google Play y Supabase

Orden pensado para que cada paso no dependa de algo que aún no existe. Lo marcado con (💲) requiere pagar o pedir datos de facturación; el resto se puede hacer sin gasto. Consulte los costos vigentes en cada consola antes de pagar.

### Fase 0: sin gasto
1. Corregir lo pendiente de este documento: aprobar textos, dirección de soporte y política.
2. Elegir dónde publicar la política en una URL pública y estable.
3. Generar la **clave de subida propia** (almacén de claves local, con copia de seguridad fuera del equipo y fuera de Git). Se usa solo para firmar lo que se sube; Play firma lo que se distribuye.
4. Fijar `versionName 1.0.0` y `versionCode 1` para la comercial (cambio de código: requiere su autorización cuando se ejecute).
5. Probar el servicio de derechos y su despliegue en un proyecto de Supabase **de prueba** (no el de producción).

### Fase 1: Supabase de producción
1. Crear el proyecto de producción propio (💲 según el plan; revisar límites antes de elegir).
2. Aplicar la migración y desplegar las funciones (`verificar`, `consultar`, `google-rtdn`, `borrar-cuenta`).
3. Configurar proveedores de acceso (correo y, si se usa, Google) y las URLs de redirección.
4. Guardar los secretos solo en el servidor con `supabase secrets set` (nunca en el repositorio): cuenta de servicio de Google, nombre del paquete, identificadores de los dos productos, audiencia y cuenta de servicio de Pub/Sub.
5. Poner en `local.properties` (fuera de Git) las claves `supabase.comercial.*` con **solo la clave pública**. La compilación ya rechaza una clave secreta.
6. Comprobar que la compilación de release sin esas claves falla con error (hoy solo avisa; hacerlo error antes de publicar es un cambio de configuración que requiere autorización).

### Fase 2: Google Play (requiere la cuenta de desarrollador 💲)
1. Crear la cuenta de desarrollador **personal**, con verificación de identidad y cuota de registro única. Verificar los requisitos vigentes para cuentas personales antes de planear fechas (pueden exigir periodos de pruebas cerradas antes de publicar en producción).
2. Crear el perfil de pagos.
3. Crear la app con el identificador `com.finsana.app.comercial`, activando la firma de Play con la clave de subida propia.
4. Crear los dos productos (compra única con 12 meses incluidos y suscripción anual) **sin precio hasta que usted lo decida**; los precios se fijan por país en la consola.
5. Crear el canal interno de pruebas y dar de alta a los testers de licencia con la cuenta de Google dedicada a pruebas.
6. Crear el proyecto de Google Cloud vinculado, la cuenta de servicio con permiso sobre la API de Play (incluidos los permisos para ver y gestionar pedidos y suscripciones, que la revocación necesita; ver §5) y conceder el acceso en la consola de Play.
7. Crear el tema de Pub/Sub y su suscripción push hacia la función `google-rtdn`, con autenticación OIDC (💲 posible según uso; Pub/Sub tiene un nivel gratuito, verificar).
8. Completar la ficha: política de privacidad, seguridad de datos, clasificación de contenido, público objetivo, declaraciones de apps financieras, vía de borrado de cuenta (dentro de la app y, si Play lo pide, un enlace web).

### Fase 3: pruebas y publicación
1. Subir al canal interno el artefacto firmado y repetir el verificador de APK sobre ese artefacto.
2. Pruebas reales (en este orden): compra inicial, restauración en otro teléfono, renovación, cancelación, vencimiento, reembolso, y la revocación (§5).
3. Pasar a pruebas cerradas y, después, a producción, si la cuenta lo exige.

---

## 5. Revocación explícita: reembolsos y contracargos (implementada en local)

**Regla:** una compra reembolsada, revocada o con contracargo no debe seguir concediendo derecho. Al perder el derecho, la persona conserva lectura, edición y exportación de todo lo creado. El derecho solo gobierna **crear análisis nuevos con el motor**, y los datos nunca se borran ni se bloquean por perderlo.

### 5.1 Qué hace ahora
- **Reembolso o revocación confirmados por Google:** el servicio marca la compra o la suscripción; el teléfono lo aprende en la **siguiente sincronización** y el derecho termina de inmediato, **sin gracia**. Se sincroniza al abrir la cuenta y al abrir la pantalla, como mucho una vez cada 24 horas con un acceso ya confirmado; una cuenta en revisión se vuelve a preguntar en **cada** apertura.
- **Contracargo pendiente:** Google avisa con el identificador ofuscado de la cuenta, el pedido y un token para responder (no trae el token de compra). La cuenta pasa a **«en revisión»** y no concede derecho. Primero se guarda la suspensión y después se le responde a Google (`orders.reviewrefund`, con la preferencia configurada; por omisión sin preferencia, sin datos de la persona).
- **Cómo se libera:** solo si Google confirma que la compra sigue válida (`orders.get` la muestra como procesada) y han pasado al menos 24 horas. Cualquier fallo, estado desconocido o duda la deja en revisión. Si Google la reembolsó o canceló, esa fuente deja de dar derecho para siempre. Un aviso de compra anulada del mismo pedido también la resuelve.
- **Gracia de 7 días:** solo para la falta de red o un fallo temporal del servicio. No se aplica a un reembolso, una revocación ni un contracargo en revisión.
- **Siempre libres, en todos los estados:** ver, editar y exportar. Lo único que se cierra es crear análisis nuevos.

### 5.2 Compras que no pasan la verificación: no se revocan de forma automática
Google recomienda revocar de forma explícita lo que no se valida. **No se implementó**, por dos razones que aparecieron al revisarlo:
1. **Casi no es alcanzable:** el teléfono ya rechaza localmente una compra hecha para otra cuenta o sin identificador antes de llamar al servicio, así que el servicio casi nunca ve esos casos.
2. **Es peligroso:** una compra que no coincide con la cuenta puede ser la compra legítima de **otra** cuenta de la misma persona; reembolsarla le quitaría el pago a su dueña o dueño legítimo.
Hoy el servicio se niega a atarla y la app no la reconoce; Google la reembolsa sola a los 3 días. Si más adelante se quiere acelerar, debe decidirse con un criterio que garantice que quien presenta el token es quien compró.

### 5.3 Pruebas
- **Servicio (Node):** 92 pruebas (30 nuevas): el aviso, la suspensión, la respuesta a Google y sus reintentos, la liberación solo con confirmación de Google, los reembolsos por producto, la base SQL real y que no se guarde token ni correo.
- **Teléfono (JVM):** 429 pruebas en la comercial (23 nuevas): el dominio, el almacén firmado (también con archivos anteriores), el cliente del servicio, los escenarios completos de ciclo de vida y el orden de lectura de `GET /derecho`.
- **Vitest:** el texto de «en revisión». **Autoprueba en el dispositivo:** la marca de revisión con el Keystore real.
- **e2e (emulador, Google y servicio simulados):** `revocacion-comercial`: en revisión, liberación al abrir la app, reembolso y gracia ante una caída pasajera, y en cada estado ver, editar y exportar siguen libres.
- **Mutaciones:** 28 propias de esta entrega, todas detectadas.
- **Contracargos con Google real:** **sí se pueden provocar** en el canal interno con la tarjeta de prueba «Test card, approves then charges back» de los testers de licencia: llega el aviso de revisión poco después de la compra. En las pruebas automáticas se simulan con el aviso sintético.

### 5.4 Qué hay que verificar con Google real (canal interno)
- Que el aviso de revisión llega y lleva el identificador de cuenta y el pedido esperados.
- Qué estado muestra `orders.get` durante la revisión y tras resolverse, y que la ruta y los campos usados son los de la API real.
- Que la cuenta de servicio tiene permiso para responder revisiones.
- Si 24 horas es un mínimo razonable antes de liberar una compra que Google muestra como procesada.
- Qué notificación llega si el contracargo se resuelve a favor.

### 5.5 Límites y riesgos
- Suspender el acceso por un contracargo pendiente puede afectar a quien lo disputa de buena fe; por eso la lectura, edición y exportación nunca se tocan.
- Si Google nunca llega a mostrar el pedido como reembolsado ni como procesado, la cuenta queda en revisión hasta que llegue la compra anulada; no se concede por duda.
- Una sesión que lleve días abierta sin volver a abrir la app aprende el cambio en la siguiente apertura (o cuando se agote la gracia de 7 días y se confirme).
- Mientras dura una revisión se guarda el identificador de pedido de Google (no es el token de compra ni un dato personal); se borra al resolverse. Debe constar en la política de privacidad.

---

## 6. Decisiones tomadas y lo que sigue
Decididas: soporte con una cuenta dedicada (migrable a un dominio), política de privacidad y textos T1 a T12 aprobados como base (el texto final requiere su revisión), un contracargo pendiente no concede derecho, la gracia de 7 días solo cubre la falta de red o un fallo temporal, responder a las revisiones de Google, crear el proyecto de Supabase de producción antes de las pruebas de compra, y la revocación implementada como se describe en §5.
Sigue: crear el proyecto de Supabase de producción (con su autorización), la cuenta de desarrollador de Play, el canal interno y las pruebas reales de §5.4; y decidir si se quiere acelerar la revocación de compras que no pasan la verificación (§5.2).
