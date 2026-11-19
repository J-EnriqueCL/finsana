import type { ReactNode } from 'react'
import { IconoAviso, IconoCheck } from '../components/Iconos'
import { ETIQUETA_TEMA, TEMAS, useTema, type Tema } from './tema'

/** Componentes base del sistema de diseño (alcance C). Solo presentación: no piden datos ni calculan nada. */

export function Tarjeta({ titulo, acciones, children, clase = '' }: { titulo?: ReactNode; acciones?: ReactNode; children: ReactNode; clase?: string }) {
  return (
    <section className={`tarjeta-base ${clase}`.trim()}>
      {(titulo || acciones) && (
        <header className="tarjeta-base-cabecera">
          {titulo && <h2>{titulo}</h2>}
          {acciones}
        </header>
      )}
      {children}
    </section>
  )
}

export type Tono = 'ok' | 'alerta' | 'info' | 'neutro'

/** Etiqueta con tono. El tono nunca va solo en el color: siempre hay texto, y un icono en «ok» y «alerta». */
export function Etiqueta({ tono = 'neutro', children }: { tono?: Tono; children: ReactNode }) {
  return (
    <span className={`etiqueta etiqueta-${tono}`}>
      {tono === 'ok' && <IconoCheck />}
      {tono === 'alerta' && <IconoAviso />}
      {children}
    </span>
  )
}

/** Una cifra con su rótulo, para indicadores compactos. La cifra llega ya formateada. */
export function CifraClave({ rotulo, cifra, nota, tono }: { rotulo: string; cifra: ReactNode; nota?: ReactNode; tono?: Tono }) {
  return (
    <div className="cifra-clave">
      <span className="cifra-clave-rotulo">{rotulo}</span>
      <span className="cifra-clave-valor">{cifra}</span>
      {tono && nota ? <Etiqueta tono={tono}>{nota}</Etiqueta> : nota ? <small>{nota}</small> : null}
    </div>
  )
}

/** Elección de apariencia: igual que el teléfono, claro u oscuro. */
export function SelectorDeTema() {
  const { tema, elegir, persistente } = useTema()
  return <SelectorDeTemaVista tema={tema} alElegir={elegir} persistente={persistente} />
}

export function SelectorDeTemaVista({ tema, alElegir, persistente = true }: { tema: Tema; alElegir: (t: Tema) => void; persistente?: boolean }) {
  return (
    <fieldset className="selector-tema" data-selector="tema">
      <legend>Apariencia</legend>
      <div className="selector-tema-opciones">
        {TEMAS.map((t) => (
          <label key={t} className={tema === t ? 'activa' : undefined}>
            <input type="radio" name="tema" value={t} checked={tema === t} onChange={() => alElegir(t)} />
            <span>{ETIQUETA_TEMA[t]}</span>
          </label>
        ))}
      </div>
      {!persistente && <small data-tema-sin-guardar>La elección vale mientras la app esté abierta.</small>}
    </fieldset>
  )
}
