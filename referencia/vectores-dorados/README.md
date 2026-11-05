# Vectores dorados de FinSana

Datos de referencia para comprobar que otra implementación (TypeScript, Kotlin en Android u otra) reproduce
**exactamente** los cálculos del backend actual: motor difuso, puntajes y niveles, indicadores y gasto de
referencia. Los genera el backend real; no se escriben a mano.

- Generador: `backend/src/test/kotlin/com/finsana/referencia/ExportadorVectoresDoradosTest.kt` (prueba aislada).
- Reimplementación de comprobación: `backend/src/test/kotlin/com/finsana/referencia/MotorDifusoReferencia.kt`
  (solo pruebas; no la usa producción).
- Datos 100 % sintéticos: rejillas, casos construidos y pseudoaleatorios con semilla fija. **No hay datos personales.**
- Sin marcas de tiempo: dos ejecuciones con el mismo JDK producen los mismos bytes (ver `manifiesto.json`).
- No usa ninguna base de datos ni levanta Spring.

```powershell
# desde backend/ (sin la variable, la prueba se omite en la suite normal)
$env:FINSANA_EXPORTAR_VECTORES='1'
.\gradlew.bat --no-daemon test --tests com.finsana.referencia.ExportadorVectoresDoradosTest --rerun
# destino por defecto: referencia/vectores-dorados/v1  (otro: $env:FINSANA_VECTORES_DIR)
```

La versión `v1` corresponde a `VersionModelo` `formulas=1;referencia=1;fcl=1;niveles=1;recomendaciones=1` y al FCL con
SHA-256 `d45f840a1c5356d7efa2b70be0101201aab098476e666826ba26eeb39a58edad`. Si cambia cualquiera de los dos, se genera `v2`
en otra carpeta; `v1` no se edita.

## Archivos (`v1/`)

| Archivo | Contenido | Elementos |
|---|---|---|
| `manifiesto.json` | formato, versión, generador (commit de jFuzzyLogic, versión de Java), huella del FCL, `VersionModelo`, semilla y SHA-256 de cada archivo | — |
| `membresia.json` | pertenencia de cada término: entradas en **todos** los valores con 2 decimales del universo; salidas en las 1000 abscisas reales de la discretización (incluidas) | 56 609 valores |
| `motor-casos.json` | los 6 casos de `FuzzyEngineIntegrationTest` y casos de recorte | 12 |
| `motor-frontera.json` | producto cartesiano de vértices de cada término, ±0.01 y puntos medios (23 × 23 × 23) | 12 167 |
| `motor-aleatorio.json` | entradas pseudoaleatorias con 2 decimales, incluidas fuera de rango | 4 000 |
| `puntajes.json` | redondeo de puntajes y niveles en empates y vecinos (`nextDown`/`nextUp`) | 68 |
| `indicadores.json` | `IndicadorFinancieroService`: empates HALF_UP, negativos, divisor 0, importes extremos | 1 639 |
| `gasto-referencia.json` | `GastoReferenciaService` con repositorios simulados | 314 |
| `estudio.json` | **observaciones, no datos de referencia**: comparación con la reimplementación, variantes y fronteras de redondeo | — |

### Convenciones

- **Importes y valores decimales de dominio: cadenas** (`"12.50"`, `"-0.13"`), tal como los produce `BigDecimal.toPlainString()`.
  Se comparan por igualdad de cadena.
- **Valores del motor: números JSON** escritos con `Double.toString` de JDK 25, que es la representación decimal más corta
  que vuelve al mismo `double`. Cualquier lector que convierta con redondeo correcto (JavaScript `JSON.parse`,
  `Double.parseDouble`) obtiene el mismo valor binario. Se comparan **bit a bit**.
- Cada caso del motor:
  ```json
  {"e":["12.34","30.00","4.50"],          // entradas del dominio (indicadores a 2 decimales), sin recortar
   "ev":[12.34,30.0,4.5],                 // entradas evaluadas: double recortado al universo
   "salud":{"bruto":57.58…,"original":"57.586181","mostrado":"57.59","nivel":"MEDIA"},
   "riesgo":{…},
   "traza":[["riesgo",41,0.666…,"0.666667"], …]}  // reglas con grado > 0, por bloque y número; grado double y a 6 decimales
  ```

## Semántica exacta del cálculo (lo que un port debe reproducir)

### Indicadores (`IndicadorFinancieroService`, `GastoReferenciaService`)

| Paso | Regla |
|---|---|
| Importes de entrada | `BigDecimal` con ≤ 2 decimales, 0 ≤ importe ≤ 999 999 999 999.99 (≤ 12 enteros) |
| Tasa de excedente, carga de deuda, deuda/activos | `numerador × 100 / divisor`, **escala 2, HALF_UP** (empate se aleja de cero: `-0.125 → -0.13`) |
| Cobertura de emergencia | `reserva / (gasto esencial + cuotas previstas)`, escala 2, HALF_UP |
| Promedio de gasto esencial | `suma de los 3 meses / 3`, escala 2, HALF_UP (dividir entre 3 nunca produce un empate) |
| Divisor 0 | `NoCalculable` con motivo; nunca 0 |
| Cero negativo | No existe: `-0.001 → "0.00"` |
| Magnitud | Los resultados pueden tener 17 cifras (`-19999999999999700.00`): **no caben** en un entero seguro de JavaScript (2^53) ni se pueden calcular con `number` |

### Motor difuso (jFuzzyLogic `1f421d1b17`, leído de su código fuente y comprobado en bytecode)

1. **Entrada**: cada indicador (escala 2) se convierte a `double` (`BigDecimal.toDouble`, redondeo correcto) y se
   **recorta** a su universo con `coerceIn`: tasa `[0, 50]`, carga `[0, 100]`, cobertura `[0, 12]`. jFuzzyLogic no recorta.
2. **Pertenencia** (lineal por tramos, puntos `(x_k, y_k)`):
   `v ≤ x_0 → y_0`; `v > x_n → y_n`; si no, el primer `i` con `v ≤ x_i` da
   `y_{i-1} + (y_i − y_{i-1}) × ((v − x_{i-1}) / (x_i − x_{i-1}))`, **con ese orden de operaciones**.
3. **Regla**: grado = `min` de las tres pertenencias (`AND : MIN`), × peso 1.0. `min` y `max` son exactos: el orden de
   evaluación de reglas y antecedentes no cambia el resultado.
4. **Implicación y acumulación** (`ACT : MIN`, `ACCU : MAX`): para cada salida hay un arreglo de **1000** valores
   (`DefuzzifierContinuous.DEFAULT_NUMBER_OF_POINTS`, `sipush 1000` en el bytecode), inicializado en 0. Para cada regla y cada
   índice `i`: `v[i] = max(v[i], min(grado, μ_consecuente(x_i)))`. Se recorre aunque el grado sea 0.
5. **Abscisas**: universo de la salida por `RANGE` = `[0, 100]`; `paso = (100 − 0) / 1000 = 0.1`;
   `x_0 = 0`, `x_{i+1} = x_i + paso` **acumulado en `double`** (no `0 + i × paso`). Se muestrean 1000 puntos: el extremo 100
   **no** se incluye. Las abscisas exactas están en `membresia.json`.
6. **COG**: `suma = Σ v[i]`, `ponderada = Σ x_i × v[i]`, sumadas en orden de índice; resultado `ponderada / suma`. Si
   `suma ≤ 0` jFuzzyLogic devuelve `NaN` y la variable conserva `DEFAULT := 0`; el adaptador lo trata como **fallo técnico**
   (bloque sin activación), nunca como resultado.
7. **Traza**: reglas con grado > 0, ordenadas por bloque (`riesgo` < `salud`) y número. La API las muestra con
   `BigDecimal.valueOf(grado).setScale(6, HALF_UP)`.

### Puntajes y niveles (`ParametrosModelo`, `Niveles`)

- `original = BigDecimal.valueOf(bruto).setScale(6, HALF_UP)` y `mostrado = BigDecimal.valueOf(bruto).setScale(2, HALF_UP)`.
  `BigDecimal.valueOf` parte de `Double.toString(bruto)`, no del valor binario exacto.
- Nivel sobre el **mostrado**: salud `CRITICA < 20 ≤ BAJA < 40 ≤ MEDIA < 60 ≤ BUENA < 80 ≤ EXCELENTE`; riesgo
  `BAJO < 35 ≤ MEDIO < 65 ≤ ALTO`.

## Criterio de equivalencia propuesto (v1)

Basado en `estudio.json` (ver `docs/ESTADO.md`, etapa 1 offline):

| Valor | Criterio | Motivo observado |
|---|---|---|
| Importes, indicadores, promedio, gasto de referencia | igualdad exacta de cadena | aritmética decimal; no hay tolerancia posible |
| `bruto` de salud y riesgo, grado de cada regla | **igualdad de bits** (0 ulp) | una reimplementación que sigue la receta logró 0 diferencias en 516 028 casos; a 6 decimales hay salidas a 2.6e-14 de una frontera HALF_UP |
| `original` (6 dec), `mostrado` (2 dec), nivel, conjunto de reglas activas | igualdad exacta | es lo que guarda la fotografía del análisis |

Una diferencia de bits no se "acepta con tolerancia": se diagnostica. Las variantes medidas sobre 16 167 casos lo muestran:
calcular `x = i × paso` cambia los bits del 97.4 % (salud) y el 99.6 % (riesgo) de los casos, con diferencias de hasta 9.5e-13;
muestrear 1001 puntos cambia el puntaje mostrado en 824 (salud) y 3 608 (riesgo) casos; y la integral continua difiere hasta
0.035 (500 casos).
