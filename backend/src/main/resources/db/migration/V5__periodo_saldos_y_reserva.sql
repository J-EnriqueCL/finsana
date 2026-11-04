-- V5: 'registro_mensual' pasa a ser la cabecera del periodo (usuario, mes, estado), sin totales manuales;
-- saldos patrimoniales declarados por periodo; y marca de reserva de emergencia en activos.

-- Guarda: esta migración elimina dos columnas de totales manuales. Si la tabla contiene datos se ABORTA
-- (la transacción se revierte) y no se borra nada.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM registro_mensual) THEN
        RAISE EXCEPTION 'V5 abortada: registro_mensual contiene filas; no se eliminan las columnas ingreso_neto y gastos';
    END IF;
END $$;

-- Sin CASCADE: si algo dependiera de estas columnas, la migración falla en lugar de arrastrarlo.
-- Los CHECK que solo las referencian se eliminan junto con ellas.
ALTER TABLE registro_mensual DROP COLUMN ingreso_neto;
ALTER TABLE registro_mensual DROP COLUMN gastos;

-- 'periodo' (primer día del mes) identifica el mes. Ausencia de fila equivale a periodo ABIERTO.
ALTER TABLE registro_mensual ADD COLUMN estado VARCHAR(10) NOT NULL DEFAULT 'ABIERTO';
ALTER TABLE registro_mensual ADD COLUMN cerrado_en TIMESTAMPTZ;
ALTER TABLE registro_mensual ADD CONSTRAINT ck_registro_mensual_estado CHECK (estado IN ('ABIERTO', 'CERRADO'));
ALTER TABLE registro_mensual ADD CONSTRAINT ck_registro_mensual_cierre
    CHECK ((estado = 'CERRADO') = (cerrado_en IS NOT NULL));

-- Saldos patrimoniales DECLARADOS por el usuario para un periodo. Nunca se rellenan automáticamente con
-- los saldos actuales. Pertenecen al usuario de forma indirecta, a través de registro_mensual.
CREATE TABLE saldo_periodo (
    registro_id             BIGINT         PRIMARY KEY REFERENCES registro_mensual (id) ON DELETE CASCADE,
    fecha_saldo             DATE           NOT NULL,
    capturado_en            TIMESTAMPTZ    NOT NULL DEFAULT now(),
    procedencia             VARCHAR(25)    NOT NULL,
    -- TRUE tras reabrir el periodo: los saldos se conservan, pero no sirven para un análisis definitivo
    -- hasta que el usuario los vuelva a declarar o confirmar.
    requiere_reconfirmacion BOOLEAN        NOT NULL DEFAULT FALSE,
    activos_totales         NUMERIC(14, 2) NOT NULL,
    activos_liquidos        NUMERIC(14, 2) NOT NULL,
    inversiones             NUMERIC(14, 2) NOT NULL,
    reserva_emergencia      NUMERIC(14, 2) NOT NULL,
    saldo_deudas            NUMERIC(14, 2) NOT NULL,
    pasivos_registrados     NUMERIC(14, 2) NOT NULL,
    cuotas_previstas        NUMERIC(14, 2) NOT NULL,
    gasto_esencial_estimado NUMERIC(14, 2),
    CONSTRAINT ck_saldo_periodo_procedencia CHECK (procedencia IN ('DECLARADO_USUARIO', 'CONFIRMADO_USUARIO')),
    CONSTRAINT ck_saldo_periodo_montos CHECK (
        activos_totales >= 0 AND activos_liquidos >= 0 AND inversiones >= 0 AND reserva_emergencia >= 0
        AND saldo_deudas >= 0 AND pasivos_registrados >= 0 AND cuotas_previstas >= 0
        AND (gasto_esencial_estimado IS NULL OR gasto_esencial_estimado >= 0)),
    -- El mismo dinero no se cuenta dos veces: la reserva está dentro de los líquidos, y líquidos e
    -- inversiones son partes disjuntas del total de activos.
    CONSTRAINT ck_saldo_periodo_reserva CHECK (reserva_emergencia <= activos_liquidos),
    CONSTRAINT ck_saldo_periodo_partes CHECK (activos_liquidos + inversiones <= activos_totales)
);

-- Reserva de emergencia: marca sobre el activo completo (el MVP no admite reservas parciales; para
-- eso se registran dos activos no superpuestos). La reserva sigue siendo parte de activos_totales.
ALTER TABLE activo ADD COLUMN es_reserva_emergencia BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE activo ADD CONSTRAINT ck_activo_reserva_liquido CHECK (NOT es_reserva_emergencia OR tipo = 'LIQUIDO');
