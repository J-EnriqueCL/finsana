import { describe, expect, it } from 'vitest'
import fuenteDona from '../components/DonaDePorciones.tsx?raw'
import hoja from '../styles.css?raw'
import { CLASE_EN_DOS_RENGLONES, filaNoCabe } from './leyendaDeDona'

describe('la leyenda de la dona baja el importe solo si no cabe', () => {
  it('cabe: ninguna palabra partida y el importe en un renglón', () => {
    expect(filaNoCabe({ palabraPartida: false, renglonesDelImporte: 1 })).toBe(false)
  })

  it('no cabe: una palabra del nombre partida, o el importe en varios renglones', () => {
    expect(filaNoCabe({ palabraPartida: true, renglonesDelImporte: 1 })).toBe(true)
    expect(filaNoCabe({ palabraPartida: false, renglonesDelImporte: 2 })).toBe(true)
    expect(filaNoCabe({ palabraPartida: true, renglonesDelImporte: 3 })).toBe(true)
  })

  it('la dona aplica la medición a su leyenda', () => {
    expect(fuenteDona).toMatch(/useLeyendaQueCabe\(leyenda, /)
    expect(fuenteDona).toMatch(/<ul ref=\{leyenda\} className="dona-leyenda">/)
  })

  it('en dos renglones el nombre y el porcentaje quedan arriba y el importe debajo, entero', () => {
    expect(CLASE_EN_DOS_RENGLONES).toBe('en-dos-renglones')
    expect(hoja).toMatch(/\.dona-leyenda button\.en-dos-renglones\s*{[^}]*grid-template-areas:\s*'muestra nombre pct'\s*'\. importe importe'/)
    expect(hoja).toMatch(/\.dona-leyenda button\.en-dos-renglones \.dona-importe\s*{[^}]*grid-area:\s*importe/)
  })

  it('la fila de siempre no cambia: todas las reglas nuevas exigen la clase', () => {
    expect(hoja).toMatch(/\.dona-leyenda button\s*{[^}]*grid-template-columns:\s*auto 1fr auto auto;/)
    expect(hoja.match(/grid-template-areas:\s*'muestra nombre pct'/g)?.length).toBe(1)
  })
})
