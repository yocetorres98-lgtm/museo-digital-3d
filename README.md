# Museo Digital 3D

Guía virtual en 3D de la Región de los Volcanes, desarrollada en Android (Kotlin + Jetpack Compose).

## Descarga

La página de descarga está publicada con GitHub Pages en:

**https://yocetorres98-lgtm.github.io/museo-digital-3d/**

El archivo instalable también está en `docs/MuseoDigital3D-Supabase.apk`. Esta versión guarda los registros y las consultas de acceso en Supabase.

## Contenido del repositorio

- `app/src/main/java/com/museo/guia/` — código Kotlin de la aplicación.
- `app/src/main/assets/` — modelos y recursos 3D.
- `app/src/main/res/` — layouts, idioma e iconos.
- `servidor/` — scripts SQL (Supabase y el legacy MySQL/XAMPP).
- `servidor/supabase_schema.sql` — esquema y funciones RPC de Supabase.
- `docs/` — sitio web de descarga (GitHub Pages).

## Base de datos (Supabase)

Proyecto: `yryqeftasgrrmjcjubqm` · Endpoint REST: `https://yryqeftasgrrmjcjubqm.supabase.co/rest/v1`

La app usa la llave pública (publishable) incluida en `MuseoApi.kt` y llama a cuatro funciones RPC:

- `registrar_usuario(nombre, correo, clave)` — alta de visitantes.
- `iniciar_sesion(correo, clave)` — consulta de acceso y emisión de token.
- `cerrar_sesion(token)` — cierra la sesión en el servidor.
- `listar_usuarios(limite)` — consulta de solo lectura para el panel.

Las tablas `public.usuarios` y `public.sesiones` tienen RLS activo y no son accesibles
directamente: las contraseñas se verifican dentro de PostgreSQL con `pgcrypto`.
Para recrear la base, ejecuta `servidor/supabase_schema.sql` en el SQL Editor del proyecto.

La cuenta de administrador sembrada es `admin@museo.mx` / `Museo123`.

> No publiques nunca la llave secreta (service role) ni el token de acceso personal en el repositorio.

## Contraseñas

Las cuentas usan contraseñas de **exactamente 8 caracteres**.
