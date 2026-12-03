# Seguridad (Módulo 4)

Registro, inicio y cierre de sesión con **Spring Security 6.5 (versión gestionada por Boot 3.5), sesión HTTP en memoria y cookie
`HttpOnly`**. No hay JWT, refresh tokens, OAuth ni Redis. Estado de verificación en [ESTADO.md](ESTADO.md); rutas y errores en
[api.md](api.md); cómo lo usará la PWA en [frontend-pwa.md](frontend-pwa.md).

> **El MVP no está listo para registro público indiscriminado.** Ver [Limitaciones y pendientes antes de publicar](#13-limitaciones-y-pendientes-antes-de-publicar).

## 1. Qué se eligió y por qué encaja

El frontend y la API se sirven desde **el mismo origen** (ver [frontend-pwa.md](frontend-pwa.md)). Con eso:

- el navegador envía la cookie solo, `fetch` al mismo origen la incluye, no hay CORS ni tokens que React deba guardar;
- el service worker no necesita nada especial: `/api/**` va siempre por red y nunca se cachea;
- no hay datos de sesión en `localStorage`.

Sustituye a la recomendación anterior de "token de acceso corto en memoria + token de refresco en cookie", que **ya no es la
arquitectura elegida**.

## 2. Piezas

| Pieza | Dónde | Qué hace |
|---|---|---|
| `SeguridadConfig` | `usuario/infrastructure` | Cadena de filtros, `PasswordEncoder`, `AuthenticationManager`, CSRF, logout, rutas públicas |
| `InicioSesionService` | `usuario/infrastructure` | Inicio de sesión: límites → credenciales → estrategias de sesión → guardar contexto → CSRF nuevo |
| `RegistroUsuarioService` | `usuario/domain` | Alta: registro habilitado → límite por IP → política → correo repetido → hash |
| `PoliticaContrasena`, `LimitadorIntentos` | `usuario/domain` | Reglas puras, sin Spring; el reloj es inyectable |
| `FiltroUsuarioActivo` | `usuario/infrastructure` | Corta el acceso de un usuario que dejó de estar activo |
| `UsuarioActualSpring` | `usuario/infrastructure` | Implementa `UsuarioActual` con la sesión autenticada |
| `EntradaNoAutenticada`, `AccesoDenegadoJson` | `usuario/infrastructure` | 401 y 403 de la cadena de filtros, en JSON |
| `ExpirarCookieSesion` | `usuario/infrastructure` | Borra la cookie de sesión con los atributos con que se creó |
| `AuthController` | `usuario/api` | `/api/v1/auth/*` (sin lógica) |

No hay migración: la tabla `usuario` ya tenía `email` único sin distinguir mayúsculas (`uq_usuario_email` sobre `lower(email)`),
`password_hash VARCHAR(255)`, `nombre` y `activo`. Con este módulo el esquema siguió en **v6**. Hoy el repositorio llega a V7; la siguiente migración sería V8.

## 3. Endpoints

Todos en `/api/v1/auth`, JSON. Salvo `GET /csrf`, los que modifican datos exigen el token CSRF (sección 5).

| Método y ruta | Acceso | Respuesta |
|---|---|---|
| `GET /csrf` | público | `200 {headerName, token}`; fija la cookie `XSRF-TOKEN` si falta. No crea sesión |
| `POST /registro` `{email, password, nombre}` | público + CSRF | `201 {id, email, nombre}`. **No inicia sesión** |
| `POST /login` `{email, password}` | público + CSRF | `200 {id, email, nombre}` y la cookie de sesión. Fallo: `401 CREDENCIALES_INVALIDAS`. Bloqueo: `429` |
| `GET /yo` | sesión | `200 {id, email, nombre}` |
| `POST /logout` | CSRF | `204`. Invalida la sesión y expira las cookies. **Idempotente**: sin sesión también da `204` |

Errores propios: `403 REGISTRO_DESHABILITADO`, `409 CORREO_YA_REGISTRADO`, `422 CONTRASENA_NO_VALIDA` (un detalle por motivo,
sin repetir la contraseña), `429 DEMASIADOS_INTENTOS` (con `Retry-After`, en segundos), `403 CSRF_INVALIDO`, `401 NO_AUTENTICADO`.

El correo se recorta y se pasa a minúsculas (`  Ana@X.com ` es `ana@x.com`) tanto al registrar como al iniciar sesión.
**La contraseña nunca se recorta ni se normaliza.**

## 4. La sesión y la cookie

| Atributo | Valor | Notas |
|---|---|---|
| Nombre | `FINSANA_SESION` | No `JSESSIONID`: no revela el servidor |
| `HttpOnly` | sí | JavaScript no puede leerla |
| `Secure` | **sí por defecto**; solo el perfil `dev` lo desactiva | En local se usa HTTP |
| `SameSite` | `Strict` | Despliegue de un solo origen. Si algún día hubiera enlaces externos que requieran sesión, el cambio es `Lax` |
| `Path` | `/` explícito | |
| `Domain` | **no se fija** | La cookie queda ligada al host exacto, sin compartirse con subdominios |
| `Max-Age` / `Expires` | no | Cookie de sesión del navegador |
| Borrado | mismo nombre, `Path`, `HttpOnly`, `Secure` y `SameSite` con `Max-Age=0` | Se construye desde la misma configuración (`server.servlet.session.cookie.*`), así que no puede divergir de la de creación |

- **Inactividad:** `server.servlet.session.timeout` = **2 h** (`FINSANA_SESION_INACTIVIDAD`). Cada petición la renueva.
- **No existe un límite absoluto de duración**: con actividad continua una sesión no caduca nunca. Pendiente antes de publicar.
- **No hay "recordarme"** ni cierre global de dispositivos.
- El identificador de sesión **nunca viaja en la URL** (`tracking-modes: cookie`) y no se escribe a disco (`persistent: false`).
- Una petición anónima, un registro o un inicio de sesión fallido **no crean sesión**.

### Qué pasa en cada escenario

- **Reinicio del servidor:** las sesiones viven en memoria y **se pierden**: todos deben iniciar sesión otra vez. No se pierden
  datos financieros; tampoco los contadores de intentos (se reinician).
- **Celular y PC:** cada inicio de sesión crea una sesión **independiente** con su propia cookie. Cerrar sesión en uno no cierra
  el otro (verificado). En iPhone, la app instalada y Safari tienen jarras de cookies separadas.
- **Varias instancias del backend:** no funciona tal cual. La sesión vive en una sola instancia y los contadores de intentos son
  por instancia. Opciones: afinidad de sesión en el balanceador (parche) o **Spring Session JDBC** sobre el PostgreSQL existente
  (dependencia nueva y una migración V8; el código de la aplicación casi no cambia). Sin Redis.

## 5. CSRF

### Qué es y qué no es

La cookie de sesión `FINSANA_SESION` es **secreta** (`HttpOnly`). El token CSRF es **otra cosa**: no es secreto, viaja en una
cookie `XSRF-TOKEN` legible por JavaScript y se reenvía en la cabecera `X-XSRF-TOKEN`. Solo sirve para que el servidor rechace
una petición que modifica datos si el navegador la lanzó una página ajena sin conocer ese valor.

- **No es una garantía de origen** ni una autenticación.
- **No protege frente a XSS:** un script inyectado en la propia página puede leer el token y usar la sesión. Eso se combate con
  una política de contenido y con no insertar HTML no confiable (tarea del frontend).
- No debe aparecer en URLs ni en registros (verificado en la prueba de registros).
- Se complementa con `SameSite=Strict`, que es la defensa principal contra CSRF entre sitios.

Mecanismo: **doble envío de cookie** (`CookieCsrfTokenRepository`). El token no está atado a la sesión, así que no se crean
sesiones para visitantes anónimos (el inicio de sesión necesita CSRF antes de existir sesión). Limitación documentada: quien
pueda fijar cookies en el dominio (p. ej. un subdominio comprometido) podría fijar un par cookie+cabecera válido; mitigación
pendiente: prefijo `__Host-` en las cookies y token firmado.

### Qué hace el cliente (React)

1. **Al iniciar** la app: `GET /api/v1/auth/csrf` y guarda `token` **en memoria** (nunca en `localStorage`).
2. En **todo** `POST`, `PUT`, `PATCH` y `DELETE` —también `registro`, `login` y `logout`— envía `X-XSRF-TOKEN: <token>`. Las
   cookies las adjunta el navegador.
3. **Después de un `login` correcto** y **después de un `logout` correcto**: vuelve a llamar a `GET /auth/csrf`. Ambos cambian el
   token (ver abajo); el que tenía en memoria deja de servir.
4. Si una escritura recibe **`403` con `codigo = CSRF_INVALIDO`** (el rechazo del filtro, que ocurre *antes* de ejecutar
   nada): pide un token nuevo y repite **esa misma petición, como máximo una vez**.
5. **No se reintentan automáticamente** errores de red, *timeouts* ni respuestas ambiguas de una escritura: no se sabe si el
   servidor la aplicó y se podría duplicar un movimiento. Solo `CSRF_INVALIDO` es seguro de repetir.

### Qué pasa con el token en el ciclo de sesión

| Momento | Qué ocurre |
|---|---|
| `GET /csrf` | Si hay cookie `XSRF-TOKEN` se devuelve ese valor; si no, se genera y se fija |
| `login` correcto | Spring (`CsrfAuthenticationStrategy`) **expira y regenera** la cookie. El token anterior deja de coincidir con la cookie y da `403` |
| `logout` | La cookie `XSRF-TOKEN` se expira (`CsrfLogoutHandler`) junto con la de sesión. Hay que pedir un token nuevo |
| `login` fallido | No cambia nada |

> **Precisión:** "el token anterior deja de servir" significa que **el navegador reemplaza la cookie**, así que el valor viejo ya no
> coincide con ella. No se invalida en el servidor (no guarda estado): quien conserve *a la vez* la cookie vieja y el valor viejo
> podría reutilizarlos, pero un atacante CSRF no puede leerlos. Atar el token a la sesión es una mejora posible, no implementada.

## 6. Qué estado responde la cadena de filtros

No existe un único estado para todo rechazo: **el filtro CSRF se evalúa antes que la autorización**. Cada fila tiene su prueba
(`SeguridadSesionApiTest`, `IdentidadApiTest`).

| Petición | Respuesta |
|---|---|
| `GET` protegido, sin sesión | `401 NO_AUTENTICADO` |
| `POST/PUT/PATCH/DELETE`, sin sesión, con CSRF válido | `401 NO_AUTENTICADO` |
| `POST/PUT/PATCH/DELETE`, **sin CSRF válido**, con o sin sesión | `403 CSRF_INVALIDO` (el filtro CSRF rechaza antes de mirar la sesión) |
| Con sesión y CSRF válido, recurso ajeno o inexistente | `404 RECURSO_NO_ENCONTRADO` (idéntico en ambos) |
| Con sesión y CSRF válido, regla de negocio incumplida | `409`, `422` o `400`, como antes |
| `login` con credenciales incorrectas, desconocidas o cuenta inactiva | `401 CREDENCIALES_INVALIDAS` (mismo cuerpo) |
| `login` o `registro` bloqueados por límite | `429 DEMASIADOS_INTENTOS` + `Retry-After` |
| Ruta inexistente sin sesión | `401` (no revela rutas); con `POST` sin CSRF, `403` |
| Ruta inexistente con sesión | `404 RUTA_NO_ENCONTRADA` |
| `X-Usuario-Id` | Se ignora siempre; sin sesión, `401` |
| Usuario que deja de estar activo con sesión abierta | `401` y se invalida su sesión |
| Registro cerrado por configuración | `403 REGISTRO_DESHABILITADO` |

Todos los rechazos son JSON `{codigo, mensaje, detalles}`. **Nunca** una redirección ni una página HTML (`formLogin`, Basic y
caché de petición están desactivados). El 401 no envía `WWW-Authenticate`, para que el navegador no abra un diálogo.

## 7. Contraseñas

- **Algoritmo:** bcrypt de Spring Security (`BCryptPasswordEncoder`, coste por defecto) detrás de `DelegatingPasswordEncoder`: el
  hash se guarda con prefijo, `{bcrypt}$2a$10$...`, para poder migrar de algoritmo sin invalidar contraseñas. Sin criptografía propia.
  Un hash sin prefijo conocido no valida ninguna contraseña (no lanza excepción).
- **Política** (`PoliticaContrasena`, 422 `CONTRASENA_NO_VALIDA`): al menos **10 caracteres** (puntos de código Unicode),
  **como máximo 72 bytes en UTF-8** y distinta del correo. No puede ser solo espacios.
- **72 bytes:** es el límite de bcrypt, que ignora lo que sobre. Se **rechaza** explícitamente en lugar de truncar. Un carácter
  como `ñ` ocupa 2 bytes y un emoji 4, así que 36 `ñ` caben y 37 no (probado). En el inicio de sesión una contraseña de más de
  72 bytes se trata como credencial inválida sin ejecutar bcrypt.
- **Sin recorte ni normalización:** los espacios finales cuentan y `é` compuesta (NFC) y descompuesta (NFD) son contraseñas
  distintas (probado). El teclado del usuario produce siempre la misma forma; si algún día se normalizara, sería una decisión explícita.
- Sin reglas de composición ni consulta de contraseñas filtradas: **limitación**.
- Nunca se guarda ni se devuelve una contraseña. Los DTO con contraseña ocultan sus datos en `toString`.
- **Correo desconocido y contraseña errónea dan la misma respuesta**, y un usuario inactivo se trata como desconocido. Spring
  Security ejecuta una comparación ficticia cuando el usuario no existe para acercar los tiempos, pero **no se garantiza tiempo
  constante** entre todos los casos: un atacante con mediciones finas podría distinguirlos.
- **`409 CORREO_YA_REGISTRADO`** revela qué correos existen. Se acepta como **limitación explícita del registro del MVP**, no
  como requisito inevitable de usabilidad. La verificación por correo **por sí sola no elimina esa filtración**: antes de publicar
  hay que rediseñar también la respuesta del registro (p. ej. respuesta uniforme y aviso por correo).

## 8. Límites de intentos

Tres contadores **independientes**, en ventana deslizante, **en memoria**:

| Contador | Máximo | Ventana | Clave |
|---|---|---|---|
| Fallos de inicio de sesión por cuenta | 5 | 15 min | correo normalizado, exista o no |
| Fallos de inicio de sesión por IP | 30 | 15 min | dirección remota del socket |
| Intentos de registro por IP | 10 | 1 h | dirección remota (cuenta cada intento, bueno o malo) |

**Son parámetros del MVP, no una configuración validada contra ataques reales** (`finsana.seguridad.intentos.*`).

- Se comprueban **antes** de cualquier trabajo con la contraseña: una cuenta bloqueada no gasta bcrypt (ni siquiera con la
  contraseña correcta) — probado.
- El contador de cuenta no depende de la IP (cinco fallos desde cinco IP bloquean la cuenta) y el de IP no depende de la cuenta.
- Un inicio correcto reinicia el contador **de esa cuenta**, nunca el de la IP. Un fallo técnico (p. ej. base de datos caída) no cuenta.
- Almacenamiento: seguro entre hilos, con expiración (descarte al consultar y barrido como máximo cada minuto) y **tamaño acotado**
  (10 000 claves por contador; al llenarse se descartan las expiradas y luego las menos usadas), de modo que inventar correos no
  hace crecer la memoria. El reloj es el `Clock` inyectable.
- **No se confía en `X-Forwarded-For`**: se usa la dirección del socket (`remoteAddr`), y un cliente no puede esquivar el límite
  cambiando esa cabecera (probado). Detrás de un proxy todos los clientes compartirían una dirección; la confianza en proxies
  (`server.forward-headers-strategy`, lista de proxies de confianza) queda para el despliegue.

**Riesgos y límites:**

- **Bloqueo deliberado de una cuenta:** quien conozca un correo puede bloquearlo 15 minutos con cinco intentos fallidos. Es el
  precio de limitar por cuenta; el límite por IP solo frena a quien lo haga desde pocas direcciones.
- **Un atacante distribuido** puede desalojar contadores ajenos llenando el almacén (por eso hay también límite por IP).
- **Memoria local:** los contadores se pierden al reiniciar y no se comparten entre instancias.

## 9. Identidad y usuarios inactivos

- `UsuarioActual` (interfaz) lo implementa `UsuarioActualSpring`, que lee el `PrincipalFinSana` del contexto de Spring Security.
  El principal guarda `id`, `email` y `nombre` (**nunca el hash**) y su `toString` solo muestra el id.
- `FiltroUsuarioActivo` consulta una vez por petición autenticada si el usuario sigue activo. Si no, invalida la sesión y la
  petición queda sin autenticar (`401`). Reactivar la cuenta no revive la sesión.
- **La cabecera `X-Usuario-Id` ya no existe** en ningún perfil, y tampoco `backend/dev/usuarios-dev.sql` ni sus pruebas. Los
  usuarios de desarrollo se crean con `POST /auth/registro`.
- El propietario de todo recurso sigue saliendo de `UsuarioActual`; ningún DTO acepta `usuarioId`. El aislamiento entre dos
  usuarios se prueba en cada recurso (movimientos, periodos y saldos, deudas, activos, pasivos, análisis y recomendaciones).

## 10. Configuración

### Desarrollo local (perfil `dev`)

```powershell
cd backend
.\gradlew.bat bootRun --args="--spring.profiles.active=dev"
```

El perfil `dev` no concede identidad. Solo cambia tres cosas, y `DevProfileGuard` impide arrancar si el servidor no escucha en
`127.0.0.1`: cookie de sesión y CSRF **sin `Secure`** (en local se usa HTTP), registro **abierto**, y el servidor solo en
`127.0.0.1`. Nunca desde el celular.

### Producción / cualquier otro perfil

| Propiedad (variable de entorno) | Valor por defecto | Notas |
|---|---|---|
| `server.servlet.session.cookie.secure` | `true` | Solo `dev` lo pone en `false` |
| `server.servlet.session.cookie.same-site` | `strict` | |
| `server.servlet.session.timeout` (`FINSANA_SESION_INACTIVIDAD`) | `2h` | Inactividad. Granularidad de Tomcat: minutos |
| `finsana.seguridad.registro-habilitado` (`FINSANA_REGISTRO_HABILITADO`) | **`false`** | Cerrado por defecto; `dev` lo abre |
| `finsana.seguridad.intentos.*` | 5 / 30 / 15 min / 10 / 1 h / 10 000 | Parámetros del MVP |

**Cómo cerrar el registro:** `FINSANA_REGISTRO_HABILITADO=false` (ya es el valor por defecto); `POST /auth/registro` responde
`403 REGISTRO_DESHABILITADO` y no crea nada. Para dar de alta al primer usuario de un despliegue hay que abrirlo temporalmente
(`true`), registrar y volver a cerrarlo. **El MVP no está listo para registro público indiscriminado.**

## 11. Cabeceras y registros

- Las respuestas llevan `Cache-Control: no-cache, no-store, max-age=0, must-revalidate` (valor por defecto de Spring Security),
  `Pragma`, `Expires` y `X-Content-Type-Options: nosniff`; probado en autenticación, datos financieros y errores 401/403/404.
  Cuando exista el frontend, los **archivos estáticos** necesitarán su propia política de caché (el service worker los gestiona).
- **No hay CORS.** No se registra ninguna configuración CORS: una petición con `Origin` ajeno no recibe `Access-Control-Allow-*`.
- **Registros:** ninguna contraseña, hash, identificador de sesión, token CSRF ni cuerpo de petición aparece en los registros,
  ni siquiera con `DEBUG` en `org.springframework.security`, `org.springframework.web` y `com.finsana` (prueba con un servidor real).
  Para lograrlo se fijaron en `INFO` los registradores de Spring que escribirían el id de sesión (`SecurityContextLogoutHandler`,
  estrategias de sesión) o el contenido de los cuerpos (`RequestResponseBodyMethodProcessor`, `HttpEntityMethodProcessor`,
  `InvocableHandlerMethod`) —se descubrió con la prueba—. No bajar esos niveles en un despliegue.
- HSTS: Spring Security lo añade solo en peticiones seguras; detrás de un proxy TLS depende de `forward-headers-strategy`. Pendiente de despliegue.

## 12. Pruebas

Pruebas de MockMvc (cadena de filtros real, cookies y CSRF de verdad) más pruebas con **servidor Tomcat real** y PostgreSQL de
Testcontainers. Cifras y resultados en [ESTADO.md](ESTADO.md).

| Clase | Qué demuestra |
|---|---|
| `AutenticacionServidorRealTest` | Flujo completo con cliente HTTP y jarra de cookies manual: CSRF → registro → login → cookie (atributos reales de `Set-Cookie`) → `yo` → movimiento con token nuevo → logout (cookies expiradas) → la sesión vieja ya no autentica; sesión plantada no adoptada; sesiones independientes; aislamiento entre dos usuarios |
| `SesionExpiraServidorRealTest` | Expiración real de Tomcat con un **timeout de 2 s exclusivo de la prueba** (la actividad lo renueva). El valor de producción (2 h) se comprueba como configuración (`ServletContext.sessionTimeout = 120`), **no se esperó**: la expiración de 2 h no se ejecutó |
| `SeguridadSesionApiTest` | Registro, login y logout; rotación del id de sesión y del token CSRF; matriz de estados; usuarios inactivos; límites por cuenta e IP; contraseñas multibyte; sin recorte ni normalización; cabeceras; CORS; `X-Usuario-Id` |
| `SeguridadLogsTest` | Sin secretos en los registros con `DEBUG` |
| `ConfiguracionSeguridadTest`, `RegistroCerradoApiTest`, `PerfilDevSeguridadTest` | Valores por defecto, registro cerrado, perfil `dev` |
| `PoliticaContrasenaTest`, `LimitadorIntentosTest`, `InicioSesionServiceTest` | Reglas puras, límites acotados y seguros entre hilos, orden de comprobaciones |
| `IdentidadApiTest` y las pruebas API de cada recurso | Toda ruta exige sesión; aislamiento entre usuarios |

Las pruebas de API de los demás módulos autentican con `authentication(...)` de `spring-security-test` (y un token CSRF de doble
envío) sobre la cadena real; los flujos con inicio de sesión de verdad están en las clases de arriba. Se evita `csrf()` de
`spring-security-test` porque sustituye de forma permanente el repositorio de tokens del filtro compartido por el contexto
cacheado, lo que rompía las pruebas de cookies según el orden de ejecución.

También se hicieron **mutaciones**: se quitó cada pieza del ciclo (renovación de CSRF, cambio del id de sesión, filtro de
usuario activo, expiración de la cookie al salir, límites antes de bcrypt) y las pruebas fallaron como debían.

## 13. Limitaciones y pendientes antes de publicar

Obligatorio antes de abrir el registro al público:

- **Verificación de correo y recuperación de cuenta** (no hay forma de recuperar una contraseña olvidada).
- **Rediseñar la respuesta del registro** para no revelar qué correos existen (ver sección 7).
- **Protección contra abuso del registro** (CAPTCHA o similar) y límites compartidos entre instancias.
- **HTTPS obligatorio** y decidir la confianza en proxies (`X-Forwarded-*`, dirección real del cliente), HSTS y cabeceras de seguridad.
- **Límite absoluto de duración de sesión**, "cerrar sesión en todos los dispositivos" y cambio de contraseña.
- **Almacén de sesiones compartido** si hay más de una instancia (Spring Session JDBC), y límites de intentos compartidos.
- Prefijo `__Host-` en las cookies y token CSRF firmado o atado a la sesión.
- Registro de auditoría de inicios de sesión, y privacidad (exportar y borrar datos de la cuenta).
- Política de contraseñas con lista de contraseñas filtradas; MFA.

Limitaciones del diseño actual:

- Sesiones en memoria: el reinicio las pierde; no hay "recordarme".
- Los contadores de intentos se pierden al reiniciar y son por instancia; un correo puede bloquearse deliberadamente 15 minutos.
- Los tiempos de respuesta no son constantes entre correo desconocido, contraseña errónea y cuenta inactiva.
- Un solo rol de usuario; sin administración, OAuth ni recuperación por correo.
- Tomcat expira sesiones con granularidad de minutos (el valor configurable mínimo efectivo es 1 minuto).

## 14. Ejemplo de flujo probado

Ejecutado por Claude el 2026-11-04 contra una instancia de verificación (perfil `dev`, puerto 8081) con una base PostgreSQL
desechable (no la de uso), con `curl.exe` y una jarra de cookies. Las cabeceras son las reales; los valores se acortaron. En
`dev` la cookie no lleva `Secure`; en cualquier otro perfil sí (comprobado por `AutenticacionServidorRealTest`).

```text
1. GET  /api/v1/auth/csrf
   200  Set-Cookie: XSRF-TOKEN=0e571cc9-…; Path=/; SameSite=Strict
        {"headerName":"X-XSRF-TOKEN","token":"0e571cc9-…"}
2. POST /api/v1/auth/registro      (X-XSRF-TOKEN: 0e571cc9-…)  {"email":"ana@example.test","password":"…","nombre":"Ana"}
   201  {"id":1,"email":"ana@example.test","nombre":"Ana"}        ← no inicia sesión
3. GET  /api/v1/auth/yo
   401  {"codigo":"NO_AUTENTICADO", …}
4. POST /api/v1/auth/login con contraseña incorrecta
   401  {"codigo":"CREDENCIALES_INVALIDAS","mensaje":"Correo o contraseña incorrectos", …}
5. POST /api/v1/auth/login correcto
   200  Set-Cookie: XSRF-TOKEN=; Max-Age=0; …                    ← la cookie CSRF anterior se expira…
        Set-Cookie: FINSANA_SESION=282FF4B9…; Path=/; HttpOnly; SameSite=Strict
        Set-Cookie: XSRF-TOKEN=4d3abfa7-…; Path=/; SameSite=Strict   ← …y se entrega una nueva
        {"id":1,"email":"ana@example.test","nombre":"Ana"}
6. GET  /api/v1/auth/yo            (cookie de sesión)
   200  {"id":1,"email":"ana@example.test","nombre":"Ana"}
7. POST /api/v1/movimientos        con el token ANTERIOR (0e571cc9-…)
   403  {"codigo":"CSRF_INVALIDO", …}                             ← el token viejo deja de servir
8. GET  /api/v1/auth/csrf          → token nuevo (4d3abfa7-…, distinto)
   POST /api/v1/movimientos        con el token nuevo
   201  {"id":1,"tipo":"GASTO","monto":"150.50", …}
9. POST /api/v1/auth/logout        (X-XSRF-TOKEN: 4d3abfa7-…)
   204  Set-Cookie: FINSANA_SESION=; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 …; HttpOnly; SameSite=Strict
        Set-Cookie: XSRF-TOKEN=; Max-Age=0; …; Path=/; SameSite=Strict
10. GET /api/v1/auth/yo            → 401
11. GET /api/v1/auth/yo con la cookie de sesión ANTIGUA reenviada a mano → 401  (la sesión ya no existe en el servidor)
12. GET /api/v1/auth/csrf          → token nuevo, distinto del anterior
```

Todas las respuestas llevaron `Cache-Control: no-cache, no-store, max-age=0, must-revalidate`. El guion está en el área temporal
de la sesión (no es parte del repositorio); el mismo recorrido está automatizado en `AutenticacionServidorRealTest`.

Para repetirlo a mano, arranca el backend con el perfil `dev` (sección 10) y usa un cliente que conserve cookies. El mismo recorrido con
Windows PowerShell 5.1 (`Invoke-RestMethod` + `WebRequestSession`, cabecera `X-XSRF-TOKEN` tomada de `GET /auth/csrf` antes de cada
escritura) está en el guion de [analisis.md](analisis.md#9-cómo-probar-el-análisis-con-fixtures-desechables), que Claude ejecutó el 2026-11-04
contra una base desechable: registro de dos cuentas, inicio de sesión, escrituras con CSRF y aislamiento (usuario B recibe `404`).
