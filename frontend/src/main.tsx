import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './App'
import { registrarServiceWorker } from './pwa/registrar'
import { iniciarTema } from './diseno/tema'
import { esNativo } from './api/transporte'
import './styles.css'

iniciarTema() // antes de pintar: el tema elegido (o el del sistema) se aplica sin parpadeo
if (esNativo()) document.documentElement.classList.add('app-nativa') // los márgenes seguros ya los aplica la pantalla nativa

createRoot(document.getElementById('raiz')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)

registrarServiceWorker()
