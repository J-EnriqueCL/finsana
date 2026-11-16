import { Bar, BarChart, CartesianGrid, Cell, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import type { CategoriaTotal } from '../api/tipos'
import { etiqueta, mostrarImporte } from '../util/formato'

/** Gráfica de totales por categoría. Se carga solo al abrir el detalle del mes (así Inicio no descarga la librería de gráficas). */
export default function GraficaCategorias({ categorias }: { categorias: CategoriaTotal[] }) {
  const datos = categorias.map((c) => ({
    nombre: etiqueta(c.categoria),
    total: Number(c.total), // solo para dibujar; los importes mostrados salen de la cadena original
    tipo: c.tipo,
  }))
  return (
    <div className="grafica" role="img" aria-label="Totales por categoría del mes">
      <ResponsiveContainer width="100%" height={240}>
        <BarChart data={datos} margin={{ top: 8, right: 8, bottom: 8, left: 0 }}>
          <CartesianGrid strokeDasharray="3 3" />
          <XAxis dataKey="nombre" interval={0} angle={-30} textAnchor="end" height={70} tick={{ fontSize: 12 }} />
          <YAxis tick={{ fontSize: 12 }} width={60} />
          <Tooltip formatter={(v) => mostrarImporte(String(v))} />
          <Bar dataKey="total">
            {datos.map((d, i) => (
              <Cell key={i} fill={d.tipo === 'INGRESO' ? '#047857' : '#b45309'} />
            ))}
          </Bar>
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}
