-- Cuotas diarias del asistente de chat (docs/asistente-chat.md §5).
--
-- Guarda SOLO: identificador ofuscado de la cuenta, dia de negocio (America/Mazatlan) y dos contadores. NO guarda texto de preguntas ni de
-- respuestas, ni correo, ni UID, ni datos financieros. El identificador usa una etiqueta distinta de la del servicio de derechos
-- ("finsana-asistente-v1:"), para que ambas tablas no se puedan cruzar.

create table public.cuota_asistente (
    id_ofuscado text not null check (id_ofuscado ~ '^[0-9a-f]{64}$'),
    dia         date not null,
    -- Consultas del dia que gastan cuota (20 al dia). Una llamada fallida devuelve su consulta.
    consultas   smallint not null default 0 check (consultas between 0 and 20),
    -- Fallos del dia (5 al dia): error del proveedor, tiempo agotado o respuesta invalida.
    fallos      smallint not null default 0 check (fallos between 0 and 5),
    primary key (id_ofuscado, dia)
);

-- Seguridad por fila: RLS activa y FORZADA, sin politicas ni permisos para anon ni authenticated. Solo la funcion, con la clave de servidor.
alter table public.cuota_asistente enable row level security;
alter table public.cuota_asistente force row level security;
revoke all on public.cuota_asistente from anon, authenticated;
