# Alcance D: umbral de producto para D2 y D3

**Estado: decidido el 2026-12-03 (§6). D2 y D3 pospuestos; no se implementa nada.** Complementa `propuesta-alcance-d.md` y, donde
difieran, manda este documento. La app es para todo público y cada persona tiene un historial distinto, así que la decisión de
construir un modelo no puede depender del volumen de un solo usuario.

## 1. Medición con respaldos ficticios

Generados con `android/herramientas/generar-respaldos-ficticios.mjs` y contados con `contar-conceptos.mjs`. **El reparto por
categoría es inventado**: estas cifras comprueban el guion y muestran el efecto del volumen, no describen a ninguna persona.
Movimientos con concepto en tres meses:

| Categoría | Reparto supuesto | bajo | medio | alto |
|---|---|---|---|---|
| Alimentación | 35 % | 35 | 140 | 525 |
| Transporte | 20 % | 20 | 80 | 300 |
| Servicios | 10 % | 10 | 40 | 150 |
| Entretenimiento | 10 % | 10 | 40 | 150 |
| Salud | 5 % | 5 | 20 | 75 |
| Salario | 4 % | 4 | 16 | 60 |
| Vivienda | 3 % | 3 | 12 | 45 |
| Educación | 3 % | 3 | 12 | 45 |
| Negocio | 1 % | 1 | 4 | 15 |
| Otros (nunca se sugiere) | 9 % | 9 | 36 | 135 |
| **Total** | 100 % | **100** | **400** | **1,500** |

**Lectura:** el volumen de **una** persona no sirve como umbral de producto: las categorías poco frecuentes crecen muy despacio
aunque el total sea alto. Además, con P7 B el modelo se entrena fuera con ejemplos ficticios: **no necesita el historial de nadie**.
Lo que falta saber antes de construirlo es si la línea base deja margen y si habrá muestra para compararlos.

## 2. Qué puede medir hoy el producto

- Los datos no salen del teléfono. Lo único disponible son los contadores de «Mi perfil» (movimientos nuevos con concepto,
  sugerencias mostradas y aceptadas), **que cada persona comunica si quiere** (P3 A).
- Esos contadores solo existen en la variante `prueba` (P8 A). Reunirlos exige que varias personas usen esa variante, con su acceso
  al proyecto de pruebas. Repartirla es un paso aparte que no está autorizado.
- No separan por categoría ni por fecha, y lo reportado no se puede verificar.

## 3. D2 (construir el modelo): pospuesta

**Decisión U1: C, no construir D2 por ahora.** Queda la línea base. Se vuelve a considerar cuando exista **una vía viable para
recoger datos de varias personas de prueba**. No hay cifras de activación aprobadas para D2: habrá que fijarlas entonces.

Opciones que se presentaron y **no se adoptaron** (cifras propuestas por Claude, no medidas), como antecedente:

| Opción | Se habría activado si |
|---|---|
| A: personas de prueba | Sumando lo reportado: 5 o más personas, 1,000 o más movimientos nuevos con concepto, ninguna con más del 40 %, y aceptadas ÷ con concepto por debajo del 60 % |
| B: ejemplos independientes | Con 500 o más conceptos ficticios etiquetados por alguien que no escribió la lista, la línea base acertara menos del 60 % |

Referencia, no válida como medición: sobre los 68 ejemplos ficticios del repositorio la línea base acierta 47 (69 %). Los escribió
quien escribió la lista.

## 4. D3 (adoptar el modelo): criterio de referencia para el futuro

**Decisión U2: muestra mínima de 500 por método.** Sustituye a las 200 de P4 A. No se implementa hoy.

- Se mantienen el resto de P4 A (superar a la línea base en 10 puntos o más, sin acertar menos en ninguna categoría esencial) y P5 A
  (hasta 200 KB y 20 ms, sin permisos ni red).
- Incertidumbre de la diferencia (95 %, proporciones cercanas al 50 %, dos muestras independientes de tamaño `n`,
  `1.96 × √(0.5 / n)`): ± 6.2 puntos con 500; ± 9.8 con 200.
- Cómo repartir las dos sugerencias entre las personas se definiría al diseñar D2.

## 5. Condición retirada

**Decisión U3: se retira la condición de 300 movimientos con concepto y 20 por categoría** (P6 de `propuesta-alcance-d.md`) como
compuerta de D2. `contar-conceptos.mjs` queda como diagnóstico de un respaldo. El guion **todavía imprime esos umbrales** y su frase
sobre D2: en esta decisión solo se documentó, no se cambió código.

## 6. Decisiones

Dadas en sesión por quien es titular del repositorio (2026-12-03).

| Punto | Elección |
|---|---|
| U1. D2 | **C:** no construirla por ahora, hasta que haya una vía viable para recoger datos de varias personas de prueba |
| U2. Muestra de D3 | **500 por método**, como referencia futura |
| U3. Retirar la condición de 300 y 20 por categoría | **Sí** |
| U4. Preparar cómo repartir `prueba` | **No aplica**, al elegir C |
