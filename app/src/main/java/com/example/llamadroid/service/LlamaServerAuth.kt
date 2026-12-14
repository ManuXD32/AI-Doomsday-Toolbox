package com.example.llamadroid.service

import android.content.Context
import androidx.core.content.edit
import com.example.llamadroid.LlamaApplication
import okhttp3.Interceptor
import okhttp3.Response
import java.net.HttpURLConnection
import java.net.URI
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Automatic `--api-key` for llama-server.
 *
 * llama.cpp refuses to start `--tools` on a non-loopback host without a key, so the app generates
 * one random key per server port, persists it, and attaches it to every in-app request that targets
 * that local server. Loopback-only servers and servers without tools keep running without a key.
 */
object LlamaServerAuth {
    private const val PREFS = "llama_server_api_keys"
    private const val API_KEY_FLAG = "--api-key"
    private const val DEFAULT_PORT = 8080
    private const val DEFAULT_HOST = "127.0.0.1"
    private const val REDACTED = "<redacted>"

    private val activeKeys = ConcurrentHashMap<Int, String>()

    /** Adds `Authorization: Bearer <key>` to loopback requests for ports that run with a key. */
    val interceptor: Interceptor = Interceptor { chain ->
        val request = chain.request()
        val header = if (request.header("Authorization") == null) {
            headerFor(request.url.host, request.url.port)
        } else null
        chain.proceed(
            if (header == null) request else request.newBuilder().header("Authorization", header).build()
        )
    }

    fun isLoopbackHost(host: String): Boolean {
        val h = host.trim().trim('[', ']').lowercase()
        return h == "localhost" || h == "::1" || h == "0:0:0:0:0:0:0:1" || h.startsWith("127.")
    }

    /** Key currently used by the local server on [port], or null when it runs without one. */
    fun keyForPort(port: Int): String? = activeKeys[port]

    fun headerFor(host: String, port: Int): String? {
        if (activeKeys.isEmpty()) return null
        if (!isLoopbackHost(host) && host.trim() != "0.0.0.0") return null
        return activeKeys[port]?.let { "Bearer $it" }
    }

    fun headerForUrl(url: String): String? = runCatching {
        val uri = URI(url.trim())
        val port = if (uri.port > 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
        headerFor(uri.host ?: return null, port)
    }.getOrNull()

    /** Applies the key to an [HttpURLConnection] aimed at a local llama-server. */
    fun apply(connection: HttpURLConnection) {
        val url = connection.url
        headerFor(url.host, if (url.port > 0) url.port else url.defaultPort)?.let {
            connection.setRequestProperty("Authorization", it)
        }
    }

    /** Persisted key for [port], generating one on first use. */
    fun keyForPortOrCreate(port: Int, context: Context = LlamaApplication.instance): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = "port_$port"
        prefs.getString(name, null)?.takeIf { it.length >= 32 }?.let { return it }
        val fresh = generateKey()
        prefs.edit { putString(name, fresh) }
        return fresh
    }

    internal fun generateKey(random: SecureRandom = SecureRandom()): String =
        ByteArray(32).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    /** Whether these launch args need an automatic key: tools on, non-loopback host, no key yet. */
    internal fun needsAutoKey(args: List<String>): Boolean {
        if (!args.contains("--tools")) return false
        if (args.any { it == API_KEY_FLAG || it == "--api-key-file" || it == "--allow-unauthenticated-tools" }) return false
        return !isLoopbackHost(launchHost(args))
    }

    internal fun launchHost(args: List<String>): String =
        valueAfter(args, "--host", "-H") ?: DEFAULT_HOST

    internal fun launchPort(args: List<String>): Int =
        valueAfter(args, "--port")?.toIntOrNull() ?: DEFAULT_PORT

    private fun valueAfter(args: List<String>, vararg flags: String): String? {
        val index = args.indexOfFirst { it in flags }
        return if (index >= 0) args.getOrNull(index + 1) else null
    }

    /**
     * Returns [args] plus `--api-key <key>` when required and registers the key for in-app clients.
     * A launch that does not need a key clears any stale registration for its port.
     */
    fun withAutoApiKey(args: List<String>, keyProvider: (Int) -> String = { keyForPortOrCreate(it) }): List<String> {
        val port = launchPort(args)
        if (!needsAutoKey(args)) {
            if (!args.contains(API_KEY_FLAG)) activeKeys.remove(port)
            return args
        }
        val key = keyProvider(port)
        activeKeys[port] = key
        return args + listOf(API_KEY_FLAG, key)
    }

    /** Called when a server on [port] stops. */
    fun clear(port: Int) {
        activeKeys.remove(port)
    }

    /** Masks the value after `--api-key` so command logs and copy-command UIs never expose it. */
    fun redact(args: List<String>): List<String> = args.mapIndexed { index, token ->
        if (index > 0 && args[index - 1] == API_KEY_FLAG) REDACTED else token
    }
}

/** Casts to [HttpURLConnection] and attaches the local llama-server key when one applies. */
internal fun java.net.URLConnection.asLlamaHttp(): HttpURLConnection =
    (this as HttpURLConnection).also { LlamaServerAuth.apply(it) }
