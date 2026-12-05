-- ============================================================================
-- SONOMIN · ampliacion v6 · ALERTAS DEL ADMINISTRADOR + SEGUNDO PLANO
-- Pegar COMPLETO en Supabase > SQL Editor > Run. Se puede ejecutar mas de una vez.
-- EJECUTAR ESTO ANTES de instalar la app 2.1.0 en los celulares.
--
-- Que agrega:
--   1. vivo.compartiendo / vivo.posicion_celular y mediciones.posicion_celular
--   2. Tablas alertas y alertas_lecturas (quien recibio y quien leyo cada alerta)
--   3. Funciones: enviar_alerta (solo admin), mis_alertas, alerta_confirmar
--   4. Trigger de vivo ampliado: rastro tambien cuando el celular solo comparte ubicacion
--      y evento ALERTA_VIVO cuando un celular supera 85 dB(A) mientras mide
-- ============================================================================

-- ------------------------------------------------------------ 1. columnas nuevas
alter table public.vivo       add column if not exists compartiendo     boolean not null default false;
alter table public.vivo       add column if not exists posicion_celular text;
alter table public.mediciones add column if not exists posicion_celular text;

-- ------------------------------------------------------------ 2. alertas
create table if not exists public.alertas (
  id                uuid primary key default gen_random_uuid(),
  creado            timestamptz not null default now(),
  vence             timestamptz not null default (now() + interval '12 hours'),
  titulo            text not null check (char_length(titulo) between 1 and 80),
  mensaje           text not null check (char_length(mensaje) between 1 and 500),
  nivel             text not null default 'INFORMATIVA' check (nivel in ('INFORMATIVA', 'ADVERTENCIA', 'URGENTE')),
  destino_tipo      text not null check (destino_tipo in ('TODOS', 'PROYECTO', 'PERSONA')),
  destino_proyecto  text,
  destino_usuario   uuid references auth.users (id) on delete cascade,
  destino_email     text,
  creada_por        uuid,
  creada_por_email  text,
  constraint alertas_destino_coherente check (
    (destino_tipo = 'TODOS'    and destino_proyecto is null and destino_usuario is null) or
    (destino_tipo = 'PROYECTO' and destino_proyecto is not null and destino_usuario is null) or
    (destino_tipo = 'PERSONA'  and destino_usuario is not null and destino_proyecto is null))
);
create index if not exists alertas_creado on public.alertas (creado desc);
alter table public.alertas enable row level security;

create table if not exists public.alertas_lecturas (
  alerta_id     uuid not null references public.alertas (id) on delete cascade,
  usuario_id    uuid not null references auth.users (id) on delete cascade,
  usuario_email text,
  dispositivo   text,
  recibida      boolean not null default true,
  recibido_en   timestamptz not null default now(),
  leida         boolean not null default false,
  leido_en      timestamptz,
  primary key (alerta_id, usuario_id)
);
alter table public.alertas_lecturas enable row level security;

-- Solo el administrador lee la tabla de alertas; las demas personas reciben las suyas con mis_alertas().
drop policy if exists alertas_ver on public.alertas;
create policy alertas_ver on public.alertas
  for select to authenticated using (public.rol_actual() = 'admin');

-- Cada persona ve su propia confirmacion; el administrador ve todas.
drop policy if exists alertas_lecturas_ver on public.alertas_lecturas;
create policy alertas_lecturas_ver on public.alertas_lecturas
  for select to authenticated using (public.rol_actual() = 'admin' or usuario_id = auth.uid());
-- (sin politicas de escritura: solo se escribe con enviar_alerta y alerta_confirmar)

revoke all on public.alertas, public.alertas_lecturas from anon, public;
grant select on public.alertas, public.alertas_lecturas to authenticated;
grant all on public.alertas, public.alertas_lecturas to service_role;

-- ------------------------------------------------------------ 3. funciones
-- Esta alerta le corresponde a la persona que llama? (interna)
create or replace function public.alerta_es_para_mi(p_alerta uuid)
returns boolean language sql stable security definer set search_path = public as $$
  select exists (
    select 1 from public.alertas a
    where a.id = p_alerta
      and a.vence > now()
      and public.rol_actual() is not null
      and a.creada_por is distinct from auth.uid()
      and (   a.destino_tipo = 'TODOS'
           or (a.destino_tipo = 'PROYECTO' and public.puede_ver(a.destino_proyecto))
           or (a.destino_tipo = 'PERSONA'  and a.destino_usuario = auth.uid())))
$$;

-- Solo el administrador envia alertas.
create or replace function public.enviar_alerta(
  p_titulo text, p_mensaje text, p_nivel text, p_tipo text,
  p_proyecto text default null, p_usuario uuid default null, p_horas integer default 12)
returns uuid language plpgsql security definer set search_path = public, auth as $$
declare
  nuevo uuid;
  correo text;
begin
  if public.rol_actual() is distinct from 'admin' then
    raise exception 'Solo el administrador puede enviar alertas';
  end if;
  if p_tipo = 'PERSONA' then
    select email::text into correo from auth.users where id = p_usuario;
    if correo is null then raise exception 'La persona elegida no existe'; end if;
  end if;
  insert into public.alertas (titulo, mensaje, nivel, destino_tipo, destino_proyecto, destino_usuario, destino_email,
                              vence, creada_por, creada_por_email)
  values (trim(p_titulo), trim(p_mensaje), coalesce(p_nivel, 'INFORMATIVA'), p_tipo,
          case when p_tipo = 'PROYECTO' then p_proyecto end,
          case when p_tipo = 'PERSONA' then p_usuario end,
          correo,
          now() + make_interval(hours => greatest(1, least(coalesce(p_horas, 12), 72))),
          auth.uid(), public.quien_email())
  returning id into nuevo;
  perform public.auditar('ALERTA_ENVIADA', coalesce(correo, p_proyecto, 'TODOS'),
    jsonb_build_object('alerta', nuevo, 'titulo', trim(p_titulo), 'nivel', coalesce(p_nivel, 'INFORMATIVA'), 'destino', p_tipo));
  return nuevo;
end;
$$;

-- Las alertas vigentes de la persona que llama, con su estado de recibida / leida.
drop function if exists public.mis_alertas();
create function public.mis_alertas()
returns table (id uuid, creado timestamptz, titulo text, mensaje text, nivel text, autor text, recibida boolean, leida boolean)
language sql stable security definer set search_path = public as $$
  select a.id, a.creado, a.titulo, a.mensaje, a.nivel, a.creada_por_email,
         coalesce(l.recibida, false), coalesce(l.leida, false)
  from public.alertas a
  left join public.alertas_lecturas l on l.alerta_id = a.id and l.usuario_id = auth.uid()
  where public.alerta_es_para_mi(a.id)
    and a.creado > now() - interval '24 hours'
  order by a.creado desc
  limit 20
$$;

-- El celular avisa que recibio la alerta (p_leida = false) o que la persona pulso "Entendido" (p_leida = true).
create or replace function public.alerta_confirmar(p_alerta uuid, p_leida boolean default false, p_dispositivo text default null)
returns void language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'Sin sesión'; end if;
  if not public.alerta_es_para_mi(p_alerta) then raise exception 'Alerta no disponible'; end if;
  insert into public.alertas_lecturas (alerta_id, usuario_id, usuario_email, dispositivo, recibida, leida, leido_en)
  values (p_alerta, auth.uid(), public.quien_email(), left(p_dispositivo, 80), true, coalesce(p_leida, false),
          case when coalesce(p_leida, false) then now() end)
  on conflict (alerta_id, usuario_id) do update
    set recibida    = true,
        dispositivo = coalesce(excluded.dispositivo, public.alertas_lecturas.dispositivo),
        leida       = public.alertas_lecturas.leida or excluded.leida,
        leido_en    = coalesce(public.alertas_lecturas.leido_en, excluded.leido_en);
end;
$$;

revoke execute on function public.alerta_es_para_mi(uuid) from public, anon, authenticated;
do $$
declare f text;
begin
  foreach f in array array[
    'public.enviar_alerta(text, text, text, text, text, uuid, integer)',
    'public.mis_alertas()',
    'public.alerta_confirmar(uuid, boolean, text)']
  loop
    execute 'revoke execute on function ' || f || ' from public, anon';
    execute 'grant execute on function ' || f || ' to authenticated';
  end loop;
end $$;

-- Tiempo real para el tablero (quien recibio / leyo)
do $$
begin
  if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'alertas') then
    alter publication supabase_realtime add table public.alertas;
  end if;
  if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'alertas_lecturas') then
    alter publication supabase_realtime add table public.alertas_lecturas;
  end if;
end $$;

-- ------------------------------------------------------------ 4. trigger de vivo ampliado
create index if not exists eventos_disp_tipo_creado on public.eventos (dispositivo_id, tipo, creado desc);

create or replace function public.vivo_registrar()
returns trigger language plpgsql security definer set search_path = public as $$
declare
  ult record;
  antes boolean := false;
begin
  if tg_op = 'UPDATE' then antes := coalesce(old.midiendo, false); end if;

  if new.midiendo and not antes then
    insert into eventos (tipo, dispositivo_id, dispositivo, evaluador, proyecto, punto, modo, ambito, nivel_dba, latitud, longitud, este, norte, detalle)
    values ('INICIO', new.id, new.dispositivo, new.evaluador, new.proyecto, new.punto, new.modo, new.ambito, new.nivel_dba,
            new.latitud, new.longitud, new.este, new.norte, 'Empezó a medir');
  elsif antes and not new.midiendo then
    insert into eventos (tipo, dispositivo_id, dispositivo, evaluador, proyecto, punto, modo, ambito, nivel_dba, latitud, longitud, este, norte, detalle)
    values ('FIN', new.id, new.dispositivo, new.evaluador, new.proyecto, new.punto, new.modo, new.ambito, new.leq_parcial,
            new.latitud, new.longitud, new.este, new.norte, 'Terminó de medir');
  end if;

  -- aviso automatico al administrador: un celular que esta midiendo supera 85 dB(A) (maximo 1 cada 5 min por celular)
  if new.midiendo and coalesce(new.leq_parcial, 0) >= 85
     and not exists (select 1 from eventos e
                      where e.dispositivo_id = new.id and e.tipo = 'ALERTA_VIVO' and e.creado > now() - interval '5 minutes') then
    insert into eventos (tipo, dispositivo_id, dispositivo, evaluador, proyecto, punto, modo, ambito, nivel_dba, latitud, longitud, este, norte, detalle)
    values ('ALERTA_VIVO', new.id, new.dispositivo, new.evaluador, new.proyecto, new.punto, new.modo, new.ambito, new.leq_parcial,
            new.latitud, new.longitud, new.este, new.norte,
            'En vivo: Leq parcial de ' || round(new.leq_parcial::numeric, 1) || ' dB(A), igual o mayor al límite ocupacional de 85');
  end if;

  -- rastro: mientras mide, o mientras solo comparte su ubicacion
  if (new.midiendo or coalesce(new.compartiendo, false)) and new.latitud is not null and new.longitud is not null then
    select creado, latitud, longitud into ult from posiciones
      where dispositivo_id = new.id order by creado desc limit 1;
    if not found
       or abs(ult.latitud - new.latitud) > 0.00003 or abs(ult.longitud - new.longitud) > 0.00003
       or now() - ult.creado > interval '30 seconds' then
      insert into posiciones (dispositivo_id, proyecto, punto, latitud, longitud, este, norte, cota, nivel_dba)
      values (new.id, new.proyecto, new.punto, new.latitud, new.longitud, new.este, new.norte, new.cota, new.nivel_dba);
    end if;
  end if;
  return null;
end;
$$;

-- Verificacion rapida (debe devolver 2 filas de columnas y 3 funciones):
-- select column_name from information_schema.columns where table_name = 'vivo' and column_name in ('compartiendo','posicion_celular');
-- select proname from pg_proc where proname in ('enviar_alerta','mis_alertas','alerta_confirmar');
