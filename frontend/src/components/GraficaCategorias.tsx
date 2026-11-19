import { Bar, BarChart, CartesianGrid, Cell, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import type { CategoriaTotal } from '../api/tipos'
import { useColoresDeGrafica } from '../diseno/coloresGrafica'
import { etiqueta, mostrarImporte } from '../util/formato'

/** Gráfica de totales por categoría. Se carga solo al abrir el detalle del mes (así Inicio no descarga la librería de gráficas). */
export default function GraficaCategorias({ categorias }: { categorias: CategoriaTotal[] }) {
  const c = useColoresDeGrafica() // los colores salen de los tokens del tema vigente (claro u oscuro)
  const datos = categorias.map((c) => ({
    nombre: etiqueta(c.categoria),
    total: Number(c.total), // solo para dibujar; los importes mostrados salen de la cadena original
    tipo: c.tipo,
  }))
  return (
    <div className="grafica" role="img" aria-label="Totales por categoría del mes">
      <ResponsiveContainer width="100%" height={240}>
        <BarChart data={datos} margin={{ top: 8, right: 8, bottom: 8, left: 0 }}>
          <CartesianGrid stroke={c.rejilla} strokeDasharray="3 3" />
          <XAxis dataKey="nombre" interval={0} angle={-30} textAnchor="end" height={70} tick={{ fontSize: 12, fill: c.eje }} />
          <YAxis tick={{ fontSize: 12, fill: c.eje }} width={60} />
          <Tooltip formatter={(v) => mostrarImporte(String(v))} contentStyle={{ background: c.superficie, color: c.texto, border: `1px solid ${c.rejilla}`, borderRadius: 8 }} />
          <Bar dataKey="total" isAnimationActive={false}>
            {datos.map((d, i) => (
              <Cell key={i} fill={d.tipo === 'INGRESO' ? c.ingreso : c.salida} />
            ))}
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}
