-- V7: perfil financiero por usuario (qué quiere usar y ver la persona). Solo aditiva.
-- Sin fila = comportamiento actual de la app. El perfil no cambia fórmulas, resultados ni recomendaciones.
-- Las reglas (gastos siempre activo; análisis requiere deudas y reserva) también las aplica el dominio; aquí quedan como defensa.

CREATE TABLE perfil_financiero (
    usuario_id      BIGINT      PRIMARY KEY REFERENCES usuario (id) ON DELETE CASCADE,
    enfoque         VARCHAR(20) NOT NULL,
    vista           VARCHAR(10) NOT NULL,
    explicacion     VARCHAR(20) NOT NULL,
    mod_gastos      BOOLEAN     NOT NULL,
    mod_deudas      BOOLEAN     NOT NULL,
    mod_reserva     BOOLEAN     NOT NULL,
    mod_inversiones BOOLEAN     NOT NULL,
    mod_analisis    BOOLEAN     NOT NULL,
    creado_en       TIMESTAMPTZ NOT NULL,
    actualizado_en  TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_perfil_enfoque CHECK (enfoque IN ('CONTROL_GASTOS', 'DEUDAS', 'RESERVA', 'AHORRO', 'COMPLETO')),
    CONSTRAINT ck_perfil_vista CHECK (vista IN ('SENCILLA', 'DETALLADA')),
    CONSTRAINT ck_perfil_explicacion CHECK (explicacion IN ('UNA_ACCION', 'VARIAS_OPCIONES', 'SOLO_ALERTAS')),
    CONSTRAINT ck_perfil_gastos_activo CHECK (mod_gastos),
    CONSTRAINT ck_perfil_analisis_requiere CHECK (NOT mod_analisis OR (mod_deudas AND mod_reserva))
);
