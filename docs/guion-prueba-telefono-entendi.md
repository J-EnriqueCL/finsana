# Guion corto: probar «Entendí» y los botones de mes en el teléfono (variante `prueba`)

> **Pendiente de aprobación del titular antes de ejecutarlo.** Lo hace el titular en su teléfono; Claude no toca el teléfono. Los textos que se describen salen
> del emulador con un proxy **simulado**: con el modelo real puede haber diferencias (ver «Si algo no coincide»).

## Costo en consultas

Cada pregunta **escrita** que llega al servicio gasta **1 de las 20 consultas diarias** de la cuenta (además hay un límite aparte de 5 fallos). No gastan:
los botones de mes, «Corregir», «Otro mes…», el modo guiado y los mensajes que el teléfono rechaza antes de enviar.

| Paso | Consultas |
|---|---|
| 1 pregunta sin mes («¿Qué pasa si gasto 5000?») | 1 |
| elegir un mes con el botón y «Corregir» | 0 |
| 1 pregunta con mes escrito («marzo del 2027») | 1 |
| 1 pregunta con «pesos» | 1 |
| 1 pregunta que el teléfono rechaza («cinco mil pesos») | 0 |
| **Total obligatorio** | **3** |
| Opcional: «¿Puedo viajar en 2027?» (año sin mes) | +1 |

Las consultas que Claude ha hecho al modelo para medir el prompt (**20**) no cambian; las de esta prueba son del teléfono y de la cuenta del titular.

## Antes de empezar

1. Instala en tu teléfono la `prueba` compilada **desde el commit** con tus valores de Supabase (tu `local.properties`, fuera de Git):
   `.\compilar.ps1 assemblePrueba` y `adb -s <SERIE> install -r app\build\outputs\apk\prueba\app-prueba.apk` (con `-r`; sin desinstalar). La función alojada **no cambia**
   (versión 5).
2. Abre **FinSana Prueba** e inicia sesión con tu usuario invitado. Si no hay sesión, no pruebes nada más y avisa.
3. Ten movimientos y activos cargados (para que haya resultado). Abre **Chat**: arriba debe verse «Te quedan N consultas hoy». Apunta N.

## Pasos

1. **Chat vacío.** Debe decir «Tus importes no salen de tu teléfono…» y, en la explicación, «Para indicar dinero, escribe «pesos» o $…». *(Con letra grande esa frase
   puede quedar bajo el borde: desplaza.)*
2. **Escribe:** `¿Qué pasa si gasto 5000?` Debe verse, **sin desplazar**: «¿Para qué mes es?» y debajo cuatro botones: «Este mes · …», «El mes que entra · …»,
   «En 2 meses · …» y «Otro mes…». Debajo, «Entendí: simular un gasto de $5,000.00. Mes: falta. Elegirlo no gasta otra consulta.» N baja en 1.
3. **Toca «El mes que entra».** Aparece tu elección y el resultado «Si gastas $5,000.00 en [mes], tus activos líquidos pasarían de … a …», con «Entendí: simular un
   gasto de $5,000.00 en [mes]. Mes: lo elegiste tú.» y el botón «Corregir». N **no** baja.
4. **Toca «Corregir».** Se abre el modo guiado con «Simular un gasto», el importe 5000 y el mes elegido ya puestos. Ciérralo sin consultar.
5. **Escribe:** `¿Qué pasa si gasto 5000 en marzo del 2027?` (o un mes que esté entre este mes y 24 meses). Debe dar el resultado de ese mes y «Mes: escribiste «marzo del 2027»». N baja en 1.
6. **Escribe:** `¿Qué pasa si gasto 2027 pesos dentro de 2 meses?` Debe decir $2,027.00 (no un año) y «Mes: escribiste «dentro de 2 meses»; contado desde [este mes]». N baja en 1.
7. **Escribe:** `¿Qué pasa si gasto cinco mil pesos?` El teléfono lo rechaza **sin enviarlo**: N no cambia.
8. *(Opcional)* **Escribe:** `¿Puedo viajar en 2027?` Esperado: «Solo puedo ayudarte con lo que está en la lista…» sin botones debajo, y N baja en 1.

Al terminar, N debe haber bajado **3** (o 4 con el opcional).

## Si algo no coincide

- **No repitas la pregunta más de una vez**: cada intento gasta una consulta. Apunta el paso, el texto exacto de la pantalla y N antes y después.
- Con el modelo real, el servicio decide la herramienta; si para una pregunta responde «fuera de la lista» o «no pude entender tu pregunta», el teléfono no puede mostrar
  «Entendí». Es una diferencia con el simulador, no necesariamente un fallo del teléfono: anótala y sigue con el siguiente paso.
- Si la app se cierra o pide iniciar sesión, vuelve a entrar; no borres datos ni desinstales.
- Un error de servicio («El asistente en línea no está disponible…») se cuenta como fallo (límite 5): detente tras el primero y avisa. No cambies nada en Supabase.
- No pegues contraseñas, tokens ni cifras reales en mensajes; con describir qué se ve basta.
