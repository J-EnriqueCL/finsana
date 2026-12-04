import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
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

// ------------------------------------------------------------------------------------------------ rediseño, fase 1 (docs/plan-rediseño-visual.md §6.4)

/** Acceso rápido: toda la tarjeta se toca; icono y pocas palabras. `a` navega; sin `a`, es un botón. */
export function AccesoRapido({ icono, texto, a, alTocar, tono = 'primario' }: { icono: ReactNode; texto: string; a?: string; alTocar?: () => void; tono?: 'primario' | 'asistente' }) {
  const clase = `acceso-rapido${tono === 'asistente' ? ' asistente-tono' : ''}`
  const cuerpo = (
    <>
      <span className="acceso-rapido-icono">{icono}</span>
      <span>{texto}</span>
    </>
  )
  return a ? (
    <Link className={clase} to={a}>
      {cuerpo}
    </Link>
  ) : (
    <button type="button" className={clase} onClick={alTocar}>
      {cuerpo}
    </button>
  )
}

/** La explicación a un toque: lo que no hace falta leer siempre. */
export function SaberMas({ resumen = 'Saber más', children }: { resumen?: string; children: ReactNode }) {
  return (
    <details className="saber-mas">
      <summary>{resumen}</summary>
      {children}
    </details>
  )
}

export function Chip({ activo, alTocar, children }: { activo?: boolean; alTocar: () => void; children: ReactNode }) {
  return (
    <button type="button" className="chip" aria-pressed={activo === undefined ? undefined : activo} onClick={alTocar}>
      {children}
    </button>
  )
}

/** Opción grande: la selección se marca con borde, fondo y una marca, no solo con color. */
export function TarjetaDeEleccion({ titulo, linea, icono, elegida, deshabilitada = false, alElegir }: { titulo: string; linea?: string; icono?: ReactNode; elegida: boolean; deshabilitada?: boolean; alElegir: () => void }) {
  return (
    <button type="button" className="tarjeta-eleccion" aria-pressed={elegida} disabled={deshabilitada} onClick={alElegir}>
      {icono}
      <span>
        <strong>{titulo}</strong>
        {linea && <small>{linea}</small>}
      </span>
      {elegida && (
        <span className="marca-eleccion">
          <IconoCheck />
        </span>
      )}
    </button>
  )
}

export function ControlSegmentado<T extends string>({ etiqueta, opciones, valor, alElegir }: { etiqueta: string; opciones: ReadonlyArray<readonly [T, string]>; valor: T; alElegir: (v: T) => void }) {
  return (
    <div className="segmentado" role="group" aria-label={etiqueta}>
      {opciones.map(([v, texto]) => (
        <button key={v} type="button" aria-pressed={v === valor} onClick={() => alElegir(v)}>
          {texto}
        </button>
      ))}
    </div>
  )
}

/** El título de una pantalla con su explicación larga a un toque, en «ⓘ». El texto no cambia: solo deja de ocupar la primera vista. */
export function TituloConInfo({ titulo, children }: { titulo: string; children: ReactNode }) {
  return (
    <div className="titulo-con-info">
      <h1>{titulo}</h1>
      <Info>{children}</Info>
    </div>
  )
}

export function Info({ resumen = 'Sobre esta pantalla', children }: { resumen?: string; children: ReactNode }) {
  return (
    <details className="info-pantalla">
      <summary>
        <span aria-hidden="true">ⓘ</span>
        <span className="solo-lectores">{resumen}</span>
      </summary>
      {children}
    </details>
  )
}

/** Barra de acción que se queda sobre la navegación inferior (cuestionario, formularios largos). */
export function BarraDeAccion({ children }: { children: ReactNode }) {
  return <div className="barra-accion">{children}</div>
}
