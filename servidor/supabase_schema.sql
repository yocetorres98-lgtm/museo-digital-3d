-- =====================================================================
-- Museo Digital 3D - base de datos en Supabase (PostgreSQL + PostgREST)
-- Ejecutar en el SQL Editor del proyecto yryqeftasgrrmjcjubqm.
-- =====================================================================

create extension if not exists pgcrypto with schema extensions;

-- ---------------------------------------------------------------------
-- Tablas
-- ---------------------------------------------------------------------
create table if not exists public.usuarios (
    id bigint generated always as identity primary key,
    nombre text not null,
    correo text not null unique,
    password_hash text not null,
    rol text not null default 'usuario' check (rol in ('admin', 'usuario')),
    activo boolean not null default true,
    fecha_registro timestamptz not null default now()
);

create table if not exists public.sesiones (
    id bigint generated always as identity primary key,
    id_usuario bigint not null references public.usuarios (id) on delete cascade,
    token text not null unique,
    expira timestamptz not null,
    creado timestamptz not null default now()
);

create index if not exists idx_sesiones_usuario on public.sesiones (id_usuario);

-- RLS activado sin políticas: nadie accede a las tablas directamente.
-- Solo las funciones SECURITY DEFINER de abajo pueden leer/escribir.
alter table public.usuarios enable row level security;
alter table public.sesiones enable row level security;

revoke all on public.usuarios from anon, authenticated;
revoke all on public.sesiones from anon, authenticated;

-- ---------------------------------------------------------------------
-- Registro de visitantes
-- ---------------------------------------------------------------------
create or replace function public.registrar_usuario(
    p_nombre text,
    p_correo text,
    p_clave text
) returns json
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_correo text := lower(btrim(p_correo));
    v_nombre text := btrim(p_nombre);
    v_id bigint;
begin
    if v_nombre is null or length(v_nombre) = 0 or length(v_nombre) > 100 then
        return json_build_object('ok', false, 'codigo', 'datos',
                                 'error', 'Nombre inválido.');
    end if;

    if v_correo is null or length(v_correo) > 150 or
       v_correo !~ '^[^@[:space:]]+@[^@[:space:]]+\.[^@[:space:]]+$' then
        return json_build_object('ok', false, 'codigo', 'datos',
                                 'error', 'Correo inválido.');
    end if;

    if p_clave is null or length(p_clave) <> 8 then
        return json_build_object('ok', false, 'codigo', 'datos',
                                 'error', 'La contraseña debe tener exactamente 8 caracteres.');
    end if;

    if exists (select 1 from public.usuarios where correo = v_correo) then
        return json_build_object('ok', false, 'codigo', 'ya_existe',
                                 'error', 'El correo ya está registrado.');
    end if;

    insert into public.usuarios (nombre, correo, password_hash)
    values (v_nombre, v_correo, extensions.crypt(p_clave, extensions.gen_salt('bf', 10)))
    returning id into v_id;

    return json_build_object('ok', true, 'id', v_id,
                             'mensaje', 'Usuario registrado correctamente.');
end;
$$;

-- ---------------------------------------------------------------------
-- Inicio de sesión (consulta de acceso + emisión de token)
-- ---------------------------------------------------------------------
create or replace function public.iniciar_sesion(
    p_correo text,
    p_clave text
) returns json
language plpgsql
security definer
set search_path = public, extensions
as $$
declare
    v_correo text := lower(btrim(p_correo));
    u public.usuarios%rowtype;
    v_token text;
begin
    select * into u
    from public.usuarios
    where correo = v_correo and activo = true;

    if not found then
        return json_build_object('ok', false, 'codigo', 'credenciales',
                                 'error', 'Correo o contraseña incorrectos.');
    end if;

    if u.password_hash is null
       or extensions.crypt(coalesce(p_clave, ''), u.password_hash) is distinct from u.password_hash then
        return json_build_object('ok', false, 'codigo', 'credenciales',
                                 'error', 'Correo o contraseña incorrectos.');
    end if;

    delete from public.sesiones where expira < now();

    v_token := encode(extensions.gen_random_bytes(32), 'hex');
    insert into public.sesiones (id_usuario, token, expira)
    values (u.id, v_token, now() + interval '30 days');

    return json_build_object(
        'ok', true,
        'token', v_token,
        'usuario', json_build_object(
            'id', u.id,
            'nombre', u.nombre,
            'correo', u.correo,
            'rol', u.rol
        )
    );
end;
$$;

-- ---------------------------------------------------------------------
-- Cerrar sesión
-- ---------------------------------------------------------------------
create or replace function public.cerrar_sesion(p_token text)
returns json
language plpgsql
security definer
set search_path = public
as $$
begin
    delete from public.sesiones where token = p_token;
    return json_build_object('ok', true, 'mensaje', 'Sesión cerrada.');
end;
$$;

-- ---------------------------------------------------------------------
-- Lista de registrados (solo lectura, sin exponer contraseñas)
-- ---------------------------------------------------------------------
create or replace function public.listar_usuarios(p_limite integer default 200)
returns json
language plpgsql
security definer
set search_path = public
as $$
declare
    v_total bigint;
    v_usuarios json;
    v_limite integer := least(greatest(coalesce(p_limite, 200), 1), 1000);
begin
    select count(*) into v_total from public.usuarios;

    select coalesce(
        json_agg(
            json_build_object(
                'id', id,
                'nombre', nombre,
                'correo', correo,
                'rol', rol,
                'activo', activo,
                'fecha_registro', fecha_registro
            ) order by fecha_registro desc
        ),
        '[]'::json
    )
    into v_usuarios
    from (
        select id, nombre, correo, rol, activo, fecha_registro
        from public.usuarios
        order by fecha_registro desc
        limit v_limite
    ) s;

    return json_build_object(
        'ok', true,
        'total', v_total,
        'base', 'Supabase',
        'servidor', 'Supabase PostgreSQL',
        'usuarios', v_usuarios
    );
end;
$$;

-- ---------------------------------------------------------------------
-- Permisos: la app usa la llave pública (anon) y solo puede llamar a
-- estas funciones. Nunca puede leer password_hash ni las sesiones.
-- ---------------------------------------------------------------------
grant usage on schema public to anon, authenticated;
grant execute on function public.registrar_usuario(text, text, text) to anon, authenticated;
grant execute on function public.iniciar_sesion(text, text) to anon, authenticated;
grant execute on function public.cerrar_sesion(text) to anon, authenticated;
grant execute on function public.listar_usuarios(integer) to anon, authenticated;

-- Cuenta de administrador de ejemplo en la base (contraseña de 8 caracteres).
insert into public.usuarios (nombre, correo, password_hash, rol)
values ('Administrador', 'admin@museo.mx',
        extensions.crypt('Museo123', extensions.gen_salt('bf', 10)), 'admin')
on conflict (correo) do nothing;
