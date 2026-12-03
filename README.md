# FinSana

Sistema web de análisis financiero personal basado en lógica difusa. El usuario registra ingresos, gastos,
pagos de deuda, deudas, activos, pasivos e inversiones; el sistema calcula indicadores y, con inferencia
difusa (Mamdani, defuzzificación COG), produce:

- Puntaje de **salud financiera** (0–100) y su nivel: crítica, baja, media, buena o excelente.
- Puntaje de **riesgo financiero** (0–100) y su nivel: bajo, medio o alto.
- **Recomendaciones** educativas y generales, priorizadas. No son asesoría financiera personalizada.

Se usa desde **celular y PC** con una sola aplicación: una PWA responsive instalable. Ver
[docs/frontend-pwa.md](docs/frontend-pwa.md).

## Stack

| Capa | Tecnología |
|---|---|
| Backend | Spring Boot 3.5 + Kotlin + Gradle Kotlin DSL |
| Base de datos | PostgreSQL 16, Spring Data JPA, Flyway |
| Motor difuso | jFuzzyLogic (archivo FCL), tras la interfaz `MotorDifusoService` |
| Seguridad | Spring Security: sesión HTTP en memoria + cookie `HttpOnly` y CSRF (sin JWT); ver [docs/seguridad.md](docs/seguridad.md) |
| Frontend | React + TypeScript + Vite + Recharts, PWA *(pendiente)* |
| Pruebas | JUnit 5, MockK, Testcontainers |

## Estructura

```
finsana/
├── backend/            Spring Boot (módulos: usuario, finanzas, difuso, shared; cada uno con api/domain/infrastructure)
├── frontend/           React + TypeScript + Vite (PWA); compilado y probado con tsc, Vitest y build (ver docs/frontend.md)
├── docs/               Documentación de diseño y estado
├── CLAUDE.md           Decisiones estables y comandos para el asistente
└── docker-compose.yml  PostgreSQL 16 para desarrollo
```

## Captura de datos

El usuario registra **movimientos individuales** (ingresos, gastos y pagos de deuda), no totales mensuales. Los
totales de un periodo se **calculan** a partir de los movimientos; el usuario nunca actualiza un total a mano.
Conceptos separados: `gastos de consumo`, `pagos de deuda reales`, `egresos totales` y `excedente`. Modelo
implementado, reglas y limitaciones: [docs/modelo-financiero.md](docs/modelo-financiero.md). Contrato de datos
del dashboard (propuesta): [docs/contrato-dashboard.md](docs/contrato-dashboard.md).

## Reglas de arquitectura

- Monorepo con `backend/` y `frontend/`.
- Los controladores no contienen lógica de negocio; usan DTOs y Bean Validation.
- Manejo global de errores con `@RestControllerAdvice`.
- Montos con `BigDecimal`.
- Las migraciones Flyway aplicadas **nunca se editan**: se crean nuevas.
- El motor difuso está aislado tras `MotorDifusoService`; no se mezclan cálculo financiero, inferencia
  difusa y recomendaciones en una sola clase.
- Entradas fuera de rango se recortan antes de evaluar el FCL.
- Cada recurso se comprueba contra su propietario; ver [docs/ESTADO.md](docs/ESTADO.md#6-propiedad-de-los-recursos).

## Orden de trabajo

Se avanza módulo por módulo. No se pasa al siguiente hasta que el actual compile y sus pruebas pasen.

| # | Módulo | Estado |
|---|---|---|
| 0 | Base: Gradle, migraciones V1–V3, FCL, adaptador jFuzzyLogic, indicadores | **Hecho**; ver [docs/ESTADO.md](docs/ESTADO.md) |
| 1 | **Modelo financiero**: movimientos, periodos, saldos declarados, entidades JPA, repositorios, reglas de dominio (migraciones V4–V5) | **Aprobado** (145 pruebas); V4–V5 aplicadas a la base de desarrollo (esquema v5) |
| 2 | **API financiera**: controladores, DTOs, validación, errores globales, `/api/v1`, identidad temporal `dev` | **Aprobado** (219 pruebas). Ver [docs/api.md](docs/api.md) |
| 3 | **Análisis**: orquestación indicadores → motor difuso → snapshot → recomendaciones (migración V6) | **Aprobado** (315 pruebas); V6 aplicada a la base de desarrollo (esquema v6). Ver [docs/analisis.md](docs/analisis.md) |
| 4 | **Seguridad**: registro, inicio y cierre de sesión, Spring Security con sesión HTTP y cookie (sin JWT), CSRF, límites de intentos | **Implementado** (375 pruebas, incluidas pruebas con Tomcat real); pendiente de tu aprobación. Esquema sin cambios (v6). Ver [docs/seguridad.md](docs/seguridad.md) |
| 5 | **Frontend**: React + TypeScript + Vite, PWA responsive | **Compilado y probado** con tsc, Vitest y build (Node 26.13.0; 823 pruebas de Vitest pasaron el 2026-12-02). Ver [docs/frontend.md](docs/frontend.md) |

El requisito PWA/móvil **no cambia este orden ni las dependencias del backend**. Solo agrega restricciones de
diseño a la API y a la seguridad, recogidas en [docs/frontend-pwa.md](docs/frontend-pwa.md).

## Estado verificado

Detalle completo, con quién comprobó cada cosa: [docs/ESTADO.md](docs/ESTADO.md). Resumen:

- **Reportado por el desarrollador:** Docker funciona, `finsana-postgres` está `Up (healthy)`, el backend
  se conecta, Flyway aplicó 3 migraciones (v3), Tomcat inició en 8080 y la aplicación arrancó
  (`Started FinSanaApplicationKt`). Esto demuestra arranque y migraciones, **no** la ejecución de la suite
  de pruebas.
- **Línea base previa al Módulo 1** (Claude, 2026-11-03, con Docker): 46 pruebas pasan, 0 fallan, 0 omitidas.
- **Módulo 1** (Claude, 2026-11-03, con Docker, `.\gradlew.bat --no-daemon clean build`): `BUILD SUCCESSFUL`,
  **145 pruebas pasan, 0 fallan, 0 omitidas**, incluidas V1–V5 sobre PostgreSQL 16 con Testcontainers
  (17 de 17) y el aislamiento entre dos usuarios.
- **Arranque real (Claude, 2026-11-03 22:44, con autorización):** `bootRun` aplicó V4 y V5 a la base de desarrollo:
  esquema en **v5**, validación JPA correcta y `Started FinSanaApplicationKt`. Detalle en
  [docs/ESTADO.md](docs/ESTADO.md#3-arranque-real-con-v4-y-v5-bootrun-hecho). No se insertó ningún usuario.
- **Módulo 2** (Claude, 2026-11-03, con Docker, `.\gradlew.bat --no-daemon clean build`): `BUILD SUCCESSFUL`,
  **219 pruebas pasan, 0 fallan, 0 omitidas**, con pruebas HTTP de dos usuarios sobre PostgreSQL de Testcontainers.
- **Módulo 3** (Claude, 2026-11-04, con Docker, `.\gradlew.bat --no-daemon clean build`): `BUILD SUCCESSFUL`,
  **315 pruebas pasan, 0 fallan, 0 omitidas**, incluidas concurrencia, atomicidad, aislamiento de `analisis_financiero` y
  `recomendacion`, V6 en Testcontainers y jFuzzyLogic real.
- **Arranque real con V6** (Claude, 2026-11-04 01:16, con autorización): `bootRun` aplicó V6 a la base de desarrollo
  (esquema **v6**), validación JPA correcta y `Started FinSanaApplicationKt`; ver [docs/ESTADO.md](docs/ESTADO.md).
- **Módulo 4** (Claude, 2026-11-04, con Docker, `.gradlew.bat --no-daemon clean build`): `BUILD SUCCESSFUL`, **375 pruebas pasan, 0 fallan, 0 omitidas**, incluidas pruebas con **Tomcat real** (flujo completo con cookies), expiración real con un timeout de 2 s de prueba, mutaciones y un recorrido manual contra una base desechable; ver [docs/ESTADO.md](docs/ESTADO.md#5c-módulo-4-seguridad-implementado-pendiente-de-tu-aprobación). La expiración de 2 h no se esperó.
- **Pendiente:** aprobación del Módulo 4 y todo lo indicado en [docs/seguridad.md](docs/seguridad.md#13-limitaciones-y-pendientes-antes-de-publicar) antes de publicar (el MVP **no está listo para registro público indiscriminado**). Falta la prueba de aislamiento de `inversion` (sin API aún).
- El FCL se cargó y ejecutó con jFuzzyLogic real en las pruebas de integración. Las funciones de pertenencia
  y las reglas son supuestos de modelado, no calibrados con datos reales.

### Dependencia jFuzzyLogic

No está en Maven Central. Se obtiene de **JitPack** (`com.github.pcingola:jFuzzyLogic`, commit fijado en
`backend/build.gradle.kts`). Alternativa si JitPack deja de ser fiable: guardar el JAR localmente en el repo.

## Comandos

Windows (PowerShell):

```powershell
docker compose up -d                 # PostgreSQL 16 (requiere Docker)
cd backend
.\gradlew.bat clean build            # compilar + pruebas
.\gradlew.bat test                   # solo pruebas
.\gradlew.bat bootRun                # ejecutar API (necesita PostgreSQL arriba); registro de usuarios CERRADO
.\gradlew.bat bootRun --args="--spring.profiles.active=dev"   # solo local: 127.0.0.1, cookies sin Secure, registro abierto
```

Frontend (requiere Node.js LTS; **aún no instalado en la máquina de desarrollo**, el código no se ha compilado): `cd frontend; npm install; npm run dev` y abrir <http://localhost:5173> (backend en perfil `dev`). Detalle en [docs/frontend.md](docs/frontend.md).

Las pruebas con Testcontainers necesitan Docker en marcha (sin él se omiten). Las credenciales por defecto de
`docker-compose.yml` y `application.yml` son **solo para desarrollo**.

## Despliegue

- **Usuario final:** solo un navegador. No instala Docker, Java ni Node.
- **Publicación:** requiere HTTPS, un servidor para el JAR, PostgreSQL 16 y hosting de los archivos estáticos.
  Detalle en [docs/frontend-pwa.md](docs/frontend-pwa.md#7-https-y-entornos).
- No se publica ni se contrata ningún servicio sin aprobación explícita.
