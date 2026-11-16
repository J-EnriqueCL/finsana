import { describe, expect, it } from 'vitest'
import { aCentavos, activosTotales, deCentavos, esCero, esMayor, esPositivo, otrosBienesDe, restar, sonIguales, sumar } from './importes'

describe('importes exactos', () => {
  it('suma sin errores de coma flotante', () => {
    expect(sumar('0.10', '0.20')).toBe('0.30')
    expect(sumar('999999999999.99', '0.01')).toBe('1000000000000.00')
    expect(sumar('1200', '250.5', '3')).toBe('1453.50')
    expect(sumar()).toBe('0.00')
  })

  it('rechaza lo que no es un importe de hasta 2 decimales', () => {
    expect(sumar('1', 'abc')).toBeNull()
    expect(sumar('1.234')).toBeNull()
    expect(aCentavos('')).toBeNull()
    expect(aCentavos('1e3')).toBeNull()
  })

  it('acepta coma decimal y negativos', () => {
    expect(aCentavos('12,5')).toBe(1250n)
    expect(restar('100', '250.75')).toBe('-150.75')
    expect(deCentavos(-5n)).toBe('-0.05')
    expect(deCentavos(0n)).toBe('0.00')
  })

  it('distingue cero, positivo y comparaciones, sin importar cómo se escriba', () => {
    expect(esCero('0')).toBe(true)
    expect(esCero('0.00')).toBe(true)
    expect(esCero('0.01')).toBe(false)
    expect(esCero('x')).toBe(false)
    expect(esPositivo('0.01')).toBe(true)
    expect(esPositivo('0')).toBe(false)
    expect(sonIguales('150', '150.00')).toBe(true)
    expect(esMayor('3000.01', '3000')).toBe(true)
    expect(esMayor('3000', '3000.00')).toBe(false)
  })

  it('los activos totales suman líquido, inversiones y otros bienes, y NO la reserva', () => {
    // reserva de 3000 dentro de un líquido de 5000: no aparece en la suma
    expect(activosTotales('5000', '2000', '1000')).toBe('8000.00')
    expect(activosTotales('5000', '0', '0')).toBe('5000.00')
    expect(activosTotales('x', '0', '0')).toBeNull()
  })

  it('otros bienes implícitos de una posición guardada', () => {
    expect(otrosBienesDe('8000.00', '5000.00', '2000.00')).toBe('1000.00')
    expect(otrosBienesDe('7000.00', '5000.00', '2000.00')).toBe('0.00')
    expect(otrosBienesDe('6000.00', '5000.00', '2000.00')).toBeNull() // no cuadra: nunca se inventa un valor negativo
  })
})
