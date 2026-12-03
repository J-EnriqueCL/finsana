# FinSana

Análisis financiero personal con lógica difusa. Backend Spring Boot + Kotlin; frontend React PWA (compilado y probado con tsc, Vitest y build; Node 26.13.0).
Visión y estado: [README.md](README.md) · [docs/ESTADO.md](docs/ESTADO.md) · [docs/frontend-pwa.md](docs/frontend-pwa.md)
· [docs/contrato-dashboard.md](docs/contrato-dashboard.md).

## Cómo trabajar aquí

- Antes de programar, explica el plan. Trabaja **módulo por módulo** y espera confirmación.
- Orden: modelo financiero → API → análisis → seguridad → frontend. Cada módulo compila y pasa pruebas antes
  de seguir.
- No inventes resultados de pruebas. No afirmes que algo está validado si no lo ejecutaste. Distingue lo que
  comprobaste tú de lo que reportó el usuario; anótalo en `docs/ESTADO.md`.
- No añadas herramientas de prueba ni dependencias nuevas (p. ej. PostgreSQL embebido) sin justificarlo y preguntar.
  (Módulo 4 añadió, con aprobación, `spring-boot-starter-security` y `spring-security-test`.)
- No publiques ni contrates servicios sin aprobación explícita.
- Recomendaciones al usuario final: educativas y generales, nunca asesoría personalizada.

## Stack y entorno

- Spring Boot 3.5 + Kotlin 2.3 + Gradle Kotlin DSL (wrapper 9.8.2). JDK 25 en esta máquina.
- PostgreSQL 16 + Spring Data JPA + Flyway. Frontend: React + TypeScript + Vite + Recharts (PWA).
- Pruebas: JUnit 5, MockK, Testcontainers (Docker funciona en esta máquina).
- Windows/PowerShell: usa `.\gradlew.bat`.

## Comandos

```powershell
docker compose up -d           # PostgreSQL 16 (raíz del repo)
cd backend
.\gradlew.bat clean build      # compilar + pruebas
.\gradlew.bat test             # pruebas
.\gradlew.bat bootRun          # API en :8080 (necesita PostgreSQL)
```

## Directorios

- `backend/src/main/kotlin/com/finsana/{usuario,finanzas,difuso,shared}/{api,domain,infrastructure}`
- `nucleo/src/main/kotlin/com/finsana/...`: núcleo compartido (Kotlin puro, **sin Spring ni JPA**, bytecode Java 17,
  solo `kotlin-stdlib`), incluido desde el backend con `includeBuild("../nucleo")` (coordenada `com.finsana:finsana-nucleo`).
  Mismos paquetes que en el backend. Contiene `difuso/domain/{ModeloDifuso,MotorDifusoService}.kt`, `shared/domain/{Excepciones,Transacciones}.kt`
  y `finanzas/domain/{ParametrosModelo,Movimiento,Patrimonio,Periodo,Calculo,Puertos,Analisis,OperacionesPatrimonio,ResumenPeriodoService,GastoReferenciaService,PeriodoService,MovimientoService,IndicadorFinancieroService,GeneradorRecomendacionesPorReglas,AnalisisService}.kt`
  (fases 1a, 1b, 2, 3 y 4, `docs/ESTADO.md` §11–17).
  Los servicios del núcleo no llevan anotaciones: declaran su límite con el puerto `Transacciones` (`escritura`/`lectura` + `"Clase.metodo"`). En
  el backend lo implementa `TransaccionesSpring`, que replica `@Transactional`, y los beans se declaran en `*Config`
  (`ServiciosPatrimonioConfig`, `ServiciosConsultaPeriodoConfig`, `ServiciosPeriodoMovimientoConfig`, `ServiciosAnalisisConfig`). Una llamada interna
  entre métodos públicos usa una función privada sin transacción (como la auto-invocación sin proxy). Ya no queda ningún servicio con `@Transactional`
  en el backend. Kotlin no permite el *smart cast* sobre propiedades públicas de clases del
  núcleo usadas desde el backend: usar `when (val x = ...)`. `verificacion-android/` (app aislada de verificación) consume el JAR del núcleo con `includeBuild("../nucleo")`, sin copiar el dominio
  (`docs/ESTADO.md` §18); su `TransaccionesRegistradora` solo registra el uso del puerto: no valida atomicidad ni persistencia.
- `backend/src/main/resources/db/migration` · `backend/src/main/resources/fuzzy/finsana.fcl`
- `backend/src/test/kotlin/...` · `docs/` · `frontend/` (React+TS+Vite; compilado y probado; ver `docs/frontend.md`)

## Decisiones estables

**Arquitectura**
- Controladores sin lógica de negocio; DTOs en el borde HTTP; Bean Validation; `@RestControllerAdvice`.
- Montos en `BigDecimal`. Dominio fuera de JPA/HTTP; adaptadores en `infrastructure`.
- **Migraciones Flyway: nunca editar una ya aplicada.** El repositorio llega a V7 (`perfil_financiero`, solo aditiva); la
  siguiente es V8. Consta que V1–V6 se aplicaron a la base de uso (esquema v6, `docs/ESTADO.md` §5); **no consta en las notas
  que V7 se haya aplicado a ella** (sí probada en pruebas: `docs/ESTADO.md`, «Perfil financiero, Etapa 1»). Tampoco editar V7.
  V6 fue evolutiva (renombró columnas y agregó restricciones) y aborta si hay datos en `analisis_financiero` o
  `recomendacion`. Prohibido `DROP ... CASCADE`. Borrar tablas o columnas exige aprobación específica.

**Motor difuso**
- Mamdani, defuzzificación COG. Entradas del FCL `tasa_ahorro`, `deuda_ingreso`, `meses_emergencia`; salidas
  `salud_financiera` y `riesgo_financiero`. No cambiar funciones de pertenencia ni reglas sin aprobación.
- Significado real de las entradas: `tasa_ahorro` = **tasa de excedente**; `deuda_ingreso` = **carga
  comprometida de deuda**; `meses_emergencia` = **cobertura de emergencia**.
- Aislado tras `MotorDifusoService`. El adaptador recorta entradas antes de evaluar y sincroniza el acceso
  al `FIS` (no es thread-safe).
- jFuzzyLogic **no está en Maven Central**: viene de JitPack con el commit fijado en `build.gradle.kts`.
- `finsana.fcl` se edita directamente. jFuzzyLogic no admite `RANGE` en `FUZZIFY`. Tras tocarlo, ejecutar
  `FuzzyEngineIntegrationTest`.

**Datos financieros**
- Se capturan **movimientos individuales** (ingreso, gasto, pago de deuda). Los totales del periodo se
  calculan desde ellos; nunca se suman a la vez totales manuales y movimientos de los mismos importes.
- `egresos_totales = gastos_consumo + pagos_deuda_reales`; `excedente = ingresos_netos − egresos_totales`.
  Son campos distintos en modelos, DTOs y base de datos; no hay un `gastos` genérico.
- La carga de deuda usa **cuotas previstas**; los pagos reales alimentan el flujo de caja. Un pago no reduce
  por sí solo el saldo de la deuda: el saldo se actualiza en una operación explícita.
- Cada análisis guarda una **fotografía inmutable** con valores y fechas; un nuevo cálculo crea otra
  evaluación. Nunca se usan cuotas ni saldos actuales para evaluar meses históricos como si fueran de ese mes.
- Si un indicador no se puede calcular (divisor 0), es `NoCalculable` con su motivo, nunca 0.
- Sin compras a crédito ni transferencias entre cuentas propias en el MVP (el modelo no evita el doble conteo
  con tarjeta; no ofrecer esa función como terminada).
- Fechas: zona horaria de negocio configurable (inicial `America/Mazatlan`) y `Clock` inyectable. Sin
  tolerancia en fechas futuras.
- `registro_mensual` es la cabecera del periodo (estado ABIERTO/CERRADO), sin totales. Cerrar solo meses
  terminados; un mes cerrado bloquea sus movimientos; reabrir es explícito y no borra saldos.
- Los saldos de un periodo (`saldo_periodo`) los **declara o confirma** el usuario con `fecha_saldo`,
  `capturado_en` y `procedencia`. Los saldos actuales solo se ofrecen como ayuda; nunca se guardan solos como
  históricos. Análisis definitivo solo de meses cerrados con saldos del cierre del mes.
- Gasto de referencia de emergencia: promedio de los 3 meses calendario inmediatamente anteriores solo si los
  tres están cerrados; si no, el estimado del usuario; si no, no se calcula. Cuotas previstas aparte.
- Reserva de emergencia: marca sobre el activo líquido completo, dentro de los activos totales.
- Modelo implementado y limitaciones: `docs/modelo-financiero.md`.
- **Análisis** (`docs/analisis.md`): solo de meses cerrados; fotografía inmutable (sin endpoints de edición; `@Immutable`);
  un nuevo cálculo crea otro análisis. Datos faltantes nunca son cero; sin activación de reglas = fallo técnico, no `DEFAULT`.
  Errores distintos: 409 estado, 422 datos insuficientes, 500 motor.
- Niveles (20/40/60/80 y 35/65) y umbrales de recomendaciones (36 % sobre ingreso neto, 3 y 6 meses, 10 % y 20 %) son
  **parámetros académicos**, no una escala validada; viven en `ParametrosModelo`. Cambiarlos o cambiar el FCL o los textos de
  recomendaciones exige subir `VersionModelo` y la huella fijada en las pruebas.
- Protocolo de bloqueo: toda escritura sobre un mes toma `FOR NO KEY UPDATE` de su cabecera (dos meses: orden ascendente); el
  análisis toma los 3 meses anteriores (creando la cabecera si falta, porque `FOR NO KEY UPDATE` no bloquea filas ausentes) y el
  analizado, en orden ascendente, antes de leer. No se afirma ausencia de interbloqueos.
- La traza de reglas (grado de soporte) es intensidad de activación, no probabilidad; la explicación por indicadores va aparte.

**Seguridad**
- No todas las tablas tienen `usuario_id`; ver la tabla real en `docs/ESTADO.md`.
- Todo recurso se consulta con su propietario (nunca `findById` solo). Ajeno o inexistente → `404`.
- El aislamiento por usuario se implementa **y se prueba** con dos usuarios. Las claves foráneas compuestas
  son defensa adicional, no sustituyen la autorización.
- **Autenticación (Módulo 4, `docs/seguridad.md`)**: Spring Security con **sesión HTTP en memoria + cookie `FINSANA_SESION`**
  (`HttpOnly`, `Secure` por defecto, `SameSite=Strict`, `Path=/`, sin `Domain`), inactividad 2 h (sin límite absoluto aún),
  **sin JWT, refresh tokens, OAuth ni Redis**. Mismo origen y sin CORS. El Módulo 4 no añadió migraciones.
- CSRF por doble envío: cookie `XSRF-TOKEN` + cabecera `X-XSRF-TOKEN`. El cliente pide `GET /api/v1/auth/csrf` al iniciar y tras
  `login` y `logout`, lo guarda en memoria y reintenta **solo** `403 CSRF_INVALIDO`, una vez. No es la cookie de sesión, ni
  garantía de origen, ni protección contra XSS.
- `UsuarioActual` es una interfaz; la implementa `UsuarioActualSpring` (sesión). **`X-Usuario-Id` ya no existe**: se ignora en
  todos los perfiles. El perfil `dev` no concede identidad: solo escucha en `127.0.0.1`, quita `Secure` a las cookies y abre el registro.
- Estados: sin sesión `401`; escritura sin CSRF válido `403 CSRF_INVALIDO` (el CSRF se evalúa antes que la autorización); recurso
  ajeno `404`; límite de intentos `429`. Credenciales incorrectas: `401` genérico, tiempo no constante. El `409` de correo repetido
  revela qué correos existen (limitación del MVP, rediseñar antes de publicar).
- Contraseñas: bcrypt con prefijo `{bcrypt}`, 10 caracteres mínimo y 72 bytes UTF-8 máximo (se rechaza, no se trunca), sin recorte ni
  normalización. Intentos: 5 fallos por cuenta y 30 por IP en 15 min, 10 registros por IP por hora (parámetros del MVP, en memoria,
  sin confiar en `X-Forwarded-For`).
- `registro-habilitado` está **cerrado por defecto** (`FINSANA_REGISTRO_HABILITADO`). El MVP no está listo para registro público
  indiscriminado. No registrar usuarios en la base de uso sin avisar.
- No bajar de `INFO` los registradores fijados en `application.yml` (ids de sesión y cuerpos con importes). En pruebas HTTP no usar
  `csrf()` de `spring-security-test` (cambia el repositorio de tokens compartido): usar el doble envío de `ApiBase`.
- El propietario de un recurso sale de `UsuarioActual`; ningún DTO acepta `usuarioId` y editar no cambia dueño.
- No hay usuarios de ejemplo: se crean con `POST /api/v1/auth/registro`. Nunca insertar usuarios en migraciones.
- API en `/api/v1`: errores `{codigo, mensaje, detalles}` con códigos estables; importes y ratios de dominio como
  cadena decimal (campo a campo con `@get:Importe`); ver `docs/api.md`.
- En Kotlin, un comentario con `/**` o `/*` dentro (p. ej. una ruta `/api/v1/**`) abre un comentario anidado.
- Comandos útiles: `.\gradlew.bat bootRun --args="--spring.profiles.active=dev"` (dev, solo local).
- Pendiente antes de publicar (`docs/seguridad.md` §13): verificación de correo y recuperación de cuenta, respuesta del registro
  sin filtrar correos, anti-abuso, HTTPS y proxies, límite absoluto de sesión, almacén de sesiones compartido.

**Frontend/PWA**: el service worker cachea solo código; `/api/**` va siempre por red; sin datos financieros ni tokens en
almacenamiento del navegador. Detalle en `docs/frontend-pwa.md`. Implementación y estado en `docs/frontend.md` (Node 26.13.0 disponible; frontend verificado con tsc, Vitest y build; no instalar ni actualizar Node global sin permiso).
