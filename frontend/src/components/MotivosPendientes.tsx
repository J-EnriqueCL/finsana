import { explicarMotivo, type ContextoMotivo, type DestinoAccion } from '../util/mensajes'

/**
 * Lo que falta o impide analizar, explicado con palabras sencillas y con una acción concreta por cada motivo. Los códigos técnicos
 * quedan en «Detalles técnicos» (para diagnóstico). No repite descargos: cada motivo se explica una sola vez.
 */
export function MotivosPendientes({
  codigos,
  contexto,
  alAccion,
  ignorar = [],
}: {
  codigos: string[]
  contexto: ContextoMotivo
  alAccion: (destino: DestinoAccion) => void
  /** Motivos que ya se están atendiendo en otra parte de la pantalla (por ejemplo, «el mes está abierto»). */
  ignorar?: string[]
}) {
  const visibles = codigos.filter((c) => !ignorar.includes(c))
  if (visibles.length === 0) return null
  return (
    <div className="caja alerta" role="alert">
      <ul className="pendientes">
        {visibles.map((c) => {
          const e = explicarMotivo(c, contexto)
          return (
            <li key={c}>
              <strong>{e.titulo}</strong>
              <p>{e.detalle}</p>
              {e.accion && (
                <button type="button" className="secundario" onClick={() => alAccion(e.accion!.destino)}>
                  {e.accion.texto}
                </button>
              )}
            </li>
          )
        })}
      </ul>
      <details className="tecnicos">
        <summary>Detalles técnicos</summary>
        <p>
          Códigos: <code>{visibles.join(', ')}</code>
        </p>
      </details>
    </div>
  )
}
