-- ============================================================================
-- SONOMIN · ampliacion v7 · ESPECTRO, HUELLA DE INTEGRIDAD, CLIPS DE AUDIO Y RESPALDO
-- Pegar COMPLETO en Supabase > SQL Editor > Run. Se puede ejecutar mas de una vez.
-- (La app 2.2.0 funciona aunque falte este SQL: simplemente no envia esos campos.)
--
-- Que agrega:
--   1. mediciones.espectro_tercios  : 28 niveles dB (31,5 Hz a 16 kHz) separados por '|'
--   2. mediciones.huella_sha256     : SHA-256 de los datos de la medicion (integridad)
--   3. mediciones.audio_clip        : ruta del clip de audio en el bucket 'audios' (opcional)
--   4. bucket privado 'audios' con permisos como los de las fotos
--   5. tabla respaldos              : bitacora de cada respaldo nocturno a Google Drive
-- ============================================================================

-- ------------------------------------------------------------ 1-3. columnas nuevas
alter table public.mediciones add column if not exists espectro_tercios text;
alter table public.mediciones add column if not exists huella_sha256    text;
alter table public.mediciones add column if not exists audio_clip       text;

-- ------------------------------------------------------------ 4. clips de audio
insert into storage.buckets (id, name, public, file_size_limit)
values ('audios', 'audios', false, 5242880)
on conflict (id) do nothing;

-- ruta: <uuid de la medicion>/clip_xxxxxxxx.wav
drop policy if exists sonomin_leer_audios on storage.objects;
create policy sonomin_leer_audios on storage.objects
  for select to authenticated using (
    bucket_id = 'audios' and (
      public.rol_actual() = 'admin'
      or owner_id = auth.uid()::text
      or exists (select 1 from public.mediciones m
                  where m.uuid::text = split_part(name, '/', 1) and not m.eliminada and public.puede_ver(m.proyecto))));

drop policy if exists sonomin_subir_audios on storage.objects;
create policy sonomin_subir_audios on storage.objects
  for insert to authenticated
  with check (bucket_id = 'audios' and public.rol_actual() in ('celular', 'admin'));

drop policy if exists sonomin_actualizar_audios on storage.objects;
create policy sonomin_actualizar_audios on storage.objects
  for update to authenticated
  using (bucket_id = 'audios' and (public.rol_actual() = 'admin' or (public.rol_actual() = 'celular' and owner_id = auth.uid()::text)))
  with check (bucket_id = 'audios' and public.rol_actual() in ('celular', 'admin'));

drop policy if exists sonomin_borrar_audios on storage.objects;
create policy sonomin_borrar_audios on storage.objects
  for delete to authenticated
  using (bucket_id = 'audios' and public.rol_actual() = 'admin');

-- ------------------------------------------------------------ 5. bitacora de respaldos
create table if not exists public.respaldos (
  id            bigint generated always as identity primary key,
  creado        timestamptz not null default now(),
  destino       text not null default 'DRIVE',
  estado        text not null check (estado in ('OK', 'PARCIAL', 'ERROR')),
  mediciones    integer,
  fotos         integer,
  audios        integer,
  archivos_nuevos integer,
  bytes         bigint,
  huella_ok     integer,        -- mediciones cuya huella coincide al recalcularla
  huella_difiere integer,       -- mediciones modificadas despues de enviarse (revisar)
  huella_sin    integer,        -- mediciones antiguas, sin huella
  huella_global text,           -- SHA-256 del manifiesto del dia
  carpeta       text,
  detalle       text
);
create index if not exists respaldos_creado on public.respaldos (creado desc);
alter table public.respaldos enable row level security;

-- Solo el administrador lee la bitacora; solo el servidor (service_role, que ignora RLS) la escribe.
drop policy if exists respaldos_ver on public.respaldos;
create policy respaldos_ver on public.respaldos
  for select to authenticated using (public.rol_actual() = 'admin');

grant select on public.respaldos to authenticated;
grant all on public.respaldos to service_role;
grant usage, select on sequence public.respaldos_id_seq to service_role;

-- ------------------------------------------------------------ comprobacion
select 'v7 lista' as estado,
       (select count(*) from information_schema.columns
         where table_schema = 'public' and table_name = 'mediciones'
           and column_name in ('espectro_tercios', 'huella_sha256', 'audio_clip')) as columnas_nuevas,
       (select count(*) from storage.buckets where id = 'audios') as bucket_audios,
       (select count(*) from information_schema.tables where table_schema = 'public' and table_name = 'respaldos') as tabla_respaldos;
