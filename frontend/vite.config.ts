import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// En desarrollo el frontend y la API comparten origen gracias al proxy: la cookie de sesión (SameSite=Strict)
// y el CSRF por doble envío funcionan igual que en producción. El backend debe correr con el perfil dev
// (escucha en 127.0.0.1:8080, cookies sin Secure porque aquí se usa HTTP).
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': { target: 'http://127.0.0.1:8080', changeOrigin: false },
    },
  },
  // `vite preview` (build de producción, con service worker) también usa el proxy para probar contra la API en el mismo origen.
  preview: {
    port: 4173,
    proxy: { '/api': { target: 'http://127.0.0.1:8080', changeOrigin: false } },
  },
  test: {
    environment: 'node',
    include: ['src/**/*.test.ts'],
    css: true, // la prueba de contraste lee styles.css real (?raw)
  },
})
