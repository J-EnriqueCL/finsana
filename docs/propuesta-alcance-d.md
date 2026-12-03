# Alcance D: propuesta para decidir (sugerir la categoría de un movimiento)

> **Documento histórico; las decisiones actuales están en `docs/propuesta-umbral-d2.md` y `docs/MAESTRO.md`.**
> La propuesta se aprobó el 2026-12-03 como se recomendaba y su parte básica está implementada. Ya **no aplican**: la condición de 300
> movimientos y 20 por categoría (P6 y la compuerta de D2 en §3) ni la muestra de 200 de P4 (ahora 500, como referencia futura).
> **D2 y D3 están pospuestos** y D2 no tiene cifras de activación aprobadas. El texto de abajo se conserva sin cambios.

**Estado al escribirla: propuesta. No implementaba nada.** `bitacora-alcances.md` §8.7 pide autorización expresa y un documento de
alcance propio antes de iniciar D; este fue el borrador.

## 1. Lo que ya está decidido y lo que condiciona

| Hecho | Fuente |
|---|---|
| Caso candidato: sugerir la categoría de un movimiento a partir de su descripción, con un modelo pequeño local | `personalizacion.md` §13 |
| Primero una línea base de reglas por palabras clave; medir cuántas sugerencias se aceptan sin corregir; adoptar el modelo solo si la supera por un margen fijado de antemano, con costo aceptable de tamaño y batería; medir antes el volumen de movimientos | `personalizacion.md` §13 |
| Solo si una línea base lo justifica. Hoy no existe ninguna red neuronal y no se afirma ninguna | `personalizacion.md` §3; `bitacora-alcances.md` §1 |
| Los datos financieros nunca salen del teléfono | `bitacora-alcances.md` §6 |
| La «descripción» es el campo **Concepto**, opcional, de hasta 200 caracteres, y en el formulario va **después** de la categoría | `Movimiento.kt`; `FormularioMovimiento.tsx` |
| Catálogo fijo: 8 categorías de gasto y 3 de ingreso. Un pago de deuda no lleva categoría | `Movimiento.kt` |
| Seis categorías de gasto son «esenciales» y entran en el gasto de referencia de emergencia: **una categoría mal puesta puede cambiar un análisis** | `Movimiento.kt`; `CLAUDE.md` |
| Guardar algo nuevo en la base exige una migración (SQLite; y PostgreSQL V8 si también va en la web) y registrar la tabla en el formato de respaldo | `ESTADO.md` §19, bloque 5; `CLAUDE.md` |

## 2. Puntos a decidir

En cada punto hay dos opciones. Las cifras son propuestas mías, no medidas ni tomadas de la documentación.

### P1. Palabras clave de la línea base

| | Opción A: lista fija en el código | Opción B: aprender del historial propio |
|---|---|---|
| Cómo | Una lista revisable por categoría (borrador abajo) | Cada palabra apunta a la categoría con la que la persona la usó más veces |
| A favor | Funciona desde el primer día; se revisa y se prueba | Se adapta al vocabulario de cada persona; sin lista que mantener |
| En contra | No conoce comercios ni expresiones propias | No sugiere nada hasta que haya historial; hereda sus errores |

**Recomendación: A.** Es la línea base que pide §13 y se puede evaluar antes de tener datos reales.

Reglas comunes propuestas: comparar sin mayúsculas ni acentos y por palabras completas; si coinciden dos categorías, **no sugerir**;
nunca sugerir «Otros gastos» ni «Otros ingresos»; no sugerir en pagos de deuda; sugerir solo categorías del tipo elegido.

Borrador de la lista (para aprobar, quitar o añadir):

| Categoría | Palabras |
|---|---|
| Vivienda | renta, alquiler, hipoteca, predial, condominio |
| Alimentación | super, supermercado, despensa, mercado, tortillas, comida, restaurante, café |
| Transporte | gasolina, camión, metro, taxi, estacionamiento, peaje, refacciones |
| Servicios | luz, agua, gas, internet, teléfono, celular, recarga |
| Salud | farmacia, medicina, doctor, dentista, consulta, hospital, seguro médico |
| Educación | colegiatura, inscripción, curso, libros, útiles, universidad |
| Entretenimiento | cine, concierto, streaming, juego, boletos, salida |
| Salario | nómina, sueldo, quincena, aguinaldo |
| Negocio | venta, cliente, factura, honorarios, comisión |

Dudas del propio borrador: «gas» puede ser gas doméstico o gasolina; «seguro médico» son dos palabras; «mercado» puede ser un nombre.

### P2. Cómo se muestra la sugerencia

| | Opción A: botón bajo «Concepto» | Opción B: categoría preseleccionada |
|---|---|---|
| Cómo | Aparece «Sugerido: Alimentación · Usar». La categoría no cambia si no se toca | Si la categoría está vacía, se rellena sola y se marca «Sugerido» |
| A favor | Nada cambia sin un toque; aceptar es explícito y medible | Menos toques |
| En contra | Como el concepto va después de la categoría, llega cuando quizá ya se eligió | Un error puede guardarse sin que se note y afectar al gasto esencial |

**Recomendación: A.** Nunca cambia un dato financiero sin acción de la persona. Sin mover los campos del formulario; moverlos sería
otra decisión.

### P3. Cómo se mide la aceptación

Definición común propuesta: **aceptada sin corregir** = se mostró una sugerencia y el movimiento se guardó con esa categoría.
La cifra que se compara es **aceptadas ÷ movimientos nuevos con concepto**, para que no gane quien sugiere poco.

| | Opción A: contadores en el teléfono | Opción B: conjunto de ejemplos, sin registrar uso |
|---|---|---|
| Cómo | Solo números (mostradas, aceptadas, movimientos con concepto), sin texto, visibles en «Mi perfil»; usted los comunica si quiere | Un archivo de conceptos ficticios etiquetados en el repositorio; se mide el acierto en pruebas |
| A favor | Mide lo que §13 pide: lo que acepta la persona | Sin migración ni cambios en la base |
| En contra | Requiere migración y ajustar el respaldo | No mide aceptación real; los ejemplos pueden favorecer a quien los escribe |

**Recomendación: B para construir la línea base y A antes de decidir sobre el modelo.** Si solo puede ser una: A.

### P4. Margen para adoptar el modelo (se fija antes de medir)

| | Opción A: diferencia absoluta | Opción B: reducción de fallos |
|---|---|---|
| Criterio | El modelo supera a la línea base en **10 puntos porcentuales** o más | El modelo reduce en **25 %** o más los movimientos sin aceptar |
| Muestra mínima | 200 sugerencias medidas con cada uno | 200 sugerencias medidas con cada uno |
| En contra | Exigente si la línea base es baja | Si la línea base es muy alta, una mejora mínima bastaría |

**Recomendación: A**, y además exigir que el modelo no acierte menos que la línea base en ninguna categoría esencial.

### P5. Límites de tamaño y batería

Referencia medida: el APK personal `release` pesaba 1,500,542 bytes (`asistente-chat-etapa4.md` §13).

| | Opción A: muy pequeño | Opción B: con más margen |
|---|---|---|
| Tamaño añadido al APK | hasta **200 KB** | hasta **1 MB** |
| Tiempo por sugerencia en el teléfono de pruebas | hasta **20 ms** | hasta **50 ms** |
| Dependencias | Ninguna nueva; código propio | Se admite una librería de inferencia, con aprobación aparte |

Común: sin permisos nuevos, sin red, sin trabajo en segundo plano. La batería no se mide directamente: se usa el tiempo por
sugerencia como aproximación, y eso es un límite declarado.

**Recomendación: A.**

### P6. Volumen de movimientos (se mide antes de pensar en un modelo)

Umbral común propuesto: al menos **300 movimientos con concepto y categoría** en tres meses, y **20 por categoría** en las que se
quiera sugerir.

| | Opción A: contar desde un respaldo | Opción B: contador dentro de la app |
|---|---|---|
| Cómo | Un guion local lee un respaldo exportado por usted y solo imprime cuentas; lo ejecuta usted | Una pantalla muestra cuántos movimientos tienen concepto, por categoría |
| A favor | No cambia el producto | Siempre al día y sin exportar nada |
| En contra | Hay que repetirlo a mano; el respaldo no va cifrado y hay que cuidarlo | Cambia la interfaz de la app |

**Recomendación: A.** Si el volumen no llega, D se detiene en la línea base sin haber tocado la app.

### Dos puntos que su lista no incluía y que habrá que decidir

| Punto | Opción A | Opción B | Recomendación |
|---|---|---|---|
| P7. Con qué se entrena el modelo, si llega | En el teléfono, con el historial propio | Fuera, con ejemplos ficticios del repositorio, y se empaqueta fijo | **B** para empezar: más simple y reproducible; no usa datos de nadie |
| P8. En qué app aparece | Solo en `prueba`, tras una capacidad | En todas las variantes | **A**: la app personal no cambia de comportamiento sin una decisión aparte |

## 3. Orden propuesto, con compuertas

| Fase | Contenido | Se sigue solo si |
|---|---|---|
| D0 | Medir el volumen (P6) | Usted aprueba esta propuesta |
| D1 | Línea base por palabras clave (P1), sugerencia (P2) y su medición (P3) | Sus pruebas pasan y usted aprueba los textos |
| D2 | Modelo local | El volumen alcanza el umbral |
| D3 | Adoptar el modelo | Cumple el margen (P4) y los límites (P5). Si no, queda la línea base |

Fuera de D: cambiar el motor difuso, las categorías, las recomendaciones o el cálculo de indicadores.

## 4. Para aprobar

| Punto | Su elección (A / B / otra) |
|---|---|
| P1 Palabras clave (y la lista) | |
| P2 Presentación | |
| P3 Medición | |
| P4 Margen | |
| P5 Tamaño y batería | |
| P6 Volumen | |
| P7 Entrenamiento | |
| P8 Variante | |
