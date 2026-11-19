# FinSana: rediseño visual y de experiencia (alcance C)

Estado: **C0, C1 y C2 entregados** (en local, sin push). C3 en adelante, solo con autorización expresa. Pendiente de su decisión: cómo persistir el tema en Android (§5).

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
| C3 + C4 | Resultado del análisis y flujo de Analizar | pendiente de autorización |
| C5 + C6 | Movimientos, Mis cuentas (con composición de patrimonio) y onboarding | pendiente |
| C7 | Pantallas restantes, regresión final y cierre | pendiente |

## 5. Sistema de diseño (C1)

- **Tokens** en `frontend/src/styles.css`: color (claro y oscuro), tipografía (escala de tamaños, pesos, cifras tabulares), espaciado, radios, sombras, movimiento y colores de gráfica.
- **Tipografía:** pila del sistema, sin fuentes externas. Se refina con escala, pesos y cifras tabulares. No se empaqueta una fuente propia: sumaría peso al APK sin cambiar la identidad.
- **Tema:** `data-tema` en el elemento raíz. Sin atributo se sigue al sistema. `claro` y `oscuro` lo fuerzan. La lógica está en `frontend/src/diseno/tema.ts`.
- **Componentes base** en `frontend/src/diseno/`: `Tarjeta`, `CifraClave`, `Etiqueta` (color más icono o texto, nunca solo color), `SelectorDeTema`.
- **Gráficas:** colores desde tokens, así que se adaptan al tema. Sin animaciones por omisión y con `prefers-reduced-motion` respetado.
- **Movimiento:** solo transiciones cortas de color y opacidad. Se desactivan con `prefers-reduced-motion`.

### Persistencia del tema en la app Android (decisión pendiente)

Las WebView de las tres variantes tienen `domStorageEnabled = false`, por el principio documentado «el frontend no guarda nada en el navegador», y una prueba (`ParidadWebViewTest`) lo exige. Por eso la elección de tema se guarda con `localStorage` donde existe (la PWA) y **en la app Android no persiste entre aperturas** hasta decidir cómo hacerlo. Se midió en el emulador: en la WebView el almacenamiento no está disponible, la elección vale mientras la app está abierta y la pantalla lo dice («La elección vale mientras la app esté abierta»). Opciones, todas con cambios en Android que no son de presentación:

1. Activar `domStorageEnabled` en las tres actividades y ajustar la prueba. Es lo más simple. Afloja un principio de privacidad, aunque solo se guardaría una palabra.
2. Un canal nativo mínimo que guarde esa única preferencia en `SharedPreferences`, sin tocar SQLite. Mantiene el principio y toca el puente.
3. No persistir en Android: se sigue al sistema en cada apertura.

## 6. Criterios de aceptación

**C1**
1. El tema elegido (sistema, claro, oscuro) se aplica al instante y sin recargar. Elegir «sistema» devuelve el comportamiento actual.
2. Con la preferencia guardada, el tema vuelve al abrir donde hay almacenamiento. En Android depende de la decisión de §5.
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
| Persistencia del tema en Android | Decisión pendiente (§5). |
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
| e2e nuevos | `inicio-piloto` (7 pasos: tendencia, tabla de cifras, orden, sin desbordes a 320, 360 y 412 px, apariencia, sigue al sistema, no persiste en la WebView) y el paso de estado de salud en `analisis` |
| Mutaciones propias de C1 y C2 | 12 de 12 detectadas |
| App personal: `git diff` de Android, backend, núcleo, servicio y de `frontend/src/api` y `frontend/src/util` | vacío |
| Recursos externos | ninguno (sin `src` ni `href` a otros orígenes en el paquete) |

Un fallo real que encontró el e2e: la tendencia no se releía al guardar un movimiento de un mes anterior. Corregido (`tendencia.recargar()`).

Límites: la elección de tema no persiste en Android (§5); el selector nativo de mes de la WebView muestra el nombre del mes en inglés (existente, no de C); el estado de salud solo se comprobó con el motor de la app personal.
