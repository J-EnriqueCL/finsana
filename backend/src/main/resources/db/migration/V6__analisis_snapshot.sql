-- V6: fotografía completa del análisis financiero y sus recomendaciones.
-- Migración EVOLUTIVA (no solo aditiva): renombra columnas de V3 por su significado, cambia tipos, exige NOT NULL
-- en los resultados y agrega restricciones nuevas. V1-V5 no se editan.

-- Guarda: las columnas pasan a NOT NULL y las restricciones nuevas no pueden validarse contra filas antiguas.
-- Si existen datos, la migración se ABORTA (la transacción se revierte): no se borran ni se convierten en silencio.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM analisis_financiero) OR EXISTS (SELECT 1 FROM recomendacion) THEN
        RAISE EXCEPTION 'V6 abortada: analisis_financiero o recomendacion contienen filas; no se convierten ni se borran';
    END IF;
END $$;

-- ---------------------------------------------------------------------------------------- renombres
ALTER TABLE analisis_financiero RENAME COLUMN ingreso_neto TO ingresos_netos;
ALTER TABLE analisis_financiero RENAME COLUMN gastos TO gastos_consumo;
ALTER TABLE analisis_financiero RENAME COLUMN pago_mensual_deudas TO cuotas_previstas;
ALTER TABLE analisis_financiero RENAME COLUMN ahorro_liquido TO activos_liquidos;
ALTER TABLE analisis_financiero RENAME COLUMN tasa_ahorro TO tasa_excedente;
ALTER TABLE analisis_financiero RENAME COLUMN deuda_ingreso TO carga_deuda;
ALTER TABLE analisis_financiero RENAME COLUMN meses_emergencia TO cobertura_emergencia;
ALTER TABLE analisis_financiero RENAME COLUMN tasa_ahorro_evaluada TO tasa_excedente_evaluada;
ALTER TABLE analisis_financiero RENAME COLUMN deuda_ingreso_evaluada TO carga_deuda_evaluada;
ALTER TABLE analisis_financiero RENAME COLUMN meses_emergencia_evaluada TO cobertura_emergencia_evaluada;

-- Los nombres internos del FCL se conservan (tasa_ahorro, deuda_ingreso, meses_emergencia); aquí se documenta el vínculo.
COMMENT ON COLUMN analisis_financiero.tasa_excedente IS 'Tasa de excedente = excedente / ingresos netos x 100. Entrada tasa_ahorro del FCL.';
COMMENT ON COLUMN analisis_financiero.carga_deuda IS 'Carga comprometida = cuotas previstas / ingresos netos x 100. Entrada deuda_ingreso del FCL.';
COMMENT ON COLUMN analisis_financiero.cobertura_emergencia IS 'Cobertura = reserva de emergencia / gasto de referencia mensual (meses). Entrada meses_emergencia del FCL.';
COMMENT ON COLUMN analisis_financiero.tasa_excedente_evaluada IS 'Valor RECORTADO al universo [0,50] que recibió el FCL (tasa_ahorro).';
COMMENT ON COLUMN analisis_financiero.carga_deuda_evaluada IS 'Valor RECORTADO al universo [0,100] que recibió el FCL (deuda_ingreso).';
COMMENT ON COLUMN analisis_financiero.cobertura_emergencia_evaluada IS 'Valor RECORTADO al universo [0,12] que recibió el FCL (meses_emergencia).';

-- ---------------------------------------------------------------------------------------- tipos y nuevas columnas
ALTER TABLE analisis_financiero ALTER COLUMN version_modelo TYPE VARCHAR(120);
-- Un ratio puede ser enorme si el divisor es muy pequeño; el valor original se conserva sin recortar.
ALTER TABLE analisis_financiero ALTER COLUMN tasa_excedente TYPE NUMERIC(20, 2);
ALTER TABLE analisis_financiero ALTER COLUMN carga_deuda TYPE NUMERIC(20, 2);
ALTER TABLE analisis_financiero ALTER COLUMN cobertura_emergencia TYPE NUMERIC(20, 2);
ALTER TABLE analisis_financiero ALTER COLUMN deuda_activos TYPE NUMERIC(20, 2);

ALTER TABLE analisis_financiero
    -- origen de los datos
    ADD COLUMN periodo_cerrado_en          TIMESTAMPTZ    NOT NULL,
    ADD COLUMN fecha_saldo                 DATE           NOT NULL,
    ADD COLUMN saldo_capturado_en          TIMESTAMPTZ    NOT NULL,
    ADD COLUMN saldo_procedencia           VARCHAR(25)    NOT NULL,
    -- flujo del periodo: consumo y pagos reales separados
    ADD COLUMN pagos_deuda_reales          NUMERIC(14, 2) NOT NULL,
    ADD COLUMN egresos_totales             NUMERIC(14, 2) NOT NULL,
    ADD COLUMN excedente                   NUMERIC(14, 2) NOT NULL,
    -- patrimonio
    ADD COLUMN reserva_emergencia          NUMERIC(14, 2) NOT NULL,
    ADD COLUMN patrimonio                  NUMERIC(15, 2) NOT NULL,
    -- referencia de gasto (componentes, método y meses utilizados)
    ADD COLUMN gasto_esencial_mensual      NUMERIC(14, 2) NOT NULL,
    ADD COLUMN gasto_referencia_mensual    NUMERIC(14, 2) NOT NULL,
    ADD COLUMN metodo_gasto_referencia     VARCHAR(40)    NOT NULL,
    ADD COLUMN meses_historial             VARCHAR(30),
    -- indicador complementario no calculable
    ADD COLUMN deuda_activos_motivo        VARCHAR(40),
    -- precisión original de los puntajes (los de 2 decimales son los que se muestran y clasifican)
    ADD COLUMN salud_puntaje_original      NUMERIC(10, 6) NOT NULL,
    ADD COLUMN riesgo_puntaje_original     NUMERIC(10, 6) NOT NULL,
    -- huella del archivo FCL; version_modelo identifica la evaluación completa
    ADD COLUMN huella_modelo               VARCHAR(64)    NOT NULL,
    -- traza REAL de reglas activadas (NULL si no se pudo recuperar; nunca se inventa)
    ADD COLUMN traza_inferencia            JSONB;

COMMENT ON COLUMN analisis_financiero.version_modelo IS 'Versión completa: fórmulas, referencia de gasto, FCL, umbrales de niveles y recomendaciones.';
COMMENT ON COLUMN analisis_financiero.huella_modelo IS 'SHA-256 del archivo finsana.fcl. No basta por sí sola para identificar la evaluación completa.';
COMMENT ON COLUMN analisis_financiero.traza_inferencia IS 'Reglas del FCL con grado de soporte > 0, leídas de jFuzzyLogic. Grado = intensidad de activación, no probabilidad.';

-- Resultados e indicadores obligatorios: no se guardan análisis parciales.
ALTER TABLE analisis_financiero
    ALTER COLUMN tasa_excedente SET NOT NULL,
    ALTER COLUMN carga_deuda SET NOT NULL,
    ALTER COLUMN cobertura_emergencia SET NOT NULL,
    ALTER COLUMN tasa_excedente_evaluada SET NOT NULL,
    ALTER COLUMN carga_deuda_evaluada SET NOT NULL,
    ALTER COLUMN cobertura_emergencia_evaluada SET NOT NULL,
    ALTER COLUMN salud_puntaje SET NOT NULL,
    ALTER COLUMN salud_nivel SET NOT NULL,
    ALTER COLUMN riesgo_puntaje SET NOT NULL,
    ALTER COLUMN riesgo_nivel SET NOT NULL;

-- ---------------------------------------------------------------------------------------- restricciones
ALTER TABLE analisis_financiero
    ADD CONSTRAINT ck_analisis_saldo_procedencia CHECK (saldo_procedencia IN ('DECLARADO_USUARIO', 'CONFIRMADO_USUARIO')),
    ADD CONSTRAINT ck_analisis_metodo_referencia CHECK (metodo_gasto_referencia IN ('PROMEDIO_TRES_MESES_CERRADOS', 'ESTIMADO_USUARIO')),
    ADD CONSTRAINT ck_analisis_meses_historial CHECK ((metodo_gasto_referencia = 'PROMEDIO_TRES_MESES_CERRADOS') = (meses_historial IS NOT NULL)),
    -- Un análisis definitivo usa saldos del último día del mes analizado.
    ADD CONSTRAINT ck_analisis_fecha_saldo_cierre CHECK (fecha_saldo = ((periodo + INTERVAL '1 month')::date - 1)),
    ADD CONSTRAINT ck_analisis_deuda_activos_motivo CHECK ((deuda_activos IS NULL) = (deuda_activos_motivo IS NOT NULL)),
    ADD CONSTRAINT ck_analisis_huella CHECK (huella_modelo ~ '^[0-9a-f]{64}$'),
    ADD CONSTRAINT ck_analisis_puntajes_originales CHECK (
        salud_puntaje_original BETWEEN 0 AND 100 AND riesgo_puntaje_original BETWEEN 0 AND 100),
    ADD CONSTRAINT ck_analisis_no_negativos CHECK (
        pagos_deuda_reales >= 0 AND egresos_totales >= 0 AND reserva_emergencia >= 0
        AND gasto_esencial_mensual >= 0 AND gasto_referencia_mensual >= 0),
    -- Coherencia aritmética de la fotografía.
    ADD CONSTRAINT ck_analisis_egresos CHECK (egresos_totales = gastos_consumo + pagos_deuda_reales),
    ADD CONSTRAINT ck_analisis_excedente CHECK (excedente = ingresos_netos - egresos_totales),
    ADD CONSTRAINT ck_analisis_pasivos CHECK (pasivos_totales = saldo_deudas + pasivos_registrados),
    ADD CONSTRAINT ck_analisis_patrimonio CHECK (patrimonio = activos_totales - pasivos_totales),
    ADD CONSTRAINT ck_analisis_partes CHECK (reserva_emergencia <= activos_liquidos AND activos_liquidos + inversiones <= activos_totales),
    ADD CONSTRAINT ck_analisis_referencia CHECK (gasto_referencia_mensual = gasto_esencial_mensual + cuotas_previstas),
    -- Lo evaluado es exactamente el original recortado al universo de cada entrada del FCL.
    ADD CONSTRAINT ck_analisis_recorte_tasa CHECK (tasa_excedente_evaluada = LEAST(GREATEST(tasa_excedente, 0), 50)),
    ADD CONSTRAINT ck_analisis_recorte_carga CHECK (carga_deuda_evaluada = LEAST(GREATEST(carga_deuda, 0), 100)),
    ADD CONSTRAINT ck_analisis_recorte_cobertura CHECK (cobertura_emergencia_evaluada = LEAST(GREATEST(cobertura_emergencia, 0), 12));

CREATE INDEX ix_analisis_periodo_lista ON analisis_financiero (usuario_id, periodo, creado_en DESC, id DESC);

-- ---------------------------------------------------------------------------------------- recomendaciones
-- Cada recomendación guarda su código estable, su tipo y la evidencia (datos y condiciones) que la justifica.
ALTER TABLE recomendacion RENAME COLUMN descripcion TO explicacion;
ALTER TABLE recomendacion
    ADD COLUMN codigo    VARCHAR(40) NOT NULL,
    ADD COLUMN tipo      VARCHAR(12) NOT NULL,
    ADD COLUMN evidencia JSONB       NOT NULL;

ALTER TABLE recomendacion DROP CONSTRAINT ck_recomendacion_categoria;
ALTER TABLE recomendacion DROP CONSTRAINT uq_recomendacion_analisis_categoria;

ALTER TABLE recomendacion
    ADD CONSTRAINT ck_recomendacion_categoria CHECK (categoria IN (
        'FLUJO_DE_CAJA', 'REDUCIR_DEUDA', 'FONDO_EMERGENCIA', 'MEJORAR_EXCEDENTE',
        'REVISAR_OBJETIVOS', 'MANTENER_PLAN', 'CALIDAD_DE_DATOS', 'PATRIMONIO')),
    ADD CONSTRAINT ck_recomendacion_codigo CHECK (codigo IN (
        'EXCEDENTE_NEGATIVO', 'CARGA_DEUDA_ELEVADA', 'COBERTURA_INSUFICIENTE', 'EXCEDENTE_BAJO',
        'PATRIMONIO_NEGATIVO', 'REFERENCIA_ESTIMADA', 'REVISAR_OBJETIVOS', 'MANTENER_PLAN')),
    ADD CONSTRAINT ck_recomendacion_tipo CHECK (tipo IN ('ALERTA', 'ACCION', 'INFORMATIVA')),
    ADD CONSTRAINT uq_recomendacion_analisis_codigo UNIQUE (analisis_id, codigo),
    ADD CONSTRAINT uq_recomendacion_analisis_prioridad UNIQUE (analisis_id, prioridad);
