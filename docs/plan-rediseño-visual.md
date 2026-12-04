# Plan de rediseño visual y de uso

**Estado: aprobado el 2026-12-03 (decisiones en §11). Hechas las fases 0, 0b, la Ronda 1 (fases 1, 2 y 5; §15) y la Ronda 2 (fases 3, 4 y 6; §16). La fase 7 se omite (§16.5).** No toca la lógica existente, ni D2 ni D3.

## 1. Cómo se hizo la auditoría y qué no cubre

| Qué | Cómo |
|---|---|
| Pantallas web (cuestionario, Inicio, Más, chat, Mis cuentas, Mi perfil, Respaldo) | **Visto:** capturas en el emulador (Pixel 9), variante `prueba`, cuenta ficticia nueva, tema claro, letra 1.0 |
| Pantallas nativas (acceso y barra superior) | **Leído:** código, y textos y posiciones con `uiautomator` (la variante bloquea capturas) |
| Hueco superior | **Visto** en una captura de pantalla real de la app personal |
| Fallo de «Respaldo» | **Reproducido** en el emulador y **leído** en el código |

**No cubierto:** teléfono real, tema oscuro, letra grande (salvo lo ya medido en E), TalkBack, variante comercial en ejecución,
tableta o plegable. No se hicieron pruebas con personas: los juicios de «poco atractivo» o «confuso» son los reportados en sesión
más la lectura de Claude.

En este plan, «sistema experto del inicio» se entiende como el **cuestionario de personalización** que aparece al entrar a una cuenta
nueva (alcance A). Si se refería a otra cosa, hay que corregirlo.

## 2. Resumen: lo que más pesa

1. **Fallo grave:** en `prueba`, «Más → Respaldo» deja a la persona atrapada en un segundo inicio de sesión que nunca puede
   funcionar (§4).
2. **Dos cabeceras apiladas** tras entrar: la barra nativa (correo, identificador técnico, «Cerrar sesión») y debajo la web
   («FinSana», «Mi perfil»). Entre ellas y el sistema, la parte útil de la pantalla se reduce mucho.
3. **Texto antes que contenido:** en varias pantallas hay entre 40 y 66 palabras antes de poder hacer o ver algo.
4. **El chat está escondido** (tercera tarjeta de «Más») y parece un formulario, no una conversación.
5. **Defectos visibles de maquetación** en el modo guiado del chat y en la revisión del cuestionario.

## 3. Auditoría por pantalla

Gravedad: **A** impide o confunde la tarea; **M** estorba; **B** estética.

### 3.1 Inicio de sesión (nativo; `AccesoPruebaActivity`)

| Problema | Gravedad |
|---|---|
| Título técnico «Acceso (prueba técnica)» y párrafo de tres líneas sobre memoria, bases y variantes (43 palabras) | M |
| Controles de Android sin estilo: sin marca, sin color, sin jerarquía; «Iniciar sesión» y «Continuar con Google» pesan igual | M |
| «Sin sesión.» siempre visible bajo los botones: es un estado interno, no un mensaje útil | M |
| Los mensajes de error salen en el mismo texto gris del pie, lejos del campo | M |
| Campos sin etiqueta visible (solo la pista, que desaparece al escribir) y sin opción de ver la contraseña | M |
| Todo pegado arriba; mitad inferior vacía | B |

### 3.2 Cabecera y pantalla de inicio

| Problema | Gravedad |
|---|---|
| Barra nativa con el correo, «ID técnico de la base: … (verificación; no es tu UID)» en letra de 11 y botón «Cerrar sesión» siempre a la vista | A |
| Cabecera web debajo con la marca y «Mi perfil»: dos cabeceras, ninguna con información de la persona | M |
| Hueco vacío entre la barra del sistema y la cabecera, de alto parecido al de la barra de estado. Hipótesis: margen aplicado dos veces (nativo y `safe-area-inset-top`); **sin comprobar** | M |
| «Inicio», «Diciembre de 2026» y debajo un selector que repite «December 2026», **en inglés** (limitación ya aceptada) | M |
| La tarjeta de resultado es buena (cifra grande, color); su explicación y «Siguiente paso» son largos | B |
| El botón flotante «Registrar movimiento» tapa texto de la tarjeta de abajo | B |
| Sin accesos rápidos: chat, cuentas y análisis requieren bajar o ir a otra pestaña | M |
| Estado vacío: 40 palabras y el botón «Analizar» ofrecido cuando no hay nada que analizar | B |

### 3.3 «Más»

| Problema | Gravedad |
|---|---|
| El chat es la tercera tarjeta, bajo el subtítulo «Herramientas que usas de vez en cuando» | A |
| Cada tarjeta tiene tres líneas de descripción; caben dos o tres por pantalla | M |
| «Mi perfil» y «Personalizar mi app» usan el mismo icono; el chat usa el icono del análisis | M |
| Ofrece «Respaldo» en `prueba`, donde está denegado (§4) | A |

### 3.4 Cuestionario inicial

Ya pregunta de una en una y con progreso. Lo que falla es que **no se siente una pantalla propia**.

| Problema | Gravedad |
|---|---|
| Se ve dentro de la app: barra nativa, cabecera, tarjeta y barra inferior, que invita a salirse a mitad | A |
| Progreso por duplicado: tres pastillas de etapa (en dos renglones), «Pregunta 1 de 6» y barra | M |
| «Atrás» y «Siguiente» quedan fuera de la pantalla: hay que desplazarse en cada pregunta | A |
| Bienvenida: 66 palabras, dos cajas de garantías y una nota al pie | M |
| Cada pregunta lleva un párrafo de ayuda; en P4 cada opción añade otro debajo, fuera de su tarjeta | M |
| Revisión: **«Cambiar» se parte en «Camb / iar»**; «Valor neutro» se repite en cada fila y se explica dos veces | A |

Causa del corte (leída en el código): las filas de `.revision` son flexibles y el botón puede encogerse.

### 3.5 Chat

| Problema | Gravedad |
|---|---|
| 53 palabras (introducción y caja de privacidad) antes del campo de escritura | M |
| El campo está en medio de la página, no fijo abajo; no hay zona de conversación hasta que se envía algo | A |
| No hay sugerencias para empezar: la persona no sabe qué preguntar | A |
| «Preguntar» y «Modo guiado» compiten como dos botones grandes sin explicar la diferencia hasta entrar | M |
| **Modo guiado roto:** los botones de opción salen enormes, centrados, con el texto empujado al borde derecho | A |
| La espera se muestra como un «Consultando…» genérico, sin indicador en la conversación | M |
| Contador «0/500», caja de texto con tirador de redimensionar y aspecto de formulario web | B |

Causa del defecto (leída en el código): `input:not([type='checkbox'])` da ancho completo también a los botones de opción; el
cuestionario lo corrige en sus filas y el chat no.

### 3.6 Mis cuentas y donas (alcance E)

**Lo que funciona y se mantiene:** cifra de patrimonio grande, donas por tipo, total y leyenda que se adaptan a la letra grande,
colores fijos por categoría con contraste comprobado.

| Problema | Gravedad |
|---|---|
| 58 palabras (párrafo y caja azul sobre «Periodos») antes de la primera cifra | M |
| La dona de activos queda cortada en la primera pantalla | M |
| Alta de activos y deudas lejos del panorama | B |

### 3.7 Mi perfil y contadores (alcance D)

| Problema | Gravedad |
|---|---|
| Caja azul de 5 líneas antes del primer control | M |
| Formulario largo: un desplegable, radios y casillas con descripciones; «Guardar perfil» al final | M |
| Casillas con el azul del navegador, fuera de la paleta | B |
| Contadores como lista con viñetas y frases completas; el porcentaje no destaca | M |
| Los contadores quedan **debajo** de «Guardar perfil», como si fueran parte de otra pantalla | M |

## 4. Flujo de respaldos

### 4.1 Auditoría

| Pregunta | Respuesta |
|---|---|
| ¿Cuándo pide iniciar sesión? | En **`prueba`**, al tocar «Más → Respaldo», antes de elegir ningún archivo |
| ¿Por qué? | «Más» ofrece «Respaldo» en cualquier app nativa. `prueba` tiene esas rutas **denegadas a propósito** y el control responde `401 NO_AUTENTICADO`, el mismo código que «sin sesión». La interfaz lo interpreta como sesión perdida, olvida a la persona y muestra el acceso **web** |
| ¿Sirve ese acceso? | **No.** «Entrar» responde «No se pudo completar la operación. Se requiere iniciar sesión»: en la app no existe ese inicio de sesión. También ofrece «Crear una cuenta» |
| ¿Hay botón «Volver»? | **No.** Solo «Entrar» y «Crear una cuenta». El «Atrás» del sistema, en la reproducción automatizada, mandó la app al fondo. Según el código, aunque cambie de ruta se sigue mostrando el acceso (con un toque real no se probó) |
| ¿Cómo se sale? | Con «Cerrar sesión» de la barra nativa (o cerrando la app) y entrando de nuevo |
| ¿Se pierden datos? | El flujo no escribe nada: la petición se rechaza antes de llegar a ninguna ruta |
| ¿Y la app personal? | No tiene sesión; «Respaldo» funciona (guion `respaldo`, 10 de 10 el 2026-12-03) |
| ¿Y la comercial? | Sus rutas de respaldo están permitidas (leído); no se ejecutó hoy |

### 4.2 Corrección propuesta

> **Actualización (2026-12-03):** R1 se aplicó y luego se **sustituyó**: «Respaldo» funciona en `prueba` (§12.1). La auditoría y las
> «pruebas que pediría» de abajo describen la situación anterior.

| Paso | Cambio | Dónde |
|---|---|---|
| R1 | No ofrecer «Respaldo» donde la variante no lo permite: se muestra en la app personal (sin capacidades) y en la comercial (capacidad `exportacion`); en `prueba`, no. La ruta `#/respaldo` redirige igual | Interfaz (`Mas.tsx`, `App.tsx`) |
| R2 | Defensa: en la app nativa **nunca** mostrar el acceso web. Ante un `401` de una función, mostrar «Esta función no está disponible en esta versión» con **«Volver»** (a la pantalla anterior; si no la hay, a Inicio), sin olvidar a la persona. El acceso real es nativo y la pantalla de datos se cierra sola cuando la sesión termina | Interfaz (`AuthContext`, pantalla nueva) |
| R3 | En la pantalla de respaldo (personal y comercial): botón «Volver» visible arriba, dos acciones grandes («Guardar copia» y «Restaurar») y el aviso de archivo sin cifrar en una línea, siempre visible, con el detalle desplegable | Interfaz (`Respaldo.tsx`) |

**No se propone** cambiar el control de acceso nativo ni el código de la denegación: es la autoridad sobre las rutas y la comparten
otras variantes.

**¿Debe `prueba` tener respaldo?** Hoy está deshabilitado por la arquitectura de cuentas. Habilitarlo implica rutas, selectores de
archivo y decidir qué pasa al restaurar el archivo de otra cuenta. Es una decisión aparte (V4).

**Pruebas que pediría:** en `prueba`, «Más» no ofrece Respaldo; abrir `#/respaldo` no muestra ningún acceso y permite volver; un
`401` provocado no pierde la pantalla; en la personal, `respaldo` sigue en 10 de 10.

## 5. Principios

Prácticas conocidas de fintech y chat; **no se consultaron fuentes en línea en esta sesión**.

1. **Una pantalla, una pregunta o una cifra principal.** Lo demás, debajo o desplegable.
2. **Mostrar antes que explicar:** cifra, color, icono y gráfica; la explicación a un toque («Saber más»).
3. **Progresividad:** en el arranque, una decisión cada vez, avance visible y salida clara.
4. **Chat:** conversación al centro, entrada fija abajo, sugerencias para empezar, estado de espera visible, respuestas escaneables,
   límites dichos con honestidad.
5. **Confianza:** lo que protege a la persona no se esconde (privacidad del chat, archivo sin cifrar, carácter educativo).
6. **Accesibilidad:** contraste AA (4.5:1 en texto, 3:1 en gráficos), objetivos táctiles de 48 dp, nada transmitido solo por color,
   letra del sistema al 150 % sin cortes, foco y orden correctos con TalkBack, sin movimiento si el sistema lo pide.

## 6. Sistema de diseño

Se **extiende** el que ya existe (`styles.css`, `diseno/`), que tiene temas claro y oscuro y pruebas de contraste. Sin librerías ni
fuentes nuevas.

### 6.1 Color

| Uso | Claro | Oscuro | Contraste (claro / oscuro) |
|---|---|---|---|
| Fondo | `#f5f7f6` | `#0e1514` | texto sobre fondo 15.6 / 15.8 |
| Superficie | `#ffffff` | `#17211f` | — |
| Texto | `#14201e` | `#e7efed` | — |
| Texto secundario | `#5b6b68` | `#9db0ac` | 5.6 / 7.3 sobre superficie |
| Primario (acciones) | `#047857` | `#34d399` | texto del botón 5.5 / 7.6 |
| Primario suave (chips, selección) | `#d1fae5`, texto `#065f46` | `#064e3b`, texto `#a7f3d0` | 6.8 / 7.6 |
| **Asistente** (nuevo; solo el chat) | `#4338ca`, texto blanco | `#a5b4fc`, texto `#1e1b4b` | 7.9 / 8.0 |
| Asistente suave | `#e0e7ff`, texto `#3730a3` | `#312e81`, texto `#c7d2fe` | 8.1 / 7.7 |
| Correcto, alerta, peligro, información | los actuales | los actuales | cubiertos por las pruebas actuales |

Contrastes calculados con la fórmula de WCAG sobre estos valores. Los colores de categorías, activos y deudas **no cambian**.

### 6.2 Tipografía (pila del sistema)

| Nivel | Tamaño | Peso | Uso |
|---|---|---|---|
| Cifra | 2.6 rem | 800 | Una por pantalla |
| Título de pantalla | 1.7 rem | 800 | Uno por pantalla; sin antetítulo repetido |
| Pregunta o sección | 1.35 rem | 700 | Cuestionario, secciones |
| Subtítulo | 1.125 rem | 600 | Tarjetas |
| Cuerpo | 1 rem | 400 | — |
| Secundario | 0.875 rem | 400 | Ayudas: **máximo dos renglones** |
| Mínimo | 0.8 rem | 600 | Solo etiquetas cortas |

Cifras con `tabular-nums`.

### 6.3 Espacio y forma

Escala actual: 4, 8, 12, 16, 24, 32 px. Margen lateral 16 px. Entre bloques 24 px; dentro de un bloque 8 o 12. Radios: 14 px
(controles), 20 px (tarjetas), píldora (chips y botón flotante). Una sola sombra suave. Objetivos táctiles de 48 px.

### 6.4 Componentes

| Componente | Variantes y reglas |
|---|---|
| Botón | Primario (uno por pantalla), secundario (borde), texto, peligro. Alto 48; a todo el ancho en acciones principales. Nunca se parte una palabra |
| Barra de acción fija | Abajo, para cuestionario, formularios largos y chat; respeta el teclado y el área segura una sola vez |
| Tarjeta de elección | Toda la tarjeta se toca; icono, título y una línea; selección con borde, fondo suave **y** marca |
| Tarjeta de acceso rápido | Icono y dos palabras, en rejilla de 2 |
| Tarjeta de cifra | Rótulo corto, cifra, tendencia opcional |
| Chip | Filtro o sugerencia; alto 40 con zona de toque de 48 |
| Campo | Etiqueta visible arriba, error junto al campo, una línea de ayuda |
| Control segmentado | Dos o tres opciones (vista, modo del chat) |
| Aviso | Una línea con icono y «Saber más»; la versión larga solo si hay riesgo de perder datos |
| Cabecera | Título y, si no es raíz, «Volver». Una sola |
| Navegación inferior | Icono y palabra; activa con fondo suave |
| Hoja inferior | La actual, para altas rápidas y detalles |

### 6.5 Tema e iconos

Se mantienen «Igual que el teléfono», claro y oscuro, también en las pantallas nativas nuevas. Iconos propios (`Iconos.tsx`), un
mismo trazo; uno distinto por función (perfil, personalizar, asistente, respaldo).

## 7. Maquetas

Los textos son **propuestas**, sin aprobar.

### 7.1 Inicio de sesión

```
┌──────────────────────────────┐
│                              │
│            ◍ logo            │
│           FinSana            │
│      Tu mes, de un vistazo   │
│                              │
│  Correo                      │
│  ┌────────────────────────┐  │
│  └────────────────────────┘  │
│  Contraseña              👁  │
│  ┌────────────────────────┐  │
│  └────────────────────────┘  │
│  ⚠ (error aquí, si lo hay)   │
│  ┏━━━━━━━━ Entrar ━━━━━━━━┓  │
│  ──────────  o  ───────────  │
│  [ G  Continuar con Google ] │
│                              │
│  Educativo, no es asesoría   │
│  Versión de prueba · Saber más│
└──────────────────────────────┘
```

Estados: cargando (el botón gira y se bloquea), error junto al campo, cierre anterior en curso. Se conservan la protección contra
capturas, que nada se guarde y que los campos no se restauren. Vistas nativas, sin dependencias nuevas.

### 7.2 Inicio tras entrar, con una sola cabecera

```
┌──────────────────────────────┐
│ FinSana                (◯)   │  ← (◯) «Cuenta»: hoja nativa con correo,
│                              │    identificador técnico y Cerrar sesión
│  ‹  Diciembre 2026  ›        │
│ ┌──────────────────────────┐ │
│ │ Te queda este mes        │ │
│ │ 11,250.00                │ │
│ │ ↑ 15,000      ↓ 3,750    │ │
│ └──────────────────────────┘ │
│ ┌────────────┐┌────────────┐ │
│ │ ＋ Registrar ││ ✦ Asistente │ │
│ └────────────┘└────────────┘ │
│ ┌────────────┐┌────────────┐ │
│ │ ▤ Mis cuentas││ ◔ Analizar │ │
│ └────────────┘└────────────┘ │
│  Siguiente paso            › │  ← una línea; el texto, al tocar
│  [dona: en qué se fue]       │
├──────────────────────────────┤
│ Inicio  Movim.  ✦Chat  Cuentas  Más │
└──────────────────────────────┘
```

- «Te queda este mes» sustituye al párrafo; la fórmula (ingresos menos gastos y pagos) queda en «Saber más».
- Los accesos respetan los módulos del perfil: «Analizar» no aparece si está apagado o no hay nada que analizar.
- El selector de mes propio resuelve el texto en inglés.
- El mes en negativo conserva su color, icono y frase.

### 7.3 Cuestionario inicial a pantalla completa

```
┌──────────────────────────────┐
│ ‹                          ✕ │
│ ▓▓▓▓░░░░░░░░░░░   2 de 6     │
│ SOBRE TI                     │
│                              │
│ ¿Qué quieres lograr          │
│ primero?                     │
│                              │
│ ┌──────────────────────────┐ │
│ │ ◫  Controlar mis gastos  │ │
│ └──────────────────────────┘ │
│ ┏━━━━━━━━━━━━━━━━━━━━━━━━━━┓ │
│ ┃ ✓  Salir de deudas       ┃ │
│ ┗━━━━━━━━━━━━━━━━━━━━━━━━━━┛ │
│ ┌──────────────────────────┐ │
│ │ ◈  Formar una reserva    │ │
│ └──────────────────────────┘ │
│                              │
│ ┏━━━━━━━ Siguiente ━━━━━━━━┓ │  ← fijo abajo
└──────────────────────────────┘
```

- Sin cabecera de la app ni barra inferior mientras dura.
- **La primera vez es obligatorio (V8, §14):** no hay «✕», «Cancelar» ni «Configurar después». Al repetirlo desde «Más», «✕» es
  «Cancelar».
- Una sola barra de progreso; la etapa como palabra pequeña.
- Bienvenida: título, «6 preguntas · 1 minuto», 🔒 «Se queda en tu teléfono» y **Empezar**.
- Revisión: filas con icono, valor y lápiz; «sin elegir» una sola vez arriba; conflictos destacados como hoy.
- Sin avance automático al tocar una opción (se evita saltar sin querer y con lectores de pantalla).
- **No cambian** las sugerencias, los conflictos, el guardado único ni el comportamiento de «Atrás» entre preguntas. **Sí cambia**
  la regla de primer uso (V8).

### 7.4 Chat

```
┌──────────────────────────────┐
│ ‹ Asistente             ⓘ    │
│ 🔒 Tus cifras no salen del teléfono │
│                              │
│  ✦ ¿Qué quieres probar?      │
│                              │
│  (Simular un gasto)          │
│  (¿Qué mes será en 3 meses?) │
│                              │
│              ┌─────────────┐ │
│              │ Si gasto…   │ │
│              └─────────────┘ │
│ ┌──────────────────────┐     │
│ │ Respuesta principal  │     │
│ │ detalle…             │     │
│ │ Supuestos ▾          │     │
│ │ Educativo, general.  │     │
│ └──────────────────────┘     │
│ • • •  (consultando)         │
│ (Otro importe) (Otro mes)    │
│ ┌──────────────────────┐ ┌─┐ │  ← fijo abajo, sobre el teclado
│ │ Escribe tu pregunta  │ │➤│ │
│ └──────────────────────┘ └─┘ │
│ 19 consultas hoy · Sin conexión: formulario › │
└──────────────────────────────┘
```

- Las sugerencias abren el **modo guiado ya rellenado**: funciona sin conexión y no gasta consultas.
- El modo guiado pasa a una hoja con tarjetas de elección (corrige el defecto actual).
- Indicador de espera de tres puntos, con texto para lectores de pantalla y sin animación si el sistema lo pide.
- **Respuestas cortas:** el texto de las respuestas sale de plantillas fijas del núcleo. Aquí solo se ordena (primera línea
  destacada, supuestos plegados, descargo visible). Acortarlo sería cambiar las plantillas (V6).
- Se dice lo que sabe hacer: **simular un gasto y resolver fechas**. No presentarlo como un asistente que responde cualquier cosa.
- La conversación sigue viviendo solo en memoria.

### 7.5 Mis cuentas

```
┌──────────────────────────────┐
│ Mis cuentas             ⓘ    │
│ Patrimonio                   │
│ 53,300.00                    │
│ (Tienes 60,500) (Debes 7,200)│
│        ╭───────╮             │
│      ( dona actual )         │
│        ╰───────╯             │
│  ● Efectivo      18,500  31% │
│  ● Inversiones   42,000  69% │
│ [ Resumen | Activos | Deudas ]│
│                      ┏ ＋ ┓  │
└──────────────────────────────┘
```

Donas, colores, ajuste del total y leyenda **se mantienen tal cual**. Los dos textos largos pasan a ⓘ; la advertencia sobre saldos
de cierre aparece donde importa (al declarar saldos o al analizar).

### 7.6 Mi perfil

```
┌──────────────────────────────┐
│ ‹ Mi perfil             ⓘ    │
│ Enfoque                      │
│ (Gastos)(Deudas)(Reserva)(Todo)│
│ Vista   [ Sencilla | Detallada ]│
│ Funciones                    │
│  ◫ Gastos          siempre   │
│  ◈ Deudas             [ ●]   │
│  ⛨ Reserva            [ ●]   │
│ ─ Sugerencias de categoría ─ │
│   3          2         1     │
│ con concepto mostradas aceptadas │
│ ▓▓▓▓▓░░░░░░░░░░  33 %        │
│ 🔒 Solo números, en tu teléfono │
│ ┏━━━━━━ Guardar perfil ━━━━━┓ │  ← fijo; solo si hay cambios
└──────────────────────────────┘
```

Sin datos, la barra no se dibuja y dice «Aún no hay datos» (no se muestra 0 %). Los contadores solo existen en `prueba`.

### 7.7 Respaldo (personal y comercial)

```
┌──────────────────────────────┐
│ ‹ Copia de seguridad         │
│ ⚠ El archivo no va cifrado · Saber más │
│ ┌──────────────────────────┐ │
│ │ ⤓ Guardar una copia      │ │
│ │ Última: —                │ │
│ └──────────────────────────┘ │
│ ┌──────────────────────────┐ │
│ │ ⤒ Restaurar una copia    │ │
│ │ Reemplaza tus datos      │ │
│ └──────────────────────────┘ │
└──────────────────────────────┘
```

La validación previa, la comparación «ahora / en la copia» y la confirmación nativa **no cambian**. «Última: —» exigiría guardar esa
fecha; si no existe el dato, no se muestra.

## 8. Prioridades y orden

Tamaño relativo: P pequeño, M medio, G grande. Cada fase termina con sus pruebas y una revisión en el teléfono.

| Fase | Contenido | Tamaño | Toca | Riesgo y pruebas |
|---|---|---|---|---|
| **0. Fallos** | Respaldo (R1, R2); radios del modo guiado; «Cambiar» partido; hueco superior (primero confirmar la causa) | P | Interfaz y CSS | Bajo. Pruebas nuevas de §4.2; `respaldo`, `cuestionario`, chat |
| **0b. Respaldo en `prueba`** (hecha, §12.1) | Permitir sus rutas, selectores de archivo reales, «Volver» y aviso de otra cuenta | P | Nativo (`prueba`) e interfaz | Medio: escribe archivos sin cifrar y reemplaza datos. `respaldo-prueba` |
| **1. Base** | Tokens nuevos, botón, tarjetas, campos, chips, cabecera, barra de acción fija; pruebas de contraste ampliadas | M | `styles.css`, `diseno/` | Medio: afecta a todas las variantes |
| **2. Cabecera e Inicio** | Una sola cabecera, hoja «Cuenta», accesos rápidos, selector de mes | G | Nativo (`FinanzasPruebaActivity`) e interfaz | Alto: 19 guiones del emulador mencionan los textos nativos y habrá que actualizarlos |
| **3. Cuestionario** | Pantalla completa, progreso único, revisión y **obligatorio la primera vez** (V8) | G | `Cuestionario.tsx`, `PrimerUso`, ruta «pospuesto», `personalizacion.md` | Alto: cambia una regla del alcance A; 19 guiones del emulador mencionan el flujo de primer uso |
| **4. Chat** | Acceso visible, conversación, sugerencias, entrada fija, modo guiado en hoja | G | `Chat.tsx`, navegación | Medio: teclado y letra grande; privacidad sin cambios |
| **5. Acceso** | Rediseño nativo | M | `AccesoPruebaActivity` | Medio: la comparte la comercial; seguridad sin cambios |
| **6. Mis cuentas y Mi perfil** | Menos texto, contadores visuales | M | `Patrimonio`, `MiPerfil` | Medio: no romper lo medido en E |
| **7. Cierre** (**omitida**, §16.5) | Textos para aprobar, TalkBack, letra al 150 %, oscuro, plegable, variantes | M | — | Regresión completa |

**Por qué este orden:** primero lo que bloquea; luego la base, para no rediseñar cada pantalla a mano; después lo que se ve en cada
entrada. Si el acceso pesa más en la primera impresión, la fase 5 puede ir antes de la 3.

## 9. Límites que el rediseño respeta

- No cambian cálculos, motor difuso, categorías, recomendaciones ni esquema de datos. Del cuestionario solo cambia la regla de
  primer uso (V8).
- No se implementan D2 ni D3.
- Se mantienen los textos obligatorios: carácter educativo, privacidad del chat, archivo sin cifrar.
- Sin dependencias nuevas, fuentes externas ni almacenamiento en el navegador.
- La app personal sigue sin chat ni sugerencias; el chat solo existe en `prueba`.
- Cambiar textos ya aprobados (los de E) requiere nueva aprobación.

## 10. Decisiones para aprobar

(Tal como se plantearon. Las decisiones vigentes, V1 a V8, están en §11.)

| # | Decisión | A | B | Recomendación |
|---|---|---|---|---|
| V1 | ¿Para qué app se diseña primero? | `prueba` (tiene acceso, chat y sugerencia) y se hereda a la comercial lo compartido | La comercial | **A**; confirmar cuál será la app para todo público, porque hoy el chat solo está en `prueba` |
| V2 | Cabecera tras entrar | Una barra nativa compacta con «Cuenta», y sin cabecera web en esas variantes | Mantener las dos, más pequeñas | **A**: «Cerrar sesión» sigue siendo un control nativo |
| V3 | Acceso al chat | Pestaña central en la barra inferior (5 pestañas) y tarjeta en Inicio | Solo tarjeta en Inicio y botón en la cabecera | **A**, midiendo con letra al 150 %; si no cabe, B |
| V4 | Respaldo en `prueba` | Ocultarlo (§4.2) | Implementarlo | **A** ahora |
| V5 | Color propio del asistente | Índigo solo en el chat | Todo en verde | **A** |
| V6 | Respuestas del chat más cortas | Solo reordenarlas visualmente | Reescribir las plantillas del núcleo | **A**; B sería un cambio de contenido aparte |
| V7 | Orden | El de §8 | Acceso (fase 5) antes del cuestionario | **A** |

**Por confirmar además:** que «sistema experto del inicio» es el cuestionario (§1), y en qué app y paso apareció el problema de
respaldos, por si hubiera otro distinto del reproducido en `prueba`.

## 11. Decisiones confirmadas (2026-12-03)

Dadas en sesión por quien es titular del repositorio.

| Punto | Decisión |
|---|---|
| V1 | Se diseña para `prueba` |
| V2 | Una sola cabecera, con botón «Cuenta» |
| V3 | Pestaña central y tarjeta en Inicio para el chat |
| V4 | ~~Ocultar «Respaldo» en `prueba` por ahora~~ **Sustituida el mismo día:** «Respaldo» vuelve a `prueba`, con el flujo corregido (§12.1) |
| V5 | Color propio para el chat |
| V6 | Solo reordenar las respuestas; no se acortan las plantillas del núcleo |
| V7 | Se sigue el orden de §8 (fases 0 a 7) |
| V8 | **Cuestionario obligatorio la primera vez** que se entra a una cuenta (§14) |
| «Sistema experto del inicio» | Es el cuestionario que aparece al entrar a la cuenta |
| Problema de respaldos | Se vio en `FinSana Prueba` |

## 12. Fase 0: hecha (2026-12-03)

| Fallo | Qué se hizo |
|---|---|
| Respaldo en `prueba` (R1) | «Más» dejó de ofrecerlo. **Revertido en la fase 0b (§12.1)** |
| Acceso web dentro de la app (R2) | Nunca se muestra. Un `401` avisa con «Volver» sin olvidar a la persona; si la app no puede leer los datos al arrancar, ofrece «Reintentar» (no hay pantalla anterior) |
| Botones de opción del modo guiado | Tamaño propio y fila táctil de 44 px (solo CSS del chat) |
| «Cambiar» partido en la revisión | El botón ya no se encoge |
| Hueco sobre la cabecera | **Causa confirmada:** la interfaz sumaba `safe-area-inset-top` (55 px medidos) sobre el margen que ya aplica la pantalla nativa. Dentro de la app los márgenes seguros valen cero; en `prueba` también desaparece la franja bajo la barra inferior |

R3 (rediseño de la pantalla de respaldo) queda para su fase. No cambiaron el control de acceso nativo, la lógica del chat ni D2/D3.
Textos nuevos **provisionales**.

**Comprobado por Claude (emulador y PC, datos ficticios):** Vitest 865 de 865 y tipos; `rediseno-fase0-prueba` (nuevo) 6 de 6;
`prueba`: `cuestionario` 17, `cuestionario-atras` 5, `capacidades` 10, `modulos` 17, `presentacion` 10, `sesion` 15, `regresion` 11,
`recorrido` 8, `sugerencia` 11, letra 1.0 y 1.5 3; personal: `alcance-e` 11, `p4` 9, `p5` 9, `inicio` 10,
`movimientos-cuentas-c5` 8, `mas-c7` 4, `perfil` 8, `respaldo` 10, `capacidades` 5. Todos aprobados.

**No comprobado:** teléfono real; tema oscuro; variante comercial en ejecución (sus guiones borran datos de esa app, fuera del permiso
dado); un `401` real dentro de la app (en `prueba` ya no queda camino que lo provoque: cubierto solo por Vitest).

### 12.1 Fase 0b: «Respaldo» vuelve a `prueba` (2026-12-03)

Ocultar la opción evitaba el fallo pero dejaba a la persona sin copia. En `prueba` el respaldo estaba además **denegado en el control
nativo**, así que volver a mostrarlo exigió habilitarlo, con el mismo mecanismo que ya usaba la comercial.

| Cambio | Detalle |
|---|---|
| Control nativo de `prueba` | Se permiten las cinco rutas `/respaldo/*`, en una lista propia. `POST /auth/logout` sigue denegado; no hay exportación legible |
| Archivos | La cuenta abierta usa los selectores del sistema (guardar y abrir), sin permisos de almacenamiento |
| Interfaz | «Más» vuelve a ofrecer «Respaldo»; la pantalla tiene **«Volver»** arriba; con cuentas se advierte que el archivo puede venir de otra cuenta o de la app personal |
| Defensas de la fase 0 | Se mantienen: sin acceso web en la app, aviso con «Volver» ante un `401`, «Reintentar» al arrancar |

- **Restaurar en otra cuenta está permitido**, como en la comercial: reemplaza los datos de la cuenta abierta. La base sigue siendo de
  su dueño (la marca de propiedad no viaja en el archivo). Comprobado con dos cuentas ficticias.
- **«Ver» respaldos:** la app no lleva una lista de copias; se elige el archivo y, antes de confirmar, muestra qué contiene.
- **Límite:** la sesión de `prueba` vive solo en memoria. Si Android cierra la app mientras el selector está abierto, habrá que
  entrar otra vez (no observado en el emulador).
- **Observado:** si el archivo restaurado no trae perfil, al tocar «Recargar» se vuelve a ofrecer el cuestionario, aunque se hubiera
  pospuesto en esa sesión. Es comportamiento anterior; con V8 habrá que decidirlo (§14).
- **Queda para después:** el rediseño de la pantalla (R3, maqueta 7.7).

**Comprobado por Claude (emulador y PC, datos ficticios):** Vitest 867 de 867 y tipos; JVM `debug` 105, `prueba` 389, `comercial` 433,
`comercialDepuracion` 430; autopruebas de `prueba` 38 de 38; `respaldo-prueba` (nuevo, con el selector real) 5 de 5;
`rediseno-fase0` 4 (se quitaron los pasos que ocultaban el respaldo); `prueba`: `sesion` 15, `regresion` 11, `capacidades` 10,
`modulos` 17, `presentacion` 10, `cuestionario` 17, `cuestionario-atras` 5, `sugerencia` 11, `recorrido` 8; personal: `respaldo` 10,
`perfil` 8, `mas-c7` 4. Todos aprobados. **No comprobado:** teléfono real, tema oscuro, guiones de la comercial, y restaurar en
`prueba` un archivo de la app personal (cubierto antes solo en la comercial).

## 13. Respaldo local y nube: dos capas distintas

| | Nube (Supabase) | Teléfono (SQLite, esquema 5) | Respaldo (archivo) |
|---|---|---|---|
| Qué guarda | La cuenta y la sesión; los servicios del asistente y de derechos | Los datos financieros: movimientos, categorías, activos y deudas, periodos, análisis, perfil | Una copia de todo lo de la base de esa cuenta |
| Dónde | Servidor | Dentro de la app, una base por cuenta en `prueba` y comercial; una sola en la personal | Donde la persona la guarde |
| Si se desinstala o se cambia de teléfono | La cuenta sigue | **Se pierde**: la copia automática de Android está desactivada | Permite recuperar los datos |
| Cifrado | — | El de Android para los datos de las apps | **Sin cifrar** |

- **La nube no guarda los datos financieros y no sustituye al respaldo.** Iniciar sesión en otro teléfono da acceso a la cuenta, no a
  los movimientos.
- El chat envía al servicio el texto de la pregunta con las cifras sustituidas por marcadores; no envía la base.
- El respaldo es la única red de seguridad frente a desinstalar, borrar los datos de la app, perder o cambiar el teléfono.
- El archivo no incluye la cuenta, la contraseña, la sesión ni la conversación del chat.
- Para el rediseño: decirlo en una línea donde importa (pantalla de respaldo y «Cuenta»): «Tus datos viven en este teléfono. Guarda
  una copia».

## 14. V8: cuestionario obligatorio la primera vez

**Decisión (2026-12-03):** la primera vez que se entra a una cuenta, el cuestionario es obligatorio: pantalla completa, por pasos,
pocas preguntas por pantalla; al terminar, la app queda configurada según las respuestas y muestra solo las secciones elegidas.
Corresponde a la fase 3. **Implementado en `prueba` en la Ronda 2 (§16).**

### 14.1 Qué cambia respecto de lo que hay

| Hoy | Con V8 |
|---|---|
| Se ofrece; «Configurar después» entra a Inicio (`personalizacion.md` §7 y §10, D14) | Sin «Configurar después», «Cancelar» ni barra inferior la primera vez |
| Existe la ruta nativa `PUT /personalizacion/pospuesto` y su marca por apertura | Deja de usarse en el primer uso; retirarla es un paso aparte |
| Las funciones apagadas retiran solo los accesos de creación; lo registrado sigue visible | «Solo las secciones elegidas» pide ocultar más (ver 14.2) |

### 14.2 Por precisar antes de programar la fase 3

| # | Pregunta | Propuesta |
|---|---|---|
| a | ¿Qué es «primera vez»? | Una cuenta **sin perfil guardado**. Incluye a quienes antes eligieron «Configurar después» |
| b | ¿Y si se cierra la app a medias? | No se guarda nada; al volver, el cuestionario empieza de nuevo |
| c | ¿Las preguntas opcionales siguen siéndolo? | Sí: obligatorio es recorrerlo y confirmar, no responder cada una |
| d | ¿«Pocas preguntas por pantalla»? | Una por pantalla, como hoy |
| e | ¿Qué secciones se ocultan? | Las apagadas desaparecen de la navegación y los accesos; «Gastos y movimientos», respaldo, «Cuenta» y el perfil siempre están |
| f | ¿Y los datos ya registrados de una sección apagada? | **No se ocultan sin avisar:** se conserva el acceso a verlos desde «Funciones desactivadas» |
| g | ¿Al restaurar un respaldo sin perfil? | Se pide el cuestionario, porque la cuenta queda sin perfil |
| h | ¿Debe poder salirse? | «Cerrar sesión» sigue disponible siempre |
| i | ¿La app personal? | Sin cambios: V8 aplica a las cuentas (`prueba`) |

El perfil sigue sin cambiar ningún cálculo ni recomendación.

## 15. Ronda 1: hecha (2026-12-03; fases 1, 2 y 5; rama `feat/rediseno-ronda1`)

### 15.1 Qué se hizo

| Fase | Hecho | Commit |
|---|---|---|
| 1. Base | Colores de selección y del asistente (claro y oscuro), título de pantalla mayor, objetivos de 48 px y componentes: acceso rápido, «saber más», chip, tarjeta de elección, control segmentado y barra de acción | `5082946` |
| 2. Cabecera e Inicio | Una sola cabecera nativa («FinSana», «Cuenta») con hoja para correo, identificador técnico y «Cerrar sesión»; Inicio con accesos rápidos, mes en español con flechas y explicaciones a un toque; pestaña central «Chat» | `939173a` |
| 5. Acceso | Pantalla nativa nueva: marca, campos etiquetados, «Ver», error junto a los campos, estado «Entrando…», Google y el detalle técnico a un toque | `f940894` |

**Alcance:** las fases 2 y 5 se activan **solo en `prueba`** (V1). La comercial comparte esas pantallas y **conserva las de siempre**. La
fase 1 (tipografía y alturas) afecta a todas las variantes.

**Se apartó de la maqueta:** la tarjeta sigue diciendo «Resultado del mes» (no «Te queda este mes»): esa cifra no es dinero
disponible. La fórmula pasó a «¿Cómo se calcula?».

**Se mantienen:** protección contra capturas (también en la hoja «Cuenta», que es una ventana aparte), nada guardado ni restaurado en
los campos, «Cerrar sesión» como control nativo, el control de acceso, los textos educativos y de privacidad. Sin dependencias nuevas.

**Pestaña de chat (V3):** medida con letra 1.0 y 1.5 en el emulador (pantalla de 1080 px de ancho): caben las cinco sin partir
palabras. Si con otra letra o pantalla no caben, la pestaña se retira sola y queda la tarjeta «Asistente».

### 15.2 Qué se comprobó (Claude; emulador y PC, datos ficticios)

| Prueba | Resultado |
|---|---|
| Vitest y tipos (incluye contraste ampliado) | 905 de 905; sin errores |
| JVM `debug`, `prueba`, `comercial`, `comercialDepuracion` (incluye contraste de los colores nativos) | 105, 391, 435, 432; 0 fallos |
| `rediseno-ronda1-prueba` (nuevo), letra 1.0 y 1.5 | 9 de 9 y 9 de 9 |
| `prueba`: sesión, capacidades, cuestionario, «Atrás», módulos, presentación, regresión, recorrido, sugerencia, respaldo, fase 0, letra 1.5 | 15, 10, 17, 5, 17, 10, 11, 8, 11, 5, 4, 3; todos aprobados |
| Personal: inicio, piloto, C5, movimientos, patrimonio, `alcance-e`, C7, perfil, respaldo, capacidades | 10, 7, 8, 10, 7, 11, 4, 8, 10, 5; todos aprobados |
| Posiciones de las pantallas nativas a letra 1.5 | Sin solapes; botones de 48 dp |

Tres guiones fallaron a la primera y se corrigieron **los guiones**: una comprobación esperaba el texto de la barra antigua; otra
buscaba nombres de mes que ahora están en el selector (ahora cuenta los análisis listados); `perfil` no esperaba al formulario.

### 15.3 Qué no se comprobó

- **El aspecto de las pantallas nativas** (acceso y hoja «Cuenta»): la protección contra capturas impide verlas; se comprobaron
  textos, posiciones y comportamiento. Hay que mirarlas en el teléfono.
- Teléfono real, TalkBack, tema oscuro nativo y el repintado de la cabecera al cambiar la apariencia.
- «Continuar con Google» y el giro de carga.
- Guiones de la variante comercial, `alcance-e-p4`/`p5`, `release`, autopruebas (no cambió la capa de datos) y letra 1.0 en
  `cuentas-letra-grande`.
- El commit intermedio de la fase 2 no se probó por separado; se probó el resultado final.
- Textos nuevos **provisionales**.

### 15.4 Sigue

Fases 3 (cuestionario obligatorio a pantalla completa; precisar antes §14.2), 4 (chat), 6 y 7. La tarjeta de elección, el control
segmentado y la barra de acción están listos y todavía sin usar.

## 16. Ronda 2: hecha (2026-12-04; fases 3, 4 y 6; rama `feat/rediseno-ronda2`)

### 16.1 Qué se hizo

Todo se activa **solo en `prueba`** (V1). La comercial y la personal conservan sus pantallas.

| Fase | Hecho | Commit |
|---|---|---|
| 3. Cuestionario | Pantalla completa, una sola barra de progreso, sin avance automático, revisión en filas compactas y obligatorio la primera vez (V8). Al repetirlo desde «Más», «✕» es «Cancelar» | `accdaaa` |
| 4. Chat | Conversación al centro, entrada fija abajo, sugerencias que abren el modo guiado ya rellenado (sin conexión ni gasto de consultas), modo guiado en hoja con tarjetas, tres puntos de espera con texto para lector de pantalla y sin animación si el sistema lo pide; índigo solo en el chat | `f30154d` |
| 6. Mis cuentas y Mi perfil | Textos largos a «ⓘ», contadores visuales sobre el botón, «Guardar perfil» fijo y solo con cambios, «Aún no hay datos» en lugar de 0 % | `0a2c01a` |
| Ajustes vistos en el emulador | La pantalla se encoge con el teclado (cambio nativo, solo `prueba`); estilo del cuestionario (una clase chocaba con la de «Analizar mes»); sugerencias del chat por encima de la explicación; guiones al día | `bcbe08b` |

**Sin cambios:** cálculos, motor difuso, categorías, recomendaciones, plantillas del núcleo, esquema de datos, control de acceso, D2/D3,
«Continuar con Google», donas, colores, ajuste del total y leyenda. Sin dependencias nuevas ni almacenamiento en el navegador; la
conversación sigue solo en memoria.

**Textos:** los aprobados en E no se reescribieron; los largos quedaron plegados en «ⓘ». Son nuevos y **provisionales**: «6 preguntas ·
1 minuto», «Lo que no elegiste quedó con un valor neutro.», «Asistente» (título del chat), «¿Qué quieres probar?», «Escribe tu
pregunta», «Otro importe», «Otro mes», «Cerrar», la línea educativa bajo la caja del chat, «Aún no hay datos» y los rótulos de «ⓘ».

### 16.2 Puntos de §14.2: confirmados (2026-12-04) tal como se propusieron

| # | Decisión confirmada | Observación |
|---|---|---|
| a | «Primera vez» es una cuenta sin perfil guardado, también si antes eligió «Configurar después» o canceló | — |
| b | Si se cierra a medias, no se guarda nada y empieza de nuevo | Comprobado en el emulador (§16.3) |
| c | Las preguntas opcionales siguen siéndolo | — |
| d | Una pregunta por pantalla | — |
| e | Lo apagado sale de los accesos: «Más» oculta el análisis no disponible. Gastos, respaldo, «Cuenta» y perfil siguen. Inicio conserva su aviso de análisis desactivado | — |
| f | Lo ya registrado sigue accesible: «Funciones desactivadas» ofrece «Ver análisis guardados»; la pestaña de deudas aparece si hay deudas | — |
| g | Una cuenta restaurada desde un respaldo sin perfil debe pasar por el cuestionario | En un teléfono nuevo hay que terminar el cuestionario antes de restaurar (el archivo sustituye después el perfil); valorar ofrecer «Restaurar» en la bienvenida |
| h | «Cerrar sesión» sigue disponible en la cabecera nativa «Cuenta» | — |
| i | La personal no cambia; la comercial conserva «Configurar después» | — |

Añadido: **si el perfil no se puede leer, se deja entrar** (no encerrar a nadie por un fallo). La ruta nativa
`/personalizacion/pospuesto` sigue existiendo y `prueba` ya no la usa.

### 16.3 Qué se comprobó (Claude; emulador y PC, datos ficticios)

| Prueba | Resultado |
|---|---|
| Vitest y tipos | 922 de 922; sin errores |
| JVM `debug`, `prueba`, `comercial`, `comercialDepuracion` (tras el cambio nativo) | 105 (resultado reutilizado por Gradle), 391, 435, 432; 0 fallos |
| `rediseno-ronda2-prueba` (nuevo: cuestionario, chat, cuentas y perfil), letra 1.0 y 1.5 | 12 de 12 y 12 de 12 |
| `sugerencia` y `cuentas-letra-grande`, letra 1.0 y 1.5 | 11 y 3 en ambas |
| Letra 1.0: cuestionario, «Atrás», módulos, presentación, regresión, respaldo, fase 0, ronda 1, sesión, capacidades, recorrido | 16, 5, 17, 10, 11, 5, 3, 9, 15, 10, 8; todos aprobados |

En la primera tanda fallaron guiones por carpetas de capturas que el lanzador no había creado. Además, «Atrás», presentación y respaldo
esperaban el comportamiento anterior a V8 y se corrigieron **los guiones**. En presentación se retiró el paso «sin perfil», que en
`prueba` ya no se puede dar.

#### Segunda verificación en el emulador (2026-12-04)

| Prueba | Resultado |
|---|---|
| `rediseno-ronda2-verificacion` (nuevo: cierre a medias, cancelar al repetir, cuenta con perfil, escribir con teclado, indicador de espera), letra 1.0 y 1.5, en claro, oscuro y sin animaciones | 6 de 6 en las seis combinaciones |
| `rediseno-ronda2-prueba` en claro y en oscuro, letra 1.0 y 1.5 | 12 de 12 en las cuatro |
| `cuestionario-prueba` con letra 1.5 | 16 de 16 |
| Sonda (no guardada en el repositorio): cambiar el tema del sistema con la app abierta; «Claro»/«Oscuro» en «Más» contra el sistema | La interfaz sigue al sistema en «Sistema» y respeta la elección |
| JVM `prueba`, `comercial`, `comercialDepuracion` | 391, 435, 432; 0 fallos |

**Fallo corregido:** con el sistema en oscuro y apariencia «Sistema», la interfaz de `prueba` seguía clara (el WebView toma el tema de
la actividad, que era siempre claro). La pantalla de datos de `prueba` usa ahora un tema con variante nocturna. Es anterior a la Ronda 2.
La personal y la comercial no se cambiaron; por la misma causa es previsible que les ocurra (**no ejecutado**).

Con «quitar animaciones», los tres puntos quedan quietos y se mantiene el texto «Consultando…» para lector de pantalla. En el guion,
tras forzar el cierre se volvió a entrar con contraseña (la sesión no se restauró con el transporte simulado).

### 16.4 Qué no se comprobó

- Teléfono real (tiene la Ronda 1), teclado de ese teléfono y pantalla plegable.
- TalkBack (se comprobó la estructura del indicador, no su lectura en voz).
- El aspecto de las pantallas nativas, también en oscuro (la protección contra capturas lo impide).
- Restaurar un respaldo sin perfil (punto g): hoy `prueba` no permite crear uno desde la interfaz.
- Chat contra el servicio real: el transporte fue simulado.
- Variantes personal y comercial en ejecución (el diseño nuevo no se activa en ellas) y sus guiones.
- «Continuar con Google»: no se tocó ni se probó.
- Autopruebas, `alcance-e-p4`/`p5` y `release`.

### 16.5 Fase 7: omitida

Por decisión del proyecto (2026-12-04), la fase 7 (cierre: textos para aprobar, TalkBack, letra al 150 %, oscuro, plegable, variantes) **se omite**.
Lo que habría cubierto y no está comprobado figura en §16.4.
