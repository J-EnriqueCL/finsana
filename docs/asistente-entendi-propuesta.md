# Asistente: «Entendí…», «Corregir» y fecha que falta

> **Estado (2026-12-05): fases 1 a 4 implementadas y vistas en el emulador, sin commit.** Falta que el titular apruebe los textos (los revisa en las
> capturas). El §6 («en 2027» y «en marzo» con botones) **no está implementado**: fase aparte por decisión del titular. Solo afecta a la app `prueba` y al
> núcleo; **no cambia la función de Supabase** (versión 5). Lo implementado y lo comprobado, en el §10; el resto del documento es el diseño original.

## 1. Cuándo aparece

| Respuesta | «Entendí…» | «Corregir» |
|---|---|---|
| Pregunta escrita: viabilidad, simulación o fecha, con resultado | Sí | Sí |
| La misma, con rechazo de fecha (pasada o a más de 24 meses) o sin saldos o meses cerrados | Sí | Sí |
| Falta la fecha | Versión «falta el mes» (§4) | Botones de mes |
| Fuera de lista, respuesta no entendida, errores, cuotas | No | No |
| Modo guiado y botones de mes | No: la persona eligió los datos | Sí, en el resultado |

«Corregir» solo se muestra en la **última** respuesta, como «Indicar el costo».

**Posición:** justo después de la advertencia de estimación (viabilidad) o de la primera línea (simulación y fecha). El veredicto y la advertencia,
ya aprobados, siguen arriba.

## 2. Textos exactos

Los corchetes son datos. El importe es el real del teléfono; el mes es el que se usó para calcular.

**Requisito aprobado para la fase 4 (2026-12-05): «Entendí» muestra siempre el importe y el mes.** Si uno no existe, se dice; nunca se omite.

| Caso | Línea «Entendí» |
|---|---|
| Viabilidad con costo | `Entendí: ver si cabe un gasto de [$5,000.00] en [febrero de 2027].` |
| Viabilidad sin costo | `Entendí: ver cuánto hay disponible para un gasto en [enero de 2027]. Importe: no lo indicaste.` |
| Simulación | `Entendí: simular un gasto de [$5,000.00] en [febrero de 2027].` |
| Fecha | `Entendí: saber qué mes es [dentro de 3 meses]: [marzo de 2027]. Importe: ninguno.` |
| Falta la fecha (§5) | `Entendí: ver si cabe un gasto de [$5,000.00]. Mes: falta.` |
| Rechazo de fecha | La línea de su herramienta, con el mes pedido aunque no se pueda calcular |

### Ayuda: cómo indicar dinero

**Requisito aprobado para la fase 4.** Texto (borrador):

> `Para indicar dinero, escribe «pesos» o $ (por ejemplo, «2027 pesos» o «$2027»); sin eso, un número como 2027 puede leerse como año.`

Dónde: en la explicación del chat vacío (`TEXTOS.intro`, siempre disponible), bajo la línea «Entendí» cuando la pregunta tenía un número leído como
año, y en la fila «Año sin mes» del §6. Un número como `5000` se sigue reconociendo como dinero sin «pesos» ni `$`.

### De dónde salió el mes (segunda línea, letra pequeña)

| Origen | Texto |
|---|---|
| Cantidad de meses | `Mes: escribiste «[dentro de 2 meses]»; contado desde [diciembre de 2026].` |
| Mes siguiente | `Mes: escribiste «[el mes que entra]».` |
| Mes actual | `Mes: escribiste «[este mes]».` |
| Mes y año | `Mes: escribiste «[marzo de 2027]».` |
| Elegido con un botón | `Mes: lo elegiste tú.` |

La cita es solo el fragmento de fecha que reconoce `ReconocedorDeFecha` (hoy responde sí o no; habría que devolver también el fragmento).

### Más de un importe

Si la pregunta tenía dos o más importes: `Tu pregunta tenía [2] importes; usé [$5,000.00].`
Si tenía uno y la propuesta no lo usó (viabilidad): `Escribiste un importe que no usé.` En ambos casos, «Corregir» permite cambiarlo.

## 3. Decisión recomendada: el mes lo calcula el teléfono

Mostrar el mes ayuda a notar un error; calcularlo en el código lo evita. Si el teléfono ya reconoce la frase, puede obtener el mes de ella y no del
`meses` del modelo:

- **Una sola fecha reconocida:** se usa la del teléfono.
- **El modelo propuso otra:** se usa la del teléfono y no se muestra nada especial (la línea de origen ya lo explica).
- **Dos fechas distintas en la pregunta:** no se calcula; se pide elegir con los botones del §4.

Cubre «dentro de 3 meses» leído como 2. Requiere aprobación aparte; sin ella, «Entendí» muestra el mes del modelo y la cita **no debe** presentarse
como su origen comprobado (se omitiría la segunda línea en las cantidades de meses).

## 4. «Corregir» y qué rellena

Abre la hoja del modo guiado ya rellenada. **Nada se calcula hasta pulsar «Consultar»**. Usa el modo guiado: sin red y sin gastar consultas.

| Campo | Valor |
|---|---|
| ¿Qué quieres hacer? | La herramienta entendida |
| Importe | El real, como cifra plana (`5000`, sin `$` ni comas). Vacío si no había |
| ¿Para cuándo? | «Un mes concreto», con el mes y año ya calculados (no «dentro de N meses», que cambia al pasar el mes) |
| Rechazo de fecha | Igual, para que se vea qué corregir |

El resultado se añade como mensaje nuevo; el anterior se conserva.

**Cambio de contrato en el teléfono:** la respuesta a la pantalla necesita un campo nuevo, `entendido` (herramienta, importe, año, mes, origen y
fragmento). No sale del dispositivo y vive en memoria, como el texto de la respuesta, que ya muestra el importe. No se guarda en el navegador.

## 5. Falta la fecha, sin perder otra consulta

Cuando se detecta, la consulta con el modelo **ya se gastó** y ya se sabe la herramienta y el importe. Se pueden reutilizar:

> `¿Para qué mes es?`
> `Entendí: ver si cabe un gasto de [$5,000.00]. Mes: falta. Elígelo; no gasta otra consulta.`
> `[Este mes · diciembre de 2026]`
> `[El mes que entra · enero de 2027]`
> `[En 2 meses · febrero de 2027]`
> `[Otro mes…]`

- Los tres primeros **calculan al tocarlos**, por la ruta del modo guiado (sin red). En la conversación aparece lo elegido y su resultado.
- «Otro mes…» abre el modo guiado con herramienta e importe puestos y el mes vacío.
- Sustituye al texto provisional actual, que obliga a reescribir.
- Para simulación: `Entendí: simular un gasto de [$5,000.00]. Mes: falta. Elígelo; no gasta otra consulta.`
- Sin costo: `Entendí: ver cuánto hay disponible para un gasto. Importe: no lo indicaste. Mes: falta. Elígelo; no gasta otra consulta.`

**La primera consulta no se puede ahorrar** sin adivinar la herramienta antes de llamar al modelo; no lo recomiendo.

Diferencia con las sugerencias actuales: aquellas solo abren el formulario. Aquí un toque calcula porque la persona ya envió la pregunta y solo falta
ese dato, y nada sale del teléfono.

## 6. «en 2027» y «en marzo»

Hoy el proxy responde `fuera_de_lista`. El teléfono puede explicar el motivo cuando la pregunta trae una fecha incompleta. Como entonces **no se sabe
la herramienta** (también pasaría con «¿cómo está el clima en marzo?»), el texto es condicional y los botones **abren** el formulario, no calculan.

| Caso | Texto | Botones |
|---|---|---|
| Mes sin año | `Escribiste «[marzo]» sin año.` `Si preguntabas por un gasto, elige el mes. Solo puedo ver si cabe, simularlo o decir qué mes es.` | `[Marzo de 2027]` `[Marzo de 2028]` (solo los que caben en 24 meses) |
| Año sin mes | `Escribiste «[2027]» sin mes.` (misma segunda línea) | `[Elegir un mes de 2027]` |
| Año fuera del horizonte | `Solo puedo revisar hasta [diciembre de 2028].` | `[Usar el modo guiado]` |
| Año pasado (hoy se enmascara como importe: no llega a este caso sin ampliar el extractor) | `Ese año ya pasó. Solo puedo revisar de este mes en adelante.` | `[Usar el modo guiado]` |

El formulario se abre en «¿Cabe un gasto?» y, **solo si había exactamente un importe**, lo rellena. Estas consultas sí gastaron cuota.
«en el 2027» y «para 2027» se enmascaraban como importe y los botones habrían reutilizado un importe falso. **Requisito previo, ya corregido en el
extractor (2026-12-05, sin commit):** ahora llegan como año sin mes y caen en la fila «Año sin mes».

## 7. Letra 1.0 y 1.5

Diseño previsto, por comprobar.

```
Letra 1.0                                  Letra 1.5
┌──────────────────────────────────┐       ┌──────────────────────────────────┐
│ Con tus datos, este gasto        │       │ Con tus datos, este              │
│ cabría: $5,000.00 en febrero     │       │ gasto cabría: $5,000.00          │
│ de 2027, sin tocar tu reserva.   │       │ en febrero de 2027, sin          │
│ Es una estimación con tu         │       │ tocar tu reserva.                │
│ historial: no es un análisis…    │       │ Es una estimación con tu         │
│ ┌──────────────────────────────┐ │       │ historial: no es un…             │
│ │ Entendí: ver si cabe un      │ │       │ ┌──────────────────────────────┐ │
│ │ gasto de $5,000.00 en        │ │       │ │ Entendí: ver si cabe         │ │
│ │ febrero de 2027.             │ │       │ │ un gasto de $5,000.00        │ │
│ │ Mes: escribiste «dentro de   │ │       │ │ en febrero de 2027.          │ │
│ │ 2 meses»…        [Corregir]  │ │       │ │ Mes: escribiste…             │ │
│ └──────────────────────────────┘ │       │ │ [        Corregir        ]   │ │
│ Disponible estimado hasta…       │       │ └──────────────────────────────┘ │
└──────────────────────────────────┘       └──────────────────────────────────┘
```

- Botones de mes: uno por fila y a todo lo ancho en las dos letras; alto mínimo de 48 px; el texto puede ocupar dos líneas.
- A 1.5, «Corregir» pasa a su propia fila. El bloque nunca va plegado.
- La respuesta sigue mostrándose desde su primera línea. Criterio a 1.0 y 1.5, sin desplazar: se leen enteros el titular y la advertencia; en
  «Falta la fecha», la pregunta y al menos el primer botón.
- Cada botón tiene un nombre completo para TalkBack (p. ej. «Este mes, diciembre de 2026»).

## 8. Orden de implementación y pruebas

1. Extractor: «en el 2027» y «para 2027» (JUnit).
2. Fragmento y mes calculado en `ReconocedorDeFecha` (JUnit, reloj fijo, cambio de año). Solo si se aprueba el §3.
3. Campo `entendido` y plantillas (JUnit; orquestador con propuestas simuladas, incluidos los 19 casos).
4. Pantalla: bloque, «Corregir», botones de mes y fecha incompleta (Vitest).
5. Emulador con proxy simulado, letra 1.0 y 1.5.

## 9. Decisiones para el titular

1. ¿Textos de los §2, §5 y §6?
2. ¿El mes lo calcula el teléfono (§3)? Recomendado: sí.
3. ¿Los botones de mes calculan con un toque (§5)? Recomendado: sí.
4. ¿«Entendí» también en las preguntas de fecha, donde repite en parte la respuesta? Recomendado: sí, por coherencia.

Decididas el 2026-12-05: 2, 3 y 4, sí. Textos: el titular los revisa en las capturas. §6: fase aparte.

## 10. Implementado (2026-12-05) y lo comprobado

**Dónde:** `ReconocedorDeFecha` y `Entendido.kt` (núcleo, Kotlin puro), `AsistenteGuiado.entender` y `entenderElegida`, `PlantillasDeRespuesta`;
`OrquestadorDeConsulta`, `ComplementosAsistente` y `GuiadoDelAsistente` (solo `prueba`: campo `entendido`, clave `mesElegido`); `pages/Chat.tsx`,
`util/chatGuiado.ts`, `api/chat.ts`. Sin cambios en el proxy ni en la función.

**Cambios respecto al diseño** (**por confirmar por el titular**: no los pidió expresamente; el punto de los atajos se le consultó el 2026-12-05 y sigue sin respuesta):
- «Falta la fecha» dice solo «¿Para qué mes es?»; el resto lo dice la línea «Entendí: … Mes: falta. Elegirlo no gasta otra consulta.», que va **debajo** de
  los botones de mes (los botones van justo después de la pregunta).
- Cuando la respuesta pide el costo, «Entendí» va después de la línea «¿Cuánto calculas que costará?», para que «Indicar el costo» siga arriba.
- Los atajos «Otro importe» y «Otro mes» solo salen tras un resultado real (sin aviso): ya no tras fuera de lista, falta de mes, mensaje rechazado ni error.
  «Falta la fecha» ya no ofrece un «Usar el modo guiado» aparte: tiene «Otro mes…».
- «Fuera de lista» tiene su propio aviso (`FUERA_DE_LISTA`) y no lleva «Entendí».

**Aceptado por el titular:** con letra 1.5 puede hacer falta desplazar para ver «Entendí»; si el único mes reconocido en la pregunta es incidental (p. ej.
«este mes» de pasada), gana sobre el del modelo y la línea «Mes: escribiste «…»» lo deja a la vista.

**Comprobado por Claude (PC y emulador, datos ficticios, transporte simulado):** pruebas automáticas y guiones de emulador: ver `docs/ESTADO.md`. Con
letra 1.5 el primer botón de mes se ve entero sin desplazar (el guion lo exige), la advertencia y «Indicar el costo» también; «Entendí» queda debajo del
borde en «falta la fecha» y en las proyecciones. En el chat vacío con 1.5 la frase de ayuda sobre «pesos» o `$` queda parcialmente bajo el borde.

**No comprobado:** teléfono real, modelo real con el prompt vigente (las consultas a Gemini siguen en 20), TalkBack, y el §6.
