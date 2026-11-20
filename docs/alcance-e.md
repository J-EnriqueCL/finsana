# Alcance E: pulido de interfaz, experiencia y visualización (tandas 1 y 2)

Primera tanda del alcance E (2026-11-19). Solo capa visual, de interacción y de visualización: no toca la lógica de datos, el motor, el derecho de compra ni el backend, y no cambia ni una línea de Kotlin. El alcance D sigue pospuesto. Las reglas que no cambian siguen vigentes (los datos financieros nunca salen del teléfono; la exportación y la lectura son libres sin derecho, sin red y sin Google; el derecho solo gobierna crear análisis nuevos; no se inventan recomendaciones que el motor no genera; no hay notificaciones del sistema; no hay series históricas por categoría).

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

- **P4** (dona de activos por tipo en «Mis cuentas»), **P3** y **P5**: después, según lo decidido.
- **Unificación de componentes:** los componentes nuevos usan el sistema de diseño (`diseno/`); la migración completa de las pantallas que aún usan `components/ui.tsx` queda para las siguientes tandas.
- **Segunda pasada de capturas** (Mi acceso de la comercial y el acceso nativo de `prueba`): para cuando se toquen esas pantallas.
- **Fuera de alcance:** recomendaciones nuevas (el motor es la única fuente), notificaciones y series históricas por categoría.
- El «Siguiente paso: Analiza {mes}» no consulta el derecho de compra: en la comercial, quien no tenga derecho verá la pantalla de acceso normal al intentar crear el análisis (lo que ya ocurría).

---

## 7. Segunda tanda (2026-11-20): P4, dona de activos por tipo en «Mis cuentas»

Reemplaza las barras de «Lo que tienes» por una dona de los **activos registrados, agrupados por tipo**. Mismas reglas de diseño y de cuadre que la dona de salidas; el mismo componente (`DonaDePorciones`) sirve a las dos.

| Regla | Cómo queda |
|---|---|
| Fuente | La **lista de activos** (`GET /activos`), no los saldos declarados. El importe de cada tipo es la suma exacta, en centavos enteros, de sus activos. |
| Porciones | Dinero, Inversiones, Inmuebles, Vehículos y Otros bienes, de mayor a menor, con importe y porcentaje escritos (suman 100; «<1 %» si es menos del uno por ciento). Máximo 5 con nombre más «Otras» al final (con los cinco tipos de hoy «Otras» nunca hace falta, pero la regla vale si aparece un tipo nuevo). |
| Cuadre | Si las porciones no suman exactamente `activosTotales` (lo que la capa de datos dice que tienes), **no se dibuja** y queda el panorama de siempre. Un valor negativo o ilegible tampoco se acepta. |
| Colores | Cada tipo tiene siempre el suyo (tokens `--c-activo-*`), de la misma paleta que las categorías de la dona de salidas (liquido = educación, inversión = vivienda, inmueble = servicios, vehículo = alimentación, otro = otros gastos), en claro y en oscuro, con 3:1 contra la superficie y distintos entre sí. |
| Interacción y accesibilidad | Tocar una fila o la porción dibujada la resalta y muestra «{Tipo}: {importe}, {n} % de lo que tienes.»; volver a tocar la suelta; alternativa en texto con todas las cifras; sin animaciones; objetivos de 44 px. |
| Con Inversiones apagado en el perfil | Se queda el panorama de siempre (barras, que ocultan esa fila) y **no se pide** la lista de activos de más: no se muestra un tipo que la persona apagó. |
| «Lo que debes» | Conserva sus barras (la dona de deudas, P5, queda para después). |
| Reserva de emergencia | La nota «Dentro del dinero hay … marcados como reserva de emergencia» se conserva. |

Detalle técnico y cambios de contrato:

- **El total del centro se achica según su largo** (`tam-0` a `tam-3`) y nunca se parte en dos renglones: la revisión visual encontró que «1,611,000.00» se partía en «1,611,000.0 / 0». Ahora un total de `100,001,611,999.99` cabe en un renglón dentro del hueco. Esto también aplica a la dona de salidas (el hueco ahora deja un 16 % de margen en lugar del 28 %).
- **El panorama ya no es solo «lo que entrega la posición»:** la dona agrupa los activos por tipo (suma por tipo). Es presentación de la lista que ya existía; la cifra total sigue siendo la de la capa de datos y la dona solo se dibuja si coincide con ella.
- **Se retiran de «Lo que tienes»** las filas de barras «Todo lo que tienes», «Dinero» e «Inversiones» (su cifra pasa al centro de la dona y a cada renglón de la leyenda). Los guiones e2e que las leían (`movimientos-cuentas-c5`) se actualizaron a propósito.
- **Alternativa con datos incompletos:** si la lista de activos no se puede leer, o no cuadra, el panorama muestra las barras de siempre.

### Pruebas de la segunda tanda

- **Vitest:** 689 pruebas (654 antes, +35): reparto por tipo, suma exacta en centavos, orden, porcentajes, «Otras», cuadre, negativos, módulo apagado, colores coherentes con la dona de salidas, contraste de los cinco colores en claro y en oscuro, total del centro, detalle por dona.
- **e2e:** guion nuevo `alcance-e-p4` con 9 pasos (dona sin barras de activos, leyenda ordenada y que suma 100, interacción táctil, colores y tema, actualización al guardar, total enorme, 320/360/412 px y 44 px, lectura libre). `modulos-prueba` ganó una aserción (con Inversiones apagado: barras, sin dona y sin pedir la lista de activos).
- **JVM:** sin cambios de Kotlin (101 / 276 / 429 / 426, 0 fallos). **Verificador de APK:** 0 fallos.
- **Mutaciones:** 14 sobre el frontend, todas detectadas por Vitest (dos sobrevivieron al principio, un valor negativo que cuadra por casualidad y el «de qué» del detalle, y se reforzaron las pruebas). 5 más sobre la interfaz real: 3 las detecta `alcance-e-p4`/`modulos-prueba` (Mis cuentas sin dona, tocar la porción sin efecto, pedir la lista de activos con Inversiones apagado); las otras 2 (el total que vuelve a partirse y la dona con Inversiones apagado) son equivalentes en la pantalla real —con el tamaño achicado el número cabe igual, y una segunda guarda ya evita la dona— y las detecta Vitest. Dos variantes no compilaban por tipos y se reescribieron.
