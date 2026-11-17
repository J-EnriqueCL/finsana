import { Link } from 'react-router-dom'
import { IconoAnalisis, IconoCierre, IconoRespaldo, IconoSiguiente } from '../components/Iconos'
import { esNativo } from '../api/transporte'
import * as svc from '../api/servicios'
import { useCarga } from '../components/ui'
import { leerCapacidades } from '../api/capacidades'
import { accesoAnalisis } from '../util/perfil'
import type { ReactNode } from 'react'

/** Funciones de uso ocasional, agrupadas con una línea que explica para qué sirve cada una. Las rutas de siempre siguen vigentes. */
export function Mas() {
  // Si no se puede leer el perfil, se asume que no hay: la app se comporta como siempre (el análisis sigue accesible).
  const consulta = useCarga(svc.perfil, [])
  const acceso = accesoAnalisis(consulta.datos?.perfil ?? null)

  return (
    <section>
      <h1>Más</h1>
      <p className="nota">Herramientas que usas de vez en cuando.</p>
      <ul className="opciones">
        <Opcion
          a="/mi-perfil"
          icono={<IconoAnalisis />}
          titulo="Mi perfil"
          texto="Elige qué quieres usar y cómo quieres verlo. Solo cambia lo que se muestra, nunca tus resultados."
        />
        {leerCapacidades().personalizacion && (
          <Opcion
            a="/personalizar"
            icono={<IconoAnalisis />}
            titulo="Personalizar mi app"
            texto="Responde unas preguntas cortas y revisa la configuración que te proponemos antes de guardarla."
          />
        )}
        <Opcion
          a="/periodos"
          icono={<IconoCierre />}
          titulo="Cerrar mes y saldos"
          texto="Confirma que un mes está completo y declara tus saldos al cierre. Es lo que permite analizarlo."
        />
        {acceso.disponible ? (
          <Opcion
            a="/analisis"
            icono={<IconoAnalisis />}
            titulo="Análisis de mi situación"
            texto="Una evaluación educativa de un mes cerrado, con recomendaciones generales. No es asesoría personalizada."
          />
        ) : (
          <li data-no-disponible="analisis">
            <div className="opcion no-disponible">
              <span className="opcion-icono">
                <IconoAnalisis />
              </span>
              <span className="opcion-texto">
                <strong>Análisis de mi situación · No disponible</strong>
                <small>{acceso.explicacion}</small>
                <Link className="boton secundario" to="/mi-perfil?activar=analisis">
                  Activar lo que falta
                </Link>
              </span>
            </div>
          </li>
        )}
        {esNativo() && (
          <Opcion
            a="/respaldo"
            icono={<IconoRespaldo />}
            titulo="Respaldo"
            texto="Guarda una copia de tus datos y preferencias en un archivo, o restaura una anterior."
          />
        )}
      </ul>
    </section>
  )
}

function Opcion({ a, icono, titulo, texto }: { a: string; icono: ReactNode; titulo: string; texto: string }) {
  return (
    <li>
      <Link className="opcion" to={a}>
        <span className="opcion-icono">{icono}</span>
        <span className="opcion-texto">
          <strong>{titulo}</strong>
          <small>{texto}</small>
        </span>
        <IconoSiguiente />
      </Link>
    </li>
  )
}
