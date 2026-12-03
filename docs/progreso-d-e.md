# Progreso de los alcances D y E

Rama de trabajo: `feat/alcance-d-e`, creada desde `chore/tramo3-asistente` (`f9f1397`). Sin push ni PR.
«Medido» = ejecutado por Claude en esta rama. Lo demás sale de los documentos que se citan.

## 1. Qué incluye D

| Qué dice la documentación | Fuente |
|---|---|
| Alcance D: «Funciones neuronales futuras». **No iniciado**; no existe ninguna red neuronal ni reconocimiento de patrones | `bitacora-alcances.md` §1 |
| Caso candidato: sugerir la categoría de un movimiento a partir de su descripción, con un modelo pequeño local | `personalizacion.md` §13 |
| Validación: primero una línea base de reglas por palabras clave; medir cuántas sugerencias se aceptan sin corregir; adoptar el modelo solo si supera la línea base por **un margen fijado de antemano**, con costo aceptable de tamaño y batería. El volumen de movimientos por cuenta **debe medirse antes** | `personalizacion.md` §13 |
| Solo si una línea base lo justifica | `personalizacion.md` §3 |
| **No iniciarlo hasta tener autorización expresa y un documento de alcance propio** | `bitacora-alcances.md` §8.7 |

Datos del código que condicionan D (leídos): el texto libre de un movimiento es `concepto`, opcional, de hasta 200 caracteres;
las categorías son un catálogo fijo de 11; un pago de deuda no lleva categoría (`nucleo`, `Movimiento.kt`).

**Conclusión:** D no tiene ninguna tarea implementable hoy. No existe su documento de alcance, y las palabras clave, la forma de
mostrar la sugerencia, el margen y la manera de medir no están especificados. Ver «Decisiones pendientes».

## 2. Qué queda de E

E tiene entregadas las tandas 1 y 2 (con P4) y la 3 (P5); P3 está descartada (`alcance-e.md` §6 a §8).

| # | Pendiente | Fuente | Clasificación |
|---|---|---|---|
| E1 | Migrar las pantallas que aún usan `components/ui.tsx` al sistema de diseño | `alcance-e.md` §6, §7.5, §8.5 | **Requiere decisión** (DP1) |
| E2 | Autopruebas en el dispositivo, no repetidas | §7.5, §8.5 | Autónoma |
| E3 | «Mis cuentas» con la letra del sistema al 150 % | §7.5, §8.5 | Autónoma |
| E4 | Causa del fallo de `cuestionario-atras` en el emulador | §8.4, §8.5 | Autónoma (investigación) |
| E5 | `release.mjs` (APK release en el emulador) | §7.5, §8.5 | **Requiere permiso** (DP2) |
| E6 | Guiones `alcance-e`, `alcance-e-p4`, `alcance-e-p5` sobre el código actual | §5, §7.4, §8.4 | **Requiere permiso** (DP2) |
| E7 | `restaurar-v3` | §7.5 | **Requiere un dato** (DP3) |
| E8 | Textos provisionales de las tres tandas | §4, §7.5, §8.5 | **Requiere decisión** (DP4) |
| E9 | Capturas de «Mi acceso» comercial y del acceso nativo de `prueba` | §6, §8.5 | Condicional: «cuando se toquen esas pantallas». No se han tocado |
| E10 | TalkBack en las donas; un celular real | §7.5, §8.5 | **Solo la usuaria** |
| E11 | «Otras» y «no cuadra» de la dona de activos en pantalla real | §7.5 | No alcanzable con datos reales: con cinco tipos «Otras» no hace falta (§7.2) y «no cuadra» exige datos incoherentes. Quedan cubiertos por Vitest |

## 3. Orden de trabajo

| Tarea | Contenido | Estado |
|---|---|---|
| T1 | Línea base en la rama: Vitest, tipos y pruebas JVM de las cuatro variantes | **Hecha** (§5) |
| T2 | E2: autopruebas en el emulador (personal, `prueba`, `comercialDepuracion`), con Supabase ficticio | **Hecha** (§5) |
| T3 | E3: comprobar «Mis cuentas» con letra al 150 % en la variante `prueba`, sin borrar datos | **Comprobada: fallaba al 150 %; total corregido (T5)** |
| T4 | E4: investigar `cuestionario-atras` | **Investigado: no se reprodujo; causa sin determinar** (§5) |


### Segunda ronda (2026-12-03), con las decisiones de la usuaria

| Decisión | Contenido |
|---|---|
| DP6 | **Decidida:** achicar el total del centro según el hueco; no agrandar la dona ni cambiar la leyenda; en escala 1.0 se mantienen los tamaños de `alcance-e.md` §7.3 |
| DP2 | **Decidida:** `pm clear` permitido solo en el emulador, solo para la app personal y solo cuando el guion lo necesite |
| DP1, DP3 | Sin decidir: no se implementan |
| DP4 | Sin aprobar: los textos no se cambian |

| Tarea | Contenido | Estado |
|---|---|---|
| T5 | Corregir el total del centro al 150 % | **Hecha** (§5) |
| T6 | Proponer el alcance de D con opciones cerradas, sin implementar | **Hecha:** [propuesta-alcance-d.md](propuesta-alcance-d.md), pendiente de aprobación |
| T7 | Seguir con E en lo que no dependa de DP1, DP3 o DP4 | **Detenida** en `release.mjs` por la regla de parada (§7) |

Criterios de T3, tomados de `alcance-e.md` §7.3 y §8.4: sin desbordamiento horizontal, total del centro de cada dona en un solo
renglón y dentro del hueco, y objetivos táctiles de 44 px.

## 4. Decisiones pendientes

| # | Decisión | Por qué no la tomo |
|---|---|---|
| DP1 | Cómo migrar `components/ui.tsx`: qué componentes de `diseno/` sustituyen a `Cargando`, `CajaError`, `Aviso`, `Campo`, `Dato`, `Importe`, `MostrarIndicador` y `SelectorMes` (hoy `diseno/` no tiene equivalentes), dónde viven los ganchos `useCarga` y `useEnLinea`, y si puede cambiar el aspecto | La documentación nombra la migración, no su destino. Hacerlo sería diseñar y refactorizar por mi cuenta |
| DP2 | Permiso para `pm clear` de la app personal **en el emulador** (borra sus datos ficticios) | Los guiones de E y el que prepara los datos de `release.mjs` empiezan borrando datos; la instrucción prohíbe borrar fuera del repositorio |
| DP3 | Qué archivo de respaldo v3 usar con `restaurar-v3` | El guion exige su ruta |
| DP4 | Aprobar o ajustar los textos provisionales de E | Decisión de producto |
| DP6 | Qué hacer con «Mis cuentas» al 150 %: (a) el total del centro se mete en el anillo; (b) las leyendas parten el nombre en hasta 10 renglones y el importe en 2. Posibles caminos: achicar el total según el hueco, agrandar la dona, otra disposición de la leyenda con letra grande, o aceptarlo como límite | Los tamaños del total están fijados en `alcance-e.md` §7.3 y la disposición de la leyenda no tiene regla para letra grande: cualquier arreglo es una decisión de diseño |
| DP7 | Con letra al 150 %, el **rótulo** del centro («Todo lo que tienes») se monta unos 11 a 12 px sobre el anillo en la dona de activos | DP6 trata solo el total; no hay regla para el rótulo |
| DP5 | Documento de alcance de D, y dentro de él: lista de palabras clave por categoría; dónde y cómo se muestra la sugerencia; cómo se registra «aceptada sin corregir» sin sacar datos del teléfono; margen fijado de antemano; límite de tamaño y batería; cómo medir el volumen de movimientos | `bitacora-alcances.md` §8.7 exige el documento; nada de esto está especificado |

## 5. Registro

- 2026-12-03: rama creada y plan escrito.
- 2026-12-03, **T1 (medido):** Vitest 823 de 823 (45 archivos) y `npm run typecheck` sin errores. Pruebas JVM con `clean`, todas
  con resultados de esta ejecución: depuración 105, `prueba` 384, `comercial` 433, `comercialDepuracion` 430; 0 fallos y
  0 omitidas. Las dos comerciales no se habían ejecutado desde el aviso del límite de uso. No se ejecutó el backend (Docker no
  estaba en marcha) ni los servicios de Node: esta rama no los toca.
- 2026-12-03, **T2 (medido), emulador Pixel_9:** APK `debug`, `prueba` y `comercialDepuracion` compilados con valores de Supabase
  ficticios pasados por `-P`, e instalados con `install -r` (sin desinstalar ni borrar datos). Autopruebas: personal **74 de 74**,
  cuentas de `prueba` **38 de 38**, derechos **9 de 9**, sin fallos. La huella de `finsana.db` de la app personal fue la misma antes
  y después. El primer arranque del emulador se quedó sin conexión con `adb` varios minutos; se detuvo y arrancó en frío
  (`-no-snapshot -memory 4096`).
- 2026-12-03, **T3 (medido), emulador Pixel_9, variante `prueba`, ancho 411 px, Supabase simulado:** guion nuevo
  `android/e2e/cuentas-letra-grande.mjs` (cuenta nueva; no borra datos; restaura la escala de letra, que quedó en 1.0).
  - Mi primera versión **dio un falso aprobado**: medía contra la caja `.dona-centro`, que ocupa todo el gráfico. Las capturas
    mostraron el total sobre el anillo. Se corrigió para medir contra el círculo interior dibujado (62 % del radio exterior).
  - **Escala 1.0: 3 de 3.** El total queda con 20 a 24 px de margen y ninguna fila de leyenda se parte.
  - **Escala 1.5: FALLA, repetido.** Hueco de 143 px. Importes corrientes: el total de deudas se mete 6 px en el anillo
    (el de activos queda justo, 0 px). Totales enormes: 5 px (activos) y 11 px (deudas). Sin desplazamiento horizontal y sin
    objetivos de menos de 44 px. Leyendas: nombres en 2 renglones con importes corrientes; con totales enormes, hasta 10
    renglones (una letra por renglón) y el importe en 2.
  - **Hallazgo sobre pruebas existentes (leído):** `alcance-e-p4.mjs` comprueba «dentro del hueco» contra esa misma caja
    `.dona-centro` (y `alcance-e-p5.mjs` igual), así que esa aserción no detectaría un total sobre el anillo. No los modifiqué.
  - No se cambió ningún archivo de producto.
- 2026-12-03, **T4 (medido):** `cuestionario-atras.mjs` en el emulador Pixel_9 (Android 17, WebView 157.0.8103.50, navegación por
  gestos, 34 minutos encendido tras un arranque en frío): **5 de 5 en dos pasadas seguidas**. No se reprodujo y **la causa sigue
  sin determinar**. No se cambió nada.
  - Documentado antes: falló en 2 de 5 pasos («Atrás» desde la bienvenida y desde Inicio no manda la app a segundo plano), también
    sin P5 (`alcance-e.md` §8.4); falla con el emulador encendido muchas horas y pasa tras arrancarlo en frío
    (`bitacora-alcances.md` §4; `rediseno.md` §10).
  - Leído: los dos pasos que fallaban son los únicos que esperan la rama `moveTaskToBack` de `FinanzasPruebaActivity.retroceder`,
    que solo se toma si `canGoBack()` es falso; el guion deduce el primer plano de `dumpsys activity activities`.
  - **Inferencia, no comprobada:** la causa estaría en una entrada de historial sobrante en esa situación o en esa detección del
    primer plano. Para distinguirlas habría que registrar, en el momento de un fallo, `history.length`, la ruta y la salida de
    `dumpsys`.

## 6. Parada (2026-12-03)

**Motivo:** no quedan tareas sin una decisión o un permiso pendiente. No hubo aviso de límite de uso.

**Hecho:** T1 (línea base), T2 (autopruebas), T3 (comprobación al 150 %: falla; sin arreglo) y T4 (no reproducido). En D no se
implementó nada.

**Pendiente:** E1 (DP1), E5 y E6 (DP2), E7 (DP3), E8 (DP4), arreglo del 150 % (DP6), D (DP5), E10 (solo la usuaria) y E9 (cuando
se toquen esas pantallas).

**Efectos fuera del repositorio:** en el emulador se actualizaron con `install -r` las apps personal (`debug`), `prueba` y
`comercialDepuracion`; las dos últimas quedan con configuración de Supabase ficticia. La app `prueba` conserva cuentas y datos
ficticios nuevos. No se borró ningún dato ni se desinstaló nada. La escala de letra quedó en 1.0 y el emulador apagado. El
teléfono físico no se usó.

**No ejecutado:** backend (Docker no estaba en marcha), servicios de Node, resto de guiones de interfaz, APK `release`.
`docs/MAESTRO.md` no se actualizó con esta rama.

### Registro de la segunda ronda

- 2026-12-03, **T5 (medido):** archivo nuevo `frontend/src/diseno/ajusteDelTotal.ts`: mide el total y, **solo si no cabe** en el
  círculo interior, lo achica con una escala (nunca lo agranda). Lo usa `DonaDePorciones` (las tres donas). Sin cambios en la
  dona ni en la leyenda. Vitest **829 de 829** (6 nuevas) y tipos sin errores.
  - Emulador, variante `prueba`, `cuentas-letra-grande.mjs`: **escala 1.5, 3 de 3** en dos ejecuciones (escalas aplicadas
    entre 0.81 y 0.96; el total queda 2 px dentro del hueco). **Escala 1.0, 3 de 3** en dos ejecuciones y sin ninguna escala
    aplicada. La primera ejecución a 1.0, justo después de reinstalar, falló antes de medir: el acceso intentó resolver el
    servidor ficticio, es decir, el Supabase simulado no estaba instalado en ese proceso; no se reprodujo.
  - Sigue igual a 150 %: la leyenda parte nombres (hasta 10 renglones) e importes (2), por la decisión de no cambiarla; y el
    rótulo del centro se monta sobre el anillo (DP7). El guion mide ambos como dato, sin exigirlos.
- 2026-12-03, **T6:** escrita `docs/propuesta-alcance-d.md` (palabras clave, presentación, medición, margen, tamaño y batería,
  volumen, y dos puntos añadidos: entrenamiento y variante), con dos opciones y una recomendación por punto. Las cifras son
  propuestas. No se implementó nada de D. Es solo documentación: no hay pruebas que ejecutar.
- 2026-12-03, **T7, parte 1 (medido), app personal en el emulador, con `pm clear` de esa app según DP2:** sobre el APK con la
  corrección de T5, `alcance-e.mjs` **11 de 11**, `alcance-e-p4.mjs` **9 de 9** y `alcance-e-p5.mjs` **9 de 9**.
  - Después se corrigió en `alcance-e-p4` y `alcance-e-p5` la aserción «dentro del hueco», que medía la caja `.dona-centro`: ahora
    mide contra el círculo interior dibujado. Con la corrección pasan 9 de 9 los dos; con una mutación temporal (letra del total
    forzada a 30 px sin ajuste) **los dos fallan** en ese paso.
- 2026-12-03, **T7, parte 2 (medido):** `respaldo.mjs` (con `pm clear` de la app personal, DP2; borra solo sus propios archivos de
  prueba en la carpeta de descargas del emulador) **10 de 10**. APK `release` compilado (1,501,006 bytes) e instalado con
  `install -r` sobre el de depuración.
  - `release.mjs`, ejecución 1: **2 de 3**; falló «no hay puerto de depuración de la WebView». **Falso positivo comprobado:** el
    único puerto abierto era del proceso `com.finsana.app.prueba`; el guion busca en todo el sistema.
  - Ejecución 2, tras cerrar las demás apps de FinSana: **3 de 4**; el paso del puerto pasa; **falla «conserva los datos…»**: no
    aparece «Caja E2E (Líquido)». No se ejecutó el resto de pasos.
  - Diagnóstico de solo lectura, con el APK de depuración reinstalado encima: los datos **siguen** (`Caja E2E`, líquido,
    1500.25) y su fila queda en y=1634 px con una ventana de 845 px. **Inferencia, no comprobada:** el guion, anterior a las donas
    de «Mis cuentas», no ve la fila sin desplazarse. No se comprobó en la interfaz del propio `release`.

## 7. Parada de la segunda ronda (2026-12-03)

**Motivo:** una prueba (`release.mjs`) falló dos veces seguidas tras intentar corregirlo. No hubo aviso de límite de uso.

**Hecho:** T5 (total de la dona al 150 %), T6 (propuesta de D), T7 en parte (`alcance-e`, `alcance-e-p4`, `alcance-e-p5` y
`respaldo` aprobados; aserción del hueco corregida; `release.mjs` sin aprobar).

**Pendiente de E:**

| # | Estado |
|---|---|
| E1 migrar `components/ui.tsx` | Espera DP1 |
| E3 letra al 150 % | Total corregido; rótulo (DP7) y leyenda (se decidió no cambiarla) siguen igual |
| E4 `cuestionario-atras` | No reproducido |
| E5 `release.mjs` | **Sin aprobar:** 3 de 4; falta revisar el paso 4 y ejecutar los siguientes |
| E7 `restaurar-v3` | Espera DP3 |
| E8 textos provisionales | Esperan DP4 |
| E9 capturas de dos pantallas | Condicional; no se tocaron |
| E10 TalkBack y teléfono real | Solo la usuaria |

**Decisiones pendientes:** DP1, DP3, DP4, DP5 (ver `propuesta-alcance-d.md`), DP7, y qué hacer con `release.mjs`: ajustar el
guion (que busque el puerto solo en el proceso de la app y desplace la lista antes de comprobarla) y volver a ejecutarlo.

**Efectos fuera del repositorio:** emulador apagado. En él: la app personal quedó en depuración, con los datos ficticios de
`respaldo`; `prueba` con la corrección y cuentas ficticias nuevas; `comercialDepuracion` sin cambios desde T2. Red y escala de
letra restauradas. El teléfono físico no se usó. Queda una carpeta temporal creada por `respaldo.mjs` en la carpeta temporal de
Windows, que no borré.

## 8. Tercera ronda (2026-12-03)

Decisiones de la usuaria: ajustar `release.mjs` y repetirlo; **DP7 decidida** (achicar el rótulo del centro con la misma regla que
el total, solo si no cabe); la leyenda **no se cambia**, solo se analiza; D sigue sin implementarse hasta aprobar la propuesta.

- **R1, `release.mjs` (medido):** **6 de 6**. La causa del fallo anterior no era la que supuse: la pestaña «Activos y reserva»
  quedaba fuera de la pantalla (nodo de altura cero, bajo las donas), así que el toque no la activaba. El guion ahora desplaza
  hasta que el elemento se ve y busca el puerto de depuración solo en el proceso de la app.
  - Controles: con la WebView de `prueba` abierta (un puerto de otra app) sigue pasando 6 de 6; con la app personal depurable, el
    paso del puerto **falla**, como debe.
  - Mi primera edición del guion tenía un error de sintaxis (se perdieron barras invertidas al pasar por el terminal) y no ejecutó
    ningún paso. Lo conté como un primer fallo de la ronda; la ejecución siguiente pasó.
- **R2, DP7 (medido):** el rótulo del centro se achica con la misma regla que el total, solo si no cabe; con dos renglones manda
  el que peor cabe. Cambia solo `diseno/ajusteDelTotal.ts` (el componente, la dona y la leyenda no). Vitest **834 de 834** (5
  nuevas) y tipos sin errores.
  - `cuentas-letra-grande.mjs` ahora **exige** el rótulo dentro del hueco y, con letra normal, que no lleve escala. Control: contra
    el APK sin este cambio, falla a 1.5 (rótulo metido 13 a 14 px). Con el cambio: **3 de 3 a 1.0** (sin ninguna escala) y **3 de 3 a
    1.5** (rótulo de activos escalado a 0.80-0.82; el de deudas ocupa dos renglones y cabe sin escalar).
  - `alcance-e` 11 de 11, `alcance-e-p4` 9 de 9 y `alcance-e-p5` 9 de 9.
- **R3, leyenda con letra al 150 % (solo análisis; no se cambió).** Medido en la app personal, ancho de la fila 347 px, con
  «Hipotecaria 100,001,199,999.99»:

  | Escala | Columna del nombre | Columna del importe | Alto de la fila |
  |---|---|---|---|
  | 1.0 | 96 px | 145 px | 44 px |
  | 1.5 | **17 px** | 210 px | **370 px** |

  Causa (leído en `styles.css`): la fila es una rejilla `auto 1fr auto auto`; el importe y el porcentaje toman su ancho completo y
  al nombre le queda lo que sobra, así que se parte letra por letra. Con importes corrientes el nombre ocupa 2 renglones.

  | Opción | Qué haría | A favor | En contra |
  |---|---|---|---|
  | A. Pasar el importe a un segundo renglón solo cuando no quepa | La fila deja que el importe baje si el nombre no cabe entero | No cambia nada con letra normal; mantiene cifras completas y tamaños elegidos por la persona | Filas de dos renglones; hay que fijar y probar el punto de salto |
  | B. Dos renglones siempre | Nombre y porcentaje arriba, importe abajo | Predecible y fácil de probar | Cambia el aspecto también con letra normal y alarga la leyenda |
  | C. Achicar el importe, como el total | Misma disposición con el importe reducido | Reutiliza el ajuste ya hecho | Contradice la letra grande que pidió la persona; con importes enormes el nombre seguiría justo |
  | D. Aceptarlo como límite | Se documenta | Sin trabajo | Con importes enormes la leyenda es poco legible |

  Abreviar los importes queda descartado: `alcance-e.md` §2 exige mostrar las cadenas originales. **Recomendación: A.**
- **R4, regresión de cierre (medido), con el producto final de la rama:** `movimientos-cuentas-c5` 8 de 8, `modulos-prueba` 17 de
  17, `respaldo` 10 de 10 y `release.mjs` **6 de 6** sobre un APK `release` nuevo (1,501,262 bytes). Después se repuso el APK de
  depuración.

## 9. Parada de la tercera ronda (2026-12-03)

**Motivo:** no queda nada de E que esté definido y no dependa de una decisión. Ninguna prueba falló dos veces seguidas y no hubo
aviso de límite de uso.

**Pendiente de E:**

| # | Estado |
|---|---|
| E1 migrar `components/ui.tsx` | Espera DP1 |
| E3 letra al 150 % | Total y rótulo corregidos; la leyenda espera decisión (R3) |
| E4 `cuestionario-atras` | No reproducido; causa sin determinar |
| E5 `release.mjs` | Aprobado, 6 de 6 |
| E7 `restaurar-v3` | Espera DP3 |
| E8 textos provisionales | Esperan DP4 |
| E9 capturas de dos pantallas | Condicional; no se tocaron |
| E10 TalkBack y teléfono real | Solo la usuaria |

**D:** sin implementar; espera la aprobación de `propuesta-alcance-d.md` (DP5).

**No ejecutado en esta ronda:** pruebas JVM (no cambió Kotlin), backend, servicios de Node, el resto de guiones de interfaz y el
teléfono físico.

**Efectos fuera del repositorio:** emulador apagado. App personal en depuración con los datos ficticios de `respaldo`; `prueba` con
la corrección y cuentas ficticias nuevas. Red y escala de letra restauradas. `respaldo.mjs` crea carpetas temporales en la
carpeta temporal de Windows, que no borré.

## 10. Cuarta ronda (2026-12-03)

Decisiones de la usuaria: **leyenda, opción A** (el importe baja a un segundo renglón solo si no cabe; la vista con letra normal no
cambia). D sigue sin implementarse. DP1, DP3 y DP4 sin decidir.

- **L1, leyenda (medido):** archivo nuevo `diseno/leyendaDeDona.ts`. Cada fila se mide con la disposición de siempre y, solo si una
  palabra del nombre queda partida o el importe ocupa más de un renglón, el nombre y el porcentaje quedan arriba y el importe baja.
  Las reglas de estilo nuevas exigen una clase que pone esa medición. Vitest **839 de 839** (5 nuevas) y tipos sin errores.
  - `cuentas-letra-grande.mjs` ahora exige: ninguna palabra del nombre partida, cada importe en un renglón y, con letra normal,
    ninguna fila con la disposición nueva. Control: contra el APK anterior falla a 1.5. Con el cambio: **3 de 3 a 1.0** (ninguna fila
    cambia; alto 44 px) y **3 de 3 a 1.5** (dos filas cambian; alto máximo de 370 a 82 px).
  - **Matiz medido con letra normal:** a 411 px no cambia ninguna fila; a **360 px** cambia una y a **320 px** dos, con los importes
    enormes de la prueba, porque no caben; al volver a 411 px recuperan la disposición normal.
  - `alcance-e` 11 de 11, `alcance-e-p4` 9 de 9, `alcance-e-p5` 9 de 9, `movimientos-cuentas-c5` 8 de 8, `modulos-prueba` 17 de 17.
- **L2, cierre (medido), con el producto final:** `cuestionario-atras` 5 de 5 (el fallo documentado sigue sin reproducirse),
  `respaldo` 10 de 10 y `release.mjs` 6 de 6 sobre un APK `release` nuevo (1,501,730 bytes). Después se repuso el de depuración.

## 11. Estado final de E y parada (2026-12-03)

**Esta sección sustituye a las listas de pendientes de las secciones 2, 6, 7 y 9.**

**Motivo de la parada:** no queda nada de E que esté definido y no dependa de una decisión o de la usuaria. Ninguna prueba falló
dos veces seguidas y no hubo aviso de límite de uso.

| # | Punto de E | Estado final |
|---|---|---|
| E2 | Autopruebas en el dispositivo | Hecho (74, 38 y 9), antes de los cambios de la dona; no tocan Kotlin |
| E3 | «Mis cuentas» con letra al 150 % | **Hecho:** total, rótulo y leyenda corregidos |
| E4 | `cuestionario-atras` | Pasa; el fallo documentado no se reprodujo y su causa no consta |
| E5 | `release.mjs` | Hecho, 6 de 6 |
| E6 | `alcance-e`, `p4`, `p5` | Hecho; la aserción del hueco corregida |
| E1 | Migrar `components/ui.tsx` | **Pendiente:** DP1 |
| E7 | `restaurar-v3` | **Pendiente:** DP3 |
| E8 | Textos provisionales | **Pendiente:** DP4 |
| E9 | Capturas de «Mi acceso» comercial y acceso nativo de `prueba` | Condicional: esas pantallas no se han tocado |
| E10 | TalkBack y teléfono real | **Pendiente:** solo la usuaria |
| E11 | «Otras» y «no cuadra» de la dona de activos en pantalla real | No alcanzable con datos reales; cubierto por Vitest |

**No comprobado:** la dona de «Inicio» con letra al 150 % (usa el mismo componente, pero no estaba entre los pendientes y el guion
de letra grande mira «Mis cuentas»); nada de esta rama se probó en el teléfono físico; no se volvieron a ejecutar las pruebas JVM
(no cambió Kotlin desde la línea base), el backend ni los servicios de Node.

**D:** sin implementar; espera la aprobación de `propuesta-alcance-d.md` (DP5).

**Efectos fuera del repositorio:** emulador apagado. App personal en depuración con los datos ficticios de `respaldo`; `prueba` con
la corrección y cuentas ficticias nuevas. Red y escala de letra restauradas. `respaldo.mjs` crea carpetas temporales en la carpeta
temporal de Windows, que no se borraron.

## 12. Quinta ronda (2026-12-03): decisiones DP1, DP3, DP4 y DP5

Decisiones de la usuaria: **DP1**, migrar solo los componentes de `components/ui.tsx` con equivalente claro en el sistema de
diseño y anotar el resto; **DP3**, usar el respaldo v3 más reciente que haya en el proyecto y, si no existe, dejarlo pendiente;
**DP4**, aprobados los textos provisionales de E tal como están; **DP5**, aprobada la propuesta de D como se recomendó (A en P1,
P2, P4, P5, P6 y P8; B en P7; en P3, B y luego A).

### 12.1 DP1: ningún componente tiene equivalente claro; no se migró nada

Leído en el código: `diseno/componentes.tsx` solo ofrece `Tarjeta`, `Etiqueta`, `CifraClave` y el selector de tema.

| De `components/ui.tsx` | Lo más parecido en `diseno/` | Por qué no se migra |
|---|---|---|
| `Cargando`, `CajaError`, `Campo`, `SelectorMes`, `MostrarIndicador`, `Importe` | Nada | No existe equivalente |
| `Aviso` (bloque `div.caja`, tonos `info`, `ok`, `alerta`) | `Etiqueta` (rótulo en línea, con icono) | Otra forma y otro uso: cambiaría el aspecto |
| `Dato` (`etiqueta`, `valor`, `destacado` positivo o negativo) | `CifraClave` (`rotulo`, `cifra`, `nota`, `tono`) | Parecido, no claro: otras clases y estilos, y `destacado` no corresponde a ningún `tono` |
| `useCarga`, `useEnLinea`, `aApiError` | Nada | No son componentes de presentación |

Crear los equivalentes que faltan sería diseño nuevo y queda fuera de la decisión.

### 12.2 DP3: `restaurar-v3` queda pendiente

No se encontró ningún archivo de respaldo en las carpetas del proyecto. El guion se actualizó para esperar el esquema 5 (sección
12.4), pero **no se ejecutó**. Para correrlo hace falta un respaldo v3 real; además borra los datos de la app personal del emulador.

### 12.3 DP4: textos de E

Aprobados sin cambios.

## 13. Estado final de D y E (2026-12-03)

**Esta sección sustituye al estado de D y a las listas de pendientes de todas las anteriores.** Rama `feat/alcance-d-e`, local, sin
publicar.

### 13.1 D, según `propuesta-alcance-d.md` aprobada

| Punto | Qué quedó | Commit |
|---|---|---|
| P1 A, P3 B | Línea base por palabras clave (`util/sugerencia.ts`) y ejemplos ficticios. **No es una red neuronal.** | `46addac` |
| P2 A, P8 A | «Sugerido: … · Usar» bajo «Concepto»; la categoría no cambia sin un toque; solo `prueba` (capacidad `sugerencia`) | `9477ece` |
| P3 A | Contadores en el teléfono (solo números) y tarjeta en «Mi perfil»; **migración 5** de SQLite y respaldo | `cf33892` |
| P6 A (D0) | `android/herramientas/contar-conceptos.mjs`: imprime solo conteos desde un respaldo | `e4c9838` |
| D2, D3 | **No implementadas.** El modelo solo se sigue si el volumen alcanza el umbral, y no está medido con datos reales | — |
| P4, P5, P7 | Quedan como criterios aprobados para D2 y D3: +10 puntos con 200 muestras sin empeorar en esenciales; ≤200 KB y ≤20 ms; entrenamiento fuera, con ejemplos ficticios | — |

**Medición de la línea base (ejemplos ficticios):** de 68 conceptos sugiere en 47 y acierta en esos 47. Los ejemplos y la lista los
escribió la misma persona (Claude): la cifra favorece a la lista y no dice nada sobre lo que aceptará una persona.

**Efecto en la app personal:** la tabla de contadores es parte del esquema común, así que la app personal pasa a la versión 5 aunque
no muestre ni cuente nada. Al instalarla sobre una versión anterior no hay vuelta atrás, y las versiones anteriores rechazan sus
respaldos. Conviene exportar un respaldo con la app actual antes de instalar: un respaldo v4 se restaura en la v5.

**Interpretaciones de Claude, para confirmar** (la propuesta no las detalla):

- Cuentan solo los movimientos **nuevos** de ingreso o gasto con concepto; ni ediciones ni pagos de deuda.
- «Aceptada»: había sugerencia a la vista y se guardó con esa categoría, se haya tocado «Usar» o elegido en la lista.
- La sugerencia también aparece al editar; si la categoría ya es la sugerida, «Usar» queda desactivado.
- La ventana de «tres meses» termina el día en que se creó el respaldo, en la zona `America/Mazatlan`.
- El guion informa el total y cada categoría; con el total alcanzado, considera D2 solo para las categorías con 20 o más.
- Los textos de la sugerencia y de la tarjeta de «Mi perfil» son **provisionales**: DP4 aprobó los de E, no estos.
- El código de la sugerencia viaja también en el paquete personal, inactivo sin la capacidad.

**Cómo medir el volumen (la usuaria):** exportar un respaldo desde la app personal y, en `android/`, ejecutar
`node herramientas/contar-conceptos.mjs <ruta-del-respaldo>`. El archivo no va cifrado.

### 13.2 E

Total, rótulo y leyenda de las donas con letra al 150 % corregidos; `release.mjs` corregido; textos aprobados (DP4); nada que migrar
(DP1, §12.1); `restaurar-v3` pendiente (DP3, §12.2).

### 13.3 Pruebas ejecutadas por Claude sobre el producto final (emulador y PC, datos ficticios)

| Prueba | Resultado |
|---|---|
| Vitest y tipos | 859 de 859; sin errores |
| JVM `debug`, `prueba`, `comercial`, `comercialDepuracion` (tras borrar resultados anteriores) | 105, 389, 433 y 430; 0 fallos |
| Autopruebas en el emulador: personal, `prueba`, derechos | 75 de 75, 38 de 38, 9 de 9 |
| `sugerencia-prueba` (nuevo), letra 1.0 y 1.5 | 11 de 11 y 11 de 11 |
| `cuentas-letra-grande`, letra 1.0 y 1.5 | 3 de 3 y 3 de 3 |
| `alcance-e`, `p4`, `p5` | 11 de 11, 9 de 9, 9 de 9 |
| `prueba`: `modulos`, `cuestionario-atras`, `cuestionario`, `capacidades`, `regresion`, `recorrido`, `sesion`, `presentacion` | 17, 5, 17, 10, 11, 8, 15 y 10; todos aprobados |
| Personal: `respaldo`, `perfil`, `movimientos`, `movimientos-cuentas-c5`, `inicio`, `inicio-piloto`, `patrimonio`, `analisis`, `analizar`, `mas-c7` | 10, 8, 10, 8, 10, 7, 7, 6, 11 y 4; todos aprobados |
| Personal: `capacidades`, `cuestionario`, `modulos`, `presentacion` | 5, 4, 7 y 5; todos aprobados |
| `release` sobre un APK nuevo (1,503,182 bytes) | 6 de 6 |
| `node --test` del guion de volumen | 5 de 5 |
| El mismo guion contra un respaldo ficticio exportado por la app | Contó los 3 movimientos con concepto de 4 dados de alta |

`perfil` falló una vez en su primer paso: esperaba el texto «Mi perfil», que también está en la barra superior. Se cambió la espera
(`c42530c`) y pasó 8 de 8. La causa es deducida: al repetir el paso aparte no se reprodujo el fallo.

**No ejecutado:** los guiones de las variantes comerciales, `compatibilidad-respaldo` y `tema-prueba` (borran datos de apps fuera del
permiso dado, que solo cubre la personal); `restaurar-v3` (falta el archivo); backend, servicios de Node y `verificacion-android`
(no se tocaron); teléfono real y TalkBack.

### 13.4 Pendiente

| Pendiente | De quién |
|---|---|
| Medir el volumen con un respaldo real (D0) y, con el resultado, decidir D2 | Usuaria |
| Aprobar los textos provisionales de D y confirmar las interpretaciones de §13.1 | Usuaria |
| Probar en el teléfono, con TalkBack | Usuaria |
| Un respaldo v3 real para `restaurar-v3` | Usuaria |
| Ejecutar los guiones comerciales y `compatibilidad-respaldo` con el esquema 5 | Requiere permiso para borrar datos de esas apps en el emulador |
| Publicar la rama y decidir su PR (no forma parte del PR redactado para `chore/tramo3-asistente`) | Usuaria |

**Efectos fuera del repositorio:** emulador apagado, con letra 1.0 y red activada. La app personal del emulador se borró varias veces
(permiso DP2) y quedó en depuración, esquema 5, con datos ficticios. Los respaldos ficticios copiados a la PC están en carpetas
temporales.

## 14. Sexta ronda (2026-12-03): volumen ficticio, umbral de producto y publicación

**Autorización dada en sesión por quien es titular del repositorio:** `git push` de las ramas de trabajo, abrir PR y fusionarlos con
«Create a merge commit» si las pruebas pasan; sin `force-push` ni borrado de ramas sin confirmación, y sin tocar `main` salvo por PR.

| Tarea | Estado | Commit |
|---|---|---|
| Respaldos ficticios de volumen bajo, medio y alto, y sus conteos | Hecho: 100, 400 y 1,500; llegan a 20 por categoría 2, 5 y 8 de 9 | `a554d0d` |
| Propuesta de umbral de producto para D2 y D3 | Escrita en `propuesta-umbral-d2.md`; **pendiente de aprobación**. D2 y D3 sin implementar | `7e68fd6` |
| Corrección de una prueba de `servicio-asistente` que fallaba | Hecho | `419af4a` |
| `push` de `feat/alcance-d-e` | **No hecho:** la configuración de permisos de Claude Code deniega `git push`; se intentó una vez y no se buscó otra vía | — |
| Abrir y fusionar el PR a `main` | **No hecho:** depende del `push`; además no está `gh` y Claude no lee credenciales. Texto en `texto-pr-alcance-d-e.md` | — |

**Alcance del PR:** la rama sale de `chore/tramo3-asistente`, que no está en `main`; el PR lleva todo el trabajo posterior al primer
commit (unos 145 commits y más de 560 archivos), no solo D y E.

**Pruebas sobre la punta de la rama:** backend `clean build` 840 (0 fallos, 1 omitida); JVM de Android 105, 389, 433 y 430; Vitest
859 y tipos; `servicio-asistente` 176 aprobadas y 26 omitidas; `servicio-derechos` 84 y 8; guiones de volumen 7 de 7;
`verificacion-android` solo compilada. Los guiones del emulador no se repitieron: desde su última pasada (§13.3) no cambió código de
las apps.

- `servicio-asistente` fallaba en una prueba de contrato desde `101f80a` (2026-12-01): el núcleo escapó la llave de cierre del
  marcador y la prueba esperaba el texto anterior. Se corrigió la prueba; no cambió el núcleo ni la función del servidor.
- `verificacion-android/compilar.ps1` exige un `local.properties` que no hay en este árbol y que Claude no lee ni crea; se compiló
  con Gradle pasando el JDK y el SDK por variables de entorno.
- Antes del `push` se buscaron patrones de credenciales en los commits sin publicar: ninguno.

## 15. Decisiones de umbral y cierre de D (2026-12-03)

**Esta sección sustituye a lo pendiente sobre D2, D3 y el volumen en §13 y §14.**

| Punto | Decisión de quien es titular del repositorio |
|---|---|
| U1 | **C:** no construir D2 por ahora; pendiente de una vía viable para recoger datos de varias personas de prueba |
| U2 | Muestra de D3: **500 por método**, como referencia futura (sustituye a las 200 de P4) |
| U3 | **Sí:** se retira la condición de 300 movimientos y 20 por categoría |
| U4 | No aplica |

**D queda cerrado con la parte básica implementada** (línea base por palabras clave, sugerencia en `prueba`, contadores y guiones de
volumen). **D2 y D3 pospuestos.** Lo definido para el futuro es el criterio de D3 (`propuesta-umbral-d2.md` §4); **D2 no tiene
cifras de activación aprobadas**. No hay ninguna red neuronal.

Solo se documentó: no cambió código ni se ejecutaron pruebas. Queda sin ajustar, hasta que se pida: `contar-conceptos.mjs` todavía
imprime la condición retirada, y `propuesta-alcance-d.md` conserva su texto original.

**Pendiente:**

| Pendiente | De quién |
|---|---|
| `push` de `feat/alcance-d-e`, abrir el PR y fusionarlo (texto en `texto-pr-alcance-d-e.md`) | Quien es titular del repositorio |
| Aprobar los textos de la sugerencia y de la tarjeta de «Mi perfil», y confirmar las interpretaciones de §13.1 | Quien es titular del repositorio |
| Probar en el teléfono, con TalkBack; exportar antes un respaldo (esquema 5) | Quien es titular del repositorio |
| Un respaldo v3 real para `restaurar-v3`; guiones comerciales y `compatibilidad-respaldo` con el esquema 5 | Requiere el archivo y permiso |
| Una vía para recoger datos de varias personas de prueba, antes de reconsiderar D2 | Sin definir |

## 16. PR fusionado, prueba en teléfono y limpieza (2026-12-03)

**Esta sección sustituye a la lista de pendientes de §15.**

- **PR #1 fusionado en `main`:** commit `8a8925c` (Git). Su contenido es el de `5bdbd13`.
- **Instalación en el teléfono (ejecutada por Claude):** variante `prueba` compilada desde `8a8925c`, instalada con
  `adb install -r` en el perfil principal, sin borrar ni desinstalar; las 21 bases que había seguían tras instalar. La app personal
  del teléfono **no se tocó** (misma fecha de actualización antes y después).
- **Reportado por quien es titular del repositorio (no ejecutado ni observado por Claude):** D básico y E probados en el teléfono,
  **TalkBack incluido**, y la migración al esquema 5 completada sin incidencias. No consta el detalle de pasos, tamaños de letra ni
  posiciones del plegable. La migración reportada es la de `prueba`, que es la que se instaló.
- **Limpieza:** `contar-conceptos.mjs` ya no tiene umbrales ni veredicto; el conteo no cambió. `node --test herramientas/*.test.mjs`:
  7 de 7. `propuesta-alcance-d.md` quedó marcado como histórico.
- **D2 y D3 siguen pospuestos.** No hay ninguna red neuronal.

| Pendiente | De quién |
|---|---|
| `push` y PR de `docs/limpieza-d` | Quien es titular del repositorio |
| Aprobar los textos de la sugerencia y de la tarjeta de «Mi perfil», y confirmar las interpretaciones de §13.1 | Quien es titular del repositorio |
| Antes de instalar esta versión sobre la **app personal** del teléfono, exportar un respaldo (sube a esquema 5, sin vuelta atrás) | Quien es titular del repositorio |
| Un respaldo v3 real para `restaurar-v3`; guiones comerciales y `compatibilidad-respaldo` con el esquema 5 | Requiere el archivo y permiso |
| Una vía para recoger datos de varias personas de prueba, antes de reconsiderar D2 | Sin definir |
