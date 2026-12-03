-- Servicio de derechos de FinSana: contracargos en revision (docs/preparacion-publicacion.md §5).
--
-- Mientras Google revisa un contracargo, la cuenta NO concede derecho. Se guarda solo lo necesario para saber CUANDO y QUE pedido se revisa, y para volver a
-- preguntarle a Google si sigue valido:
--   en_revision_desde     cuando llego el primer aviso de revision (la app no concede nada mientras haya pedidos en revision)
--   pedidos_en_revision   identificadores de pedido de Google separados por comas (no son el token de compra ni datos de la persona); vacio = sin revision
-- No se guarda correo, UID, token de compra ni datos financieros: la regla del servicio no cambia.

alter table public.derechos
    add column en_revision_desde timestamptz,
    add column pedidos_en_revision text not null default ''
        check (length(pedidos_en_revision) <= 1100 and pedidos_en_revision ~ '^[A-Za-z0-9._,-]*$');

-- Si hay pedidos en revision hay fecha de inicio, y al reves.
alter table public.derechos
    add constraint revision_completa check ((pedidos_en_revision = '') = (en_revision_desde is null));
