import { useState } from 'react'
import { Cell, Pie, PieChart, ResponsiveContainer } from 'recharts'
import { textoAccesibleDelPastel, type PastelDeSalidas, type Porcion } from '../diseno/pastel'
import { mostrarImporte } from '../util/formato'

/**
 * La dona «¿A dónde fue tu dinero este mes?». Se carga solo cuando Inicio tiene qué dibujar (así Inicio sin movimientos no descarga la librería de gráficas).
 * Sin animaciones. La leyenda es la interacción principal y funciona al tocar (no depende de pasar el cursor): tocar una fila o una porción resalta esa porción y
 * muestra su detalle debajo; volver a tocar la suelta. La alternativa en texto lleva todas las cifras. Cada porción lleva su nombre, su importe y su porcentaje
 * escritos: el color nunca va solo.
 */
export default function DonaDeSalidas({ pastel }: { pastel: PastelDeSalidas }) {
  const [elegida, setElegida] = useState<string | null>(null)
  const alternar = (clave: string) => setElegida((actual) => (actual === clave ? null : clave))
  const datos = pastel.porciones.map((p) => ({ clave: p.clave, valor: Number(p.centavos) })) // solo para dibujar
  const porcion = pastel.porciones.find((p) => p.clave === elegida) ?? null

  return (
    <div className="dona" data-dona="salidas">
      <div className="dona-grafico" role="img" aria-label={textoAccesibleDelPastel(pastel, mostrarImporte)}>
        <ResponsiveContainer width="100%" height={240}>
          <PieChart>
            <Pie
              data={datos}
              dataKey="valor"
              nameKey="clave"
              innerRadius="62%"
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
          <small>Salidas del mes</small>
          <strong>{mostrarImporte(pastel.total)}</strong>
        </div>
      </div>

      <ul className="dona-leyenda">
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
        {porcion ? detalleDe(porcion) : 'Toca una porción para ver su detalle.'}
      </p>
    </div>
  )
}

function detalleDe(p: Porcion): string {
  const base = `${p.nombre}: ${mostrarImporte(p.importe)}, ${p.porcentajeTexto} de tus salidas del mes.`
  if (p.incluye.length === 0) return base
  return `${base} Incluye ${p.incluye.map((x) => `${x.nombre} ${mostrarImporte(x.importe)}`).join(', ')}.`
}
