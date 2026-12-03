# Texto del PR `feat/alcance-d-e` → `main`

**Título:** Núcleo, apps Android, suscripción, rediseño, asistente de chat y alcances D y E

**Descripción:**

## Qué entra

`main` solo tiene el primer commit. Este PR trae **todo el trabajo posterior**, no solo los alcances D y E:

- Núcleo Kotlin compartido y app Android personal con SQLite.
- Variante `prueba` con cuentas, personalización (A), suscripción (B), rediseño (C) y asistente de chat (etapa 4, sin cerrar).
- Alcance E: donas y «Mis cuentas», con la letra del sistema al 150 % corregida.
- Alcance D, parte básica: sugerencia de categoría **por palabras clave** (solo `prueba`), contadores en el teléfono y guiones de volumen. **No hay ninguna red neuronal**; D2 y D3 esperan la aprobación de un umbral (`docs/propuesta-umbral-d2.md`).
- Servicios de derechos y del asistente (Supabase), y permisos de Claude Code más estrictos.
- Backend: `main` ya incluye las migraciones V1 a V6 y la seguridad; de las migraciones, este PR solo aporta V7.

## Pruebas sobre la punta de la rama (PC y emulador, datos ficticios)

| Prueba | Resultado |
|---|---|
| Backend, `clean build` con Testcontainers | 840 pruebas, 0 fallos, 1 omitida |
| Android JVM: `debug`, `prueba`, `comercial`, `comercialDepuracion` | 105, 389, 433, 430; 0 fallos |
| Vitest y tipos | 859 de 859; sin errores |
| `servicio-asistente` | 176 aprobadas, 0 fallos, 26 omitidas |
| `servicio-derechos` | 84 aprobadas, 0 fallos, 8 omitidas |
| Guiones de volumen (`node --test`) | 7 de 7 |
| `verificacion-android` | compila (`assembleDebug`); no se ejecutó |
| Emulador: autopruebas y guiones personales y de `prueba` | aprobados; detalle y fecha en `docs/progreso-d-e.md` §13.3 |

## Límites

- La app Android pasa al esquema SQLite 5, también la personal: al instalarla no hay vuelta atrás y las versiones anteriores rechazan sus respaldos.
- Token caducado sin probar en el teléfono; aviso del límite de uso (429) sin caso real; no se comprobó que la función desplegada coincida con el código.
- Guiones de las variantes comerciales, `compatibilidad-respaldo`, `tema-prueba` y `restaurar-v3` sin ejecutar con el esquema 5.
- Nada de D ni de la corrección de E se probó en el teléfono real ni con TalkBack.
- Nada validado contra Google Play ni Supabase de producción. MVP no apto para registro público (`docs/seguridad.md` §13).
- No consta que V7 esté aplicada en la base de uso.
- El Módulo 4 se fusiona sin aprobación formal; su código ya está en `main`.
- La clave publicable que aparece en una prueba de sesión no coincide con ningún proyecto de Supabase (comparación hecha por quien es titular del repositorio); la comparación no distingue entre una clave inventada y una de un proyecto borrado.
- Textos de C, del chat y de la sugerencia de categoría: provisionales.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
