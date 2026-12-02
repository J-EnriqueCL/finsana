import { tieneCapacidad } from '../api/capacidades'

/**
 * La PUERTA del chat financiero (Etapa 4, `docs/asistente-chat-etapa4.md`). Es lo ÚNICO del chat que importan `App.tsx` y `Mas.tsx`; todo lo demás
 * (`pages/Chat.tsx`, `util/chat.ts`, `api/chat.ts`) se carga solo si esta puerta está abierta.
 *
 * `CON_CHAT` es una constante de CONSTRUCCIÓN: solo el paquete que se construye con `vite build --mode prueba` (`npm run build:prueba`) la tiene en
 * verdadero. En la construcción normal vale `false` y Rollup elimina el código del chat, de modo que el paquete de la app personal NO lo contiene
 * (decisión D2, opción B). Debe seguir siendo una comparación directa con un literal para que Rollup pueda resolverla al construir.
 */
export const CON_CHAT: boolean = import.meta.env.MODE === 'prueba'

/** Además de la construcción, el entorno debe declarar la capacidad `asistente` (la variante `prueba` de Android la inyecta). */
export const chatDisponible = (): boolean => CON_CHAT && tieneCapacidad('asistente')
