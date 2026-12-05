# FinSana: documento maestro

Resumen y mapa. No sustituye a los documentos que cita. **Al día hasta la viabilidad de un gasto y la vuelta atrás del proxy (2026-12-05)**, rama `feat/chat-viabilidad`, código y documentos sobre `719677b`.

**Ramas:** `L` = `chore/frontend-validado-laptop`; `T` = `chore/tramo3-asistente`; `DE` = `feat/alcance-d-e`; `V` = `feat/chat-viabilidad` (sin publicar al escribir esto). **El PR #1 está fusionado en `main`** (`8a8925c`, 2026-12-03): lo marcado abajo como `L`, `T` o `DE` está también en `main` (Git).
«No consta» significa que no está en los documentos ni en Git. Publicación según las referencias remotas conocidas localmente.

## 1. Qué es FinSana

- Análisis financiero personal con lógica difusa; las recomendaciones son educativas y generales, nunca asesoría personalizada. *(`CLAUDE.md`)*
- Backend Spring Boot y Kotlin, frontend React PWA, núcleo Kotlin compartido y apps Android con SQLite. *(`CLAUDE.md`; `ESTADO.md` §19)*
- La app Android personal funciona sin servidor y sin permiso de internet; la variante `prueba` añade cuentas y un chat financiero. *(`ESTADO.md` §19; `asistente-chat-etapa4.md` §4)*

## 2. Estado actual

| Tema | Estado | Fuente |
|---|---|---|
| Fase | Asistente de chat: etapa 4 **sin cerrar** (falta 4.9). Viabilidad de un gasto: hecha en la app y el núcleo; por pregunta escrita, **pendiente** | `asistente-chat-etapa4.md` §14; `asistente-chat.md` §18 |
| Qué sigue | Cerrar `V` con su PR; después, medir el prompt nuevo con Gemini real antes de volver a desplegarlo | `asistente-chat.md` §18.6; decisión en sesión (2026-12-05) |
| Paso inmediato | Publicar `V` y abrir su PR (lo hace el titular). Fusionar **no despliega** la función | `texto-pr-viabilidad.md` |
| `main` | `6eb019e`, fusión del PR #5 (Ronda 2 del rediseño) | Git |
| Función alojada `asistente` | **Versión 5**, ACTIVE, con el código de `6eb019e`. La versión 4 (con `viabilidad_gasto`) se revirtió; causa de su fallo **sin confirmar** | `asistente-chat.md` §18.6; `ESTADO.md`, «Chat: viabilidad de un gasto» |
| Alcances D y E | D: **cerrado con la parte básica**; D2 y D3 pospuestos. E: lo definido, hecho salvo `restaurar-v3`. En `main`. Probados en el teléfono, TalkBack incluido (reportado) | `progreso-d-e.md` §15 y §16 |
| Esquema SQLite de las apps Android | En `main`, versión 5. En el teléfono, `prueba` migrada sin incidencias (reportado); la app personal del teléfono no se actualizó al instalar `prueba` | `progreso-d-e.md` §16; Git (`cf33892`) |
| Base de datos de uso | Consta esquema v6. El repositorio llega a V7; no consta que V7 esté aplicada | `ESTADO.md` §5; `CLAUDE.md` |

## 3. Línea de tiempo

### Base

| Fase | Estado | Cierre | Rama | Fuente |
|---|---|---|---|---|
| Módulos 0 a 3 (base, modelo, API, análisis) | Módulos 1 a 3 aprobados; `main` ya incluye las migraciones V1 a V6 | No consta | `main`, `L`, `T` | `README.md`, «Orden de trabajo»; Git (`1efa704`) |
| Módulo 4 (seguridad) | Implementado, **sin aprobación formal**; su código ya está en `main` y el PR se fusiona así | No consta | `main`, `L`, `T` | `ESTADO.md` §5c; Git (`1efa704`); decisión de la usuaria en sesión (2026-12-02) |
| Módulo 5 (frontend) | Compila y pasa pruebas; navegador y PWA sin probar | No consta | No consta | `ESTADO.md` §5d; `frontend.md` |
| Evaluación offline y `verificacion-android` | Coincidencia en teléfono con el APK de la etapa 2; el adaptado, solo emulador | `82f1825` (2026-11-05) | `L`, `T` | `ESTADO.md` §9, §10, §18 |
| Núcleo, fases 1a y 1b | 1b cerrada y aceptada | `1789e54` (2026-11-04) | `L`, `T` | `ESTADO.md` §11 a §14; Git |
| Núcleo, fases 2, 3 y 4 | Implementadas y verificadas | `ef911cc`, `8662989`, `85b7e40` (2026-11-05) | `L`, `T` | `ESTADO.md` §15 a §17; Git |
| App personal Android, bloques 0 a 6 | Hechos en emulador | `ef4a80a` a `32356bc` (2026-11-05) | `L`, `T` | `ESTADO.md` §19; `bitacora-alcances.md` §2 |
| Requisitos de análisis y perfil, etapa 1 | Hechos | `6803de1`, `220aaf0`, `23f2d17` (2026-11-15) | `L`, `T` | `ESTADO.md` §19; Git |

### Cuentas y acceso

| Fase | Estado | Cierre | Rama | Fuente |
|---|---|---|---|---|
| Piloto Supabase (correo y Google) | Probado en parte (reportado por la usuaria); confirmación del identificador de usuario en el panel: no consta | `47b5468` (acceso técnico) | `L`, `T` | `ESTADO.md`, «Piloto Supabase»; `bitacora-alcances.md` §2 |
| Control de acceso (`ControlAcceso`) | Hecho | `23f2d17` | `L`, `T` | `ESTADO.md`, «FinSana Prueba: etapa 1» |
| FinSana Prueba, etapas 2 y 2.1 | 2.1 cerrada | `47b5468` | `L`, `T` | `ESTADO.md`, «CIERRE de la etapa 2.1» |
| FinSana Prueba, etapas 3 y 4 | Hechas | `95f293d`, `7f690f0` (2026-11-15) | `L`, `T` | `ESTADO.md`, etapas 3 y 4; Git |

### Alcances

| Alcance | Estado | Cierre | Rama | Fuente |
|---|---|---|---|---|
| A, personalización (B1 a B5) | Cerrado; re-verificado el 2026-12-02 | `417caef` (2026-11-17) | `L`, `T` | `personalizacion.md` §14 |
| B, suscripción (S0 a S10) | Cerrado, verificado en local | `9479d2a` (2026-11-18) | `L`, `T` | `suscripcion.md` §11 |
| C, rediseño (C0 a C7) | Cerrado | `0e856c5` (2026-11-19) | `L`, `T` | `rediseno.md` §4 y §12 |
| D, sugerencia de categoría (previsto como «funciones neuronales») | **Cerrado con la parte básica** (D0 y D1); probado en teléfono (reportado); D2 y D3 pospuestos. **No hay ninguna red neuronal** | `8a8925c` (2026-12-03) | `DE`, `main` | `progreso-d-e.md` §15 y §16 |
| E, tanda 1 | Entregada | `c210086` (2026-11-19) | `L`, `T` | `alcance-e.md` §1 a §6 |
| E, P4 (dona de activos) | Entregada | `e7131f8`, `c8d0ab4` (2026-11-19) | `L`, `T` | `alcance-e.md` §7 |
| E, P5 (dona de deudas) | Entregada | `538daf0`, `9ebd621` (2026-11-29) | `L`, `T` | `alcance-e.md` §8; Git |
| E, P3 | Descartada por ahora | — | — | `alcance-e.md` §8 |
| E, P1 y P2 | P1 solo se menciona; definición de P1 y P2: no consta | No consta | No consta | `alcance-e.md` §8.5 |
| E, pendientes de 2026-12-03 (letra al 150 %, `release.mjs`, textos) | Hechos; textos aprobados; probado en teléfono con TalkBack (reportado); `restaurar-v3` pendiente | `8a8925c` (2026-12-03) | `DE`, `main` | `progreso-d-e.md` §11 a §16 |
| E, cierre formal del alcance | No consta | No consta | — | `alcance-e.md` |

### Asistente, teléfono y publicación

| Fase | Estado | Cierre | Rama | Fuente |
|---|---|---|---|---|
| Asistente, etapa 0 (decisiones) | Pendiente de revisión final | No consta (documento creado en `2d037d7`, 2026-11-29) | `L`, `T` | `asistente-chat.md` §7; Git |
| Asistente, etapa 1 (extractor) | Escrita y probada | `2d037d7` | `L`, `T` | `asistente-chat.md` §9 |
| Asistente, etapas 2 y 3a | Código y pruebas escritos; textos provisionales; commit de cierre no consta | No consta | No consta | `asistente-chat.md` §12 a §14 |
| 3b, tramos 1 y 2 (local y Gemini real) | Ejecutados; cierre no consta | No consta | No consta | `asistente-chat.md` §17 |
| Tramo 3 (proxy alojado) | Ejecutado dentro de 4.7; cierre propio no consta | No consta | `T` | `asistente-chat-etapa4.md` §12 |
| Etapa 4, bloques 4.1 a 4.7 | Hechos y publicados | `101f80a` (2026-12-01, arreglo hallado en 4.7) | `T` | `asistente-chat-etapa4.md` §7 a §12 |
| 4.8, no regresión | Medida con límites; cierre formal no consta | `c8819e2` (2026-12-02) | `T` | `asistente-chat-etapa4.md` §4.C y §13 |
| Teléfono real: pasos P0 a P5 y chat | Hecho; token caducado sin probar en el teléfono | `8afd355` (2026-12-02) | `T` | `ESTADO.md`, entradas del 2026-12-02; Git |
| Aviso ante el límite de uso (429) | Hecho; sin caso real ni teléfono | `7ad57f3` (2026-12-02) | `T` | `asistente-chat-etapa4.md` §14 |
| 4.9, limpieza y cierre | **En pausa** | — | — | `asistente-chat-etapa4.md` §14 |
| Viabilidad de un gasto (núcleo, modo guiado y pantalla) | Hecha; pruebas en PC y emulador; app `prueba` instalada en el teléfono | `b4bf350` (último cambio de producto, 2026-12-04) | `V` | `asistente-chat.md` §18 |
| `viabilidad_gasto` en la función alojada | Desplegada (versión 4) y **revertida** (versión 5). **Pendiente** de medir con Gemini real | — | `V` | `asistente-chat.md` §18.6 |
| Preparación del PR: ignorados y textos | Hechos y publicados | `1b3134f`, `7b8ef8c`, `af70f0c` (2026-12-02) | `T` | Git |
| Preparación del PR: permisos de Claude Code | Hecho y publicado | `e989fb8` (2026-12-02) | `T` | Git |
| PR #1 a `main` | **Fusionado** | `8a8925c` (2026-12-03) | `main` | Git |
| Publicación, fase 0 (sin gasto) | Pendiente | — | — | `preparacion-publicacion.md` §4 |
| Publicación, fase 1 (Supabase de producción) | Pendiente; requiere autorización | — | — | `preparacion-publicacion.md` §4 y §6 |
| Publicación, fases 2 y 3 (Play y pruebas) | Pendientes | — | — | `preparacion-publicacion.md` §4 |

## 4. Mapa de documentos

«Al día» no significa revisado línea por línea. Los números remiten a las contradicciones de §7.

| Tema | Fuente de verdad | Desactualizado | Fuente de esta línea |
|---|---|---|---|
| Reglas del proyecto y decisiones estables | `CLAUDE.md` | No se detectó | Git (`7b8ef8c`) |
| Estado detallado y quién comprobó qué | `ESTADO.md` | Títulos antiguos (4) | `ESTADO.md` |
| Estado de alcances | `bitacora-alcances.md` | Sin alcance E (3); publicación de B y C (1); identificador (9) | `bitacora-alcances.md` |
| Personalización (A) | `personalizacion.md` | Tabla de §3 (2) | `personalizacion.md` |
| Suscripción (B) | `suscripcion.md` | No consta revisión completa | `suscripcion.md` §11 |
| Rediseño (C) | `rediseno.md` | «Sin push» (1) | `rediseno.md` |
| Visualización (E) | `alcance-e.md` | No se detectó | `alcance-e.md` |
| Chat: decisiones y tramos | `asistente-chat.md` | §7 y lista del tramo 3 (5) | `asistente-chat.md` |
| Chat: integración en la app | `asistente-chat-etapa4.md` | Título de §6 (6) | `asistente-chat-etapa4.md` |
| Publicación | `preparacion-publicacion.md` | Ver 9 y 10 | `preparacion-publicacion.md` |
| Seguridad | `seguridad.md` | No se detectó | Git (`af70f0c`) |
| Frontend web | `frontend.md`, `frontend-pwa.md` | `frontend.md`: encabezado (8) | `frontend.md` |
| Presentación general | `README.md` | «Comandos» (7) | `README.md` |
| Análisis, API, modelo, tablero | `analisis.md`, `api.md`, `modelo-financiero.md`, `contrato-dashboard.md` | No consta revisión reciente | Git (últimos cambios: 2026-11-04 y 05) |
| Umbral de D2 y D3: decisiones | `propuesta-umbral-d2.md` | No se detectó | `progreso-d-e.md` §15 y §16 |
| Alcances D y E: decisiones, pruebas y pendientes | `progreso-d-e.md` §13 a §16 | `propuesta-alcance-d.md` es histórico; `texto-pr-alcance-d-e.md` sirvió para el PR #1 | Git |
| Rediseño visual y de uso: auditoría, sistema de diseño, maquetas, fases | `plan-rediseño-visual.md` | No se detectó | Git (`f784a81`) |
| Firma, servicios y verificación | `android/FIRMA.md` y los `README.md` de cada carpeta | No consta revisión reciente | Git |

## 5. Decisiones tomadas

Cuando el documento citado no fecha la decisión, la fecha es la del commit que la registró (Git).

| Fecha | Decisión | Motivo | Fuente |
|---|---|---|---|
| 2026-11-04 | Sesión HTTP con cookie, sin JWT | Mismo origen: sin CORS ni tokens en el navegador | `seguridad.md` §1 |
| 2026-11-04 | Registro cerrado por defecto | No consta (se anotó como cambio más estricto) | `ESTADO.md` §5c |
| 2026-11-05 | App personal sin servidor, con el núcleo Kotlin y SQLite | App instalable de uso personal | `ESTADO.md` §19 |
| 2026-11-15 | Crear la base por cuenta sin `Os.link` | SELinux lo deniega | `ESTADO.md`, «ajuste de creación exclusiva» |
| 2026-11-15 | En `prueba`, sin vencimiento propio de la cuenta local | No consta | `ESTADO.md`, «etapa 3» (D1) |
| 2026-11-16 | La personalización no cambia cálculo ni contenido de recomendaciones | No consta | `personalizacion.md` §2 (D4) |
| 2026-11-16 | Se conserva la dependencia Análisis → Deudas y Reserva | Relajarla afecta núcleo y bases; sería otro alcance | `personalizacion.md` §15 |
| 2026-11-17 | Registrar, consultar y exportar es gratis; el derecho solo gobierna análisis nuevos | No consta | `suscripcion.md` §3 (D4 a D6) |
| 2026-11-17 | El respaldo interno no se cifra | Conserva el formato y la compatibilidad | `suscripcion.md` §3 (D20, D21) |
| 2026-11-18 | Un solo frontend para todas las variantes | No consta | `rediseno.md` §2 |
| 2026-11-18 o 19 | El tema se guarda por un canal nativo aparte | El WebView no usa almacenamiento del navegador | `rediseno.md` §5 |
| 2026-11-19 | Identificador comercial y `versionName 1.0.0` (ver contradicción 9) | No consta | `preparacion-publicacion.md`, encabezado |
| 2026-11-19 | Soporte con cuenta dedicada; un contracargo pendiente no concede derecho | No consta | `preparacion-publicacion.md` §6 |
| 2026-11-28 | P3 descartada por ahora | Se solapa con la dona de salidas y duplica la tasa de excedente | `alcance-e.md` §8 |
| 2026-11-29 | El modelo no calcula; la redacción es local y no recibe cifras | Privacidad | `asistente-chat.md` §2, §3, §10 |
| 2026-11-29 | 20 consultas y 5 fallos por día | No consta | `asistente-chat.md` §10 |
| 2026-11-29 | Gemini gratuito solo con datos ficticios; de pago para uso real | El plan gratuito puede usar lo enviado | `asistente-chat.md` §9 y §10 |
| 2026-11-30 | El modelo solo entrega `meses`; las fechas las calcula el código | Resultados de la medición de variantes | `asistente-chat.md` §17.14 y §17.15 |
| 2026-12-01 | Sin `supabase login` ni `link`; token solo en la terminal | Guardarían credenciales por usuario de Windows | `asistente-chat.md`, lista del tramo 3 |
| 2026-12-01 | El chat se construye aparte y solo entra en `prueba` (opción B) | Que la app personal no lo incluya | `asistente-chat-etapa4.md` §6 (D2) y §8 |
| 2026-12-01 | Se acepta que `prueba` no renueve la sesión | Arreglarlo toca código compartido con las comerciales | `asistente-chat-etapa4.md` §7 |
| 2026-12-02 | La limpieza de consolas espera a la prueba del token caducado o a que la usuaria decida saltársela | La prueba necesita el proyecto de pruebas activo | `asistente-chat-etapa4.md` §13 y §14 |
| 2026-12-02 | Aviso propio ante el límite de uso, sin hora de restablecimiento | No consta | `asistente-chat-etapa4.md` §14 |
| 2026-12-02 | Se dejan el correo de autor de un commit y el modelo del teléfono; se revisa si el repositorio se hace público | No consta | `bitacora-alcances.md`, «Pendientes» |
| 2026-12-02 | La siguiente migración es V8; tampoco editar V7 | No consta que V7 esté o no aplicada en la base de uso | `CLAUDE.md` |
| 2026-12-02 | Permisos de Claude Code más estrictos | Antes de llevarlos a `main` | Git (`e989fb8`) |
| 2026-12-02 | El PR se fusiona sin aprobación formal del Módulo 4, y debe decirlo | No consta | Decisión de la usuaria en sesión |
| No consta | Alcance D pospuesto (sustituida el 2026-12-03) | No consta | `alcance-e.md`; `preparacion-publicacion.md` |
| 2026-12-03 | D se implementa según la propuesta: A en P1, P2, P4, P5, P6 y P8; B en P7; en P3, B y luego A | La recomendada en la propuesta | `progreso-d-e.md` §12; decisión de la usuaria en sesión |
| 2026-12-03 | De `components/ui.tsx` solo se migra lo que tenga equivalente claro (no hay ninguno); textos provisionales de E aprobados | No consta | `progreso-d-e.md` §12 |
| 2026-12-03 | D2 no se construye por ahora; se reconsidera cuando haya una vía viable para recoger datos de varias personas de prueba. D2 no tiene cifras de activación aprobadas | La app es para todo público; no hay hoy esa vía | `propuesta-umbral-d2.md` §3 y §6 |
| 2026-12-03 | Referencia futura para D3: muestra de 500 por método (antes 200) | Con 200, la incertidumbre casi iguala la mejora de 10 puntos exigida | `propuesta-umbral-d2.md` §4 |
| 2026-12-03 | Se retira la condición de 300 movimientos y 20 por categoría | Mide a una sola persona | `propuesta-umbral-d2.md` §5 |
| 2026-12-03 | Leyenda de las donas: el importe baja a un segundo renglón solo si no cabe | La vista con letra normal no debe cambiar | `progreso-d-e.md` §10 |
| 2026-12-03 | `contar-conceptos.mjs` solo da conteos; `propuesta-alcance-d.md` queda como histórico | La condición de volumen está retirada | Instrucción en sesión; `progreso-d-e.md` §16 |
| 2026-12-03 | Rediseño para `prueba`: una sola cabecera con «Cuenta», pestaña y tarjeta para el chat, color propio, respaldo oculto en `prueba` (sustituida), respuestas del chat solo reordenadas, fases 0 a 7 | La app se percibe con demasiado texto y poco clara | `plan-rediseño-visual.md` §11 |
| 2026-12-03 | «Respaldo» vuelve a `prueba`, habilitado en el control nativo y con selectores reales | Ocultarlo dejaba sin copia de seguridad | `plan-rediseño-visual.md` §12.1; decisión en sesión |
| 2026-12-03 | V8: cuestionario obligatorio la primera vez que se entra a una cuenta (sin implementar) | «Ajustar FinSana a tu manera» | `plan-rediseño-visual.md` §14; decisión en sesión |
| 2026-12-03 | La nube no sustituye al respaldo local: son capas distintas | Los datos financieros viven en el teléfono | `plan-rediseño-visual.md` §13 |
| 2026-12-04 | Viabilidad: «con ajustes» recorta como máximo el 50 % del gasto no esencial estimado; parámetros académicos | Aprobación del titular | `asistente-chat.md` §18.2 |
| 2026-12-05 | El prompt con `viabilidad_gasto` no se despliega sin medirlo antes con Gemini real | La versión 4 falló en una pregunta y se revirtió | Decisión en sesión; `asistente-chat.md` §18.6 |

## 6. Pendientes

La columna «PR» es criterio de Claude; los documentos solo piden decidir el PR y revisar antes la configuración (`bitacora-alcances.md` §8.1).

### De la usuaria

| Pendiente | PR | Fuente |
|---|---|---|
| Publicar `e989fb8`: **hecho** (2026-12-02) | Ya no bloquea | Git |
| Identificar la clave publicable de una prueba de sesión: **hecho** (2026-12-02); no coincide con ningún proyecto de Supabase. La comparación no distingue entre una clave inventada y una de un proyecto borrado | Ya no bloquea | Comparación de la usuaria, reportada en sesión |
| Decidir el PR a `main`: **decidido** (2026-12-03), desde `DE` | Ya no bloquea | Autorización en sesión |
| Aprobar el Módulo 4 (sigue sin aprobación formal; se decidió fusionar así) | No bloquea; debe constar en el PR | `ESTADO.md` §5c; decisión de la usuaria en sesión (2026-12-02) |
| Probar el token caducado en el teléfono, o decidir saltarlo | No bloquea; debe constar en el PR | `asistente-chat-etapa4.md` §14 |
| Cierre 4.9: consolas y proyecto de pruebas | No bloquea | `asistente-chat-etapa4.md` §13 |
| Comprobar y eliminar la copia desechable fuera del repositorio que contiene configuración sensible; no consta que se borrara | No bloquea | `ESTADO.md`, «CIERRE de la etapa 2.1» |
| Aprobar textos provisionales (C, D, chat; los de E, aprobados el 2026-12-03) | No bloquea | `rediseno.md`; `progreso-d-e.md` §12.3 y §13.1; `asistente-chat.md` §9 |
| D: aprobar los textos nuevos y confirmar las interpretaciones (la prueba en teléfono está **hecha**, reportada) | No bloquea | `progreso-d-e.md` §13.1 y §16 |
| Abrir y fusionar el PR de `DE` a `main`: **hecho** (`8a8925c`) | Ya no bloquea | Git |
| Publicar `docs/limpieza-d` y pasarla a `main` | No bloquea | `progreso-d-e.md` §16 |
| Antes de actualizar la **app personal** del teléfono, exportar un respaldo (sube el esquema a 5) | No bloquea | `progreso-d-e.md` §13.1 y §16 |
| D2: definir una vía para recoger datos de varias personas de prueba antes de reconsiderarla | No bloquea | `propuesta-umbral-d2.md` §3 |
| Un respaldo v3 real para `restaurar-v3` | No bloquea | `progreso-d-e.md` §12.2 |
| Soporte, precio y moneda | No bloquea | `bitacora-alcances.md` §8.2 |
| Clave de Gemini de pago con tope antes de usar datos reales | No bloquea | `ESTADO.md`, 2026-12-02 |
| Supabase de producción, cuenta de Play y pruebas reales | No bloquea | `preparacion-publicacion.md` §4 |
| Clave de firma propia | No bloquea | `ESTADO.md` §19, bloque 5; `android/FIRMA.md` |
| Publicar `V`, abrir y fusionar su PR | No bloquea | `texto-pr-viabilidad.md` |
| Medir el prompt nuevo con Gemini real (con su clave, sin desplegar) y autorizar un nuevo despliegue | Bloquea la viabilidad por pregunta escrita | `asistente-chat.md` §18.6 |
| Revisar los registros de la versión 4 (aplazado, no urgente) | No bloquea | `ESTADO.md`, «Chat: viabilidad de un gasto» |
| Aprobar la introducción nueva del chat (provisional) | No bloquea | `asistente-chat.md` §18.4 |

### De Claude (cada una requiere aprobación)

| Pendiente | PR | Fuente |
|---|---|---|
| Redactar el texto del PR: **hecho** (el PR #1 está fusionado) | Ya no bloquea | `texto-pr-alcance-d-e.md`; Git |
| Aplicar las correcciones de §7 que se aprueben | No bloquea | §7 |
| Preparar la lista del cierre 4.9 | No bloquea | `asistente-chat-etapa4.md` §1 (4.9) |
| Regresión de todas las variantes sobre la versión final | No bloquea | `asistente-chat-etapa4.md` §14 (comerciales sin ejecutar) |
| Mejorar interfaz según se decida (§8) | No bloquea | `alcance-e.md` §6 |

### Límites vigentes (recogidos para el PR #1)

| Límite | Fuente |
|---|---|
| Token caducado sin probar en el teléfono; 429 sin caso real | `asistente-chat-etapa4.md` §13 y §14 |
| No se comprobó que la función desplegada coincida con el código. **Después (2026-12-04):** la versión 3 coincidía con `6eb019e` salvo finales de línea | `asistente-chat-etapa4.md` §14; `asistente-chat.md` §18.6 |
| Variantes comerciales sin ejecutar tras el aviso del 429 | `asistente-chat-etapa4.md` §14 |
| Nada validado contra Google Play ni Supabase de producción | `bitacora-alcances.md` §4 y §7 |
| MVP no apto para registro público | `seguridad.md` §13 |
| No consta que V7 esté aplicada en la base de uso | `CLAUDE.md` |
| No se probó que los patrones nuevos de permisos bloqueen | Git (`e989fb8`) |
| La clave publicable de una prueba de sesión no coincide con ningún proyecto; la comparación no distingue entre una clave inventada y una de un proyecto borrado | Comparación de la usuaria, reportada en sesión (2026-12-02) |
| El Módulo 4 se fusiona sin aprobación formal; su código ya está en `main` | Decisión de la usuaria en sesión (2026-12-02); Git (`1efa704`) |
| `main` ya incluye las migraciones V1 a V6 y la seguridad; de las migraciones del backend, este PR solo aporta V7 | Git (`1efa704`) |

## 7. Contradicciones conocidas (sin resolver)

Las correcciones son **propuestas**; solo están aplicadas las marcadas como resueltas.

| # | Contradicción | Corrección propuesta | Fuente |
|---|---|---|---|
| 1 | B y C figuran «en local» o «sin push»; Git muestra sus commits en `L` y `T` | Anotar que están publicados y en qué rama | `rediseno.md`, encabezado; `bitacora-alcances.md` §1; Git |
| 2 | Personalización: «sin implementar» frente a «implementado y verificado» | Actualizar la tabla de §3 | `personalizacion.md` §3 y §14 |
| 3 | La bitácora cubre A, B y C y no recoge E | Añadir E a la tabla y a los commits | `bitacora-alcances.md`; `alcance-e.md` |
| 4 | Títulos con «sin commit», «commit pendiente» o «en curso» para trabajo ya commiteado | Añadir bajo cada título una nota con el commit, sin reescribir la historia | `ESTADO.md` §11 a §19 y FinSana Prueba; Git |
| 5 | 3b «no autorizada» y tramo 3 «no ejecutado» frente a su ejecución en 4.7 | Marcar ambos como históricos y remitir a la etapa 4 | `asistente-chat.md` §7 y §17.21; `asistente-chat-etapa4.md` §12 |
| 6 | «Decisiones que faltan», con varias resueltas después | Añadir una columna con la resolución de cada D | `asistente-chat-etapa4.md` §6 y §8 a §12 |
| 7 | «Node sin instalar, frontend sin compilar» frente a «compilado y probado» | Corregir «Comandos» | `README.md` |
| 8 | Encabezado con 14 pruebas frente a 823 | Fechar el encabezado como histórico y añadir la cifra vigente | `frontend.md`; `README.md` |
| 9 | Identificador y `versionName` decididos frente a pendientes | La usuaria decide cuál vale; corregir el otro | `preparacion-publicacion.md`; `bitacora-alcances.md` §7 y §8.2 |
| 10 | Textos «aprobados como base» frente a «pendientes de aprobación» | La usuaria aclara el alcance de la aprobación | `preparacion-publicacion.md` §6; `rediseno.md` §10 y §11 |
| 11 | «P1 a P5» nombra bloques del alcance E y pasos de la prueba en teléfono | Nombrarlos «E-P1…» y «Tel-P0…» | `alcance-e.md`; Git (`8afd355`) |
| 12 | **Resuelta** (2026-12-03): la propuesta de D parecía vigente sin serlo | Aplicada: nota de documento histórico al principio | `propuesta-alcance-d.md` |
| 13 | La bitácora y `personalizacion.md` presentan D como no iniciado, y ya está en `main` | Actualizar su estado | `bitacora-alcances.md` §1; `personalizacion.md` §13 |
| 14 | **Resuelta** (2026-12-03): `contar-conceptos.mjs` imprimía la condición retirada | Aplicada: solo conteos | `android/herramientas/contar-conceptos.mjs` |
| 15 | `personalizacion.md` y `ESTADO.md` (etapa 3) dicen que `/respaldo/*` está denegado en `prueba`; ya está permitido | Anotarlo como histórico y remitir al plan de rediseño | `personalizacion.md` §14, criterio 18; `plan-rediseño-visual.md` §12.1 |
| 16 | V8 hace obligatorio el cuestionario; `personalizacion.md` define «Configurar después» | Actualizar la especificación al programar la fase 3 | `personalizacion.md` §7 y §10; `plan-rediseño-visual.md` §14 |

## 8. Interfaz

| Tema | Situación | Fuente |
|---|---|---|
| Rediseño C0 a C7, incluido el resultado del análisis (C3) | Hecho | `rediseno.md` §4, §10, §12 |
| Tema claro, oscuro y del sistema, persistente | Hecho | `rediseno.md` §9 |
| Dona de salidas, «Siguiente paso», explicaciones, donas de activos y deudas | Hecho | `alcance-e.md` §1, §7, §8 |
| Personalización por cuenta | Hecho | `personalizacion.md` §14 |
| Chat: pantalla, modo guiado, avisos y aviso del 429 | Hecho; textos provisionales; 429 sin teléfono | `asistente-chat-etapa4.md` §8 a §11 y §14 |
| P3 (vista de ingresos) | Descartada por ahora | `alcance-e.md` §8 |
| Aprobación final de textos | Pendiente | `bitacora-alcances.md` §3; `alcance-e.md` §4 |
| Migrar las pantallas que usan `components/ui.tsx` | Revisado: ningún componente tiene equivalente claro; no se migró nada | `progreso-d-e.md` §12.1 |
| Capturas de «Mi acceso» comercial y del acceso nativo de `prueba` | Pendientes, para cuando se toquen | `alcance-e.md` §6 y §8.5 |
| «Mis cuentas» con letra al 150 % | Corregido; medido en emulador y probado en teléfono (reportado, sin detalle de tamaños). La dona de «Inicio» a esa escala: no consta | `progreso-d-e.md` §11 y §16 |
| TalkBack en las donas | Probado en el teléfono (reportado) | `progreso-d-e.md` §16 |
| Sugerencia de categoría y sus contadores en «Mi perfil» | Solo `prueba`; probados en teléfono (reportado); textos provisionales | `progreso-d-e.md` §13 y §16 |
| Causa del fallo de `cuestionario-atras` en emulador | No se reprodujo el 2026-12-03; causa no consta | `progreso-d-e.md` §11 |
| P5 en la app personal del teléfono | El 2026-11-28 no estaba; después no consta | `alcance-e.md` §8.5 |
| Selector de mes en inglés | Limitación aceptada | `bitacora-alcances.md` §4 |
| Botón «Analizar» y análisis guardados en la app personal | Pendiente, fuera del alcance A | `personalizacion.md` §15 |
| Navegador, PWA y accesibilidad web | Pendiente | `frontend.md`, «Pendientes» |
| Aviso de token caducado en el teléfono | Sin probar | `asistente-chat-etapa4.md` §13 |
| Qué es una «versión presentable» | No consta | — |

## 9. Reglas de trabajo

| Regla | Fuente |
|---|---|
| Desde el 2026-12-03 Claude puede hacer `push` de ramas de trabajo, abrir PR y fusionarlos con «Create a merge commit» si las pruebas pasan; sin `force-push` ni borrado de ramas sin confirmación; `main` solo por PR. **En la práctica no puede:** los permisos de Claude Code deniegan `git push` y no está `gh` | Autorización en sesión (2026-12-03); `.claude/settings.json` |
| No tocar el repositorio principal (carpeta `finsana`); se trabaja en el árbol de la rama | Instrucción en sesión (2026-12-02) |
| `.claude/settings.json` se cambia solo a mano | Instrucción en sesión (2026-12-02); `.claude/settings.json` |
| No revelar ni copiar claves, tokens, contraseñas, correos ni datos del teléfono; no leer los archivos locales de credenciales o firma | Instrucción en sesión (2026-12-02) |
| Antes de cada commit: mostrar estado, diff y mensaje, y esperar aprobación | Instrucción en sesión (2026-12-02) |
| Explicar el plan antes de programar; módulo por módulo | `CLAUDE.md` |
| No inventar resultados; distinguir lo comprobado por Claude de lo reportado | `CLAUDE.md` |
| Sin dependencias nuevas, publicaciones ni gastos sin aprobación | `CLAUDE.md` |
| No editar migraciones ya aplicadas | `CLAUDE.md` |
| En el teléfono, no borrar datos ni desinstalar; no tocar la app personal sin avisar | Instrucción en sesión (2026-12-02) |

## 10. Cómo se actualiza

Quien haga un commit que cambie el estado de una fase, una decisión o un pendiente actualiza **en ese mismo commit o en el siguiente** la línea correspondiente y el commit y la fecha del encabezado. Cada línea lleva su fuente. Si este documento y su fuente discrepan, **manda la fuente** y la diferencia se anota en §7 hasta que la usuaria la resuelva. *(Regla propuesta en este documento; pendiente de aprobación.)*
