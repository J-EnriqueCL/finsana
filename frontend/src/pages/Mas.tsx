import { Link } from 'react-router-dom'
import { IconoAcceso, IconoAnalisis, IconoCierre, IconoPerfil, IconoRespaldo, IconoSiguiente } from '../components/Iconos'
import { esNativo } from '../api/transporte'
import * as svc from '../api/servicios'
import { useCarga } from '../components/ui'
import { leerCapacidades, tieneCapacidad } from '../api/capacidades'
import type { Perfil } from '../api/tipos'
import { accesoAnalisis } from '../util/perfil'
import { RUTA_FUNCIONES, funcionesDesactivadas } from '../util/modulos'
import type { ReactNode } from 'react'
import { RecordatorioExportacion } from '../components/RecordatorioExportacion'
import { SelectorDeTema } from '../diseno/componentes'
import { CON_CHAT, chatDisponible } from '../util/chatActivo'

/** Funciones de uso ocasional, agrupadas con una línea que explica para qué sirve cada una. Las rutas de siempre siguen vigentes. */
export function Mas() {
  // Si no se puede leer el perfil, se asume que no hay: la app se comporta como siempre (el análisis sigue accesible).
  const consulta = useCarga(svc.perfil, [])
  return <MasVista perfil={consulta.datos?.perfil ?? null} conCapacidad={leerCapacidades().personalizacion} conDerechos={tieneCapacidad('derechos')} conChat={chatDisponible()} ocultarApagadas={tieneCapacidad('disenoNuevo')} recordatorio={<RecordatorioExportacion enMas />} />
}

/**
 * El contenido de «Más». Sin la capacidad es el de siempre. Con ella (B4a): «Personalizar mi app», «Funciones desactivadas (n)» cuando hay alguna
 * apagada, y, con el análisis «No disponible», un acceso a los análisis ya guardados (que siguen siendo consultables).
 */
export function MasVista({ perfil, conCapacidad, conDerechos = false, conChat = false, ocultarApagadas = false, recordatorio = null }: { perfil: Perfil | null; conCapacidad: boolean; conDerechos?: boolean; conChat?: boolean; ocultarApagadas?: boolean; recordatorio?: ReactNode }) {
  const acceso = accesoAnalisis(perfil)
  const apagadas = conCapacidad ? funcionesDesactivadas(perfil) : []

  return (
    <section>
      <h1>Más</h1>
      <p className="nota">Herramientas que usas de vez en cuando.</p>
      {recordatorio}
      <h2 className="grupo-titulo">Tu app</h2>
      <ul className="opciones">
        <Opcion
          a="/mi-perfil"
          icono={<IconoPerfil />}
          titulo="Mi perfil"
          texto="Elige qué quieres usar y cómo quieres verlo. Solo cambia lo que se muestra, nunca tus resultados."
        />
        {conCapacidad && (
          <Opcion
            a="/personalizar"
            icono={<IconoPerfil />}
            titulo="Personalizar mi app"
            texto="Responde unas preguntas cortas y revisa la configuración que te proponemos antes de guardarla."
          />
        )}
        {apagadas.length > 0 && (
          <Opcion
            a={RUTA_FUNCIONES}
            icono={<IconoAnalisis />}
            titulo={`Funciones desactivadas (${apagadas.length})`}
            texto="Lo que apagaste no se borra: tus datos siguen guardados. Aquí puedes reactivarlo."
          />
        )}
      </ul>
      {conDerechos && (
        <>
          <h2 className="grupo-titulo">Tu acceso</h2>
          <ul className="opciones">
            <Opcion
              a="/mi-acceso"
              icono={<IconoAcceso />}
              titulo="Mi acceso"
              texto="Tu acceso para crear análisis nuevos: estado, compra, renovación y restauración. Ver y exportar tus datos no depende de esto."
            />
          </ul>
        </>
      )}
      {/* Chat financiero (Etapa 4): `CON_CHAT` es de CONSTRUCCIÓN, así que en el paquete normal (app personal) este bloque no existe. */}
      {CON_CHAT && conChat && (
        <>
          <h2 className="grupo-titulo">Chat</h2>
          <ul className="opciones">
            <Opcion
              a="/chat"
              icono={<IconoAnalisis />}
              titulo="Chat financiero"
              texto="Pregunta qué pasa si gastas un importe en un mes. Tus importes no salen de tu teléfono."
            />
          </ul>
        </>
      )}
      <h2 className="grupo-titulo">Tu mes y tus datos</h2>
      <ul className="opciones">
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
        ) : ocultarApagadas ? null : (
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
                {conCapacidad && (
                  <Link className="boton secundario" to="/analisis" data-acceso="analisis-guardados">
                    Ver análisis guardados
                  </Link>
                )}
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
      <SelectorDeTema />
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
