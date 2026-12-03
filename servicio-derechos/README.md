# Servicio de derechos de FinSana

Alcance B, bloque S6 (`docs/suscripcion.md`). Un servicio **mínimo** que vive en el mismo proyecto Supabase de producción de la variante comercial. Sirve para
una sola cosa: saber, con Google Play como fuente de verdad del pago, si una cuenta tiene derecho a **crear análisis nuevos**. Nunca decide nada sobre lo ya creado.

## Qué sabe de una persona (y qué no)

| Guarda | No recibe ni guarda |
|---|---|
| Identificador ofuscado de la cuenta (SHA-256 del UID con etiqueta fija), estado del derecho, vencimiento, huella del token de compra y, **solo mientras Google revisa un contracargo**, el identificador del pedido y la fecha de inicio de la revisión | Correo, UID, token de compra, datos financieros, telemetría de uso |

- El identificador ofuscado **lo deriva el servicio de la sesión de Supabase** (`auth.getUser`, tomando solo `user.id`); nunca confía en uno enviado por el cliente.
  Es seudonimización, no anonimato. El mismo identificador se pasa a Google Play al comprar (S8): `SHA-256("finsana-derecho-v1:" + UID)`, 64 hexadecimales.
- Una **compra, una cuenta**: la clave primaria de `compras` es la huella del token; Google debe además haber registrado la compra con ese mismo identificador.
- **Sin correo:** el token de sesión lleva el correo dentro; ninguna función lo lee, lo registra ni lo copia. El único registro (`registrar`) escribe códigos fijos.
- **Seguridad por fila:** RLS activa y forzada, sin políticas ni permisos para `anon`/`authenticated`. Solo estas funciones, con el rol de servidor, acceden.

## Funciones (`supabase/functions`)

| Función | Qué hace | JWT de Supabase |
|---|---|---|
| `verificar` | `{tokenDeCompra, tipo, producto}` → consulta a Google, ata la compra a la cuenta de la sesión y devuelve el derecho | sí |
| `consultar` | Devuelve el derecho ya confirmado de la cuenta (para restaurar en un teléfono nuevo), sin consultar a Google | sí |
| `google-rtdn` | Receptor de notificaciones de Google (Pub/Sub push): autenticidad OIDC, idempotencia por `messageId`, reintentos; compras anuladas y **contracargos en revisión** (la cuenta deja de conceder derecho y se le responde a Google) | no (se autentica con OIDC) |
| `borrar-cuenta` | Borra la cuenta de Supabase y sus filas de derechos. **No** cancela la suscripción de Play (se cancela aparte) | sí |

**Notificaciones.** Se verifica el token OIDC (firma RS256 con los certificados de Google, `iss`, `aud`, cuenta de servicio y `email_verified`). Un mensaje se procesa una
sola vez (`notificaciones_google`). El estado **nunca sale del mensaje**: se vuelve a consultar a Google con el token (salvo un reembolso, que se marca directamente).
Si el procesamiento falla se olvida el mensaje y se responde 503 para que Pub/Sub reintente; un mensaje mal formado se acusa (200) para que no se reenvíe sin fin.

## Secretos (solo en el servidor)

Se fijan con `supabase secrets set` (nunca en el repositorio): `GOOGLE_SERVICE_ACCOUNT_JSON`, `PLAY_PACKAGE_NAME`, `PLAY_PRODUCT_COMPRA_INICIAL`,
`PLAY_PRODUCT_SUSCRIPCION`, `PUBSUB_AUDIENCIA`, `PUBSUB_CUENTA_DE_SERVICIO` y, opcional, `PLAY_REVISION_PREFERENCIA` (`APPROVE`, `DECLINE` o `NEUTRAL`; por omisión `NEUTRAL`: lo que se le sugiere a Google al revisar un contracargo). La cuenta de servicio necesita, además de ver compras y suscripciones, el permiso de Play Console para gestionar pedidos. Supabase inyecta `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` y `SUPABASE_DB_URL`.

## Pruebas

```
cd servicio-derechos
npm install        # solo instala PGlite (PostgreSQL en memoria) para probar la migración
npm test           # node --test pruebas/   (sin red, sin Supabase, sin Google)
```

El núcleo (`_compartido`) es TypeScript «borrable» sin dependencias: Google, la base y el reloj se inyectan, así que se prueba entero con Node. La migración se prueba sobre
PostgreSQL real en memoria (restricciones, unicidad de la huella, cascada y RLS). Los adaptadores `index.ts` son finos y **no se ejecutan en estas pruebas** (necesitan Deno,
Supabase y Google): ver «Pendiente».

## Pendiente (nada de esto se ha desplegado ni ejecutado)

- Crear la cuenta de desarrollador de Play, la cuenta de servicio, el tema de Pub/Sub y la suscripción push (A8, `docs/suscripcion.md` §7).
- Desplegar migración y funciones en el proyecto de producción y fijar los secretos; probar los adaptadores con Deno, la API real de Play y notificaciones de prueba.
- Confirmar con la documentación vigente, antes de S8: límite del identificador ofuscado (G4), reembolsos y contracargos (G8), restricciones de uso de las funciones (SB3).
