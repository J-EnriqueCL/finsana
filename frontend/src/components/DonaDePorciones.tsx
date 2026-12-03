import { useRef, useState } from 'react'
import { Cell, Pie, PieChart, ResponsiveContainer } from 'recharts'
import { HUECO_PORCENTAJE, useAjusteDelTotal } from '../diseno/ajusteDelTotal'
import { useLeyendaQueCabe } from '../diseno/leyendaDeDona'
import { textoAccesibleDelPastel, type Pastel, type Porcion } from '../diseno/pastel'
import { mostrarImporte } from '../util/formato'

/** Lo que cambia entre una dona y otra: de qué es el total y cómo se dice. */
export interface TextosDeLaDona {
  /** Clave que se pone en `data-dona` (para las pruebas y los estilos): «salidas», «activos». */
  clave: string
  /** Rótulo pequeño del centro: «Salidas del mes». */
  centro: string
  /** Encabezado de la alternativa en texto: «Salidas del mes». */
  encabezado: string
  /** Cómo se completa «… de {esto}»: «tus salidas del mes», «lo que tienes». */
  deQue: string
}

export const TEXTOS_DE_SALIDAS: TextosDeLaDona = { clave: 'salidas', centro: 'Salidas del mes', encabezado: 'Salidas del mes', deQue: 'tus salidas del mes' }
export const TEXTOS_DE_ACTIVOS: TextosDeLaDona = { clave: 'activos', centro: 'Todo lo que tienes', encabezado: 'Todo lo que tienes', deQue: 'lo que tienes' }
export const TEXTOS_DE_DEUDAS: TextosDeLaDona = { clave: 'deudas', centro: 'Todo lo que debes', encabezado: 'Todo lo que debes', deQue: 'lo que debes' }

/**
 * Una dona de porciones («¿A dónde fue tu dinero este mes?» en Inicio, «Lo que tienes» en Mis cuentas). Se carga solo cuando hay qué dibujar (así las pantallas
 * sin datos no descargan la librería de gráficas). Sin animaciones. La leyenda es la interacción principal y funciona al tocar (no depende de pasar el cursor):
 * tocar una fila o una porción la resalta y muestra su detalle debajo; volver a tocar la suelta. La alternativa en texto lleva todas las cifras. Cada porción
 * lleva su nombre, su importe y su porcentaje escritos: el color nunca va solo.
 */
/** Tamaño del total del centro según su largo, para que un importe grande no se parta ni se salga del hueco de la dona (0 = normal, 3 = el más chico). */
export function tamanoDelTotal(textoMostrado: string): 0 | 1 | 2 | 3 {
  const n = textoMostrado.length
  return n <= 10 ? 0 : n <= 13 ? 1 : n <= 16 ? 2 : 3
}

export default function DonaDePorciones({ pastel, textos = TEXTOS_DE_SALIDAS }: { pastel: Pastel; textos?: TextosDeLaDona }) {
  const [elegida, setElegida] = useState<string | null>(null)
  const alternar = (clave: string) => setElegida((actual) => (actual === clave ? null : clave))
  const datos = pastel.porciones.map((p) => ({ clave: p.clave, valor: Number(p.centavos) })) // solo para dibujar
  const porcion = pastel.porciones.find((p) => p.clave === elegida) ?? null
  const grafico = useRef<HTMLDivElement>(null)
  const total = useRef<HTMLElement>(null)
  useAjusteDelTotal(grafico, total, mostrarImporte(pastel.total))
  const leyenda = useRef<HTMLUListElement>(null)
  useLeyendaQueCabe(leyenda, pastel.porciones.map((p) => `${p.nombre} ${p.importe} ${p.porcentajeTexto}`).join('|'))

  return (
    <div className="dona" data-dona={textos.clave}>
      <div ref={grafico} className="dona-grafico" role="img" aria-label={textoAccesibleDelPastel(pastel, mostrarImporte, textos.encabezado)}>
        <ResponsiveContainer width="100%" height={240}>
          <PieChart>
            <Pie
              data={datos}
              dataKey="valor"
              nameKey="clave"
              innerRadius={`${HUECO_PORCENTAJE}%`}
              outerRadius="100%"
              startAngle={90}
              endAngle={-270}
              paddingAngle={1}
              stroke="var(--superficie)"
              isAnimationActive={false}
              onClick={(_d, i) => alternar(datos[i].clave)}
            >
              {pastel.porciones.map((p) => (
                <Cell key={p.clave} fill={`var(--c-${p.color})`} fillOpacity={elegida !== null && elegida !== p.clave ? 0.3 : 1} />
              ))}
            </Pie>
          </PieChart>
        </ResponsiveContainer>
        <div className="dona-centro" aria-hidden="true">
          <small>{textos.centro}</small>
          <strong ref={total} className={`tam-${tamanoDelTotal(mostrarImporte(pastel.total))}`}>{mostrarImporte(pastel.total)}</strong>
        </div>
      </div>

      <ul ref={leyenda} className="dona-leyenda">
        {pastel.porciones.map((p) => (
          <li key={p.clave}>
            <button type="button" aria-pressed={elegida === p.clave} onClick={() => alternar(p.clave)} data-porcion={p.clave}>
              <span className="dona-muestra" style={{ ['--color' as string]: `var(--c-${p.color})` }} aria-hidden="true" />
              <span>{p.nombre}</span>
              <span className="dona-importe">{mostrarImporte(p.importe)}</span>
              <span className="dona-pct">{p.porcentajeTexto}</span>
            </button>
          </li>
        ))}
      </ul>

      <p className="dona-detalle" aria-live="polite" data-dona-detalle>
        {porcion ? detalleDe(porcion, textos.deQue) : 'Toca una porción para ver su detalle.'}
      </p>
    </div>
  )
}

export function detalleDe(p: Porcion, deQue: string): string {
  const base = `${p.nombre}: ${mostrarImporte(p.importe)}, ${p.porcentajeTexto} de ${deQue}.`
  if (p.incluye.length === 0) return base
  return `${base} Incluye ${p.incluye.map((x) => `${x.nombre} ${mostrarImporte(x.importe)}`).join(', ')}.`
}
