# Alcance D: umbral de producto para D2 y D3

**Estado: propuesta pendiente de aprobación (2026-12-03). No implementa nada.** Complementa `propuesta-alcance-d.md`; hasta que se
apruebe, D2 y D3 siguen sin empezar. La app es para todo público y cada persona tiene un historial distinto, así que la decisión de
construir un modelo no puede depender del volumen de un solo usuario.

## 1. Medición con respaldos ficticios

Generados con `android/herramientas/generar-respaldos-ficticios.mjs` y contados con `contar-conceptos.mjs`. **El reparto por
categoría es inventado**: estas cifras comprueban el guion y muestran el efecto del volumen, no describen a ninguna persona.

| Respaldo | Con concepto en 3 meses | Total ≥ 300 | Categorías sugeribles con ≥ 20 (de 9) |
|---|---|---|---|
| bajo | 100 | No | 2: alimentación, transporte |
| medio | 400 | Sí | 5: las anteriores, servicios, salud, entretenimiento |
| alto | 1,500 | Sí | 8: todas menos negocio (15) |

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

**Lectura:** la condición de P6 (300 en total y 20 por categoría) mide a **una** persona. Las categorías poco frecuentes tardan mucho
en llegar a 20 aunque el total sea alto, así que como umbral de producto no sirve. Además, con P7 B el modelo se entrena fuera con
ejemplos ficticios: **no necesita el historial de nadie**. Lo que falta saber antes de construirlo es si la línea base deja margen y
si habrá muestra para compararlos.

## 2. Qué puede medir hoy el producto

- Los datos no salen del teléfono. Lo único disponible son los contadores de «Mi perfil» (movimientos nuevos con concepto,
  sugerencias mostradas y aceptadas), **que cada persona comunica si quiere** (P3 A).
- Esos contadores solo existen en la variante `prueba` (P8 A). Reunirlos exige que varias personas usen esa variante, con su acceso
  al proyecto de pruebas. Repartirla es un paso aparte que esta propuesta no autoriza.
- No separan por categoría ni por fecha, y lo reportado no se puede verificar.

## 3. Umbral para D2 (construir el modelo): opciones cerradas

Las cifras son propuestas de Claude; no están medidas ni tomadas de la documentación.

| | **A: personas de prueba (recomendada)** | B: ejemplos independientes | C: no hacer D2 por ahora |
|---|---|---|---|
| Se activa si | Sumando lo reportado: **5 o más personas**, **1,000 o más** movimientos nuevos con concepto, ninguna aporta más del **40 %**, y **aceptadas ÷ con concepto por debajo del 60 %** | Con **500 o más** conceptos ficticios etiquetados por alguien que no escribió la lista, la línea base acierta menos del **60 %** de ellos | Queda la línea base; se revisa cuando la app tenga distribución |
| A favor | Mide lo que la gente acepta; no depende de una sola persona | No necesita usuarios ni repartir `prueba` | Sin costo ni riesgo; la sugerencia ya funciona |
| En contra | Requiere repartir `prueba`; lento; datos reportados a mano | No mide aceptación; la elección de ejemplos decide el resultado | No se sabrá si un modelo habría ayudado |

**Por qué esas cifras en A:** 1,000 movimientos alcanzan para repartir 500 a cada método en D3; el tope del 40 % evita que una sola
persona decida; con la línea base por debajo del 60 % queda holgura frente a los 10 puntos que exige P4. Como orden de magnitud, si
cada persona registrara unos 100 movimientos con concepto cada tres meses (el volumen «bajo», supuesto), cinco personas tardarían
unos seis meses.

Referencia, no válida como medición: sobre los 68 ejemplos ficticios del repositorio la línea base acierta 47 (69 %). Los escribió
quien escribió la lista.

**Recomendación: A.** Si repartir `prueba` no es viable, **C** antes que B.

## 4. Criterio para D3 (adoptar el modelo)

Se mantienen P4 A (superar a la línea base en 10 puntos o más, sin acertar menos en ninguna categoría esencial) y P5 A (hasta 200 KB
y 20 ms, sin permisos ni red). Queda una decisión: la muestra mínima.

| | S1: 200 por método (la aprobada en P4) | **S2: 500 por método (recomendada)** |
|---|---|---|
| Incertidumbre de la diferencia (95 %, proporciones cercanas al 50 %) | ± 9.8 puntos | ± 6.2 puntos |
| En contra | Una diferencia de 10 puntos apenas se distingue del azar | Hace falta más tiempo |

Cálculo: `1.96 × √(0.5 / n)`, para dos muestras independientes de tamaño `n`. Cómo repartir las dos sugerencias entre las personas se
definiría al diseñar D2.

## 5. Cambios sobre lo ya aprobado, si se acepta

- **P6** (300 y 20 por categoría) deja de ser la compuerta de D2. `contar-conceptos.mjs` queda como diagnóstico de un respaldo.
- Con S2, la muestra de **P4** pasa de 200 a 500.

## 6. Para aprobar

| Punto | Elección |
|---|---|
| U1. Umbral de D2: A / B / C / otro | |
| U2. Muestra de D3: S1 / S2 | |
| U3. Retirar P6 como compuerta: sí / no | |
| U4. Si A: autorizar que se prepare cómo repartir `prueba` (paso aparte): sí / no | |
