# Proxy del asistente de chat de FinSana

Etapa 3a de `docs/asistente-chat.md`. **Estado:** una versión anterior se desplegó y se probó en un proyecto desechable (`docs/asistente-chat-etapa4.md` §12). El cambio que agrega `viabilidad_gasto` (2026-12-04) está **solo en el código y las pruebas: no se ha desplegado ni medido con el modelo real** (`docs/asistente-chat.md` §18.6).

Es una función de Supabase (Edge Function) que recibe la pregunta del usuario **ya enmascarada por el teléfono** (los importes son marcadores `{IMPORTE_1}`...), se la pasa a un modelo
(hoy Gemini, detrás de `ProveedorDeModelo`) y devuelve solo una propuesta `{herramienta, parametros}`. El modelo **no calcula ni redacta**: el teléfono ejecuta la herramienta con sus propios
datos y redacta con plantillas locales (`nucleo/.../PlantillasDeRespuesta.kt`).

## Qué sabe de una persona (y qué no)

| Guarda | No recibe ni guarda |
|---|---|
| Identificador ofuscado de la cuenta (SHA-256 del UID con la etiqueta `finsana-asistente-v1:`, distinta de la de derechos), el día de negocio y dos contadores | Pregunta, respuesta, conversación, correo, UID, token de sesión, datos financieros, cifras de importes |

- El identificador **lo deriva el servicio de la sesión de Supabase** (`auth.getUser`, tomando solo `user.id`); nunca confía en uno enviado por el cliente.
- **Cuotas** (decisión del usuario): 20 consultas al día y una cuota **aparte** de 5 fallos al día, por cuenta. El día es el de `America/Mazatlan`. Una llamada fallida (error del proveedor,
  tiempo agotado o respuesta inválida) **no gasta** la cuota de 20: devuelve su consulta y suma un fallo. Al agotar cualquiera, el teléfono sigue en modo guiado local.
- **Sin registros de contenido**: el único punto de registro (`registrar` en `entorno.ts`) escribe códigos fijos. Una prueba envía un marcador conocido y comprueba que no aparece
  en nada de lo que escribe el código. **Eso no demuestra que la plataforma de Supabase no registre cuerpos de peticiones**: eso solo se comprueba ejecutando la función de verdad (3b).
- **Seguridad por fila**: RLS activa y forzada en `cuota_asistente`, sin políticas ni permisos para `anon`/`authenticated`. Solo la función, con el rol de servidor.

## Qué rechaza el proxy (no confía en el cliente)

Pregunta de 1 a 500 caracteres, sin caracteres de control, sin más llaves que las de un marcador, y **sin importes**: ni `$`, ni cifras de 3 o más dígitos (salvo años 20xx), ni `5k`,
ni importes con palabras. Los números de fecha (1 o 2 dígitos, años) pasan. Cuerpo máximo de 4096 caracteres y solo el campo `pregunta`.
De la respuesta del modelo se acepta únicamente `{herramienta, parametros}` con las cuatro herramientas de la lista cerrada (`resolver_fecha`, `simular_gasto`, `viabilidad_gasto` con importe opcional y `fuera_de_lista`), parámetros solo como texto y el importe solo como marcador.
El teléfono (`InterpreteDeLlamadaPropuesta.kt`) vuelve a validarla: esta es una defensa adicional, no la única.

## Respuestas HTTP

| Estado | Cuerpo | Cuándo |
|---|---|---|
| 200 | `{herramienta, parametros, consultasRestantes, fallosRestantes}` | Propuesta válida |
| 400 | `{codigo: CUERPO_INVALIDO}` | No es JSON, o no es exactamente `{pregunta}` |
| 401 | `{codigo: NO_AUTENTICADO}` | Sin sesión válida |
| 405 | `{codigo: METODO_NO_PERMITIDO}` | No es POST |
| 413 | `{codigo: CUERPO_DEMASIADO_GRANDE}` | Más de 4096 caracteres |
| 422 | `{codigo: PREGUNTA_INVALIDA, motivo}` | La pregunta no pasa las reglas (no gasta cuota) |
| 429 | `{codigo: CUOTA_AGOTADA, motivo: CONSULTAS \| FALLOS}` | Cuota del día agotada |
| 502 | `{codigo: FALLO_DEL_PROVEEDOR, fallo: PROVEEDOR \| TIEMPO_AGOTADO \| RESPUESTA_INVALIDA}` | Falló el modelo (cuenta como fallo) |
| 500 | `{codigo: ERROR_INTERNO}` | Cualquier otro error |

## Secretos y configuración (solo en el servidor)

Se fijan con `supabase secrets set` o en el panel (nunca en el repositorio, la app, los registros ni el chat): `GEMINI_API_KEY` (**secreto**), `GEMINI_MODELO` y `GEMINI_RAZONAMIENTO`
(JSON del control de razonamiento del modelo elegido, p. ej. `{"thinkingBudget":0}` o `{"thinkingLevel":"LOW"}`). Opcional: `GEMINI_URL_BASE` (solo configuración; por omisión la oficial; solo se acepta la oficial o un host local, para el Gemini falso de las pruebas). **No hay valores por omisión** para modelo ni razonamiento: el modelo no está fijado en el código (se elige
en la 3b con la tabla de precios vigente) y sin esa configuración la función no arranca. La clave viaja a Gemini en la cabecera `x-goog-api-key`, nunca en la URL. Tiempo límite de 10 s, salida de
a lo sumo 256 tokens, temperatura 0. Supabase inyecta `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` y `SUPABASE_DB_URL`.

## Pruebas

```
cd servicio-asistente
npm ci             # solo instala PGlite (PostgreSQL en memoria), la misma versión fijada que servicio-derechos
npm test           # node --test pruebas/   (sin red, sin Supabase, sin Gemini, sin Docker)
```

El núcleo (`_compartido`) es TypeScript «borrable» sin dependencias: Gemini (`fetch`), las cuotas (la base) y el reloj se inyectan. La migración se prueba sobre PostgreSQL real en memoria.
`contrato-con-el-telefono.test.ts` lee los archivos Kotlin del núcleo y comprueba que cuotas, nombres de herramientas y parámetros, longitudes y el formato del marcador coinciden. Los adaptadores
`asistente/index.ts` y `sesion-supabase.ts` son finos y **no se ejecutan en estas pruebas** (necesitan Deno y Supabase).
PGlite atiende una consulta a la vez: demuestra que la sentencia de reserva es correcta con peticiones intercaladas, no que haya bloqueos de filas con varias conexiones.

## Pruebas locales con un Gemini falso (3b, tramo 1)

`herramientas-locales/gemini-falso.ts` es un servidor local de mentira (clave falsa; no usa red ni escribe contenido). Se arranca con `GEMINI_FALSO_CLAVE=<clave falsa> node herramientas-locales/gemini-falso.ts` (puerto 54399 por omisión; `GEMINI_FALSO_PUERTO` y `GEMINI_FALSO_HOST`
lo cambian). `pruebas/integracion-local.test.ts` lo usa en Node con un `fetch` real. Para ejecutar la función con Deno y Supabase local hace falta instalar el CLI y Deno e iniciar Docker: **no está hecho**.

## Pendiente (3b: nada de esto se ha hecho)

- Instalar Deno y el CLI de Supabase; elegir el proyecto de Supabase (el técnico existente o uno nuevo; **no** el de producción) y elegir el modelo con la tabla vigente.
- Fijar los secretos, desplegar la migración y la función, y probar los adaptadores `index.ts` y la petición combinada (esquema de salida + razonamiento) contra la API real de Gemini.
- Comprobar con la función ejecutándose que la plataforma no registra cuerpos de peticiones (decisión 19 del documento).
- Gemini gratuito **solo con datos ficticios**; de pago para uso real. Plan gratuito de Supabase: los proyectos se pausan tras una semana sin actividad, hay 2 proyectos activos como máximo y se guarda 1 día de registros (verificado por el usuario en la página oficial de precios el 2026-11-29).
