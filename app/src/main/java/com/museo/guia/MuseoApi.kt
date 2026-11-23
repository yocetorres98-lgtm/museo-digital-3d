package com.museo.guia

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cliente HTTP contra la base de datos del museo alojada en Supabase.
 *
 * La app llama a funciones RPC (PostgreSQL) con la llave pública del
 * proyecto. Las contraseñas nunca viajan a la app: se verifican dentro
 * de Supabase con pgcrypto. Cada llamada es síncrona: ejecútala en un
 * hilo aparte (Thread / Dispatchers.IO).
 */
object MuseoApi {

    private const val SUPABASE_URL = "https://yryqeftasgrrmjcjubqm.supabase.co/rest/v1"

    /** Llave pública (publishable) del proyecto: está pensada para ir en el cliente. */
    private const val API_KEY = "sb_publishable_fEN1UH8ip4lDG94yMMg_ug_8VdeKFTq"

    /** Se conserva por compatibilidad con el resto de la app. */
    @Volatile
    var BASE = SUPABASE_URL

    const val OK = 0
    const val ERROR_RED = -1
    const val ERROR_DATOS = -2
    const val ERROR_CREDENCIALES = -3
    const val ERROR_YA_EXISTE = -4
    const val ERROR_SERVIDOR = -5

    data class Respuesta(val codigo: Int, val mensaje: String, val token: String = "")

    /** Origen de los datos que se muestra en el panel. */
    val direccionActiva: String
        get() = "Supabase"

    // ---------------- Registro ----------------

    fun registrar(nombre: String, correo: String, clave: String): Respuesta {
        val cuerpo = JSONObject()
            .put("p_nombre", nombre)
            .put("p_correo", correo)
            .put("p_clave", clave)
        return llamar("registrar_usuario", cuerpo)
    }

    // ---------------- Inicio de sesión ----------------

    fun iniciarSesion(correo: String, clave: String): Respuesta {
        val cuerpo = JSONObject()
            .put("p_correo", correo)
            .put("p_clave", clave)
        return llamar("iniciar_sesion", cuerpo)
    }

    // ---------------- Cerrar sesión (en el servidor) ----------------

    fun cerrarSesion(token: String): Respuesta {
        return llamar("cerrar_sesion", JSONObject().put("p_token", token))
    }

    // ---------------- Usuarios registrados (solo lectura) ----------------

    /** Una persona registrada en la base de datos del museo. */
    data class UsuarioRemoto(
        val id: Int,
        val nombre: String,
        val correo: String,
        val rol: String,
        val activo: Boolean,
        val fecha: String
    )

    /** Resultado de consultar la lista de usuarios. */
    data class ResumenUsuarios(
        val codigo: Int,
        val total: Int = 0,
        val usuarios: List<UsuarioRemoto> = emptyList(),
        val base: String = "",
        val mensaje: String = ""
    )

    /**
     * Lee la lista de personas registradas en Supabase.
     * Es una consulta de solo lectura: nunca modifica ni borra nada.
     */
    fun listarUsuarios(limite: Int = 200): ResumenUsuarios {
        val json = ejecutarRpc(
            "listar_usuarios",
            JSONObject().put("p_limite", limite)
        ) ?: return ResumenUsuarios(
            ERROR_RED,
            mensaje = "No se pudo conectar con Supabase. Revisa la conexión."
        )

        if (!json.optBoolean("ok", false)) {
            return ResumenUsuarios(
                ERROR_SERVIDOR,
                mensaje = json.optString("error", "No se pudo consultar la base de datos.")
            )
        }

        val lista = json.optJSONArray("usuarios")
        val usuarios = ArrayList<UsuarioRemoto>()
        if (lista != null) {
            for (i in 0 until lista.length()) {
                val o = lista.optJSONObject(i) ?: continue
                usuarios.add(
                    UsuarioRemoto(
                        id = o.optLong("id", 0).toInt(),
                        nombre = o.optString("nombre", ""),
                        correo = o.optString("correo", ""),
                        rol = o.optString("rol", "usuario"),
                        activo = activo(o.opt("activo")),
                        fecha = o.optString("fecha_registro", "")
                    )
                )
            }
        }

        return ResumenUsuarios(
            codigo = OK,
            total = json.optInt("total", usuarios.size),
            usuarios = usuarios,
            base = json.optString("base", "Supabase")
        )
    }

    // ---------------- Utilidades internas ----------------

    private fun activo(valor: Any?): Boolean = when (valor) {
        is Boolean -> valor
        is Number -> valor.toInt() != 0
        is String -> valor.equals("true", ignoreCase = true) || valor == "1"
        else -> true
    }

    /** Llama a una función RPC que devuelve {"ok":true|false, ...}. */
    private fun llamar(funcion: String, cuerpo: JSONObject): Respuesta {
        val json = ejecutarRpc(funcion, cuerpo)
            ?: return Respuesta(ERROR_RED, "No se pudo conectar con Supabase. Revisa tu conexión.")

        val mensaje = json.optString("error", json.optString("mensaje", ""))
        if (json.optBoolean("ok", false)) {
            return Respuesta(OK, mensaje, json.optString("token", ""))
        }

        val codigo = when (json.optString("codigo", "")) {
            "ya_existe" -> ERROR_YA_EXISTE
            "credenciales" -> ERROR_CREDENCIALES
            "datos" -> ERROR_DATOS
            else -> ERROR_SERVIDOR
        }
        return Respuesta(codigo, mensaje.ifEmpty { "Error en el servidor." })
    }

    /** POST /rest/v1/rpc/<funcion> con la llave pública del proyecto. */
    private fun ejecutarRpc(funcion: String, cuerpo: JSONObject): JSONObject? {
        var conexion: HttpURLConnection? = null
        return try {
            conexion = (URL("$SUPABASE_URL/rpc/$funcion").openConnection() as HttpURLConnection)
            conexion.requestMethod = "POST"
            conexion.connectTimeout = 8000
            conexion.readTimeout = 15000
            conexion.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conexion.setRequestProperty("Accept", "application/json")
            conexion.setRequestProperty("apikey", API_KEY)
            conexion.setRequestProperty("Authorization", "Bearer $API_KEY")
            conexion.doOutput = true
            OutputStreamWriter(conexion.outputStream, Charsets.UTF_8).use { it.write(cuerpo.toString()) }

            val codigo = conexion.responseCode
            val entrada = if (codigo in 200..299) conexion.inputStream else conexion.errorStream
            val texto = entrada?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { br -> br.readText() }
            } ?: ""

            if (texto.isBlank()) null else JSONObject(texto)
        } catch (e: Exception) {
            null
        } finally {
            conexion?.disconnect()
        }
    }
}
