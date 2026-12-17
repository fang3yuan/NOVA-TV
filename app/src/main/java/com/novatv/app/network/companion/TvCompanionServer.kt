package com.novatv.app.network.companion

import com.novatv.app.data.model.IptvOrgCatalog
import com.novatv.app.data.repository.AddonRepository
import com.novatv.app.data.repository.IptvRepository
import com.novatv.app.data.repository.XtreamRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Collections

data class CompanionServerState(
    val isRunning: Boolean = false,
    val localUrl: String? = null,
    val lastSyncedNote: String? = null,
    val errorMessage: String? = null
)

/**
 * Lightweight embedded LAN HTTP companion server so Android TV users can configure
 * playlists, Stremio addons, and Xtream Codes directly from a phone browser on the same Wi-Fi
 * without typing URLs using a TV remote D-pad.
 */
class TvCompanionServer(
    private val iptvRepository: IptvRepository,
    private val addonRepository: AddonRepository,
    private val xtreamRepository: XtreamRepository,
    private val port: Int = DEFAULT_PORT
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var acceptJob: Job? = null
    private var serverSocket: ServerSocket? = null

    private val _state = MutableStateFlow(CompanionServerState())
    val state: StateFlow<CompanionServerState> = _state.asStateFlow()

    @Synchronized
    fun start() {
        if (acceptJob?.isActive == true) return
        val ip = resolveLocalWifiIpv4()
        try {
            val socket = ServerSocket(port)
            serverSocket = socket
            val url = "http://${ip ?: "127.0.0.1"}:$port"
            _state.value = CompanionServerState(
                isRunning = true,
                localUrl = url,
                lastSyncedNote = null,
                errorMessage = if (ip == null) {
                    "No Wi-Fi IP detected. Connect your TV to Wi-Fi and restart Phone Setup."
                } else {
                    null
                }
            )
            acceptJob = scope.launch {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }
        } catch (t: Throwable) {
            _state.value = CompanionServerState(
                isRunning = false,
                localUrl = null,
                errorMessage = t.message ?: "Unable to start local Phone Setup server."
            )
        }
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        _state.value = _state.value.copy(isRunning = false, localUrl = null)
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 10_000
            val input = BufferedInputStream(s.getInputStream())
            val headerLines = mutableListOf<String>()
            val lineBuf = StringBuilder()
            var contentLength = 0

            // Read HTTP headers safely
            while (headerLines.size < 64) {
                val b = input.read()
                if (b == -1) break
                if (b == '\n'.code) {
                    val line = lineBuf.toString().trimEnd('\r')
                    lineBuf.clear()
                    if (line.isEmpty()) break
                    headerLines += line
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(":").trim().toIntOrNull()?.coerceIn(0, MAX_BODY_BYTES) ?: 0
                    }
                } else if (lineBuf.length < 2048) {
                    lineBuf.append(b.toChar())
                }
            }

            val requestLine = headerLines.firstOrNull().orEmpty()
            val parts = requestLine.split(' ')
            val method = parts.getOrNull(0)?.uppercase() ?: "GET"
            val path = parts.getOrNull(1)?.substringBefore('?') ?: "/"

            val bodyText = if (method == "POST" && contentLength > 0) {
                val buf = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = input.read(buf, readTotal, contentLength - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                String(buf, 0, readTotal, StandardCharsets.UTF_8)
            } else {
                ""
            }

            val feedback: Pair<Boolean, String>? = if (method == "POST") {
                processPost(path, parseFormUrlEncoded(bodyText))
            } else {
                null
            }

            val html = renderMobileHtml(feedback)
            writeHttpResponse(s.getOutputStream(), 200, "text/html; charset=utf-8", html)
        }
    }

    private fun processPost(path: String, form: Map<String, String>): Pair<Boolean, String> {
        return runBlocking {
            when (path) {
                "/starter-pack" -> {
                    val starterIds = setOf(
                        "iptv_org_arabic",
                        "iptv_org_sports",
                        "iptv_org_news",
                        "iptv_org_movies",
                        "iptv_org_kids"
                    )
                    val targets = IptvOrgCatalog.presets.filter { it.sourceId in starterIds }
                    val results = coroutineScope {
                        targets.map { preset ->
                            async { iptvRepository.enablePresetPlaylist(preset) }
                        }.awaitAll()
                    }
                    val total = results.mapNotNull { it.getOrNull()?.channelCount }.sum()
                    val ok = results.any { it.isSuccess }
                    val msg = if (ok) {
                        "Starter pack loaded ($total channels synced to Live TV)."
                    } else {
                        "Failed to load starter feeds. Check TV internet connection."
                    }
                    if (ok) _state.value = _state.value.copy(lastSyncedNote = msg)
                    ok to msg
                }

                "/playlist" -> {
                    val name = form["name"].orEmpty().trim()
                    val url = form["url"].orEmpty().trim()
                    iptvRepository.addCustomPlaylist(name, url).fold(
                        onSuccess = { summary ->
                            val msg = "Playlist added (${summary.channelCount} channels)."
                            _state.value = _state.value.copy(lastSyncedNote = msg)
                            true to msg
                        },
                        onFailure = { err ->
                            false to (err.message ?: "Invalid playlist URL.")
                        }
                    )
                }

                "/addon" -> {
                    val url = form["url"].orEmpty().trim()
                    addonRepository.installAddon(url).fold(
                        onSuccess = { addon ->
                            val msg = "Installed addon: ${addon.name} v${addon.version}."
                            _state.value = _state.value.copy(lastSyncedNote = msg)
                            true to msg
                        },
                        onFailure = { err ->
                            false to (err.message ?: "Invalid Stremio addon URL.")
                        }
                    )
                }

                "/xtream" -> {
                    val server = form["serverUrl"].orEmpty().trim()
                    val user = form["username"].orEmpty().trim()
                    val pass = form["password"].orEmpty()
                    xtreamRepository.configureAndSyncLive(server, user, pass).fold(
                        onSuccess = { info ->
                            val msg = "Xtream connected as ${info.username} (${info.status})."
                            _state.value = _state.value.copy(lastSyncedNote = msg)
                            true to msg
                        },
                        onFailure = { err ->
                            false to (err.message ?: "Xtream authentication failed.")
                        }
                    )
                }

                else -> false to "Unknown setup action."
            }
        }
    }

    private fun parseFormUrlEncoded(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in raw.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val key = URLDecoder.decode(pair.substring(0, eq), "UTF-8")
            val value = URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
            result[key] = value
        }
        return result
    }

    private fun writeHttpResponse(out: OutputStream, code: Int, contentType: String, body: String) {
        val bodyBytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $code OK\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(header.toByteArray(StandardCharsets.US_ASCII))
        out.write(bodyBytes)
        out.flush()
    }

    private fun renderMobileHtml(feedback: Pair<Boolean, String>?): String {
        val banner = feedback?.let { (ok, msg) ->
            val bg = if (ok) "#1B3B2B" else "#3B1B24"
            val border = if (ok) "#44C783" else "#FF6B8A"
            """<div style="background:$bg;border:1px solid $border;padding:12px 14px;border-radius:12px;margin-bottom:16px;font-size:14px;">${escapeHtml(msg)}</div>"""
        }.orEmpty()

        return """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>NOVA TV · Quick Phone Setup</title>
<style>
  body{margin:0;background:#07070D;color:#F4F3FA;font-family:system-ui,-apple-system,sans-serif;padding:20px;}
  .wrap{max-width:480px;margin:0 auto;}
  h1{font-size:22px;margin:0 0 4px;}
  p{color:#A5A4C2;font-size:13px;margin:0 0 18px;}
  .card{background:#101329;border:1px solid #282D54;border-radius:16px;padding:16px;margin-bottom:14px;}
  .card h2{font-size:15px;margin:0 0 8px;}
  input{width:100%;box-sizing:border-box;background:#07070D;border:1px solid #282D54;border-radius:10px;padding:11px 12px;color:#F4F3FA;font-size:14px;margin-bottom:10px;}
  button{width:100%;background:#7541D8;border:none;border-radius:10px;padding:12px;color:#fff;font-weight:600;font-size:14px;cursor:pointer;}
</style>
</head>
<body>
<div class="wrap">
  <h1>NOVA TV · Phone Setup</h1>
  <p>إعداد سريع من الجوال بدون كتابة روابط على التلفزيون · Push sources directly to your TV.</p>
  $banner
  <div class="card">
    <h2>1-Tap Live TV Starter Pack (Arabic, Sports, News, Movies, Kids)</h2>
    <form method="post" action="/starter-pack">
      <button type="submit">Load Starter Channels to TV</button>
    </form>
  </div>
  <div class="card">
    <h2>Add M3U / M3U8 Playlist</h2>
    <form method="post" action="/playlist">
      <input name="name" placeholder="Playlist Label (optional)"/>
      <input name="url" type="url" required placeholder="https://example.com/playlist.m3u"/>
      <button type="submit">Send Playlist to TV</button>
    </form>
  </div>
  <div class="card">
    <h2>Install Stremio Addon URL</h2>
    <form method="post" action="/addon">
      <input name="url" type="url" required placeholder="https://addon.example.com/manifest.json"/>
      <button type="submit">Install Addon on TV</button>
    </form>
  </div>
  <div class="card">
    <h2>Connect Xtream Codes</h2>
    <form method="post" action="/xtream">
      <input name="serverUrl" type="url" required placeholder="http://server.example.com:8080"/>
      <input name="username" required placeholder="Username"/>
      <input name="password" type="password" required placeholder="Password"/>
      <button type="submit">Connect Xtream on TV</button>
    </form>
  </div>
</div>
</body>
</html>"""
    }

    private fun escapeHtml(input: String): String =
        input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    private fun resolveLocalWifiIpv4(): String? {
        return runCatching {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            interfaces.asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { Collections.list(it.inetAddresses).asSequence() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_PORT = 8787
        private const val MAX_BODY_BYTES = 64 * 1024
    }
}
