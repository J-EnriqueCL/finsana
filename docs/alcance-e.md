# Alcance E: pulido de interfaz, experiencia y visualización (tandas 1, 2 y 3)

Tandas 1, 2 y 3 del alcance E (2026-11-19 a 2026-11-28). La primera tanda (§1 a §6) trae la dona de salidas, el «Siguiente paso», las explicaciones y las correcciones visuales; la segunda (§7) trae la dona de activos de «Mis cuentas» (P4); la tercera (§8) trae la dona de deudas (P5). Solo capa visual, de interacción y de visualización: no toca la lógica de datos, el motor, el derecho de compra ni el backend, y no cambia ni una línea de Kotlin. El alcance D sigue pospuesto. Las reglas que no cambian siguen vigentes (los datos financieros nunca salen del teléfono; la exportación y la lectura son libres sin derecho, sin red y sin Google; el derecho solo gobierna crear análisis nuevos; no se inventan recomendaciones que el motor no genera; no hay notificaciones del sistema; no hay series históricas por categoría).

Antecedentes: la auditoría y la revisión visual previa (capturas en el emulador) están en las entregas del 2026-11-19; este documento registra lo implementado.

## 1. Qué incluye

| Bloque | Qué hace | Dónde |
|---|---|---|
| (a) Dona «¿A dónde fue tu dinero este mes?» | Reparte las **salidas** del mes (gastos por categoría y **pagos de deuda como porción aparte**). Máximo 5 porciones con nombre más «Otras» (siempre al final), de mayor a menor, con importe y porcentaje escritos, interacción táctil (tocar una fila o la porción dibujada la resalta y muestra su detalle; «Otras» dice qué incluye) y alternativa en texto con todas las cifras. Los ingresos nunca entran. | `diseno/pastel.ts`, `components/DonaDePorciones.tsx`, Inicio |
| (b) «Siguiente paso» | Una sola sugerencia según el estado real del mes: seguir registrando, cerrar el mes y declarar saldos, completar lo que falta (con el mensaje de la capa de datos), analizar, o ver el análisis ya guardado. Más un aviso al guardar un movimiento que se quita solo. | `util/siguientePaso.ts`, Inicio |
| (c) Explicaciones sencillas | «¿Qué significa?» en salud, riesgo, tasa de excedente, carga de deuda y cobertura de emergencia; «¿Por qué me dicen esto?» en cada recomendación (con nombres sencillos de los datos). Son **definiciones** tomadas de cómo calcula el núcleo, no consejos. | `util/glosario.ts`, `components/Explicacion.tsx` |
| (d) Correcciones visuales aprobadas | Botón flotante compacto y con margen; gráfica de barras de categorías retirada (mezclaba ingresos y gastos); «Yo» sustituido por icono con «Mi perfil»; objetivos táctiles de 44 px; filas de movimientos sin repetir «Pago de deuda» y con el color de su categoría; doble punto de «a.m..» corregido; secciones técnicas del análisis plegadas con resumen de dos líneas; «Análisis difuso» pasa a «Análisis». | varios |

## 2. Decisiones técnicas (y por qué)

- **El alto de la barra inferior se mide, no se calcula por CSS.** Con la letra grande del sistema (150 %) la barra mide unos 135 px en lugar de 72 px, y el WebView **no** deja saberlo por CSS: ni `rem` ni `em` siguen ese aumento (se comprobó en el emulador: el elemento raíz reporta 24 px pero `1rem` sigue valiendo 16 px). `diseno/barraInferior.ts` mide la barra con un `ResizeObserver` y publica `--alto-barra`; el botón flotante, el margen del contenido y el pie la usan. En PC no se publica nada y vale el 72 px de la hoja.
- **Cada categoría tiene siempre el mismo color** (10 tokens `--c-*`, en claro y en oscuro, todos con 3:1 contra la superficie y distintos entre sí): el mismo en la dona, en la leyenda y en las filas de movimientos. Los ingresos conservan su verde. El color nunca va solo: cada porción lleva nombre, importe y porcentaje.
- **El porcentaje es la única cifra derivada.** Se hace en centavos enteros con el método del resto mayor (suman exactamente 100) y se escribe «<1 %» cuando es menos del uno por ciento. Los importes mostrados son las cadenas originales que entregó la capa de datos.
- **Nunca se dibuja una dona que no cuadra:** si las porciones no suman exactamente las salidas totales del mes, no se muestra (queda la tabla por categoría, que sigue completa).
- **El siguiente paso solo señala pasos que ya existen** (registrar, cerrar y declarar saldos, analizar, ver el análisis). Con el análisis apagado en el perfil nunca se sugiere analizar. Lo ya guardado se puede ver siempre. Una prueba vigila que ningún texto aconseje gastar, ahorrar, invertir ni pagar.
- **Las explicaciones no aconsejan.** Una prueba vigila que ninguna definición diga qué hacer.

## 3. Cambios visibles en la app personal

La app personal no cambia de comportamiento: mismos datos, mismas rutas, misma exportación y mismo derecho. Cambia **solo cómo se ve**, con la aprobación expresa de la revisión visual:

1. Inicio muestra la dona y el «Siguiente paso» (y ya no la gráfica de barras de categorías dentro de «Ver detalle del mes»).
2. La barra superior dice «Mi perfil» con un icono (antes, «Yo»).
3. El detalle de un análisis trae las secciones técnicas plegadas (con resumen); antes salían abiertas. Con la vista elegida en el perfil (alcance A) se comportan como antes.
4. Los títulos de la lista dicen «Análisis» (antes, «Análisis difuso»).

## 4. Textos nuevos (provisionales, aprobados en bloque)

Ningún texto legal ni de derechos cambió. Los textos de guía y recomendación son provisionales hasta su revisión final:

| Dónde | Texto |
|---|---|
| Dona, título | «¿A dónde fue tu dinero este mes?» |
| Dona, nota | «Tus salidas del mes (hasta ahora): gastos por categoría y pagos de deuda. Los ingresos no aparecen aquí.» |
| Dona, ayuda | «Toca una porción para ver su detalle.» / «{Nombre}: {importe}, {n} % de tus salidas del mes.» |
| Siguiente paso | «Siguiente paso»; «Sigue registrando lo de {mes}»; «Cierra {mes} para poder analizarlo»; «Falta un dato para analizar {mes}»; «Analiza {mes}»; «Revisa tu análisis de {mes}» y sus frases de apoyo (ver `util/siguientePaso.ts`) |
| Aviso al guardar | «Listo, guardamos tu movimiento y el resumen ya lo incluye.» |
| Explicaciones | «¿Qué significa?», «¿Qué es la tasa de excedente?», «¿Por qué me dicen esto?» y las definiciones de `util/glosario.ts` |
| Análisis | Resúmenes de las secciones técnicas («Los 3 valores con los que el motor calculó tu salud y tu riesgo.», etc.) |
| Barra superior | «Mi perfil» |

## 5. Pruebas y evidencia

- **Vitest:** 654 pruebas (569 antes, +85): dona (reparto, máximo de porciones, «Otras», cuadre, porcentajes, colores, alternativa en texto, leyenda), siguiente paso (todas las ramas y que no aconseje), glosario, filas de movimientos, contraste de los 10 colores en claro y en oscuro, contrato del CSS (botón compacto, 44 px, barra medida), secciones plegadas con resumen y «¿Por qué me dicen esto?». `tsc` limpio. Cuatro pruebas existentes se actualizaron a propósito (el pliegue de «Datos que la justifican» pasó a «¿Por qué me dicen esto?» y las secciones sin vista pasaron a plegarse).
- **JVM** (sin cambios de Kotlin): personal 101, prueba 276, comercial 429, gemelo 426; 0 fallos.
- **e2e** (emulador, interfaz real): guion nuevo `alcance-e` con 11 pasos (dona con 5 porciones + «Otras», interacción táctil, botón compacto con letra normal y con letra grande, objetivos táctiles, filas con color, siguiente paso por estado, aviso al guardar, análisis plegado, «Mi perfil»). Los guiones `analisis`, `inicio` y `patrimonio` se ajustaron a propósito (el análisis llega plegado, la lista de recientes se espera antes de leerla, y la barra dice «Mi perfil»).
- **Mutaciones:** 29 propias, todas detectadas. 22 sobre el frontend: 20 las detecta Vitest; las otras dos (la leyenda sin toque y «Mi perfil» sin icono) pasan Vitest, pero las detecta el compilador o la interfaz real. 7 más sobre la interfaz real (leyenda sin toque, barra sin medir, sin «Siguiente paso», sin aviso al guardar, color de categoría equivocado, análisis con secciones abiertas, «Mi perfil» sin su enlace): las 7 las detecta `alcance-e`. Otras tres variantes que no compilaban (por tipos) se descartaron como detecciones de interfaz y se reescribieron para que compilen.
- **Verificador de APK:** 0 fallos (la comercial de release sigue sin ser depurable, sin autopruebas y sin cliente simulado).

## 6. Pendiente y límites

- **P3** descartada por ahora (decisión del 2026-11-28). **P4** (§7) y **P5** (§8) ya están hechas.
- **Unificación de componentes:** los componentes nuevos usan el sistema de diseño (`diseno/`); la migración completa de las pantallas que aún usan `components/ui.tsx` queda para las siguientes tandas.
- **Segunda pasada de capturas** (Mi acceso de la comercial y el acceso nativo de `prueba`): para cuando se toquen esas pantallas.
- **Fuera de alcance:** recomendaciones nuevas (el motor es la única fuente), notificaciones y series históricas por categoría.
- El «Siguiente paso: Analiza {mes}» no consulta el derecho de compra: en la comercial, quien no tenga derecho verá la pantalla de acceso normal al intentar crear el análisis (lo que ya ocurría).

---

## 7. Segunda tanda (2026-11-19): P4, dona «Lo que tienes» en «Mis cuentas»

Esta sección es el registro de la segunda tanda y se puede verificar contra el código y las pruebas que cita.

### 7.1 Resumen

**Qué se implementó (P4):** las barras de «Lo que tienes» en «Mis cuentas» se reemplazan por una **dona de los activos registrados, agrupados por tipo**. Es la misma pieza visual que la dona de salidas de Inicio: un solo componente, `DonaDePorciones`, sirve a las dos (antes `DonaDeSalidas`).

**Qué no se tocó:** la lógica de datos, el motor, el derecho de compra, el backend, el servicio de derechos y todo el Kotlin (`git diff c210086..HEAD` sobre `android/app`, `backend`, `nucleo` y `servicio-derechos` sale vacío). Tampoco se agregaron notificaciones, series históricas ni recomendaciones. La dona de deudas (P5) y P3 no se implementaron.

**Qué sí cambia para quien usa la app:**
1. «Lo que tienes» muestra una dona en lugar de las barras «Todo lo que tienes», «Dinero» e «Inversiones»; su cifra pasa al centro de la dona y a cada renglón de la leyenda.
2. «Mis cuentas» hace **una lectura más** (`GET /activos`, solo lectura), y solo cuando Inversiones está activo en el perfil.
3. El total del centro de las dos donas ya no se parte en dos renglones (ver 7.3).

### 7.2 Dona «Lo que tienes»

| Aspecto | Cómo queda |
|---|---|
| Dónde aparece | En «Mis cuentas», en la tarjeta «Tu panorama de hoy», bajo el título «Lo que tienes» (entre el patrimonio y «Lo que debes»). Con el panorama vacío (sin activos ni deudas) sigue el mensaje de siempre y no hay dona. |
| Qué datos usa | La **lista de activos** (`GET /activos`: tipo y valor de cada activo), **no** los saldos declarados. El importe de cada tipo es la suma exacta, en centavos enteros, de sus activos; nada pasa por `number`. |
| Porciones | Una por tipo: «Dinero», «Inversiones», «Inmuebles», «Vehículos» y «Otros bienes» (un tipo desconocido usaría su nombre con mayúscula inicial). Un tipo sin activos no aparece. |
| Máximo de porciones | Como máximo **5 con nombre más «Otras»**, que va siempre al final y dice qué incluye. Con los cinco tipos de hoy «Otras» nunca hace falta; la regla está probada con tipos nuevos de prueba, no con la pantalla real. |
| Orden y cifras | De mayor a menor. Cada renglón lleva nombre, importe (la suma exacta) y porcentaje. Los porcentajes son enteros que suman 100 (método del resto mayor) y se escribe «<1 %» cuando es menos del uno por ciento. |
| Regla de cuadre | Si las porciones **no suman exactamente** `activosTotales` (lo que la capa de datos dice que tienes), **no se dibuja** y queda el panorama de barras de siempre. Tampoco se dibuja si algún valor es negativo o no es un importe, o si el total es cero. |
| Con Inversiones apagado | Si el perfil tiene Inversiones apagado, **se conserva el panorama de barras** (que ya oculta esa fila) y **no se pide** la lista de activos: no se muestra un tipo que la persona apagó. Sin perfil (la app personal) cuenta como activo. |
| Si algo no se puede leer | Si la lista de activos no se puede leer, o la dona no cuadra, el panorama muestra las barras de siempre. Mientras se lee la lista se muestra «Cargando…» para no pasar de barras a dona con un salto. |
| Interacción táctil | Tocar una fila de la leyenda **o** la porción dibujada la resalta (las demás se atenúan) y muestra debajo «{Tipo}: {importe}, {n} % de lo que tienes.»; volver a tocar la suelta. Una sola porción a la vez. No depende de pasar el cursor. |
| Accesibilidad | La imagen lleva una etiqueta con todas las cifras («Todo lo que tienes {total}, repartidas así: {tipo} {importe} ({n} %); …»). La leyenda son botones con el nombre, el importe y el porcentaje escritos, así que el color nunca va solo. El detalle se anuncia con `aria-live="polite"`. Los objetivos táctiles miden 44 px. No hay animaciones. |
| Tabla alternativa | **No hay una tabla propia** para esta dona. La alternativa es la etiqueta con cifras y la leyenda escrita; la lista de cada activo, con su valor, sigue a un toque en la pestaña «Activos y reserva» de la misma pantalla. |
| Colores y tokens | Cinco tokens `--c-activo-*`, de la misma paleta que las categorías de la dona de salidas (ver la tabla de abajo), con 3:1 contra la superficie y distintos entre sí, en claro, en oscuro y en oscuro del sistema (lo comprueba `contraste.test.ts`). Usan `var(--c-…)`, no valores escritos a mano, así que siguen al tema. |
| Total del centro | Va al centro de la dona, se achica según su largo y no se parte (ver 7.3). |

Colores por tipo (cada uno comparte tono con una categoría de la dona de salidas; lo comprueba `pastel-activos.test.ts`):

| Tipo | Token | Claro | Oscuro | Mismo tono que |
|---|---|---|---|---|
| Dinero | `--c-activo-liquido` | `#4d7c0f` | `#bef264` | Educación |
| Inversiones | `--c-activo-inversion` | `#1d4ed8` | `#93c5fd` | Vivienda |
| Inmuebles | `--c-activo-inmueble` | `#7e22ce` | `#d8b4fe` | Servicios |
| Vehículos | `--c-activo-vehiculo` | `#c2410c` | `#fb923c` | Alimentación |
| Otros bienes | `--c-activo-otro` | `#475569` | `#94a3b8` | Otros gastos |

Lo que se conserva en «Mis cuentas»: «Lo que debes» con sus barras (la dona de deudas es P5, pendiente) y la nota «Dentro del dinero hay … marcados como reserva de emergencia».

**Una precisión de diseño:** el panorama de «Mis cuentas» nació con la regla de no derivar cifras de la posición (por eso no tiene una fila de «otros bienes»). La dona agrupa la lista de activos por tipo, que es una suma por tipo de datos que ya existían; la cifra total sigue siendo la que entrega la capa de datos y la dona solo se dibuja si coincide exactamente con ella.

### 7.3 Corrección visual del total del centro

- **Qué problema había.** Al revisar la dona en el emulador, el total del centro se partía en dos renglones: «1,611,000.00» se veía como «1,611,000.0» y «0». La causa eran dos reglas juntas: un margen lateral del 28 % que dejaba muy poco ancho dentro del hueco y `overflow-wrap: anywhere`, que permitía cortar el número en cualquier carácter.
- **Cómo se resolvió.**
  - El total del centro nunca se corta (`white-space: nowrap`) y se **achica según su largo** con la clase `tam-0` a `tam-3` (`tamanoDelTotal` en `DonaDePorciones.tsx`): hasta 10 caracteres, tamaño normal; de 11 a 13, 0,95 rem; de 14 a 16, 0,8 rem; más de 16, 0,68 rem.
  - El margen lateral del centro baja del 28 % al 16 %.
- **Aplica también a la dona de salidas** de Inicio: es el mismo componente y la misma hoja de estilos. Con los importes de la primera tanda (por ejemplo, «10,723.45») se queda en el tamaño normal, así que no cambia su aspecto.
- **Verificación.** `pastel-activos.test.ts` comprueba la función de tamaños y que la hoja pide `nowrap` y no `anywhere`; `alcance-e-p4` crea un activo enorme y comprueba que el total `100,001,611,999.99` queda en un renglón (`getClientRects().length === 1`) y dentro del hueco de la dona.

### 7.4 Evidencia

Todo lo siguiente se ejecutó sobre el código de los commits de esta tanda (las mutaciones restauran el código al terminar; después se recompiló y se repitieron `alcance-e-p4`, `modulos-prueba` y `movimientos-cuentas-c5`).

| Verificación | Resultado |
|---|---|
| Vitest | **689/689** en 38 archivos (654 antes, +35). `tsc` limpio |
| JVM (personal / prueba / comercial / gemelo) | **101 / 276 / 429 / 426**, 0 fallos, ejecutadas con `--rerun` (Kotlin sin cambios) |
| Compilación | Limpia en las **5 variantes** (debug, prueba, comercialDepuracion, comercial y release) |
| Verificador de APK | **0 fallos** (la comercial de release sigue sin ser depurable ni llevar autopruebas ni cliente simulado) |
| e2e `alcance-e-p4` | **9/9**: dona sin las barras de activos y con «Lo que debes» intacta; leyenda ordenada que suma 100 con el total exacto y la etiqueta con cifras; interacción táctil (fila y porción dibujada); colores por tipo y cambio de tema; la dona se actualiza al guardar un activo; un total enorme no se parte; sin desborde a 320, 360 y 412 px y sin objetivos de menos de 44 px; lectura libre |
| e2e `modulos-prueba` | **17/17** (ganó una aserción: con Inversiones apagado quedan las barras, sin dona, y no se pide la lista de activos) |
| e2e `movimientos-cuentas-c5` | **8/8** (ahora lee la dona en lugar de las barras de activos) |

**e2e de regresión.** Se ejecutó un lote de 34 guiones sobre la app personal, `prueba`, el gemelo y la comercial (`alcance-e`, `analisis`, `analizar`, `borrado-cuenta`, `capacidades-*`, `comercial-depuracion`, `compatibilidad-respaldo`, `compra-comercial`, `cuestionario-*`, `dialogo`, `inicio-piloto`, `inicio`, `libre-sin-red`, `mas-c7`, `modulos-*`, `movimientos-cuentas-c5`, `movimientos`, `patrimonio`, `perfil`, `presentacion-*`, `recorrido-prueba`, `regresion-prueba`, `respaldo`, `revocacion-comercial`, `sesion-*`, `tema-*`):

- **31 pasaron a la primera.**
- **3 fallaron en el lote y pasaron al repetirlos solos:** `cuestionario-atras` (5/5; al repetirlo solo falló una vez más, 3/5, y a la siguiente pasó 5/5: es el fallo conocido de la tecla «Atrás» del emulador), `modulos-prueba` (17/17) y `tema-prueba` (5/5; falló mientras yo ejecutaba otro guion en el mismo emulador, que es lo más probable que lo causara: no lo comprobé aparte).
- **Un primer lote se interrumpió** porque se lanzó con el emulador recién arrancado, todavía inestable, y fallaron guiones en cadena; se detuvo, se reinició el emulador en frío y se repitió todo.
- **Una colgada de herramienta:** una vez `alcance-e-p4` se quedó esperando en el paso de cambio de ancho, porque ese comando de depuración no tiene límite de espera; repetido pasa 9/9. No es un fallo de la app, pero queda como fragilidad del guion.

**Mutaciones: 14 + 5.** Diecisiete se detectan directamente; las otras dos (H3 y H4) son equivalentes en la pantalla real y las cubren mutaciones equivalentes de Vitest:

| Grupo | Mutaciones | Quién las detecta |
|---|---|---|
| 14 sobre el frontend (G1 a G14) | no suma los activos de un tipo; sin regla de cuadre; cuatro porciones en vez de cinco; inmuebles con el color de vehículos; ignora Inversiones apagado; «Líquido» en vez de «Dinero»; sin orden; acepta negativos; el total se parte; el total no se achica; el detalle dice «tus salidas del mes»; «Otros bienes» con el color de «Dinero»; tipo desconocido sin caer en «Otras»; suma alterada | **Vitest**, las 14. Dos sobrevivieron al principio (G8: un negativo que cuadra por casualidad; G11: el «de qué» del detalle); se reforzaron las pruebas y ya se detectan |
| 5 sobre la interfaz real (H1 a H5) | Mis cuentas vuelve a las barras (H1); tocar la porción dibujada no hace nada (H2); pedir la lista de activos con Inversiones apagado (H5) | **e2e**: H1 y H2 por `alcance-e-p4`, H5 por `modulos-prueba` |
| | el total del centro vuelve a partirse (H3); dibujar la dona con Inversiones apagado (H4) | **No las detecta el e2e, porque son equivalentes en la pantalla real**: con el tamaño achicado el número cabe igual, y una segunda guarda ya evita la dona (si Inversiones está apagado no se lee la lista). Las cubren las pruebas de Vitest equivalentes G9 y G5; H3 y H4 tal cual no se ejecutaron contra Vitest |

Una variante de interfaz (H4) no compilaba por tipos y se reescribió para que compile. Además, mi script de mutaciones no reconstruía la variante `prueba`: las dos mutaciones que dependían de ella se repitieron con el script corregido.

### 7.5 Límites y pendientes

- **P5 (dona de deudas)** se hizo en la tercera tanda (§8); **P3** quedó descartada por ahora. Al cierre de esta tanda «Lo que debes» seguía con barras; desde §8 es una dona.
- **Textos nuevos de esta tanda, provisionales y pendientes de aprobación final** (se suman a los de la primera tanda, §4): los nombres de los tipos «Inmuebles», «Vehículos» y «Otros bienes» (el resto reutiliza los de las barras, «Dinero» e «Inversiones»), el rótulo del centro «Todo lo que tienes», la frase del detalle «{Tipo}: {importe}, {n} % de lo que tienes.» y el encabezado de la etiqueta con cifras «Todo lo que tienes {total}, repartidas así:». Ningún texto legal ni de derechos cambió.
- **Pantallas no cubiertas** por ninguna pasada de capturas: el **acceso nativo de `prueba`** y **«Mi acceso» de la comercial**. Se hará cuando se toquen esas pantallas.
- **No verificado en esta tanda** (queda pendiente, no se afirma):
  - La dona con un lector de pantalla real (TalkBack): se comprobó el contenido de la etiqueta, no la voz.
  - «Mis cuentas» con la letra del sistema al 150 %: esa prueba se hizo en Inicio (primera tanda), no en esta pantalla.
  - «Otras» y el caso «no cuadra» en la pantalla real: solo están probados con Vitest; el e2e usa cinco tipos y datos que cuadran.
  - `release.mjs` (APK release en el emulador) y las autopruebas en el dispositivo (74 / 38 / 9) no se repitieron en esta tanda; no cambió Kotlin. `restaurar-v3` es una herramienta de apoyo que necesita la ruta de un respaldo y no se ejecutó.
  - Un celular real: todo se probó en el emulador.
- **Unificación de componentes:** sigue como en §6 (los componentes nuevos usan `diseno/`; la migración de `components/ui.tsx` queda para otra tanda).
- Las capturas de esta tanda están fuera del repositorio, en la carpeta local de capturas, y no forman parte de los commits.

### 7.6 Commits

| Commit | Contiene |
|---|---|
| `f3a289b` | Tokens `--c-activo-*` (claro, oscuro y oscuro del sistema) y su prueba de contraste; el total del centro de la dona que no se parte (`styles.css`, `contraste.test.ts`) |
| `e7131f8` | La dona de activos: `pastelDeActivos` y `pastelDelPanorama` (`pastel.ts`), el componente compartido `DonaDePorciones` (reemplaza a `DonaDeSalidas`), `PanoramaDeCuentas`, el ajuste de `Resumen` y las pruebas (`pastel-activos.test.ts`, `pastel.test.ts`) |
| `27b0670` | e2e: guion nuevo `alcance-e-p4` (9 pasos) y ajustes a propósito de `movimientos-cuentas-c5` y `modulos-prueba` |
| `2926de9` | Primera versión de esta sección (§7) |

Los commits de la primera tanda (`d767027`, `b6958e7`, `0ba926c`, `4f82b00`, `4855604`, `c210086`) no se tocaron. Esta sección se completó después con un commit solo documental.

---

## 8. Tercera tanda (2026-11-28): P5, dona «Lo que debes» en «Mis cuentas»

Registro de la tercera tanda, verificable contra el código y las pruebas que cita. P3 queda **descartada por ahora** (decisión del 2026-11-28: se solapa con la dona de salidas y duplica la tasa de excedente del motor; si algún día se quiere una vista de ingresos, la opción preferida es un selector «Salidas | Ingresos» sobre la misma dona).

### 8.1 Resumen

**Qué se implementó (P5):** las barras de «Lo que debes» en «Mis cuentas» se reemplazan por una **dona de las deudas activas agrupadas por tipo, con «Otros pasivos» como porción aparte**. Es el mismo componente (`DonaDePorciones`) de las otras dos donas.

**Qué no se tocó:** la lógica de datos, el motor, el derecho de compra, el backend, el servicio de derechos y todo el Kotlin (`git diff HEAD` sobre `android/app`, `backend`, `nucleo`, `servicio-derechos` y `verificacion-android` sale vacío). Sin notificaciones, series históricas ni recomendaciones.

**Qué cambia para quien usa la app:**
1. «Lo que debes» muestra una dona en lugar de las barras «Todo lo que debes», «Deudas» y «Otros pasivos»; su cifra pasa al centro y a cada renglón de la leyenda.
2. «Mis cuentas» hace **dos lecturas más** (`GET /deudas?activa=true` y `GET /pasivos`, solo lectura), y solo cuando Deudas está activo en el perfil.

### 8.2 Dona «Lo que debes»

| Aspecto | Cómo queda |
|---|---|
| Dónde aparece | En «Mis cuentas», tarjeta «Tu panorama de hoy», bajo «Lo que debes» (después de la dona de «Lo que tienes»). |
| Qué datos usa | Las listas de **deudas activas** y de **pasivos** (no los saldos declarados). Cada tipo de deuda es la suma exacta, en centavos enteros, de sus saldos. **No se muestran nombres de deudas ni de pasivos** (son texto libre): solo el tipo. |
| Porciones | Un renglón por tipo de deuda: «Tarjeta de crédito», «Préstamo personal», «Hipotecaria», «Vehicular», «Educativa» y «Otras deudas»; y «Otros pasivos» (la suma de los pasivos). Un tipo sin deudas no aparece. |
| Deudas inactivas | No cuentan, igual que en la posición (el teléfono suma solo las activas; se verificó en `PosicionPatrimonialRepositorioSqlite`). |
| Máximo de porciones | Como máximo **5 con nombre más «Otras»**, que va al final y dice qué incluye. **«Otros pasivos» siempre lleva nombre propio, cuenta dentro del máximo y nunca se esconde en «Otras»**, aunque sea la porción más chica. |
| Orden y cifras | De mayor a menor, con nombre, importe (suma exacta) y porcentaje escritos. Los porcentajes son enteros que suman 100 (resto mayor) y se escribe «<1 %» cuando es menos del uno por ciento. |
| Una sola porción | **Se dibuja igual** (100 %). |
| Regla de cuadre | Si las porciones no suman exactamente `pasivosTotales` (lo que la capa de datos dice que debes), **no se dibuja** y quedan las barras de siempre. Tampoco se dibuja si algún valor es negativo o no es un importe, o si el total es cero. Por construcción la posición del teléfono cumple `deudas activas + pasivos = pasivosTotales`; la regla protege contra lecturas cruzadas con una edición en curso. |
| Con Deudas apagado | Si el perfil tiene Deudas apagado, **se conserva el panorama de barras** y **no se piden** las dos listas. Sin perfil (la app personal) cuenta como activo. |
| Si algo no se puede leer | Si una lista falla o no cuadra, el panorama muestra las barras de siempre. Mientras se leen las listas se muestra «Cargando…» para evitar el salto de barras a dona. |
| Interacción táctil | Igual que las otras donas: tocar una fila o la porción dibujada la resalta y muestra «{Tipo}: {importe}, {n} % de lo que debes.»; volver a tocar la suelta; una sola a la vez. «Otras» dice qué tipos incluye. |
| Accesibilidad | Etiqueta con todas las cifras («Todo lo que debes {total}, repartidas así: …»), leyenda en botones con nombre, importe y porcentaje escritos, detalle anunciado con `aria-live="polite"`, objetivos de 44 px y sin animaciones. **No hay tabla propia**: la alternativa es la etiqueta con cifras y la leyenda; la lista de cada deuda, con su saldo, sigue a un toque en la pestaña «Deudas» de la misma pantalla. |
| Total del centro | Reutiliza el tamaño que se achica según su largo (§7.3): un total de `100,001,267,599.99` queda en un renglón dentro del hueco. |
| Lo que se conserva | El patrimonio, la dona de activos (P4) y la nota de la reserva de emergencia. |

### 8.3 Colores y tokens

Siete tokens `--c-deuda-*` (en claro, oscuro y oscuro del sistema), con 3:1 contra la superficie, distintos entre sí, **distintos de los cinco de activos** (las dos donas van en la misma tarjeta, y un tono no debe significar dos cosas) y **ninguno rojo** (las deudas no se leen como alarma sin motivo). Lo comprueba `contraste.test.ts`, incluida una prueba de tono que rechaza el rango rojo.

| Porción | Token | Claro | Oscuro | Origen del tono |
|---|---|---|---|---|
| Tarjeta de crédito | `--c-deuda-tarjeta` | `#c026d3` | `#f0abfc` | el de «Entretenimiento» |
| Préstamo personal | `--c-deuda-prestamo` | `#0e7490` | `#67e8f9` | el de «Transporte» |
| Hipotecaria | `--c-deuda-hipoteca` | `#a16207` | `#fde047` | el de «Pagos de deuda» |
| Vehicular | `--c-deuda-vehicular` | `#15803d` | `#86efac` | **nuevo** |
| Educativa | `--c-deuda-educativa` | `#0f766e` | `#5eead4` | **nuevo** |
| Otras deudas | `--c-deuda-otra` | `#92400e` | `#d4a373` | **nuevo** |
| Otros pasivos | `--c-deuda-pasivos` | `#4338ca` | `#a5b4fc` | **nuevo** |

**Corrección a lo acordado:** el plan decía «3 tonos nuevos», y al contar son **4**. Hacen falta 7 tokens y solo hay 3 tonos existentes que no son rojos ni de activos (magenta, cian y mostaza), así que se añadieron verde, verde azulado, café e índigo. Los tonos reutilizados (por ejemplo, el magenta de «Tarjeta de crédito» y el de «Entretenimiento») son del mismo valor, pero viven en pantallas distintas (Mis cuentas e Inicio).

### 8.4 Evidencia

| Verificación | Resultado |
|---|---|
| Vitest | **734/734** en 39 archivos (689 antes, +45). `tsc` limpio |
| JVM (personal / prueba / comercial / gemelo) | **101 / 276 / 429 / 426**, 0 fallos, con `--rerun` (Kotlin sin cambios) |
| Compilación | Limpia en las **5 variantes** |
| Verificador de APK | **0 fallos** |
| e2e `alcance-e-p5` | **9/9**: una sola porción al 100 %; tres tipos con una deuda inactiva y «Otros pasivos» (leyenda ordenada, suma 100, total exacto, sin nombres de deudas); interacción táctil; colores y tema oscuro, sin repetir los de activos; **«Otras» con seis tipos y «Otros pasivos» con nombre** (cubre en la pantalla real lo que en P4 solo estaba en Vitest); la dona se actualiza al guardar una deuda; total enorme; 320, 360 y 412 px y 44 px; lectura libre |
| e2e ajustados a propósito | `alcance-e-p4`, `movimientos-cuentas-c5` y `modulos-prueba` (con Deudas apagado: barras, sin dona y sin pedir la lista de pasivos); los tres pasan |

**e2e de regresión.** Lote de 35 guiones (los 34 de la tanda anterior más `alcance-e-p5`), con el emulador arrancado con `-memory 4096`: **34 pasaron a la primera**. **`cuestionario-atras` falla** (2 de 5 pasos: «Atrás» desde la bienvenida y desde Inicio no manda la app a segundo plano). **No lo causa P5:** al repetirlo con el frontend del commit anterior (`c8d0ab4`, sin P5), falla igual en los mismos 2 pasos. En lotes anteriores de este alcance había pasado (con otra configuración del emulador) o había fallado de forma intermitente; la causa de este fallo del emulador no se investigó y queda pendiente.

**Nota de entorno que cambia cómo correr los e2e.** El emulador con su memoria por omisión (2 GB) **mata procesos con el guardián de memoria de Android** cuando la PC está cargada (se vio con un juego abierto): se pierde el motor de renderizado de la página («se cerró la conexión con la página») o el proceso de la variante `prueba`, que guarda en memoria el transporte simulado, y los guiones de sesión y de tema fallan de forma determinista. Con el emulador arrancado con **`-memory 4096`** (opción de arranque, sin tocar la configuración del dispositivo virtual) esos guiones pasaron. Recomendación: correr los e2e con ese ajuste y con la PC sin otras cargas pesadas.

**Mutaciones: 17 + 5.**

| Grupo | Detalle | Quién las detecta |
|---|---|---|
| 17 sobre el frontend (K1 a K17) | no suma por tipo; sin cuadre; inactivas entran; «Otros pasivos» fuera del máximo o ausente o con el color de «Otras»; color de hipotecaria cambiado; «Otras deudas» renombrada; pasivos negativos; sin orden; ignora Deudas apagado; dos tipos con el mismo color; una deuda en rojo; un color igual a uno de activos; contraste insuficiente; «tus salidas del mes» en el detalle; importe de «Otros pasivos» desviado un centavo | **Vitest**, las 17. Dos sobrevivieron al principio (K9: un pasivo negativo que cuadra por casualidad; K10: la selección de tipos dependía del orden de la lista); se reforzaron las pruebas y ya se detectan |
| 5 sobre la interfaz real (H1 a H5) | Mis cuentas vuelve a las barras (H1); tocar la leyenda no hace nada (H2); pedir la lista de pasivos con Deudas apagado (H3); la dona pierde su clave (H4) | **e2e**: H1, H2 y H4 por `alcance-e-p5`, H3 por `modulos-prueba` |
| | dibujar la dona con Deudas apagado (H5) | **No la detecta el e2e, porque es equivalente en la pantalla real** (con Deudas apagado no se piden las listas, así que no hay qué dibujar). La cubre la mutación equivalente K11 de Vitest; H5 tal cual no se ejecutó contra Vitest |

### 8.5 Límites y pendientes

- **P3** descartada por ahora (ver arriba). Una vista de ingresos futura sería un selector sobre la dona de salidas.
- **Textos nuevos de esta tanda, provisionales y pendientes de aprobación final** (se suman a los de las tandas 1 y 2): «Todo lo que debes» (centro y encabezado de la etiqueta), «Otras deudas», la frase «… de lo que debes.» y el detalle de «Otras». Los nombres de tipo de deuda y «Otros pasivos» ya existían como etiquetas en la app. Ningún texto legal ni de derechos cambió.
- **No verificado en esta tanda (pendiente, no se afirma):**
  - La dona con un lector de pantalla real (TalkBack): se comprobó el contenido de la etiqueta, no la voz.
  - «Mis cuentas» con la letra del sistema al 150 %.
  - **Un celular real:** todo se probó en el emulador. El teléfono sigue con la release que incluye P1 y P4 (instalada el 2026-11-28), **sin P5**.
  - `release.mjs`, las autopruebas del dispositivo (74 / 38 / 9) y `restaurar-v3` no se repitieron en esta tanda; no cambió Kotlin.
  - La causa del fallo de `cuestionario-atras` en el emulador (ver 8.4).
- **Pantallas no cubiertas por capturas** (sin cambio): el acceso nativo de `prueba` y «Mi acceso» de la comercial.
- **Unificación de componentes:** sin cambio respecto a §6.

### 8.6 Commits

| Commit | Contiene |
|---|---|
| `092b560` | Los siete tokens `--c-deuda-*` y sus pruebas de contraste, distinción y tono (`styles.css`, `contraste.test.ts`) |
| `538daf0` | La dona de deudas: `pastelDeDeudas` y `pastelDelPanoramaDeDeudas` (`pastel.ts`), `TEXTOS_DE_DEUDAS` (`DonaDePorciones.tsx`), `PanoramaDeCuentas.tsx` y `pastel-deudas.test.ts` |
| `1bf0882` | e2e: guion nuevo `alcance-e-p5` (9 pasos) y ajustes a propósito de `alcance-e-p4`, `movimientos-cuentas-c5` y `modulos-prueba` |
| (este) | Esta sección (§8) y las notas de §6 y §7.5, en un commit solo documental |

Los commits de las tandas 1 y 2 (hasta `c8d0ab4`) no se tocaron.
