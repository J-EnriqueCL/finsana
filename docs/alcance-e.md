# Alcance E: pulido de interfaz, experiencia y visualización (primera tanda)

Primera tanda del alcance E (2026-11-19). Solo capa visual, de interacción y de visualización: no toca la lógica de datos, el motor, el derecho de compra ni el backend, y no cambia ni una línea de Kotlin. El alcance D sigue pospuesto. Las reglas que no cambian siguen vigentes (los datos financieros nunca salen del teléfono; la exportación y la lectura son libres sin derecho, sin red y sin Google; el derecho solo gobierna crear análisis nuevos; no se inventan recomendaciones que el motor no genera; no hay notificaciones del sistema; no hay series históricas por categoría).

Antecedentes: la auditoría y la revisión visual previa (capturas en el emulador) están en las entregas del 2026-11-19; este documento registra lo implementado.

## 1. Qué incluye

| Bloque | Qué hace | Dónde |
|---|---|---|
| (a) Dona «¿A dónde fue tu dinero este mes?» | Reparte las **salidas** del mes (gastos por categoría y **pagos de deuda como porción aparte**). Máximo 5 porciones con nombre más «Otras» (siempre al final), de mayor a menor, con importe y porcentaje escritos, interacción táctil (tocar una fila o la porción dibujada la resalta y muestra su detalle; «Otras» dice qué incluye) y alternativa en texto con todas las cifras. Los ingresos nunca entran. | `diseno/pastel.ts`, `components/DonaDeSalidas.tsx`, Inicio |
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
