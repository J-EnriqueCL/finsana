// Tipos de los DTO REALES del backend (ver docs/api.md y los *Api.kt). Los importes y ratios de dominio llegan y se
// envían como CADENAS decimales ("150.50"): nunca se convierten a number para calcular, solo para mostrarlos.

export type Decimal = string
export type Mes = string // YYYY-MM
export type Fecha = string // YYYY-MM-DD

export type TipoMovimiento = 'INGRESO' | 'GASTO' | 'PAGO_DEUDA'
export type TipoActivo = 'LIQUIDO' | 'INVERSION' | 'INMUEBLE' | 'VEHICULO' | 'OTRO'
export type TipoDeuda = 'TARJETA_CREDITO' | 'PRESTAMO_PERSONAL' | 'HIPOTECARIA' | 'VEHICULAR' | 'EDUCATIVA' | 'OTRA'
export type EstadoPeriodo = 'ABIERTO' | 'CERRADO'
export type ProcedenciaSaldos = 'DECLARADO_USUARIO' | 'CONFIRMADO_USUARIO'

export interface DetalleError {
  campo: string
  mensaje: string
}

export interface ErrorApi {
  codigo: string
  mensaje: string
  detalles: DetalleError[]
}

// --- auth
export interface Usuario {
  id: number
  email: string
  nombre: string
}
export interface CsrfRespuesta {
  headerName: string
  token: string
}

// --- catálogo y contexto
export interface Contexto {
  fechaNegocio: Fecha
  zonaHoraria: string
}
export interface CategoriaCatalogo {
  codigo: string
  tipo: TipoMovimiento
  esencial: boolean
}
export interface Catalogo {
  tiposMovimiento: TipoMovimiento[]
  categorias: CategoriaCatalogo[]
  tiposActivo: TipoActivo[]
  tiposDeuda: TipoDeuda[]
}

// --- movimientos
export interface Movimiento {
  id: number
  tipo: TipoMovimiento
  monto: Decimal
  fecha: Fecha
  categoria: string | null
  deudaId: number | null
  concepto: string | null
  creadoEn: string
  actualizadoEn: string
}
export interface MovimientoSolicitud {
  tipo: TipoMovimiento
  monto: Decimal
  fecha: Fecha
  categoria?: string
  deudaId?: number
  concepto?: string
}
export interface ResumenFiltrado {
  ingresosNetos: Decimal
  gastosConsumo: Decimal
  pagosDeudaReales: Decimal
  cantidad: number
}
export interface PaginaMovimientos {
  elementos: Movimiento[]
  pagina: number
  tamano: number
  total: number
  totalPaginas: number
  resumenFiltrado: ResumenFiltrado
}

// --- periodos
export interface Posicion {
  activosTotales: Decimal
  activosLiquidos: Decimal
  inversiones: Decimal
  reservaEmergencia: Decimal
  saldoDeudas: Decimal
  pasivosRegistrados: Decimal
  pasivosTotales: Decimal
  patrimonio: Decimal
  cuotasPrevistas: Decimal
}
export interface SaldoPeriodo {
  fechaSaldo: Fecha
  capturadoEn: string
  procedencia: ProcedenciaSaldos
  requiereReconfirmacion: boolean
  gastoEsencialEstimado: Decimal | null
  posicion: Posicion
}
export interface Motivo {
  codigo: string
  mensaje: string
}
export interface Periodo {
  mes: Mes
  estado: EstadoPeriodo
  cerradoEn: string | null
  saldos: SaldoPeriodo | null
  suficiencia: { suficiente: boolean; motivos: Motivo[] }
}
export interface SaldosSugeridos {
  mes: Mes
  origen: string
  fechaConsulta: Fecha
  actualizadoMasAntiguo: string | null
  posicion: Posicion
}
export interface Indicador {
  valor: Decimal | null
  motivo: string | null
  mensaje: string | null
}
export interface CategoriaTotal {
  categoria: string
  tipo: TipoMovimiento
  esencial: boolean
  total: Decimal
}
export interface ResumenPeriodo {
  mes: Mes
  estado: EstadoPeriodo
  parcial: boolean
  ingresosNetos: Decimal
  gastosConsumo: Decimal
  pagosDeudaReales: Decimal
  egresosTotales: Decimal
  excedente: Decimal
  tasaExcedente: Indicador
  porCategoria: CategoriaTotal[]
  cantidadMovimientos: number
}
export interface SaldosSolicitud {
  fechaSaldo: Fecha
  procedencia: ProcedenciaSaldos
  activosTotales: Decimal
  activosLiquidos: Decimal
  inversiones: Decimal
  reservaEmergencia: Decimal
  saldoDeudas: Decimal
  pasivosRegistrados: Decimal
  cuotasPrevistas: Decimal
  gastoEsencialEstimado?: Decimal
}

// --- patrimonio
export interface Deuda {
  id: number
  nombre: string
  tipo: TipoDeuda
  saldoActual: Decimal
  pagoMensual: Decimal
  tasaInteresAnual: Decimal | null
  activa: boolean
}
export interface DeudaNueva {
  nombre: string
  tipo: TipoDeuda
  saldoActual: Decimal
  pagoMensual: Decimal
  tasaInteresAnual?: Decimal
  activa: boolean
}
export interface DeudaEdicion {
  nombre: string
  tipo: TipoDeuda
  pagoMensual: Decimal
  tasaInteresAnual?: Decimal
  activa: boolean
}
export interface Activo {
  id: number
  nombre: string
  tipo: TipoActivo
  valor: Decimal
  esReservaEmergencia: boolean
}
export interface Pasivo {
  id: number
  nombre: string
  monto: Decimal
}

// --- análisis
export type NivelSalud = 'CRITICA' | 'BAJA' | 'MEDIA' | 'BUENA' | 'EXCELENTE'
export type NivelRiesgo = 'BAJO' | 'MEDIO' | 'ALTO'
export interface Puntaje<N> {
  puntaje: Decimal
  puntajeOriginal: Decimal
  nivel: N
}
export interface ResultadoAnalisis {
  salud: Puntaje<NivelSalud>
  riesgo: Puntaje<NivelRiesgo>
}
export interface AnalisisResumen {
  id: number
  periodo: Mes
  creadoEn: string
  versionModelo: string
  resultado: ResultadoAnalisis
  hayAlertas: boolean
}
export interface PaginaAnalisis {
  elementos: AnalisisResumen[]
  pagina: number
  tamano: number
  total: number
  totalPaginas: number
}
export interface IndicadorEntrada {
  variableFcl: string
  valorOriginal: Decimal
  valorEvaluado: Decimal
  recortado: boolean
}
export interface ExplicacionIndicador extends IndicadorEntrada {
  significado: string
  universoMinimo: Decimal
  universoMaximo: Decimal
  nota: string
}
export interface ReglaActivada {
  bloque: string
  numero: number
  grado: Decimal
}
export interface Recomendacion {
  codigo: string
  prioridad: number
  tipo: 'ALERTA' | 'ACCION' | 'INFORMATIVA'
  categoria: string
  titulo: string
  explicacion: string
  evidencia: Record<string, string>
}
export interface Analisis {
  id: number
  periodo: Mes
  creadoEn: string
  versionModelo: string
  huellaModelo: string
  resultado: ResultadoAnalisis
  hayAlertas: boolean
  datos: {
    periodoCerradoEn: string
    saldos: { fechaSaldo: Fecha; capturadoEn: string; procedencia: ProcedenciaSaldos }
    flujo: {
      ingresosNetos: Decimal
      gastosConsumo: Decimal
      pagosDeudaReales: Decimal
      egresosTotales: Decimal
      excedente: Decimal
    }
    patrimonio: Posicion
    referenciaGasto: {
      metodo: string
      mesesUtilizados: Mes[]
      gastoEsencialMensual: Decimal
      cuotasPrevistas: Decimal
      gastoReferenciaMensual: Decimal
    }
  }
  indicadores: {
    tasaExcedente: IndicadorEntrada
    cargaDeuda: IndicadorEntrada
    coberturaEmergencia: IndicadorEntrada
    deudaActivos: Indicador
  }
  explicacion: {
    porIndicadores: ExplicacionIndicador[]
    trazaInferencia: { origen: string; descripcion: string; reglas: ReglaActivada[] } | null
    limitaciones: string[]
  }
  recomendaciones: Recomendacion[]
}

// --- requisitos del análisis (solo lectura: GET /periodos/{mes}/requisitos-analisis)
export type FuenteReferencia = 'PROMEDIO_TRES_MESES_CERRADOS' | 'ESTIMADO_USUARIO' | 'FALTA_ESTIMADO'
export type RevisionGastoBasico = 'BASICO_SUGERIDO' | 'POR_REVISAR'

export interface RequisitosAnalisis {
  mes: Mes
  mesTerminado: boolean
  estado: EstadoPeriodo
  cerradoEn: string | null
  fechaSaldoEsperada: Fecha
  movimientos: {
    cantidad: number
    ingresosNetos: Decimal
    gastosConsumo: Decimal
    pagosDeudaReales: Decimal
    egresosTotales: Decimal
    excedente: Decimal
  }
  saldos: SaldoPeriodo | null
  suficiencia: { suficiente: boolean; motivos: Motivo[] }
  historial: {
    meses: Array<{ mes: Mes; estado: EstadoPeriodo | null }>
    todosCerrados: boolean
    promedioEsencial: Decimal | null
  }
  gastosBasicosDelMes: {
    total: Decimal
    porCategoria: Array<{ categoria: string; revision: RevisionGastoBasico; total: Decimal; cantidad: number }>
  }
  referencia: {
    fuente: FuenteReferencia
    disponible: boolean
    metodo: 'PROMEDIO_TRES_MESES_CERRADOS' | 'ESTIMADO_USUARIO' | null
    mesesUtilizados: Mes[]
    gastoEsencialMensual: Decimal | null
    cuotasPrevistas: Decimal | null
    gastoReferenciaMensual: Decimal | null
    motivo: string | null
    mensaje: string | null
  }
  puedeAnalizar: boolean
  motivos: Motivo[]
  listoParaCerrar: boolean
}

// --- perfil financiero (solo preferencias: no cambia fórmulas, resultados ni recomendaciones)
export type EnfoqueFinanciero = 'CONTROL_GASTOS' | 'DEUDAS' | 'RESERVA' | 'AHORRO' | 'COMPLETO'
export type VistaPreferida = 'SENCILLA' | 'DETALLADA'
export type NivelExplicacion = 'UNA_ACCION' | 'VARIAS_OPCIONES' | 'SOLO_ALERTAS'
export type ModuloPerfil = 'moduloGastos' | 'moduloDeudas' | 'moduloReserva' | 'moduloInversiones' | 'moduloAnalisis'

export interface BorradorPerfil {
  enfoque: EnfoqueFinanciero
  vista: VistaPreferida
  explicacion: NivelExplicacion
  moduloGastos: boolean
  moduloDeudas: boolean
  moduloReserva: boolean
  moduloInversiones: boolean
  moduloAnalisis: boolean
}
export interface Perfil extends BorradorPerfil {
  creadoEn: string
  actualizadoEn: string
}
/** `configurado: false` y `perfil: null` = sin perfil: la app se comporta como siempre. */
export interface PerfilConsulta {
  configurado: boolean
  perfil: Perfil | null
}
