-- Servicio de derechos de FinSana (alcance B, S6; docs/suscripcion.md, D15 a D17).
--
-- Guarda SOLO: identificador ofuscado de la cuenta, estado del derecho, vencimiento y la HUELLA del token de compra.
-- NO guarda: correo, UID, token de compra, datos financieros ni nada que identifique a la persona fuera del identificador ofuscado
-- (SHA-256 del UID con una etiqueta fija: seudonimizacion, no anonimato).

create table public.derechos (
    id_ofuscado         text primary key check (id_ofuscado ~ '^[0-9a-f]{64}$'),
    compra_en           timestamptz,
    compra_reembolsada  boolean not null default false,
    suscripcion_estado  text check (suscripcion_estado in
        ('ACTIVA', 'CANCELADA', 'EN_GRACIA_DE_PAGO', 'EN_RETENCION', 'PAUSADA', 'VENCIDA', 'REEMBOLSADA')),
    suscripcion_hasta   timestamptz,
    -- Ultima vez que Google confirmo este estado (la app la usa para su gracia de 7 dias).
    ultima_confirmacion timestamptz not null,
    actualizado_en      timestamptz not null default now(),
    -- Una suscripcion tiene estado Y vencimiento, o ninguno de los dos.
    constraint suscripcion_completa check ((suscripcion_estado is null) = (suscripcion_hasta is null))
);

create table public.compras (
    -- HUELLA del token de compra (SHA-256), nunca el token. La clave primaria impone: una compra, una cuenta.
    huella_token text primary key check (huella_token ~ '^[0-9a-f]{64}$'),
    id_ofuscado  text not null references public.derechos (id_ofuscado) on delete cascade,
    tipo         text not null check (tipo in ('COMPRA_INICIAL', 'SUSCRIPCION')),
    producto     text not null check (length(producto) between 1 and 200),
    creada_en    timestamptz not null default now()
);
create index compras_por_cuenta on public.compras (id_ofuscado);

-- Idempotencia del receptor de notificaciones de Google: cada mensaje de Pub/Sub se procesa una sola vez.
create table public.notificaciones_google (
    id_mensaje  text primary key check (length(id_mensaje) between 1 and 200),
    recibida_en timestamptz not null default now()
);

-- Seguridad por fila: TODAS las tablas con RLS activa y FORZADA, sin ninguna politica para anon ni authenticated, y sin permisos para esos roles.
-- Solo las funciones del servicio, con la clave de servidor (service_role, que ignora RLS), leen y escriben. Nadie puede leer ni escribir derechos
-- desde la app con la clave publica.
alter table public.derechos enable row level security;
alter table public.derechos force row level security;
alter table public.compras enable row level security;
alter table public.compras force row level security;
alter table public.notificaciones_google enable row level security;
alter table public.notificaciones_google force row level security;

revoke all on public.derechos from anon, authenticated;
revoke all on public.compras from anon, authenticated;
revoke all on public.notificaciones_google from anon, authenticated;
