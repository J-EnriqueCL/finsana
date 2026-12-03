# Frontend (Módulo 5)

React + TypeScript + Vite + Recharts, PWA responsive. Cliente de la API existente: **no se creó ningún endpoint ni se tocó el
backend**. Diseño de la PWA y decisiones de caché en [frontend-pwa.md](frontend-pwa.md); autenticación y CSRF en
[seguridad.md](seguridad.md); rutas reales en [api.md](api.md).

> ## ESTADO: compila y pasa 14 pruebas unitarias; **NO probado en navegador**
> El 2026-11-04 (Node 26.13.0, npm 11.20.0) se ejecutaron `npm install`, `typecheck` (tras corregir 2 errores de tipos en
> `Patrimonio.tsx`), `npm test` (14/14) y `npm run build` (OK). Después se subieron `vite` a 6.4.5, `vitest` a 4.1.12 y
> `react-router-dom` a 7.18.5 por avisos de seguridad; repetidas las comprobaciones: mismos resultados y `npm audit` con
> 0 vulnerabilidades (también con `--omit=dev`). Detalle en
> [ESTADO.md](ESTADO.md#5d-módulo-5-frontend-compila-y-pasa-sus-14-pruebas-automatizadas-pruebas-de-navegador-pendientes).
> **Sigue sin verificar** todo lo que requiere navegador y backend: flujos de pantalla, CSRF real, gráficas, PWA. Las notas de este
> documento sobre comportamiento describen el diseño, no una prueba.

## Comandos

Requisito: **Node.js LTS (>= 20)** con npm. Backend y PostgreSQL arriba.

```powershell
# 1) PostgreSQL y backend (perfil dev: escucha en 127.0.0.1:8080, cookies sin Secure, registro abierto)
docker compose up -d
cd backend
.\gradlew.bat bootRun --args="--spring.profiles.active=dev"

# 2) Frontend (otra ventana de PowerShell)
cd frontend
npm install
npm run typecheck     # tsc --noEmit
npm test              # vitest run (cliente HTTP con CSRF y utilidades)
npm run dev           # http://localhost:5173
npm run build         # tipos + vite build -> frontend/dist
npm run preview       # sirve dist en http://localhost:4173 (aquí sí se registra el service worker)
```

**Dirección para abrir la aplicación: <http://localhost:5173>.** Vite hace de proxy de `/api` hacia `http://127.0.0.1:8080`, así
que navegador, frontend y API comparten origen (necesario para la cookie `SameSite=Strict` y el CSRF por doble envío).

Primer uso: «Crear una cuenta» (el perfil `dev` abre el registro; en cualquier otro perfil está cerrado). **Eso registra un usuario en la
base a la que apunte el backend**: si es tu base de uso, es decisión tuya.

`npm run preview` (<http://localhost:4173>) sirve la build de producción con el mismo proxy de `/api` (`preview.proxy`), de modo que
ahí se puede probar el service worker y la instalación contra el backend local. El servicio real en producción sigue pendiente (ver «Servir en producción»).

## Qué hace (por pantalla)

| Ruta (`#/…`) | Archivo | Endpoints reales usados |
|---|---|---|
| Acceso (sin sesión) | `pages/Acceso.tsx` | `GET /auth/csrf`, `POST /auth/registro`, `POST /auth/login`, `GET /auth/yo` |
| `/` Resumen | `pages/Resumen.tsx` | `GET /periodos/{mes}/resumen`, `GET /periodos/{mes}`, `GET /periodos/{mes}/analisis`, `GET /contexto` |
| `/movimientos` | `pages/Movimientos.tsx` | `GET/POST /movimientos`, `PUT/DELETE /movimientos/{id}`, `GET /categorias`, `GET /deudas` |
| `/patrimonio` | `pages/Patrimonio.tsx` | `/deudas` (+ `PUT /{id}`, `PATCH /{id}/saldo`), `/activos` (+ `PUT /{id}/reserva-emergencia`), `/pasivos` |
| `/periodos` | `pages/Periodos.tsx` | `GET /periodos/{mes}`, `POST …/cerrar`, `POST …/reabrir`, `GET …/saldos/sugeridos`, `PUT …/saldos` |
| `/analisis` | `pages/AnalisisLista.tsx` | `POST /periodos/{mes}/analisis`, `GET /periodos/{mes}/analisis` |
| `/analisis/:id` | `pages/AnalisisDetalle.tsx` | `GET /analisis/{id}` |
| Cerrar sesión | `components/Layout.tsx` | `POST /auth/logout`, `GET /auth/csrf` |

Funciones: registro (con inicio de sesión encadenado), login, sesión por cookie, renovación del token CSRF al iniciar y tras login y
logout, logout; captura, edición, borrado, filtros y paginación de movimientos con totales del conjunto filtrado; panel mensual con
gráfica por categoría; deudas (alta, edición, desactivación, actualización explícita de saldo), activos (alta, edición, borrado, marca de
reserva), otros pasivos; cierre y reapertura de periodos; declaración de saldos con ayuda de los saldos actuales (botón explícito);
cálculo, historial y detalle de análisis con recomendaciones, indicadores, datos usados, traza de reglas y limitaciones.

## Reglas respetadas

- **Importes como cadenas decimales**: lo que se envía es la cadena que el usuario escribió, normalizada (`normalizarImporte`); los
  `number` solo se usan para mostrar o dibujar la gráfica.
- **`NoCalculable` nunca es 0**: los indicadores sin valor muestran «No calculable» con su motivo.
- **Sin datos financieros en el navegador**: nada en `localStorage`, `sessionStorage` ni IndexedDB. Los datos viven en el estado de React
  (memoria). El mes elegido tampoco se persiste.
- **CSRF** (`api/http.ts`): token en memoria; `X-XSRF-TOKEN` en toda escritura; reintento **una sola vez** y solo ante `403 CSRF_INVALIDO`;
  sin reintento de errores de red, *timeouts* ni otras respuestas. No se describe como garantía de origen ni protección contra XSS.
- **401 a mitad de uso** (sesión expirada): se vuelve a la pantalla de acceso.
- **Sin operaciones offline**: sin red se muestra un aviso y los errores de red; nada se encola.
- **Aviso educativo** visible en el pie, en análisis y recomendaciones: no es asesoría financiera personalizada.
- El frontend **no recalcula** nada financiero ni difuso: muestra lo que devuelve la API.

## PWA

- `public/manifest.webmanifest` (standalone, `start_url` `/`), iconos 192 y 512, 512 *maskable*, `apple-touch-icon` 180 y favicon (generados
  con `System.Drawing`; el 512 se revisó a ojo).
- `public/sw.js`: cachea **solo código estático** del mismo origen con «red primero»; `/api/**` **jamás** se intercepta ni se cachea; solo GET;
  sin cola de escrituras. La versión nueva espera a que el usuario pulse «Actualizar ahora». Se registra **solo en la build de producción**
  (`pwa/registrar.ts`).
- La política se escribió siguiendo `frontend-pwa.md`; **no se ha comprobado** en DevTools que `/api/**` no aparece en Cache Storage, ni la
  auditoría Lighthouse, ni la instalación en Android/iOS/PC.

## Supuestos (decisiones menores, elegida la opción más sencilla)

1. **`HashRouter`** (`#/ruta`): no exige que el servidor devuelva `index.html` para cada ruta.
2. Sin librería de UI: CSS propio, mobile-first; navegación inferior en celular y superior en PC (`styles.css`). Tema claro/oscuro por
   `prefers-color-scheme`.
3. Sin plugin de PWA: service worker escrito a mano; no precachea archivos con *hash* (los guarda la primera vez que se piden).
4. Las deudas del formulario de pago incluyen inactivas (el backend lo permite) y las marca.
5. **Procedencia de los saldos**: `CONFIRMADO_USUARIO` si se guardan exactamente los valores ofrecidos (o ya declarados) sin cambiarlos;
   `DECLARADO_USUARIO` si el usuario escribe o modifica alguno. Se muestra antes de guardar.
6. El mes por defecto sale de la fecha de negocio del servidor (`GET /contexto`), no del reloj del navegador.
7. La contraseña se valida en el cliente solo como comodidad (10 caracteres, 72 bytes UTF-8); la política real es la del servidor.
8. Versiones de dependencias fijadas con rangos `^` según el conocimiento del autor; **no se verificó** que existan ni que sean
   compatibles entre sí (no hay acceso a npm). Si `npm install` falla, ajustar `package.json`.

## Servir en producción (pendiente; el backend no se tocó)

La autenticación exige **mismo origen** (`SameSite=Strict`, sin CORS). Hoy el backend **no sirve archivos estáticos** y su cadena de seguridad
exige sesión en toda ruta, incluidos `index.html`, `/assets/**`, `/manifest.webmanifest` y `/sw.js`. Para publicar hacen falta cambios de
despliegue que no se hicieron: (a) un proxy inverso HTTPS que sirva `dist` y reenvíe `/api` al backend, o (b) que Spring Boot sirva `dist`
con rutas estáticas públicas (y política de caché propia para ellas, distinta del `no-store` de la API). También hay que definir una
política de contenido (CSP) como cabecera del servidor. Nada se publicó.

## Estructura

```
frontend/
  index.html, vite.config.ts, tsconfig.json, package.json
  public/            manifest.webmanifest, sw.js, icons/
  src/
    main.tsx, App.tsx, styles.css, hooks.ts
    api/             http.ts (cliente + CSRF), servicios.ts (un método por endpoint), tipos.ts (DTO reales), http.test.ts
    auth/            AuthContext.tsx (sesión en memoria, ciclo CSRF)
    components/      Layout.tsx, ui.tsx
    pages/           Acceso, Resumen, Movimientos, Patrimonio, Periodos, AnalisisLista, AnalisisDetalle
    pwa/             registrar.ts, AvisoActualizacion.tsx
    util/            formato.ts, formato.test.ts
```

## Pruebas escritas (no ejecutadas)

`src/api/http.test.ts` (vitest, 9 casos): una lectura no envía CSRF; una escritura pide el token una vez y lo envía; reintento único ante
`403 CSRF_INVALIDO`; no hay segundo reintento; no se reintentan otros 403 ni errores de red; `401` avisa de la pérdida de sesión; `204` y
parámetros vacíos; nombre de cabecera. `src/util/formato.test.ts` (5 casos): importes, tasas, último día del mes, bytes UTF-8.
**Pendientes de escribir/ejecutar:** pruebas de componentes y pruebas end-to-end con navegador contra un backend desechable.

## Pendientes y bloqueos

1. ~~Node.js/npm ausentes~~ Resuelto el 2026-11-04: instalación, typecheck, pruebas y build ejecutados (ver ESTADO.md). Avisos de `npm audit` resueltos con vite 6 / vitest 4 / react-router-dom 7 (0 vulnerabilidades). Recharts 2.x queda como está (obsoleto, sin avisos).
2. Probar en navegador: registro, login, CSRF (token anterior inválido tras login y logout), movimientos, cierre/reapertura, saldos, análisis.
3. Verificar PWA: instalación (Chrome Android, Safari iOS, Chrome/Edge de escritorio), Cache Storage sin `/api/**`, Lighthouse.
4. Decidir el modo de servir en producción (sección anterior) y la CSP.
5. Sin pantalla de «cambiar contraseña», recuperación de cuenta ni verificación de correo (no existen en el backend; ver seguridad.md §13).
6. Sin comparación entre periodos ni detalle de inversiones (no hay endpoint).
7. Accesibilidad solo revisada de forma básica (etiquetas, `role`, tamaños táctiles de 44 px); sin auditoría.
