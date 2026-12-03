# FinSana: bitácora de alcances (A, B y C)

Documento de consolidación. Resume el estado, los commits, las decisiones, los límites, la evidencia y los pendientes. El detalle de cada alcance vive en su documento: [personalizacion.md](personalizacion.md) (A), [suscripcion.md](suscripcion.md) (B), [rediseno.md](rediseno.md) (C) y [ESTADO.md](ESTADO.md) (base del proyecto).

Estado de publicación: el alcance A y todo lo anterior (hasta `417caef`) **ya están publicados** en la rama remota `chore/frontend-validado-laptop`. Los alcances B y C (de `0ab3a0e` en adelante) quedaron **cerrados en local**; su publicación en esa rama se registra en el historial de git. `main` sigue en el primer commit y no se ha abierto ningún PR. El asistente de chat (etapa 4) está publicado en la rama remota `chore/tramo3-asistente` (publicado el 2026-12-02; los commits posteriores se registran en el historial de git); no está fusionado en `main` ni en `chore/frontend-validado-laptop`. Este documento no contiene correos, tokens, claves ni datos personales.

## 1. Estado de cada alcance

| Alcance | Contenido | Estado |
|---|---|---|
| A | Personalización por cuenta (perfil financiero, cuestionario, accesos y vistas según el perfil) | **Cerrado** |
| B | Suscripción y política de acceso (variante comercial, derecho, compras, «Mi acceso», borrado de cuenta) | **Cerrado en local** |
| C | Rediseño visual y de experiencia (sistema de diseño, tema, pantallas, onboarding) | **Cerrado en local** |
| D | Funciones neuronales futuras | **No iniciado.** Hoy no existe ninguna red neuronal ni reconocimiento de patrones, y no se afirma ninguna |
| Asistente de chat (etapa 4) | Chat financiero de la variante `prueba` (bloques 4.1 a 4.7; detalle en [asistente-chat-etapa4.md](asistente-chat-etapa4.md) y [asistente-chat.md](asistente-chat.md)) | **Publicado, sin cerrar** (rama `chore/tramo3-asistente`; el chat se probó en un teléfono real el 2026-12-02, según reporta la usuaria; el caso del token caducado sigue sin probarse en el teléfono; falta el cierre 4.9) |

Nota: la «etapa 4» del asistente de chat no es la «etapa 4» de FinSana Prueba (el recorrido mínimo del sistema experto por cuenta, commit `7f690f0`, que consta en `docs/ESTADO.md`); son trabajos distintos con el mismo número.

## 2. Commits relevantes

### Antes de los alcances (base)
Núcleo Kotlin y motor difuso de producción, app Android personal sobre SQLite (análisis, respaldo y restauración), variante `prueba` con acceso técnico y cuentas por identificador, y el recorrido mínimo del sistema experto por cuenta.

| Commit | Contenido |
|---|---|
| `1789e54`, `ef911cc`, `8662989`, `85b7e40` | Núcleo extraído con el puerto Transacciones: patrimonio, periodo, movimientos, análisis, indicadores y recomendaciones |
| `ef4a80a` | Motor difuso de producción en Kotlin puro |
| `72578f2`, `7f32305`, `5a6bf66`, `2dd6886`, `32356bc` | App personal en Android: carcasa, patrimonio, movimientos y periodos, análisis, respaldo y APK release |
| `6803de1`, `220aaf0`, `23f2d17` | Perfil financiero, requisitos de análisis, Inicio rediseñado, Mi perfil, Analizar y Más; puerta de acceso en la app personal |
| `47b5468`, `95f293d`, `7f690f0` | Variante `prueba`: acceso técnico, cuentas por identificador, apertura segura y recorrido por cuenta |

### Alcance A: personalización por cuenta
| Commit | Contenido |
|---|---|
| `af68243` | Especificación del cuestionario y la personalización por cuenta |
| `17dccdb` (B1) | Reglas puras del cuestionario |
| `69e09e1` (B2) | Capacidad y estado «pospuesto» |
| `442c1e1` (B3) | Cuestionario de primer uso y de personalización |
| `2fcffd7` (B4a) | Accesos y navegación según el perfil |
| `203329c` (B4b) | Presentación de recomendaciones y vistas por perfil |
| `417caef` (B5) | Regresión final de la personalización por cuenta |

Nota: las etiquetas B1 a B5 son los bloques internos del alcance A; no son el alcance B.

### Alcance B: suscripción y política de acceso (S0 a S10)
| Commit | Contenido |
|---|---|
| `0ab3a0e` (S0) | Especificación de la suscripción y la política de acceso |
| `5db3dbd` (S1) | Variante comercial y conjunto de fuentes común |
| `08ff87e` (S2 a S5) | Exportación legible, dominio de derechos, almacén firmado y puerta de derecho |
| `d0b9615` (S6) | Servicio de derechos en Supabase |
| `f851c22` (S7) | Sesión persistente de la variante comercial |
| `2d8e54a` (S8) | Compras con Google Play y restauración |
| `6e5048c` (S9) | Pantalla «Mi acceso», oferta y avisos de caducidad |
| `9479d2a` (S10) | Borrado de cuenta, equivalencia del análisis y regresión final del alcance B |

### Alcance C: rediseño visual y de experiencia (C0 a C7)
| Commit | Contenido |
|---|---|
| `2b50dc0` (C0) | Documento del alcance y decisiones |
| `310220c` (C1) | Sistema de diseño: tokens, tema manual (sistema, claro, oscuro) y componentes base |
| `b2297ee` (C2) | Piloto de Inicio: cifra clave, tendencia y estado de salud |
| `38acc3e` | Persistencia de la apariencia en Android con un canal nativo mínimo |
| `79db279` (C3) | Resultado del análisis como conclusión clara |
| `8263f7d` (C4) | Flujo de Analizar con avance visible, pasos agrupados y ayudas breves |
| `672b502` (C5 y C6) | Movimientos, Mis cuentas y onboarding rediseñados (un solo commit por dependencias compartidas) |
| `0e856c5` (C7) | Más, Periodos, Respaldo y Mi acceso con coherencia visual; cierre del alcance C |

## 3. Decisiones

### Aprobadas
- Alcance C: un solo frontend para todas las variantes (la app personal cambia visualmente, no de comportamiento).
- Mejora contenida con piloto en Inicio; se mantiene el esmeralda y la sobriedad.
- Tema elegido a mano (sistema, claro, oscuro) y guardado en el teléfono mediante un canal nativo mínimo y separado, que guarda solo el tema.
- Gráficas de tendencia, composición del patrimonio e ingresos contra gastos (sin metas), usando solo datos que ya entrega la capa existente.
- Cuatro pestañas: Inicio, Movimientos, Mis cuentas y Más.
- Ritmo por bloques grandes (C0 a C2, C3 y C4, C5 y C6, C7).
- Los textos nuevos de C3 a C7, incluidos «Tu app», «Tu acceso» y «Tu mes y tus datos», quedan aprobados **como provisionales**. Los textos legales y de derechos no se modificaron.
- Precio anual y moneda: decisión de negocio posterior (ver [suscripcion.md](suscripcion.md)).

### Pendientes
- Aprobación definitiva (no provisional) de los textos nuevos del alcance C.
- Dirección pública de soporte dedicada y distinta de la personal (dato pendiente; no se escribe en el repositorio).
- Precio y moneda de la compra inicial y de la renovación.
- Revisión de contracargos y revocación explícita de compras fallidas (ver §7).
- Decidir cuándo hacer push y si se inicia el alcance D.
- **Solo si el repositorio se hace público** (hoy es privado, comprobado por la usuaria en GitHub el 2026-12-02): decidir antes qué hacer con el correo personal de autor del commit `01bed2d` y con el modelo exacto del teléfono que consta en `docs/ESTADO.md`. Por decisión de la usuaria, ambos se dejan como están. Los dos figuran en el historial de Git: quitarlos de él exigiría reescribirlo.

## 4. Límites aceptados y limitaciones documentadas

- **e2e `release` no repetible:** la comprobación de datos del build anterior no se puede repetir porque la firma cambia entre debug y release. El resto de ese guion pasó (no depurable, sin red). El verificador de APK cubre lo comprobable de la variante release.
- **`restaurar-v3` fuera de la batería estándar:** no forma parte de la batería estándar de e2e (limitación aceptada antes).
- **Selector de mes en inglés:** el selector nativo de mes de la WebView muestra el mes en inglés. Es preexistente y no es parte del alcance C.
- **Panorama de Mis cuentas:** usa la posición de hoy que entrega la capa de datos, no una por mes.
- **Fallos del emulador:** con el emulador encendido muchas horas, algunos guiones fallan (por ejemplo `cuestionario-atras` y `modulos-prueba`) y pasan tras reiniciarlo en frío. También hubo rechazos simulados de inicio de sesión que pasaron al repetir. Ninguno ocultó un fallo del código.
- **Validaciones externas pendientes:** nada se ha probado contra Google Play ni Supabase de producción (ver §7).
- **Entorno de desarrollo:** en esta máquina, el shell de Git Bash puede convertir rutas y hacer que `vitest` o PowerShell corran en otra carpeta; los guiones de mutación usan rutas absolutas de Windows para evitarlo.

## 5. Pruebas ejecutadas y evidencia principal

Cifras de la regresión final del alcance C (commit `0e856c5`).

| Prueba | Resultado |
|---|---|
| Compilación limpia | correcta en las 5 variantes (personal en depuración y release, `prueba`, `comercial` y `comercialDepuracion`) |
| Vitest | 568 de 568 (incluye contraste WCAG AA en claro y oscuro) |
| `tsc` | sin errores |
| Servicio de derechos con Node | 62 de 62 |
| JVM personal / `prueba` / comercial / `comercialDepuracion` | 101 / 276 / 406 / 403, sin fallos |
| Autopruebas personal / `prueba` / `comercialDepuracion` | 74 / 38 / 8, todas aprobadas |
| Verificador de APK | 0 fallos: la comercial de release no es depurable, no lleva autopruebas ni cliente simulado, y sus permisos son los esperados |
| e2e completo | 32 guiones, tres variantes, todos aprobados (los que fallaron en la tanda pasaron al repetir; ver §4) |
| e2e de C7 (`mas-c7`) | sin desbordes horizontales a 320, 360 y 412 px, en claro y oscuro |
| `git diff` de Android, backend, núcleo, servicio de derechos, `frontend/src/api` y `frontend/src/util` durante C5 a C7 | vacío: la app personal no cambió de comportamiento |

### Mutaciones
- Mutaciones propias de cada entrega (una falla deliberada por vez; la prueba o el e2e debe detectarla): C1 a C6 repetidas en la regresión final, todas detectadas; 6 nuevas de C7, todas detectadas.
- Mutaciones del canal nativo de apariencia (K1 a K8, E1 a E3): todas detectadas por JVM o por e2e.
- Algunas mutaciones se detectan por fallo de compilación, lo que también cuenta como detección.

### Regresiones finales
- Alcance A: regresión de personalización por cuenta (datos intactos, aislamiento entre cuentas, recomendaciones idénticas con cualquier perfil): 11 de 11 en `regresion-prueba`.
- Alcance B: regresión final de S10 (borrado de cuenta, equivalencia del análisis); su detalle está en [suscripcion.md](suscripcion.md).
- Alcance C: la tabla anterior.
- Confirmado en la regresión final de C: exportación y acceso a lo ya creado sin derecho, sin red y sin Google (`libre-sin-red`, `comercial-depuracion`, `compatibilidad-respaldo`, `respaldo`, `compra-comercial`).

## 6. Reglas fundamentales que no cambian

1. Los datos financieros nunca salen del teléfono.
2. La exportación y el acceso a lo ya creado funcionan sin derecho, sin red y sin Google.
3. El derecho solo gobierna **crear análisis nuevos con el motor**.
4. La app personal no cambia de comportamiento.
5. El servicio de derechos no registra ni copia el correo.
6. El token de renovación no se guarda en la base financiera.
7. La comercial de release no es depurable y no lleva autopruebas ni cliente simulado.
8. `comercialDepuracion` nunca se publica.
9. `domStorageEnabled` sigue desactivado.
10. El canal de apariencia guarda solo el tema (una palabra: sistema, claro u oscuro).

Otras reglas vigentes: no se cambian datos, SQLite, esquema ni migraciones sin autorización; la interfaz no recalcula cifras; el motor y su contrato no cambian; los textos legales y de derechos no cambian sin aprobación; el orden del primer acceso es cuenta, cuestionario y oferta.

## 7. Pendientes externos

Nada de esto se ha hecho ni verificado fuera del equipo de desarrollo:

- Despliegue del servicio de derechos en Supabase de producción.
- Cuenta de desarrollador de Google Play.
- Canal interno de pruebas.
- Cuenta de Google dedicada a pruebas.
- Cuenta de servicio y credenciales para la API de Google Play.
- Suscripción push de Pub/Sub.
- Claves `supabase.comercial.*`.
- Clave de firma comercial.
- `versionName` e identificador definitivo.
- Pruebas reales de compra, renovación, cancelación y reembolso.
- Revisión de contracargos y revocación explícita de compras fallidas.

## 8. Próximos pasos recomendados

1. **Decidir el PR a `main`** (hoy `main` solo tiene el primer commit, con una versión inicial del proyecto; no incluye lo posterior) y revisar antes `.claude/settings.json`, que está versionado tanto en `main` como en la rama, con contenidos distintos. `.claude/tarea-noche.txt` no está versionado y queda ignorado.
2. **Cerrar los datos de negocio**: dirección de soporte, precio y moneda, `versionName` e identificador definitivo.
3. **Preparar el entorno externo** en este orden: cuenta de desarrollador de Google Play, canal interno de pruebas, cuenta de Google de pruebas, cuenta de servicio y credenciales, suscripción push de Pub/Sub, y despliegue del servicio en Supabase de producción con sus claves.
4. **Hacer las pruebas reales** de compra, renovación, cancelación y reembolso en el canal interno, y resolver con ellas la revisión de contracargos y la revocación explícita de compras fallidas.
5. **Generar la firma comercial** y repetir el verificador de APK sobre el artefacto final.
6. **Aprobar de forma definitiva los textos** provisionales del alcance C, o ajustarlos.
7. **Alcance D** (funciones neuronales): no iniciarlo hasta tener autorización expresa y un documento de alcance propio.
