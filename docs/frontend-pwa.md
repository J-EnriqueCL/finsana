# Frontend de FinSana: PWA responsive

Estado: **diseño aprobado en papel, sin código**. El frontend se implementa al final del orden de trabajo
(ver [README](../README.md#orden-de-trabajo)). Este documento fija el objetivo, el alcance y las decisiones
técnicas para que el backend se construya ya compatible con él.

## 1. Objetivo

Una única aplicación web, usable desde celular y PC, que se pueda instalar como app en los dispositivos y
navegadores compatibles. Una sola base de código.

| Dispositivo | Experiencia prioritaria |
|---|---|
| Celular | Captura rápida de ingresos y gastos, navegación simple (barra inferior), formularios cómodos con teclado numérico. |
| PC | Dashboard con gráficas (Recharts), tablas e historial de análisis. |

Los datos viven en el servidor (PostgreSQL) y pertenecen al usuario: al iniciar sesión desde cualquier
dispositivo se ve lo mismo. El cliente no guarda datos propios.

## 2. Stack

- React + TypeScript + Vite.
- Recharts para gráficas.
- Plugin PWA de Vite (Workbox) para el manifest y el service worker. *Dependencia del frontend; se
  confirma su versión al iniciar esa fase.*
- Diseño **mobile-first**: se diseña para ~360 px y se amplía con breakpoints; el dashboard de escritorio es
  una composición distinta de los mismos componentes, no una app aparte.

Requisito de desarrollo (cumplido en esta máquina: Node 26.13.0): Node.js instalado. Solo lo necesita quien
desarrolla, nunca el usuario final.

## 3. Alcance

**Dentro del alcance inicial**

- Conexión obligatoria para consultar y guardar datos.
- Estados claros de **carga**, **error** y **sin conexión**.
- PWA instalable: manifest, iconos, modo `standalone`.
- Documentación de HTTPS y de las diferencias de instalación por plataforma (secciones 7 y 8).

**Fuera del alcance inicial** (no se implementa, ni se deja a medias)

- Sincronización offline o cola de escrituras pendientes.
- Notificaciones push.
- APK o app nativa.
- Instaladores de escritorio.

## 4. Cómo encaja la PWA con el backend actual

El backend existente no necesita reescribirse. La PWA es un cliente más de una API REST sin estado.

```
 Navegador / app instalada                         Servidor
┌──────────────────────────────┐   HTTPS    ┌──────────────────────────────┐
│ App React (archivos estáticos)│ ─────────▶ │ Spring Boot (API /api/v1/**) │
│ Service worker: solo el       │ JSON+cookie │  usuario · finanzas · difuso │
│ "cascarón" de la app          │ ◀───────── │  jFuzzyLogic + FCL           │
└──────────────────────────────┘            └──────────────┬───────────────┘
                                                           │ JPA + Flyway
                                                    ┌──────▼──────┐
                                                    │ PostgreSQL  │
                                                    └─────────────┘
```

1. **El frontend es solo archivos estáticos.** `vite build` genera HTML, JS, CSS e iconos. No hay servidor de
   Node en producción.
2. **Toda la lógica vive en el backend.** Indicadores, lógica difusa y recomendaciones se calculan allí. El
   frontend nunca recalcula nada: muestra lo que devuelve la API. Esto garantiza que celular y PC vean los
   mismos resultados.
3. **Mismos datos en ambos dispositivos.** Los datos son del usuario y viven en el servidor (la propiedad es directa o indirecta según la tabla; ver [ESTADO](ESTADO.md#6-propiedad-de-los-recursos)); la API filtra siempre por el usuario autenticado y
   no hay trabajo extra de sincronización.
4. **El historial es el snapshot.** La tabla `analisis_financiero` guarda una fotografía inmutable de cada
   análisis, así que la tabla de historial y las gráficas de evolución del escritorio salen de ahí.
5. **Autenticación.** Spring Security con **sesión HTTP y cookie `HttpOnly`** (sin JWT ni tokens que guardar), más un token CSRF en las escrituras. El navegador envía la cookie solo; el frontend no maneja credenciales ni tokens de acceso. Diseño, flujo y limitaciones: [seguridad.md](seguridad.md). Decisión #2 de la sección 10 (resuelta).

### Convenciones que la API debe cumplir (las fijaremos en la fase "API")

- Prefijo único `/api/v1/**`. Así el service worker puede tratar todo lo que cuelga de `/api/` como "nunca
  cachear" con una sola regla.
- Errores uniformes en JSON desde el `@RestControllerAdvice`, para que el frontend los traduzca a mensajes
  claros.
- Montos como cadenas decimales o números sin pérdida de precisión (el backend usa `BigDecimal`).
- Sin dependencia de sesión de servidor: cada petición lleva su credencial.

### Qué NO cambia en el backend por este requisito

El requisito PWA en sí no cambió las dependencias del backend. Las únicas dependencias nuevas del Módulo 4 son `spring-boot-starter-security` y `spring-security-test`, por la autenticación (ver [seguridad.md](seguridad.md)). *Same-origin* (sin CORS) y las cabeceras de caché son configuración de Spring Security y del despliegue.

### Cómo el cliente usa la autenticación (resumen; detalle en [seguridad.md](seguridad.md#5-csrf))

- Al iniciar y **después de cada `login` y `logout` correctos**: `GET /api/v1/auth/csrf`; el token se guarda solo en memoria.
- Toda escritura (`POST`, `PUT`, `PATCH`, `DELETE`, también `registro`, `login` y `logout`) envía `X-XSRF-TOKEN`. `fetch` al mismo origen envía la cookie sola.
- Un `403` con `codigo = CSRF_INVALIDO` se reintenta **una sola vez**, tras pedir un token nuevo. Errores de red, *timeouts* y respuestas ambiguas de una escritura **no** se reintentan automáticamente.
- Un `401 NO_AUTENTICADO` lleva a la pantalla de inicio de sesión. El token CSRF no es una garantía de origen ni protege frente a XSS; no es la cookie de sesión y no debe aparecer en URLs ni registros.

## 5. Política de caché y datos sensibles

Los datos financieros son sensibles. Regla general: **el service worker cachea código, nunca datos.**

| Recurso | Estrategia |
|---|---|
| Archivos estáticos con hash (JS, CSS, iconos, fuentes) | Precaché (cascarón de la app). |
| `index.html` y `manifest.webmanifest` | Se revalidan; las actualizaciones se aplican de forma controlada. |
| `/api/**` | **Solo red (`NetworkOnly`)**. Nunca se guarda en Cache Storage. |
| Datos financieros en el cliente | Solo en memoria mientras la pantalla los usa. Nada en `localStorage`, `sessionStorage` ni IndexedDB. |
| Cookie de sesión `FINSANA_SESION` | `HttpOnly`: JavaScript no puede leerla ni guardarla. No hay token de acceso ni de refresco. |
| Token CSRF | Solo **en memoria** (se pide con `GET /api/v1/auth/csrf`); nunca en `localStorage` ni en URLs. No es la cookie de sesión. |

Además:

- La API responde con `Cache-Control: no-store` (Spring Security lo añade por defecto; **verificado** con pruebas en autenticación, datos financieros y errores 401/403/404). Los archivos estáticos del frontend necesitarán su propia política de caché al servirse.
- Al cerrar sesión (`POST /auth/logout`) se descarta el estado en memoria y se pide un token CSRF nuevo.
- Si se agrega en el futuro algo de caché de datos, requerirá una decisión explícita y registrada aquí.

## 6. Estados de la interfaz

Contrato para todas las pantallas que lean o guarden datos:

| Estado | Comportamiento |
|---|---|
| **Cargando** | Indicador o esqueleto visible; los botones de guardar se deshabilitan mientras hay una petición en curso (evita envíos duplicados). |
| **Error** | Mensaje comprensible con el motivo cuando se conoce (validación, sesión vencida, error del servidor) y acción de **reintentar**. Los errores de validación se muestran junto al campo. |
| **Sin conexión** | Aviso visible y persistente. Consultar y guardar quedan deshabilitados con explicación. No se encolan escrituras. Al volver la red se reintenta la carga. |

Notas:

- `navigator.onLine` no es fiable por sí solo (puede decir "en línea" sin salida a Internet). La detección
  combina los eventos `online`/`offline` con el **fallo real de las peticiones**.
- Sin conexión, la app instalada abre el cascarón y muestra el estado "sin conexión"; no muestra datos
  financieros viejos.

## 7. HTTPS y entornos

### Por qué HTTPS es obligatorio

Los service workers y la instalación como app exigen un **contexto seguro**. Además, las credenciales y los
datos financieros nunca deben viajar sin cifrar. Resultado:

- **Publicado:** HTTPS con certificado válido es requisito, sin excepciones.
- **Desarrollo en el mismo equipo:** `http://localhost` se considera seguro; funciona.
- **Probar desde un celular en la red local:** `http://192.168.x.x:5173` **no** es contexto seguro, así que ahí
  no funciona el service worker ni la instalación. Para probar el comportamiento PWA en un celular real hay que usar
  HTTPS local (certificado de desarrollo, p. ej. con `mkcert`), un túnel HTTPS temporal o un entorno de prueba
  publicado. Cualquiera de estas opciones se decide en su momento.
- En desarrollo el service worker permanecerá **desactivado** y solo se registra en la build de producción
  (`vite build` + `vite preview`), para evitar confusiones con cachés viejas mientras se programa.

### Desarrollo local vs aplicación publicada

| | Desarrollo local | Publicada |
|---|---|---|
| Quién lo usa | Quien programa | Usuarios finales |
| Base de datos | PostgreSQL 16 en Docker (`docker compose up -d`) | PostgreSQL administrado o instalado en el servidor |
| Backend | `gradlew bootRun` | JAR ejecutándose en un servidor |
| Frontend | `npm run dev` con proxy de `/api` hacia `localhost:8080` | Archivos estáticos de `vite build` |
| Protocolo | HTTP en `localhost` | **HTTPS obligatorio** |
| Secretos | Valores por defecto de desarrollo | Variables de entorno propias; **nunca** las credenciales de desarrollo |

**Qué necesita el usuario final:** únicamente un navegador moderno. No instala Docker, Java, Node ni base
de datos. Todo eso corre en el servidor donde se publique.

**Qué necesita quien publique:** un servidor que ejecute el JAR del backend (hoy compilado con JDK 25),
una instancia de PostgreSQL 16, HTTPS y un lugar donde servir los archivos estáticos. Docker es opcional
para el servidor, no un requisito del producto.

Forma de servir frontend y API (se decide en el despliegue, preferencia por la primera):

1. **Mismo origen (requisito de la autenticación actual):** una URL sirve la app y `/api`. La cookie `SameSite=Strict` y la ausencia de CORS dependen de ello. Se logra con un proxy
   inverso delante, o dejando que el JAR de Spring Boot sirva los estáticos.
2. **Orígenes separados:** ya **no es compatible** con el diseño elegido (`SameSite=Strict`, sin CORS). Exigiría rediseñar cookies, CORS y CSRF.

> **Nada se publica ni se contrata sin aprobación explícita.** Este documento no elige proveedor.

## 8. Instalación por plataforma

Los criterios y menús de los navegadores cambian con frecuencia: **estas diferencias deben re-verificarse al
implementar** (DevTools → Application → Manifest, y Lighthouse), no darse por definitivas.

| Plataforma / navegador | Cómo se instala | Notas |
|---|---|---|
| **Android, Chrome** | Menú ⋮ → *Instalar app* / *Añadir a pantalla de inicio*; puede mostrar un aviso automático. | La mejor compatibilidad. Se abre en ventana propia (`standalone`). |
| **Android, otros navegadores** | Varía según el navegador. | Probar cada uno antes de afirmar compatibilidad. |
| **iPhone / iPad, Safari** | Botón *Compartir* → *Añadir a pantalla de inicio*. | No existe aviso automático de instalación: hay que explicarlo en la interfaz. Requiere `apple-touch-icon` además del manifest. |
| **Windows / macOS / Linux, Chrome y Edge** | Icono de instalación en la barra de direcciones, o menú → *Instalar FinSana*. | Se abre en ventana propia, con acceso desde el menú de aplicaciones. |
| **macOS, Safari (versiones recientes)** | *Archivo* → *Añadir al Dock*. | Sin aviso automático. |
| **Firefox de escritorio** | Soporte de instalación limitado o inexistente según la versión. | Sigue funcionando como sitio web normal. |

Consecuencia de diseño: **la app debe funcionar perfectamente sin instalarse**. La instalación es una
comodidad, no un requisito.

## 9. Manifest, iconos y modo standalone (especificación)

Se implementará con el scaffolding del frontend (todavía no existe la carpeta `frontend/`).

- `name`: FinSana · `short_name`: FinSana · `lang`: `es`
- `start_url` y `scope`: `/` (se ajustan si la app se sirve bajo una ruta).
- `display`: `standalone` · `orientation`: `portrait-primary` para móvil (revisar para escritorio).
- `theme_color` y `background_color`: definidos con la paleta de la app.
- Iconos: 192×192 y 512×512 en PNG, un 512×512 **maskable**, y `apple-touch-icon` de 180×180.
  Los gráficos se crearán durante esa fase.
- `<meta name="viewport" content="width=device-width, initial-scale=1">` y soporte de *safe areas* en
  móviles con muesca.
- Actualizaciones: al publicar una versión nueva, la app avisa y el usuario decide cuándo recargar (no
  recargar en mitad de un formulario).

## 10. Decisiones abiertas

Se resuelven en la fase indicada, antes de programar la pantalla afectada.

| # | Decisión | Fase | Recomendación provisional |
|---|---|---|---|
| 1 | **Modelo de "captura rápida".** Hoy `registro_mensual` guarda *totales mensuales* (ingreso neto y gastos). Registrar un gasto cada vez que ocurre exigiría una tabla de **movimientos** (fecha, tipo, monto, categoría) con los totales derivados. | Modelo financiero | Si "captura rápida" significa anotar gastos sueltos desde el celular, añadir `movimiento` con una **nueva migración V4** (las migraciones aplicadas no se editan). Si basta con editar los totales del mes, se mantiene el modelo actual. **Resuelta: movimientos individuales.** El modelo concreto está pendiente de aprobación. |
| 2 | Dónde guardar el token de acceso en el navegador. | Seguridad | **Resuelta (Módulo 4): no hay token de acceso en el navegador.** Sesión HTTP en memoria del servidor + cookie `FINSANA_SESION` `HttpOnly; Secure; SameSite=Strict` (mismo origen) y token CSRF por doble envío, que React guarda solo en memoria. **Sustituye a la recomendación anterior** de token de acceso en memoria + token de refresco en cookie, que ya no es la arquitectura elegida. Ver [seguridad.md](seguridad.md). |
| 3 | Mismo origen vs orígenes separados. | Despliegue | Mismo origen. |
| 4 | Modo de probar la PWA en celular real durante el desarrollo. | Frontend | HTTPS local con certificado de desarrollo o entorno de pruebas publicado. La autenticación ya existe, pero el perfil `dev` (cookies sin `Secure`, registro abierto) solo escucha en `127.0.0.1` y **no se usa desde el celular**; probar en un celular real exige HTTPS (cookie `Secure`). |

## 11. Criterios de aceptación del frontend (cuando llegue su turno)

- Funciona sin instalarse y también instalado, en al menos Chrome Android, Safari iOS y Chrome/Edge de
  escritorio.
- Pasa la auditoría PWA de Lighthouse en la build de producción servida por HTTPS.
- Ninguna respuesta de `/api/**` aparece en Cache Storage (se comprueba en DevTools).
- Los tres estados (carga, error, sin conexión) existen en toda pantalla que use la API.
- Un usuario que inicia sesión en celular y en PC ve los mismos datos.
