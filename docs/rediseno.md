# FinSana: rediseño visual y de experiencia (alcance C)

Estado: **C0 a C7 entregados: alcance C cerrado** (en local, sin push). La persistencia del tema en Android quedó resuelta con un canal nativo mínimo (§5, §9).

## 1. Qué es y qué no es

Es una **mejora contenida** de la presentación: tipografía, jerarquía, espaciado, color, gráficas, modo oscuro y redacción general. Se conserva el esmeralda y la sobriedad actuales. No cambia la identidad ni la marca.

No es un cambio de datos, de motor, de rutas ni de política de derechos.

## 2. Decisiones aprobadas

| # | Decisión |
|---|---|
| 1 | Todas las variantes. Un solo frontend, sin ramificar por variante. La app personal cambia visualmente, no de comportamiento. |
| 2 | Lo que se siente primitivo: principalmente la presentación de datos y el flujo de análisis, y algo de apariencia general. |
| 3 | Nivel A (mejora contenida), con piloto en Inicio antes de seguir. |
| 4 | Se mantiene el esmeralda y la sobriedad. Se refinan tipografía, jerarquía, espaciado y detalles. |
| 5 | Modo oscuro con elección manual (sistema, claro u oscuro), guardada en el teléfono, con contraste de gráficas revisado en ambos modos. |
| 6 | Gráficas: tendencia en el tiempo, composición de patrimonio, ingresos contra gastos por mes. Sin metas por ahora. |
| 7 | Se mejora la redacción general. Los textos legales y de derechos solo cambian con aprobación explícita. |
| 8 | Cuatro pestañas: Inicio, Movimientos, Mis cuentas y Más. |
| 9 | Pixel 9 / AVD como referencia. Animaciones y gráficas ligeras. Todo funciona sin red y sin CDN. |
| 10 | Bloques grandes: C0+C1+C2, luego C3+C4, luego C5+C6, luego C7. |

## 3. Reglas que no cambian

- Datos, SQLite, esquema y migraciones.
- Rutas y API.
- Política de derechos, puerta y almacén firmado.
- Funciones neuronales y difusas, el motor y su contrato.
- **La interfaz no recalcula cifras.** Solo da formato a lo que entrega la capa de datos. Convertir una cadena decimal a número para dibujar una gráfica es presentación, no cálculo, y nunca se muestra ese número.
- Los textos legales y de derechos no cambian sin aprobación explícita. Son, entre otros: los de «Mi acceso» y el borrado de cuenta, la oferta, los avisos de caducidad, el aviso de que el riesgo no es una calificación crediticia y los de respaldo y exportación.
- Nada de CDN ni de recursos externos: tipografías, iconos y gráficas van empaquetados.

## 4. Bloques

| Bloque | Contenido | Estado |
|---|---|---|
| C0 | Este documento | entregado |
| C1 | Sistema de diseño: tokens, tipografía, componentes base, elección manual de tema. Sin cambiar pantallas, salvo la sección «Apariencia» en «Más» | entregado |
| C2 | Piloto de Inicio | entregado |
| C3 + C4 | Resultado del análisis y flujo de Analizar | entregado |
| C5 + C6 | Movimientos, Mis cuentas (con composición de patrimonio) y onboarding | entregado |
| C7 | Pantallas restantes, regresión final y cierre | entregado |

## 5. Sistema de diseño (C1)

- **Tokens** en `frontend/src/styles.css`: color (claro y oscuro), tipografía (escala de tamaños, pesos, cifras tabulares), espaciado, radios, sombras, movimiento y colores de gráfica.
- **Tipografía:** pila del sistema, sin fuentes externas. Se refina con escala, pesos y cifras tabulares. No se empaqueta una fuente propia: sumaría peso al APK sin cambiar la identidad.
- **Tema:** `data-tema` en el elemento raíz. Sin atributo se sigue al sistema. `claro` y `oscuro` lo fuerzan. La lógica está en `frontend/src/diseno/tema.ts`.
- **Componentes base** en `frontend/src/diseno/`: `Tarjeta`, `CifraClave`, `Etiqueta` (color más icono o texto, nunca solo color), `SelectorDeTema`.
- **Gráficas:** colores desde tokens, así que se adaptan al tema. Sin animaciones por omisión y con `prefers-reduced-motion` respetado.
- **Movimiento:** solo transiciones cortas de color y opacidad. Se desactivan con `prefers-reduced-motion`.

### Persistencia del tema en la app Android (resuelta: canal nativo mínimo)

Las WebView de las tres variantes tienen `domStorageEnabled = false`, por el principio «el frontend no guarda nada en el navegador», y `ParidadWebViewTest` lo exige. Eso sigue igual. El tema se recuerda por un canal **aparte del de datos**:

- **Canal:** `window.finsanaApariencia`, un segundo `addWebMessageListener` solo para el origen local y el marco principal, solo texto. No pasa por el router, la lista de rutas, SQLite, la sesión ni los derechos.
- **Protocolo:** la interfaz manda `leer`, `sistema`, `claro` u `oscuro`. La app responde la palabra guardada. Cualquier otro mensaje se ignora.
- **Qué se guarda:** una sola palabra (`tema`) en las `SharedPreferences` privadas de la app. Nunca datos financieros, identificadores, tokens ni contenido del WebView. No entra en la base, los respaldos ni las exportaciones.
- **Sin parpadeo:** si el WebView lo admite, la app deja la palabra vigente en `window.finsanaTemaInicial` antes de pintar. Si no, la interfaz la pide con `leer` al arrancar.
- **Mismo comportamiento en las tres variantes:** lo registran `MainActivity` (personal) y `FinanzasPruebaActivity` (prueba y comercial), con el mismo bloque, y `ParidadDeAparienciaTest` lo exige.
- **PWA y navegador:** siguen con `localStorage`.
- **Si la app no pudiera guardar:** la pantalla lo dice («La elección vale mientras la app esté abierta») y nada se rompe.

## 6. Criterios de aceptación

**C1**
1. El tema elegido (sistema, claro, oscuro) se aplica al instante y sin recargar. Elegir «sistema» devuelve el comportamiento actual.
2. Con la preferencia guardada, el tema vuelve al cerrar y reabrir la app: en Android por el canal de §5, y en la PWA con `localStorage`. Se guarda solo la palabra elegida.
3. Todos los pares de color de texto y fondo de los tokens cumplen WCAG AA (4,5:1 para texto normal y 3:1 para elementos gráficos) en claro y en oscuro, comprobado por una prueba automática.
4. Los colores de las gráficas salen de tokens y cumplen 3:1 contra la superficie en ambos temas.
5. Ninguna pantalla cambia de contenido por C1. Solo se añade la sección «Apariencia» en «Más».
6. Sin recursos externos: ninguna petición a otro origen.

**C2 (Inicio)**
7. La cifra clave (resultado del mes) es lo primero y lo más grande. Ingresos y salidas van debajo.
8. La tendencia muestra los últimos seis meses con ingresos, salidas y resultado del mes, con las cifras que entrega la capa de datos para cada mes. No suma ni promedia.
9. La gráfica tiene alternativa textual: una tabla de cifras bajo «Ver cifras» y un resumen accesible.
10. El estado de salud muestra el último análisis guardado del mes, con puntaje, nivel y texto (no solo color). Si no hay análisis o el módulo está apagado, no aparece o explica por qué. Nunca dispara un análisis nuevo.
11. Sin red y sin derecho, Inicio funciona igual. No añade ningún acceso que cierre la puerta de derechos.
12. Sin desplazamiento horizontal con 320, 360 y 412 px. Importes largos no desbordan.
13. La gráfica se carga bajo demanda: Inicio sin movimientos no descarga la librería de gráficas.
14. Los textos y atributos que usan las pruebas se conservan o se actualizan en la misma entrega.

**Generales**
15. La app personal no cambia de comportamiento: `git diff` de datos, rutas, API, derechos, motor y Android vacío salvo lo aprobado.
16. Compilación limpia, Vitest, tsc, e2e de las tres variantes y verificador de APK en verde.

## 7. Riesgos

| Riesgo | Mitigación |
|---|---|
| Un frontend para tres variantes | Cada bloque se verifica en las tres. |
| Pruebas atadas a textos y atributos | Se conservan los contratos o se actualizan juntos. |
| La tendencia pide un mes por cada punto | Seis lecturas locales y solo cuando hay movimientos. Sin red en la app Android, son lecturas a SQLite. |
| Persistencia del tema en Android | Resuelta con un canal nativo mínimo (§5). |
| Peso del APK | Sin fuentes ni librerías nuevas: se reutiliza Recharts, que ya está. |

## 8. Evidencia de C0 + C1 + C2

| Qué | Resultado |
|---|---|
| Compilación limpia de las 5 variantes | correcta |
| Vitest / tsc | 517 de 517 / sin errores (66 pruebas nuevas: tema, contraste, presentación, componentes y Inicio) |
| Contraste WCAG AA en claro y en oscuro, leyendo `styles.css` real | 4,5:1 en texto y 3:1 en series de gráfica, todos los pares aprobados |
| JVM personal / prueba / comercial / gemelo | 91 / 260 / 390 / 387, 0 fallos |
| Autopruebas personal / prueba / gemelo | 74 / 38 / 8, todas aprobadas |
| Verificador de APK | 0 fallos |
| e2e (28 guiones, tres variantes) | todos aprobados; `analisis`, `borrado-cuenta`, `cuestionario-atras` y `modulos-prueba` fallaron una vez por el emulador y pasaron al repetir; `analisis` además recibió el paso nuevo de salud |
| e2e nuevos | `inicio-piloto` (7 pasos: tendencia, tabla de cifras, orden, sin desbordes a 320, 360 y 412 px, apariencia, sigue al sistema, persistencia tras cerrar y reabrir) y el paso de estado de salud en `analisis` |
| Mutaciones propias de C1 y C2 | 12 de 12 detectadas |
| App personal: `git diff` de Android, backend, núcleo, servicio y de `frontend/src/api` y `frontend/src/util` | vacío |
| Recursos externos | ninguno (sin `src` ni `href` a otros orígenes en el paquete) |

Un fallo real que encontró el e2e: la tendencia no se releía al guardar un movimiento de un mes anterior. Corregido (`tendencia.recargar()`).

Límites: el selector nativo de mes de la WebView muestra el nombre del mes en inglés (existente, no de C); el estado de salud solo se comprobó con el motor de la app personal.

## 9. Persistencia del tema en Android: evidencia

| Qué | Resultado |
|---|---|
| Compilación limpia de las 5 variantes | correcta |
| Vitest / tsc / servicio con Node | 524 de 524 / sin errores / 62 de 62 (7 pruebas nuevas del canal en la interfaz) |
| JVM personal / prueba / comercial / gemelo | 101 / 276 / 406 / 403, 0 fallos (10 pruebas de `AparienciaTest` y 6 de `ParidadDeAparienciaTest`) |
| `ParidadWebViewTest` | sigue pasando; `domStorageEnabled = false` en las dos pantallas |
| Verificador de APK | 0 fallos, con una comprobación nueva: el canal va en las cuatro variantes |
| Autopruebas personal / prueba / gemelo | 74 / 38 / 8, todas aprobadas |
| e2e nuevos | `inicio-piloto` (personal), `tema-prueba` y `tema-comercial`: la elección persiste al cerrar el proceso y reabrir, en claro, oscuro y sistema; también sin red; el almacenamiento del navegador sigue apagado; las preferencias tienen UNA entrada, sin correo, identificadores ni tokens |
| e2e completo (30 guiones, tres variantes) | todos aprobados; `analisis`, `cuestionario-atras` y `sesion-persistente` fallaron por el emulador o por una carrera del propio guion y pasaron al repetir |
| Mutaciones del canal | 13 de 13 detectadas |
| App personal | `MainActivity.kt` solo suma 21 líneas (el registro del canal); `git diff` de backend, núcleo, servicio, `debug`, `release`, `frontend/src/api` y `frontend/src/util` vacío |

Hallazgos de la propia verificación: una mutación (quitar el registro del canal) pasó las pruebas JVM porque una comprobación de orden aceptaba «no está» como «antes»; se endureció y ahora se detecta. Un guion mío tenía una carrera (cambiar de pantalla y rellenar el mes sin esperar); se corrigió.

## 10. C3 + C4: resultado del análisis y flujo de Analizar

### Qué cambió
- **Resultado del análisis (C3):** abre con una conclusión en lenguaje llano («Salud buena y riesgo medio. Según el modelo, en octubre de 2026 tu situación financiera está en un buen nivel y el riesgo es medio»). Después van los indicadores de salud y riesgo (puntaje, barra, nivel en una etiqueta con texto y una frase de qué mide), el aviso de que el riesgo no es una calificación crediticia, las recomendaciones y el detalle. Los datos técnicos del modelo pasaron a una «Ficha técnica» plegada.
- **Flujo de Analizar (C4):** se conservan los cuatro pasos. Se añadió «Paso N de 4», una barra de avance accesible, los pasos vistos marcados con icono y texto, los campos del paso 2 agrupados en «Lo que tenías» y «Lo que debías», una ayuda breve plegada en los pasos 1, 2 y 3, y la conclusión llana en el resultado. El aviso del derecho sigue antes de empezar.
- **Nada de lógica:** no hay cambios en datos, rutas, derechos, motor ni Android. La conclusión solo traduce los dos niveles y el indicador de alertas que ya trae el análisis; no lee ni calcula ninguna cifra.

### Textos nuevos pendientes de su aprobación
No son textos legales ni de derechos, pero son redacción nueva. Provisionales hasta que la apruebe:
- Conclusión: «Según el modelo, en {mes} tu situación financiera está en un nivel {crítico, bajo, intermedio, buen, excelente} y el riesgo es {bajo, medio, alto}.» y «Hay alertas que conviene revisar.»
- Ayudas de los indicadores: «Qué tan sólida se ve tu situación con lo que registraste. Más alto es mejor.» y «Qué tan expuesta se ve tu situación. Más bajo es mejor.»
- Ayudas del asistente: «¿Por qué lo preguntamos?», «¿Para qué piden estos datos?» y «¿Por qué piden los gastos básicos?», con su frase.
- Títulos de grupo: «Lo que tenías» y «Lo que debías».
Sin cambios: el aviso del riesgo, el aviso del derecho y todos los textos de los pasos que ya existían.

### Evidencia
| Qué | Resultado |
|---|---|
| Compilación limpia de las 5 variantes | correcta |
| Vitest / tsc / servicio con Node | 546 de 546 (29 pruebas nuevas) / sin errores / 62 de 62 |
| JVM personal / prueba / comercial / gemelo | 101 / 276 / 406 / 403, 0 fallos (sin cambios de Kotlin) |
| Contraste WCAG AA en claro y oscuro | las pruebas de contraste siguen aprobadas; todo lo nuevo usa los mismos tokens |
| Verificador de APK | 0 fallos |
| Autopruebas personal / prueba / gemelo | 74 / 38 / 8, todas aprobadas |
| e2e completo (30 guiones, tres variantes) | todos aprobados; `cuestionario-atras` falla con el emulador encendido muchas horas y pasa tras reiniciarlo en frío |
| e2e nuevos y ampliados | `analisis` (orden conclusión, indicadores, aviso del riesgo, recomendaciones, detalle y ficha; claro y oscuro), `analizar` (avance, pasos vistos, grupos, ayudas y conclusión del resultado) y `compra-comercial` (el aviso del derecho va antes del avance) |
| Mutaciones propias de C3 y C4 | 11 de 11 detectadas (una por fallo de compilación) |
| App personal | `git diff` de Android, backend, núcleo, servicio de derechos, `frontend/src/api` y `frontend/src/util` vacío |

Límites: la «Ficha técnica» sigue mostrando el modelo y la huella tal cual; el selector nativo de mes de la WebView sigue en inglés (no es de este alcance); y en la app personal, sin la capacidad de personalización, la lista de recomendaciones vacía sigue vacía como siempre.

## 11. C5 + C6: Movimientos, Mis cuentas y onboarding

### Qué cambió
- **Registrar (C5):** el formulario pide primero el monto (más grande), luego tipo y categoría, y al final la fecha, con los atajos «Hoy» y «Ayer». «Usar la fecha de hoy» sigue donde estaba.
- **Movimientos (C5):** la lista se agrupa por día («Hoy · 19/11/2026», «Ayer · …»), cada movimiento lleva icono además del signo, y un filtro activo muestra «Mostrando: …» con «Quitar filtros». Un mes sin movimientos explica qué hacer; un filtro sin resultados conserva su texto de siempre.
- **Mis cuentas (C5):** «Tu panorama de hoy» muestra el patrimonio, lo que tienes (todo, dinero, inversiones) y lo que debes (todo, deudas, otros pasivos), cada barra con su cifra en texto. Y «Ingresos contra gastos por mes» (los últimos seis meses, con su tabla de cifras) cuando hay al menos dos meses con movimientos. El panorama se vuelve a leer al guardar un activo, una deuda o un pasivo.
- **Datos usados:** solo la posición que ya entrega la capa de datos (`saldos/sugeridos`) y el resumen de cada mes. No hay una fila de «otros bienes» porque no es un dato de la posición, y el patrimonio es el que entrega la capa, no uno calculado en la interfaz.
- **Onboarding (C6):** la bienvenida es más breve, con sus promesas como lista con icono y la nota «Si lo dejas para después, no se pierde nada». El cuestionario agrupa sus seis preguntas en tres etapas (Sobre ti, Qué quieres ver, Cómo quieres verlo) con el progreso de siempre, y la espera de primer uso muestra la marca. El orden (cuenta, cuestionario, oferta) y la posibilidad de posponer la oferta no cambian.
- **Corrección de C4:** el avance del asistente de Analizar y el progreso del cuestionario compartían nombres de estilo y se pisaban. Ahora cada uno tiene los suyos.

### Textos nuevos pendientes de su aprobación
Provisionales, no legales ni de derechos:
- «Tu panorama de hoy», «Todo lo que tienes», «Todo lo que debes», «Dinero», «Inversiones», «Deudas», «Otros pasivos», «Dentro del dinero hay … marcados como reserva de emergencia», «Son tus saldos de hoy, registrados por ti. Los activos totales incluyen también otros bienes que hayas registrado.» y el estado vacío del panorama.
- «Ingresos contra gastos por mes».
- «Aún no hay movimientos en {mes}» con su explicación, «Mostrando: …» y «Quitar filtros».
- «Hoy» y «Ayer» como atajos.
- La bienvenida: «Son 6 preguntas cortas para decidir qué funciones ver y cómo mostrarlas. Tú revisas todo antes de guardar.» y la nota de dejarlo para después.
- Las etapas «Sobre ti», «Qué quieres ver» y «Cómo quieres verlo».
Sin cambios: las promesas de la bienvenida («Tus datos se quedan en este teléfono», «Lo que apagues no se borra…»), y los textos de derechos y de la oferta.

### Evidencia
| Qué | Resultado |
|---|---|
| Compilación limpia de las 5 variantes | correcta |
| Vitest / tsc / servicio con Node | 564 de 564 (18 pruebas nuevas) / sin errores / 62 de 62 |
| JVM personal / prueba / comercial / gemelo | 101 / 276 / 406 / 403, 0 fallos (sin cambios de Kotlin) |
| Contraste WCAG AA en claro y oscuro | las pruebas siguen aprobadas; todo lo nuevo usa los mismos tokens; el e2e comprueba que los colores de las barras siguen al tema |
| Verificador de APK | 0 fallos |
| Autopruebas personal / prueba / gemelo | 74 / 38 / 8, todas aprobadas |
| e2e completo (31 guiones, tres variantes) | todos aprobados; `analizar` falló una vez por el emulador, y `modulos-prueba` y `cuestionario-atras` fallan con el emulador encendido muchas horas y pasan tras reiniciarlo en frío |
| e2e nuevos y ampliados | `movimientos-cuentas-c5` (8 pasos: estado vacío, orden del formulario, atajos de fecha, lista por día, filtros, panorama con cifras exactas, ingresos contra gastos, sin desbordes a 320, 360 y 412 px, claro y oscuro) y `cuestionario-prueba` (bienvenida, etapas y avance) |
| Mutaciones propias de C5 y C6 | 12 de 12 detectadas (una por fallo de compilación) |
| App personal | `git diff` de Android, backend, núcleo, servicio de derechos, `frontend/src/api` y `frontend/src/util` vacío |

Límites: el panorama usa la posición de hoy que entrega la capa de datos (no una por mes); la gráfica de ingresos contra gastos es la misma de Inicio; el selector nativo de mes sigue en inglés (no es de este alcance); y la oferta de compra de la variante comercial no cambió.

## 12. C7: pantallas restantes y cierre del alcance C

### Qué cambió (solo presentación; mismos textos, rutas y lógica)
- **Más:** las opciones se agrupan con título («Tu app», «Tu acceso» solo con derechos, «Tu mes y tus datos»); «Mi perfil», «Personalizar mi app» y «Mi acceso» tienen icono propio.
- **Periodos:** el estado del mes va como etiqueta con icono y texto; la tarjeta del mes cerrado lleva un borde de acento.
- **Respaldo:** «Restaurar» se marca como acción de cuidado; los avisos y botones no cambian.
- **Mi acceso:** la tarjeta de estado lleva un acento; compra, renovación, restauración y borrado de cuenta, sin cambios.
- **Resto (Mi perfil, Funciones desactivadas, lista de análisis, acceso de prueba):** coherencia por estilos globales (tarjetas con sombra, avisos con borde de acento, títulos de la misma escala), sin cambiar su marcado.
- Textos nuevos: solo los tres títulos de grupo de «Más».

### Evidencia de la regresión final
Compilación limpia de 5 variantes; Vitest 568/568 y tsc limpio; servicio 62/62; JVM 101/276/406/403 sin fallos; verificador de APK 0 fallos (comercial de release no depurable, sin autopruebas ni cliente simulado); autopruebas 74/38/8; e2e de 32 guiones aprobados (`cuestionario-atras` y `regresion-prueba` fallaron en la tanda y pasaron al repetir); e2e nuevo `mas-c7` (sin desbordes a 320, 360 y 412 px, claro y oscuro); mutaciones de C1 a C6 repetidas, todas detectadas, y 6 nuevas de C7 detectadas; `git diff` de Android, backend, núcleo, servicio, `frontend/src/api` y `frontend/src/util` vacío.
