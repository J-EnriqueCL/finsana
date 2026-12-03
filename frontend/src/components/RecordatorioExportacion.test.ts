import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { StaticRouter } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import type { EstadoExportacion } from '../api/exportacion'
import { RecordatorioVista } from './RecordatorioExportacion'

const base: EstadoExportacion = { fase: 'INACTIVO', mensaje: null, detalle: null, ultima: null, diasDesdeUltima: null, recordar: false, motivo: null }
const html = (estado: EstadoExportacion, enMas: boolean) =>
  renderToStaticMarkup(createElement(StaticRouter, { location: '/' }, createElement(RecordatorioVista, { estado, enMas, alPosponer: () => undefined })))

describe('RecordatorioVista', () => {
  it('sin motivo no muestra ningún aviso', () => {
    expect(html(base, false)).not.toContain('data-recordatorio-exportacion')
  })
  it('al primer acceso muestra el aviso con «Exportar ahora» y «Más tarde»', () => {
    const h = html({ ...base, recordar: true, motivo: 'PRIMER_ACCESO' }, false)
    expect(h).toContain('data-recordatorio-exportacion="PRIMER_ACCESO"')
    expect(h).toContain('Exportar ahora')
    expect(h).toContain('href="/respaldo"')
    expect(h).toContain('data-posponer-recordatorio')
    expect(h).toContain('Más tarde')
  })
  it('el aviso periódico dice cuántos días llevan sin exportar', () => {
    const h = html({ ...base, recordar: true, motivo: 'PERIODICO', diasDesdeUltima: 95, ultima: { en: 'x', tipo: 'legible', cifrada: false } }, false)
    expect(h).toContain('Hace 95 días')
  })
  it('en Más siempre se muestra la última exportación, aunque no toque recordar', () => {
    expect(html({ ...base, diasDesdeUltima: 12, ultima: { en: 'x', tipo: 'respaldo', cifrada: false } }, true)).toContain('Última exportación: hace 12 días.')
    expect(html(base, true)).toContain('Todavía no has exportado tus datos.')
    expect(html(base, false)).not.toContain('data-ultima-exportacion')
  })
  it('nada en el aviso bloquea ni oculta funciones: solo enlaza al respaldo', () => {
    const h = html({ ...base, recordar: true, motivo: 'PERIODICO', diasDesdeUltima: 100 }, true)
    expect(h).not.toContain('disabled')
  })
})
