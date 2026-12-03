import type { ReactNode } from 'react'
import { Link, useParams } from 'react-router-dom'
import * as svc from '../api/servicios'
import type { Analisis, NivelExplicacion, Recomendacion, VistaPreferida } from '../api/tipos'
import { Aviso, Cargando, CajaError, Dato, MostrarIndicador, useCarga } from '../components/ui'
import { usePerfilPersonalizado } from '../hooks'
import { Etiqueta, type Tono } from '../diseno/componentes'
import { conclusionDelAnalisis } from '../diseno/conclusion'
import { tonoDeRiesgo, tonoDeSalud } from '../diseno/presentacion'
import { IconoAviso, IconoCheck } from '../components/Iconos'
import { conPunto, etiqueta, mostrarFecha, mostrarImporte, mostrarInstante, mostrarMes } from '../util/formato'
import { presentarRecomendaciones } from '../util/recomendaciones'
import { PorQueMeLoDicen, QueSignifica } from '../components/Explicacion'
import { CLAVE_POR_VARIABLE_FCL, nombreDelDato } from '../util/glosario'

export function AnalisisDetalle() {
  const { id } = useParams()
  const numero = Number(id)
  const analisis = useCarga(() => svc.analisis(numero), [numero])
  // Solo con la capacidad (B4b): el perfil decide la vista y el estilo de orientación. Sin ella, `perfil` es null y todo es como siempre.
  const { cargando: cargandoPerfil, perfil } = usePerfilPersonalizado()

  if (!Number.isInteger(numero) || numero <= 0) return <p className="estado">Identificador de análisis no válido.</p>
  return (
    <section>
      <p>
        <Link className="volver" to="/analisis">← Volver a análisis</Link>
      </p>
      {(analisis.cargando || cargandoPerfil) && <Cargando />}
      <CajaError error={analisis.error} alReintentar={analisis.recargar} />
      {analisis.error?.estado === 404 && <p className="caja info">Ese análisis no existe.</p>}
      {analisis.datos && !cargandoPerfil && <Contenido a={analisis.datos} vista={perfil?.vista ?? null} estilo={perfil?.explicacion ?? null} />}
    </section>
  )
}

/** Un indicador del motor: puntaje, barra con su marca, nivel en texto con su tono y una frase de qué mide. El nivel y el puntaje son los del motor. */
function Medidor({ clave, titulo, puntaje, nivel, tono, ayuda, inverso }: { clave: string; titulo: string; puntaje: string; nivel: string; tono: Tono; ayuda: string; inverso?: boolean }) {
  const n = Math.max(0, Math.min(100, Number(puntaje)))
  return (
    <div className="tarjeta medidor">
      <h2>{titulo}</h2>
      <p className="puntaje">
        {mostrarImporte(puntaje)} <small>/ 100</small>
      </p>
      <div
        className={`barra-medidor ${inverso ? 'inverso' : ''}`}
        role="img"
        aria-label={`${titulo}: ${mostrarImporte(puntaje)} de 100, nivel ${etiqueta(nivel)}`}
      >
        <span style={{ left: `${n}%` }} />
      </div>
      <div className="escala-medidor" aria-hidden="true">
        <span>0</span>
        <span>100</span>
      </div>
      <p className="medidor-nivel">
        Nivel: <Etiqueta tono={tono}>{etiqueta(nivel)}</Etiqueta>
      </p>
      <p className="nota">{ayuda}</p>
      <QueSignifica clave={clave} />
    </div>
  )
}

/** La conclusión en lenguaje llano: una frase hecha con los niveles del motor. No calcula ni aconseja nada que el motor no haya dicho. */
function ConclusionDelAnalisis({ a }: { a: Analisis }) {
  const c = conclusionDelAnalisis(a, a.periodo)
  return (
    <section className={`conclusion conclusion-${c.tono}`} aria-labelledby="conclusion-titulo" data-conclusion={c.tono}>
      <p className="conclusion-icono" aria-hidden="true">
        {c.tono === 'ok' ? <IconoCheck /> : c.tono === 'alerta' ? <IconoAviso /> : null}
      </p>
      <div>
        <h2 id="conclusion-titulo">{c.titulo}</h2>
        <p>{c.texto}</p>
      </div>
    </section>
  )
}

/** Una recomendación, con su número de prioridad original y la evidencia plegada, como siempre. */
function FilaRecomendacion({ rec }: { rec: Recomendacion }) {
  return (
    <li className={`fila recomendacion ${rec.tipo.toLowerCase()}`}>
      <div className="fila-principal">
        <strong>
          {rec.prioridad}. {rec.titulo}
        </strong>
        <Etiqueta tono={rec.tipo === 'ALERTA' ? 'alerta' : rec.tipo === 'ACCION' ? 'info' : 'neutro'}>{etiqueta(rec.tipo)}</Etiqueta>
      </div>
      <p>{rec.explicacion}</p>
      {Object.keys(rec.evidencia).length > 0 && (
        <PorQueMeLoDicen>
          <p>Esta recomendación sale de las reglas del análisis aplicadas a los datos de tu mes. Estos son los datos que la justifican:</p>
          <ul>
            {Object.entries(rec.evidencia).map(([k, v]) => (
              <li key={k}>
                {nombreDelDato(k)}: {v}
              </li>
            ))}
          </ul>
        </PorQueMeLoDicen>
      )}
    </li>
  )
}

/**
 * Las recomendaciones. Sin estilo (sin capacidad o sin perfil) y con «Varias opciones» es la lista de siempre. Con «Destacar una acción» o «Destacar solo lo
 * importante» (B4b) se agrupan en alertas (siempre completas y abiertas), acción destacada y resto. Todas siguen a un toque y conservan su prioridad.
 */
export function Recomendaciones({ recomendaciones, estilo }: { recomendaciones: readonly Recomendacion[]; estilo: NivelExplicacion | null }) {
  const p = presentarRecomendaciones(recomendaciones, estilo)
  // Sin ninguna recomendación y con un estilo del perfil (en los tres): el aviso defensivo. Sin estilo (sin capacidad) queda la lista vacía de siempre.
  if (p.vacio && estilo !== null) {
    return (
      <div data-recomendaciones="vacio">
        <p className="estado">Este análisis no generó recomendaciones.</p>
        <p className="nota">Que no haya recomendaciones no garantiza que tu situación financiera sea segura.</p>
      </div>
    )
  }
  if (p.modo === 'LISTA') {
    return (
      <ul className="lista">
        {p.todas.map((rec) => (
          <FilaRecomendacion key={rec.codigo} rec={rec} />
        ))}
      </ul>
    )
  }
  return (
    <div data-recomendaciones={estilo}>
      {p.alertas.length > 0 && (
        <div data-zona="alertas">
          <ul className="lista">
            {p.alertas.map((rec) => (
              <FilaRecomendacion key={rec.codigo} rec={rec} />
            ))}
          </ul>
        </div>
      )}
      {p.destacada && (
        <div data-zona="destacada">
          <p className="nota">
            <strong>Empieza por aquí</strong>
          </p>
          <ul className="lista">
            <FilaRecomendacion rec={p.destacada} />
          </ul>
        </div>
      )}
      {p.resto.length > 0 &&
        (p.restoPlegado ? (
          <details data-zona="resto">
            <summary>Otras recomendaciones ({p.resto.length})</summary>
            <ul className="lista">
              {p.resto.map((rec) => (
                <FilaRecomendacion key={rec.codigo} rec={rec} />
              ))}
            </ul>
          </details>
        ) : (
          <div data-zona="resto">
            <ul className="lista">
              {p.resto.map((rec) => (
                <FilaRecomendacion key={rec.codigo} rec={rec} />
              ))}
            </ul>
          </div>
        ))}
    </div>
  )
}

/**
 * Una sección técnica del análisis. Sin vista (sin capacidad o sin perfil) queda plegada con un resumen de dos líneas (Alcance E). Con vista (B4b): plegada en
 * «Sencilla» y abierta en «Detallada». No se quita ningún dato: el contenido está siempre, plegado o no.
 */
export function Seccion({ titulo, vista, resumen, children }: { titulo: string; vista: VistaPreferida | null; resumen?: string[]; children: ReactNode }) {
  if (vista === null) {
    // Sin vista elegida las secciones técnicas quedan plegadas, con un resumen de dos líneas a la vista; el contenido completo está a un toque.
    return (
      <details className="seccion-tecnica" data-seccion-tecnica={titulo}>
        <summary>
          <h2>{titulo}</h2>
          {resumen?.map((linea) => <small key={linea}>{linea}</small>)}
        </summary>
        {children}
      </details>
    )
  }
  return (
    <details className="seccion-analisis" open={vista === 'DETALLADA'} data-seccion={titulo}>
      <summary>
        <strong>{titulo}</strong>
      </summary>
      {children}
    </details>
  )
}

export function Contenido({ a, vista = null, estilo = null }: { a: Analisis; vista?: VistaPreferida | null; estilo?: NivelExplicacion | null }) {
  const f = a.datos.flujo
  const p = a.datos.patrimonio
  const r = a.datos.referenciaGasto
  return (
    <>
      <h1>
        Análisis #{a.id} · {mostrarMes(a.periodo)}
      </h1>
      <p className="nota">
        Calculado el {conPunto(mostrarInstante(a.creadoEn))} Es una fotografía inmutable: no cambia si después editas movimientos o saldos.
      </p>

      <ConclusionDelAnalisis a={a} />

      <div className="rejilla dos">
        <Medidor
          clave="salud"
          titulo="Salud financiera"
          puntaje={a.resultado.salud.puntaje}
          nivel={a.resultado.salud.nivel}
          tono={tonoDeSalud(a.resultado.salud.nivel)}
          ayuda="Qué tan sólida se ve tu situación con lo que registraste. Más alto es mejor."
        />
        <Medidor
          clave="riesgo"
          titulo="Riesgo financiero"
          puntaje={a.resultado.riesgo.puntaje}
          nivel={a.resultado.riesgo.nivel}
          tono={tonoDeRiesgo(a.resultado.riesgo.nivel)}
          ayuda="Qué tan expuesta se ve tu situación. Más bajo es mejor."
          inverso
        />
      </div>
      <p className="nota aviso-riesgo">
        El riesgo <strong>no</strong> es una probabilidad de impago ni una calificación crediticia. Los niveles usan cortes fijos del proyecto,
        no una escala validada.
      </p>
      {a.hayAlertas && <Aviso tono="alerta">Este análisis incluye alertas; revisa las recomendaciones de abajo aunque el puntaje parezca bueno.</Aviso>}

      <h2>Recomendaciones</h2>
      <p className="nota">Educativas y generales. No son asesoría financiera personalizada.</p>
      <Recomendaciones recomendaciones={a.recomendaciones} estilo={estilo} />

      <Seccion titulo="Indicadores que entraron al motor" vista={vista} resumen={resumenIndicadores(a)}>
      <table className="tabla">
        <thead>
          <tr>
            <th>Indicador</th>
            <th className="num">Original</th>
            <th className="num">Evaluado</th>
            <th>Recortado</th>
          </tr>
        </thead>
        <tbody>
          {a.explicacion.porIndicadores.map((i) => (
            <tr key={i.variableFcl}>
              <td>
                {i.significado}
                <br />
                <small>
                  Universo del modelo [{mostrarImporte(i.universoMinimo)}, {mostrarImporte(i.universoMaximo)}]. {i.nota}
                </small>
                <QueSignifica clave={CLAVE_POR_VARIABLE_FCL[i.variableFcl] ?? ''} />
              </td>
              <td className="num">{mostrarImporte(i.valorOriginal)}</td>
              <td className="num">{mostrarImporte(i.valorEvaluado)}</td>
              <td>{i.recortado ? 'Sí' : 'No'}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p>
        Deuda sobre activos (complementario, no alimenta el motor):{' '}
        <MostrarIndicador valor={a.indicadores.deudaActivos.valor} motivo={a.indicadores.deudaActivos.motivo} mensaje={a.indicadores.deudaActivos.mensaje} sufijo=" %" />
      </p>
      </Seccion>

      <Seccion titulo="Datos usados" vista={vista} resumen={resumenDatos(a)}>
      <p className="nota">
        Saldos al {mostrarFecha(a.datos.saldos.fechaSaldo)} ({etiqueta(a.datos.saldos.procedencia)}, capturados el {mostrarInstante(a.datos.saldos.capturadoEn)}). Mes
        cerrado el {conPunto(mostrarInstante(a.datos.periodoCerradoEn))}
      </p>
      <div className="rejilla">
        <Dato etiqueta="Ingresos netos" valor={mostrarImporte(f.ingresosNetos)} />
        <Dato etiqueta="Gastos de consumo" valor={mostrarImporte(f.gastosConsumo)} />
        <Dato etiqueta="Pagos de deuda reales" valor={mostrarImporte(f.pagosDeudaReales)} />
        <Dato etiqueta="Egresos totales" valor={mostrarImporte(f.egresosTotales)} />
        <Dato etiqueta="Excedente" valor={mostrarImporte(f.excedente)} destacado={Number(f.excedente) < 0 ? 'negativo' : 'positivo'} />
        <Dato etiqueta="Activos totales" valor={mostrarImporte(p.activosTotales)} />
        <Dato etiqueta="Reserva de emergencia" valor={mostrarImporte(p.reservaEmergencia)} />
        <Dato etiqueta="Pasivos totales" valor={mostrarImporte(p.pasivosTotales)} />
        <Dato etiqueta="Patrimonio" valor={mostrarImporte(p.patrimonio)} destacado={Number(p.patrimonio) < 0 ? 'negativo' : undefined} />
        <Dato etiqueta="Cuotas previstas" valor={mostrarImporte(p.cuotasPrevistas)} />
      </div>
      <p className="nota">
        Gasto de referencia mensual {mostrarImporte(r.gastoReferenciaMensual)} = gasto esencial {mostrarImporte(r.gastoEsencialMensual)} + cuotas previstas{' '}
        {mostrarImporte(r.cuotasPrevistas)}. Método: {etiqueta(r.metodo)}
        {r.mesesUtilizados.length > 0 ? ` (${r.mesesUtilizados.map(mostrarMes).join(', ')})` : ''}.
      </p>
      </Seccion>

      <Seccion titulo="Reglas activadas del motor" vista={vista} resumen={resumenReglas(a)}>
      {a.explicacion.trazaInferencia ? (
        <>
          <p className="nota">
            {a.explicacion.trazaInferencia.descripcion} El grado es la <strong>intensidad de activación</strong> de la regla (0 a 1), no una probabilidad.
          </p>
          <table className="tabla">
            <thead>
              <tr>
                <th>Bloque</th>
                <th className="num">Regla</th>
                <th className="num">Grado</th>
              </tr>
            </thead>
            <tbody>
              {a.explicacion.trazaInferencia.reglas.map((g) => (
                <tr key={`${g.bloque}-${g.numero}`}>
                  <td>{g.bloque}</td>
                  <td className="num">{g.numero}</td>
                  <td className="num">{g.grado}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      ) : (
        <p className="estado">La traza del motor no está disponible para este análisis.</p>
      )}
      </Seccion>

      <h2>Limitaciones</h2>
      <ul>
        {a.explicacion.limitaciones.map((l, i) => (
          <li key={i}>{l}</li>
        ))}
      </ul>

      <details className="ficha-tecnica">
        <summary>Ficha técnica</summary>
        <p className="nota">
          Modelo <code>{a.versionModelo}</code> · huella FCL <code>{a.huellaModelo.slice(0, 12)}…</code>
        </p>
      </details>
    </>
  )
}

/** Las dos líneas de resumen de cada sección técnica. Solo repiten lo que la sección muestra; no calculan nada nuevo. */
function resumenIndicadores(a: Analisis): string[] {
  const n = a.explicacion.porIndicadores.length
  const recortados = a.explicacion.porIndicadores.filter((i) => i.recortado).length
  return [
    `Los ${n} valores con los que el motor calculó tu salud y tu riesgo.`,
    recortados === 0
      ? 'Ninguno se salió del rango del modelo.'
      : recortados === 1
        ? '1 se salió del rango del modelo y se ajustó a su límite.'
        : `${recortados} se salieron del rango del modelo y se ajustaron a su límite.`,
  ]
}

function resumenDatos(a: Analisis): string[] {
  const f = a.datos.flujo
  const p = a.datos.patrimonio
  return [`Saldos al ${mostrarFecha(a.datos.saldos.fechaSaldo)} y movimientos de ${mostrarMes(a.periodo)}.`, `Excedente ${mostrarImporte(f.excedente)} · patrimonio ${mostrarImporte(p.patrimonio)}.`]
}

function resumenReglas(a: Analisis): string[] {
  const t = a.explicacion.trazaInferencia
  if (!t) return ['La traza del motor no está disponible para este análisis.']
  const n = t.reglas.length
  return [`${n} ${n === 1 ? 'regla se activó' : 'reglas se activaron'} en el cálculo.`, 'Cada una con su grado de activación, de 0 a 1.']
}
