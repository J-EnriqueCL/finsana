import { Bar, CartesianGrid, ComposedChart, Line, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { useColoresDeGrafica } from '../diseno/coloresGrafica'
import type { PuntoDeTendencia } from '../diseno/presentacion'
import { mostrarImporte, nombreDelMes } from '../util/formato'

/**
 * Ingresos contra salidas por mes (barras) y resultado del mes (línea), de los últimos meses. Cada cifra es la que entrega la capa de datos para ese
 * mes. Se carga solo cuando hay con qué dibujar (así Inicio sin movimientos no descarga la librería de gráficas). Sin animaciones.
 */
export default function TendenciaDelMes({ puntos }: { puntos: PuntoDeTendencia[] }) {
  const c = useColoresDeGrafica()
  const datos = puntos.map((p) => ({ ...p, nombre: nombreDelMes(p.mes).slice(0, 3) }))
  return (
    <div className="grafica grafica-tendencia" role="img" aria-label="Ingresos, salidas y resultado de los últimos meses. Las cifras están en la tabla de abajo.">
      <ResponsiveContainer width="100%" height={200}>
        <ComposedChart data={datos} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
          <CartesianGrid stroke={c.rejilla} strokeDasharray="3 3" vertical={false} />
          <XAxis dataKey="nombre" tick={{ fontSize: 12, fill: c.eje }} stroke={c.rejilla} tickLine={false} />
          <YAxis hide />
          <Tooltip
            formatter={(_v, nombre, item) => {
              const p = item.payload as PuntoDeTendencia
              return [mostrarImporte(nombre === 'Ingresos' ? p.ingresos : nombre === 'Salidas' ? p.salidas : p.resultado), nombre]
            }}
            contentStyle={{ background: c.superficie, color: c.texto, border: `1px solid ${c.rejilla}`, borderRadius: 8 }}
          />
          <Bar dataKey="graficoIngresos" name="Ingresos" fill={c.ingreso} radius={[4, 4, 0, 0]} isAnimationActive={false} />
          <Bar dataKey="graficoSalidas" name="Salidas" fill={c.salida} radius={[4, 4, 0, 0]} isAnimationActive={false} />
          <Line dataKey="graficoResultado" name="Resultado" stroke={c.resultado} strokeWidth={2} dot={{ r: 3, fill: c.resultado }} isAnimationActive={false} />
        </ComposedChart>
      </ResponsiveContainer>
      <ul className="leyenda" aria-hidden="true">
        <li><span className="muestra" style={{ background: c.ingreso }} /> Ingresos</li>
        <li><span className="muestra" style={{ background: c.salida }} /> Salidas</li>
        <li><span className="muestra linea" style={{ background: c.resultado }} /> Resultado</li>
      </ul>
    </div>
  )
}
