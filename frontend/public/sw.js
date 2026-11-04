/*
 * Service worker de FinSana. Política (docs/frontend-pwa.md §5 y docs/frontend.md):
 *  - Cachea SOLO código estático del mismo origen (HTML de la app, JS, CSS, iconos, manifest) para que la aplicación abra rápido
 *    y sea instalable.
 *  - /api/** NUNCA se intercepta: ni se lee ni se guarda en caché; siempre va a la red. No hay operaciones offline ni cola de
 *    escrituras: sin red, las pantallas muestran su estado "sin conexión".
 *  - Solo GET. Solo respuestas 200 sin redirección. Estrategia "red primero" (siempre la versión más nueva si hay red) con la
 *    caché como respaldo del cascarón cuando no la hay.
 *  - Una versión nueva espera a que el usuario decida actualizar (mensaje ACTIVAR); no se recarga sola.
 */
const VERSION = 'finsana-shell-v1'
const SHELL = ['/', '/index.html', '/manifest.webmanifest', '/icons/icon-192.png', '/icons/icon-512.png']

self.addEventListener('install', (evento) => {
  evento.waitUntil(
    caches
      .open(VERSION)
      .then((cache) => cache.addAll(SHELL))
      .catch(() => undefined),
  )
})

self.addEventListener('activate', (evento) => {
  evento.waitUntil(
    caches
      .keys()
      .then((claves) => Promise.all(claves.filter((c) => c.startsWith('finsana-') && c !== VERSION).map((c) => caches.delete(c))))
      .then(() => self.clients.claim()),
  )
})

self.addEventListener('message', (evento) => {
  if (evento.data && evento.data.tipo === 'ACTIVAR') self.skipWaiting()
})

function esCodigoEstatico(peticion, url) {
  if (peticion.method !== 'GET') return false
  if (url.origin !== self.location.origin) return false
  if (url.pathname.startsWith('/api/')) return false // los datos financieros jamás pasan por la caché
  if (url.pathname === '/sw.js') return false
  return (
    peticion.mode === 'navigate' ||
    ['script', 'style', 'image', 'font', 'manifest'].includes(peticion.destination) ||
    url.pathname === '/manifest.webmanifest'
  )
}

self.addEventListener('fetch', (evento) => {
  const peticion = evento.request
  const url = new URL(peticion.url)
  if (!esCodigoEstatico(peticion, url)) return // sin respondWith: el navegador lo envía a la red tal cual

  evento.respondWith(
    fetch(peticion)
      .then((respuesta) => {
        if (respuesta.status === 200 && respuesta.type === 'basic' && !respuesta.redirected) {
          const copia = respuesta.clone()
          caches.open(VERSION).then((cache) => cache.put(peticion, copia))
        }
        return respuesta
      })
      .catch(() =>
        caches.match(peticion).then((guardada) => guardada || (peticion.mode === 'navigate' ? caches.match('/index.html') : Response.error())),
      ),
  )
})
