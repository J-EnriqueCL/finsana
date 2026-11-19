import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './App'
import { registrarServiceWorker } from './pwa/registrar'
import { iniciarTema } from './diseno/tema'
import './styles.css'

iniciarTema() // antes de pintar: el tema elegido (o el del sistema) se aplica sin parpadeo

createRoot(document.getElementById('raiz')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)

registrarServiceWorker()
