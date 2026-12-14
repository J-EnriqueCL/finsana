# FinSana

Aplicación de análisis financiero personal basada en **lógica difusa**. Registras tus ingresos, gastos, deudas, activos e inversiones, y FinSana calcula tu **salud financiera** y tu **nivel de riesgo**, con recomendaciones para entenderlos.

Funciona como app Android (los datos financieros se quedan en el teléfono) y como aplicación web con backend propio.

> Las recomendaciones son educativas y generales. No son asesoría financiera personalizada.

| Mis cuentas | Asistente | Cuestionario inicial |
|---|---|---|
| <img src="docs/img/cuentas.png" width="240" alt="Pantalla Mis cuentas con patrimonio y gráfica de inversiones y dinero"> | <img src="docs/img/asistente.png" width="240" alt="Chat del asistente resolviendo una fecha"> | <img src="docs/img/cuestionario.png" width="240" alt="Primera pregunta del cuestionario de perfil"> |

*Capturas de la app Android con datos de prueba. El asistente solo está en la variante de prueba.*

## Qué hace

- Registro de ingresos, gastos y pagos de deuda. Los totales del mes se calculan a partir de los movimientos.
- Puntaje de salud financiera (0 a 100) en cinco niveles y puntaje de riesgo en tres, con inferencia Mamdani y defuzzificación por centro de gravedad.
- Cada análisis se guarda como una fotografía inmutable de ese momento.
- Panorama de patrimonio con gráficas.
- Exportación y respaldo de los datos en Android.

## Decisiones de diseño

- **Privacidad.** La app Android personal no pide permiso de internet: datos y cálculo viven en el dispositivo.
- **Asistente sin cifras.** El modelo de lenguaje recibe la pregunta con marcadores en lugar de importes y solo elige una herramienta. Los cálculos y la respuesta se hacen en el teléfono.
- **Un solo núcleo.** Las reglas de negocio están en Kotlin puro, sin Spring ni Android, y las usan el backend y la app.
- **Un solo frontend.** La misma interfaz React corre en el navegador y dentro de la app Android.
- **Aislamiento entre usuarios.** En la web, cada recurso se consulta con su propietario y se prueba con dos usuarios. Ver [docs/seguridad.md](docs/seguridad.md).

## Tecnologías

| Parte | Tecnologías |
|---|---|
| Núcleo | Kotlin, motor difuso propio |
| Backend web | Spring Boot, Spring Security, Spring Data JPA, jFuzzyLogic |
| Base de datos | PostgreSQL con Flyway (web), SQLite (Android) |
| Frontend | React, TypeScript, Vite, Recharts |
| Android | Kotlin, WebView |
| Servicios de cuentas, suscripción y asistente | Supabase (Edge Functions) |
| Pruebas | JUnit 5, MockK, Testcontainers, Vitest y pruebas de extremo a extremo en emulador |

## Estructura

```
nucleo/              Reglas financieras y motor difuso (Kotlin puro)
backend/             API REST (Spring Boot)
frontend/            Interfaz web (React + TypeScript)
android/             App Android
servicio-asistente/  Intermediario del asistente con el modelo de lenguaje
servicio-derechos/   Verificación de suscripciones
docs/                Diseño, decisiones y estado detallado
```

## Cómo ejecutarlo

Versión web, en Windows (PowerShell). Requiere JDK, Node.js y Docker.

```powershell
docker compose up -d
cd backend
.\gradlew.bat bootRun --args="--spring.profiles.active=dev"
```

En otra terminal:

```powershell
cd frontend
npm install
npm run dev
```

Abre `http://localhost:5173`. El perfil `dev` es solo para uso local: abre el registro y escucha en `127.0.0.1`.

La app Android se compila con `android\compilar.ps1 assembleDebug` (requiere el SDK de Android y un JDK indicado en `local.properties`).

jFuzzyLogic no está en Maven Central; se descarga desde JitPack.

## Estado

Proyecto en desarrollo, **no publicado**.

- La app Android personal es la parte más completa.
- El asistente y las cuentas existen solo en variantes de prueba o comercial; la suscripción se ha verificado solo en local.
- La versión web tiene el registro cerrado por defecto y le faltan medidas antes de abrirse al público.

El detalle de lo comprobado y lo pendiente está en [docs/ESTADO.md](docs/ESTADO.md) y [docs/MAESTRO.md](docs/MAESTRO.md).

## Autor

J. Enrique Castruita López · [github.com/J-EnriqueCL](https://github.com/J-EnriqueCL)

Desarrollado con apoyo de Claude Code como asistente de programación.
