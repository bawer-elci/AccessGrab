package com.baverelci.accessgrab.bridge

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Environment
import android.os.PowerManager
import com.baverelci.accessgrab.data.AppLogger
import com.baverelci.accessgrab.data.DownloadedMediaFile
import com.baverelci.accessgrab.data.MediaFileManager
import com.baverelci.accessgrab.downloader.DownloadHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder

data class BridgeState(
    val isRunning: Boolean = false,
    val serverUrl: String = "",
    val port: Int = 8686,
    val transferredCount: Int = 0,
    val statusNote: String = ""
)

/**
 * AccessGrab Bilgisayar (NVDA / JAWS) Kablosuz Köprüsü:
 * Kütüphanedeki tüm ses ve video dosyalarını aynı Wi-Fi veya Mobil Hotspot ağındaki bilgisayara
 * %100 ekran okuyucu uyumlu semantik web arayüzüyle açar, tarayıcıda ileri-geri sararak (HTTP 206) çalar,
 * tek tıkla bilgisayara indirir ve bilgisayardan telefona kablosuz medya yüklemeyi destekler.
 */
object PcWirelessBridgeServer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var appCtx: Context? = null

    @Volatile
    var onLibraryChanged: (() -> Unit)? = null

    private val _state = MutableStateFlow(BridgeState())
    val state: StateFlow<BridgeState> = _state.asStateFlow()

    fun start(context: Context): Result<String> {
        if (_state.value.isRunning && serverSocket?.isClosed == false) {
            return Result.success(_state.value.serverUrl)
        }
        stop()

        val ctx = context.applicationContext
        appCtx = ctx
        val localIp = detectLocalLanIpv4()
            ?: return Result.failure(
                Exception("Telefonunuz bir Wi-Fi ağına bağlı değil veya Mobil Erişim Noktası kapalı. Bilgisayarınızla aynı ağa bağlanıp tekrar deneyin.")
            )

        var boundSocket: ServerSocket? = null
        var boundPort = 8686
        for (candidatePort in 8686..8696) {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress("0.0.0.0", candidatePort))
                boundSocket = ss
                boundPort = candidatePort
                break
            } catch (_: Exception) {}
        }

        val activeServer = boundSocket
            ?: return Result.failure(Exception("Kablosuz köprü portu açılamadı. Lütfen tekrar deneyin."))

        serverSocket = activeServer
        acquireLocks(ctx)

        val url = "http://$localIp:$boundPort"
        _state.value = BridgeState(
            isRunning = true,
            serverUrl = url,
            port = boundPort,
            transferredCount = 0,
            statusNote = "Bilgisayarınızda tarayıcıya $url yazarak bağlanabilirsiniz."
        )

        acceptJob = scope.launch {
            AppLogger.log("BRIDGE_START", "NVDA Kablosuz Köprü başlatıldı: $url")
            while (isActive && !activeServer.isClosed) {
                try {
                    val client = activeServer.accept()
                    launch {
                        handleClientSocket(client)
                    }
                } catch (_: Exception) {
                    if (activeServer.isClosed) break
                }
            }
        }
        return Result.success(url)
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {}
        serverSocket = null
        releaseLocks()
        if (_state.value.isRunning) {
            AppLogger.log("BRIDGE_STOP", "NVDA Kablosuz Köprü kapatıldı")
        }
        _state.value = BridgeState()
    }

    private fun acquireLocks(ctx: Context) {
        try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AccessGrab:BridgeWakeLock")?.apply {
                acquire(60 * 60 * 1000L)
            }
            val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AccessGrab:BridgeWifiLock")?.apply {
                acquire()
            }
        } catch (_: Exception) {}
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
        wakeLock = null
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {}
        wifiLock = null
    }

    private fun detectLocalLanIpv4(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<Pair<Int, String>>()

            for (nif in interfaces) {
                if (!nif.isUp || nif.isLoopback) continue
                val ifName = nif.name.lowercase()
                if (ifName.startsWith("rmnet") || ifName.startsWith("ccmni") || ifName.startsWith("tun") || ifName.startsWith("dummy")) {
                    continue
                }
                val priority = when {
                    ifName.startsWith("wlan") || ifName.startsWith("swlan") -> 0
                    ifName.startsWith("ap") || ifName.contains("hotspot") || ifName.startsWith("rndis") -> 1
                    ifName.startsWith("eth") -> 2
                    else -> 3
                }
                for (addr in nif.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            candidates.add(priority to ip)
                        }
                    }
                }
            }
            return candidates.minByOrNull { it.first }?.second
        } catch (_: Exception) {
            return null
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
            if (sb.length > 8192) break
        }
        return sb.toString()
    }

    private fun handleClientSocket(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 60_000
            val rawIn = BufferedInputStream(sock.getInputStream(), 65536)
            val rawOut = BufferedOutputStream(sock.getOutputStream(), 65536)

            val requestLine = readAsciiLine(rawIn) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val fullTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(rawIn) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
            }

            val qIdx = fullTarget.indexOf('?')
            val path = if (qIdx >= 0) fullTarget.substring(0, qIdx) else fullTarget
            val query = if (qIdx >= 0) fullTarget.substring(qIdx + 1) else ""

            when {
                (method == "GET" || method == "HEAD") && (path == "/" || path == "/index.html") -> {
                    servePortalHtml(rawOut, headOnly = method == "HEAD")
                }
                (method == "GET" || method == "HEAD") && path.startsWith("/stream/") -> {
                    val idx = path.removePrefix("/stream/").toIntOrNull()
                    serveMediaFile(idx, headers["range"], asAttachment = false, headOnly = method == "HEAD", out = rawOut)
                }
                (method == "GET" || method == "HEAD") && path.startsWith("/download/") -> {
                    val idx = path.removePrefix("/download/").toIntOrNull()
                    serveMediaFile(idx, headers["range"], asAttachment = true, headOnly = method == "HEAD", out = rawOut)
                }
                method == "PUT" && path == "/upload" -> {
                    val contentLen = headers["content-length"]?.toLongOrNull() ?: -1L
                    handleFileUpload(query, contentLen, rawIn, rawOut)
                }
                else -> {
                    sendSimpleResponse(rawOut, "404 Not Found", "text/plain; charset=utf-8", "Bulunamadı")
                }
            }
            rawOut.flush()
        }
    }

    private fun handleFileUpload(query: String, contentLength: Long, input: InputStream, out: OutputStream) {
        val ctx = appCtx
        if (ctx == null || contentLength <= 0L) {
            sendSimpleResponse(out, "400 Bad Request", "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Geçersiz dosya boyutu\"}")
            return
        }

        var rawName = "Bilgisayardan_Medya.mp3"
        for (kv in query.split("&")) {
            val eq = kv.indexOf('=')
            if (eq > 0 && kv.substring(0, eq) == "name") {
                rawName = try {
                    URLDecoder.decode(kv.substring(eq + 1), "UTF-8")
                } catch (_: Exception) {
                    "Bilgisayardan_Medya.mp3"
                }
            }
        }

        val lower = rawName.lowercase()
        val ext = when {
            lower.endsWith(".mp4") -> "mp4"
            lower.endsWith(".m4a") -> "m4a"
            lower.endsWith(".mp3") -> "mp3"
            else -> {
                sendSimpleResponse(
                    out,
                    "400 Bad Request",
                    "application/json; charset=utf-8",
                    "{\"ok\":false,\"error\":\"Yalnızca MP3, M4A ve MP4 medya dosyaları yüklenebilir.\"}"
                )
                return
            }
        }

        val baseTitle = rawName.substringBeforeLast('.')
            .replace(Regex("[^a-zA-Z0-9çÇğĞıİöÖşŞüÜ\\s_-]"), "")
            .trim()
            .take(65)
            .ifEmpty { "PC_Aktarim_${System.currentTimeMillis() % 10000}" }
        val safeFileName = "$baseTitle.$ext"
        val mimeType = when (ext) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            else -> "video/mp4"
        }

        val appBaseDir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir
        val dir = File(appBaseDir, "AccessGrab").apply { mkdirs() }
        val tmpFile = File(dir, ".pc_up_${System.currentTimeMillis()}.part")
        val finalFile = File(dir, safeFileName)

        try {
            var remaining = contentLength
            val buf = ByteArray(131072)
            FileOutputStream(tmpFile).use { fos ->
                while (remaining > 0L) {
                    val toRead = minOf(buf.size.toLong(), remaining).toInt()
                    val r = input.read(buf, 0, toRead)
                    if (r <= 0) break
                    fos.write(buf, 0, r)
                    remaining -= r
                }
                fos.flush()
            }

            if (remaining != 0L || tmpFile.length() <= 0L) {
                tmpFile.delete()
                sendSimpleResponse(out, "400 Bad Request", "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Dosya aktarımı yarım kaldı.\"}")
                return
            }

            if (finalFile.exists()) finalFile.delete()
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.copyTo(finalFile, overwrite = true)
                tmpFile.delete()
            }
            DownloadHelper.exportToPublicDownloads(ctx, finalFile, safeFileName, mimeType)

            _state.value = _state.value.copy(
                transferredCount = _state.value.transferredCount + 1,
                statusNote = "Bilgisayardan alındı: $safeFileName"
            )
            onLibraryChanged?.invoke()
            sendSimpleResponse(
                out,
                "200 OK",
                "application/json; charset=utf-8",
                "{\"ok\":true,\"name\":\"${escapeJson(safeFileName)}\"}"
            )
        } catch (e: Exception) {
            try { tmpFile.delete() } catch (_: Exception) {}
            sendSimpleResponse(
                out,
                "500 Internal Server Error",
                "application/json; charset=utf-8",
                "{\"ok\":false,\"error\":\"${escapeJson(e.localizedMessage ?: "Kayıt hatası")}\"}"
            )
        }
    }

    private fun serveMediaFile(
        index: Int?,
        rangeHeader: String?,
        asAttachment: Boolean,
        headOnly: Boolean,
        out: OutputStream
    ) {
        val ctx = appCtx
        val files = MediaFileManager.getDownloadedFiles(ctx)
        if (index == null || index !in files.indices) {
            sendSimpleResponse(out, "404 Not Found", "text/plain; charset=utf-8", "Medya bulunamadı")
            return
        }

        val item = files[index]
        val file = item.file
        if (!file.exists() || file.length() <= 0L) {
            sendSimpleResponse(out, "404 Not Found", "text/plain; charset=utf-8", "Dosya mevcut değil")
            return
        }

        val totalLen = file.length()
        val ext = file.extension.lowercase()
        val mime = when (ext) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            else -> "video/mp4"
        }
        val dlFileName = "${item.name}.$ext"
        val encodedName = URLEncoder.encode(dlFileName, "UTF-8").replace("+", "%20")
        val asciiFallback = dlFileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dispType = if (asAttachment) "attachment" else "inline"

        var start = 0L
        var end = totalLen - 1L
        var isPartial = false

        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=", ignoreCase = true)) {
            val spec = rangeHeader.substring(6).trim().split(",")[0]
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val sStr = spec.substring(0, dash).trim()
                val eStr = spec.substring(dash + 1).trim()
                start = sStr.toLongOrNull()?.coerceIn(0L, totalLen - 1L) ?: 0L
                end = if (eStr.isNotEmpty()) {
                    eStr.toLongOrNull()?.coerceIn(start, totalLen - 1L) ?: (totalLen - 1L)
                } else {
                    totalLen - 1L
                }
                isPartial = true
            }
        }

        val sendLen = (end - start) + 1L
        val status = if (isPartial) "206 Partial Content" else "200 OK"
        val headerBuilder = StringBuilder()
        headerBuilder.append("HTTP/1.1 $status\r\n")
        headerBuilder.append("Content-Type: $mime\r\n")
        headerBuilder.append("Content-Length: $sendLen\r\n")
        headerBuilder.append("Accept-Ranges: bytes\r\n")
        if (isPartial) {
            headerBuilder.append("Content-Range: bytes $start-$end/$totalLen\r\n")
        }
        headerBuilder.append("Content-Disposition: $dispType; filename=\"$asciiFallback\"; filename*=UTF-8''$encodedName\r\n")
        headerBuilder.append("Cache-Control: no-cache\r\n")
        headerBuilder.append("Connection: close\r\n\r\n")
        out.write(headerBuilder.toString().toByteArray(Charsets.UTF_8))
        out.flush()

        if (headOnly) return

        if (asAttachment) {
            _state.value = _state.value.copy(
                transferredCount = _state.value.transferredCount + 1,
                statusNote = "Bilgisayara indiriliyor: ${item.name}"
            )
        }

        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buf = ByteArray(131072)
            var left = sendLen
            while (left > 0L) {
                val chunk = minOf(buf.size.toLong(), left).toInt()
                val read = raf.read(buf, 0, chunk)
                if (read <= 0) break
                out.write(buf, 0, read)
                left -= read
            }
        }
    }

    private fun servePortalHtml(out: OutputStream, headOnly: Boolean) {
        val files = MediaFileManager.getDownloadedFiles(appCtx)
        val html = buildAccessiblePortalHtml(files)
        val bytes = html.toByteArray(Charsets.UTF_8)
        val hdr = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(hdr.toByteArray(Charsets.UTF_8))
        if (!headOnly) {
            out.write(bytes)
        }
    }

    private fun sendSimpleResponse(out: OutputStream, status: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val hdr = "HTTP/1.1 $status\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(hdr.toByteArray(Charsets.UTF_8))
        out.write(bytes)
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun escapeJson(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", " ")

    private fun buildAccessiblePortalHtml(files: List<DownloadedMediaFile>): String {
        val itemsHtml = StringBuilder()
        if (files.isEmpty()) {
            itemsHtml.append("<p>Telefon kütüphanenizde henüz indirilmiş bir medya dosyası bulunmuyor. Yukarıdaki bölümden bilgisayarınızdaki MP3 veya MP4 dosyalarını telefonunuza gönderebilirsiniz.</p>")
        } else {
            itemsHtml.append("<ul id=\"mediaList\" style=\"list-style:none;padding:0;margin:0;\">")
            files.forEachIndexed { idx, f ->
                val safeTitle = escapeHtml(f.name)
                val kind = if (f.isAudio) "audio" else "video"
                val kindLabel = if (f.isAudio) "Ses (${f.extension})" else "Video (${f.extension})"
                itemsHtml.append(
                    """
                    <li class="media-item" data-kind="$kind" data-title="${safeTitle.lowercase()}" style="background:#181818;border:2px solid #333;border-radius:14px;padding:16px;margin-bottom:14px;">
                      <h3 style="margin:0 0 6px 0;color:#FFD600;font-size:1.2rem;">${idx + 1}. $safeTitle</h3>
                      <p style="margin:0 0 12px 0;color:#DDD;font-size:0.95rem;">Tür: $kindLabel • Boyut: ${escapeHtml(f.formattedSize)} • Tarih: ${escapeHtml(f.formattedDate)}</p>
                      <div style="display:flex;flex-wrap:wrap;gap:10px;">
                        <button type="button" class="btn-play" onclick="togglePlay($idx, '$kind', '${safeTitle.replace("'", "\\'")}')" aria-label="$safeTitle dosyasını tarayıcıda oynat veya kapat">Tarayıcıda Dinle / İzle</button>
                        <a class="btn-dl" href="/download/$idx" download aria-label="$safeTitle dosyasını bilgisayara indir (${escapeHtml(f.formattedSize)})">Bilgisayara İndir (${escapeHtml(f.formattedSize)})</a>
                      </div>
                      <div id="playerBox_$idx" style="margin-top:12px;display:none;"></div>
                    </li>
                    """.trimIndent()
                )
            }
            itemsHtml.append("</ul>")
        }

        return """
<!DOCTYPE html>
<html lang="tr">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>AccessGrab Bilgisayar (NVDA) Kablosuz Köprüsü</title>
<style>
  body { font-family: system-ui, -apple-system, Segoe UI, Roboto, sans-serif; background:#0D0D0D; color:#F5F5F5; max-width:860px; margin:0 auto; padding:20px; line-height:1.5; }
  h1, h2 { color:#FFD600; }
  .card { background:#161616; border:2px solid #FFD600; border-radius:16px; padding:18px; margin-bottom:22px; }
  button, a.btn-dl, input[type="file"], input[type="search"] { font-size:1rem; border-radius:10px; padding:11px 16px; font-weight:600; }
  .btn-play, .btn-primary { background:#FFD600; color:#000; border:none; cursor:pointer; }
  .btn-filter { background:#262626; color:#FFF; border:1px solid #555; cursor:pointer; }
  .btn-filter[aria-pressed="true"] { background:#FFD600; color:#000; border-color:#FFD600; }
  a.btn-dl { background:#1F3A5F; color:#FFF; text-decoration:none; display:inline-block; border:1px solid #4A90E2; }
  button:focus, a:focus, input:focus { outline:3px solid #00E5FF; outline-offset:2px; }
  input[type="search"] { width:100%; max-width:420px; background:#222; color:#FFF; border:1px solid #666; }
</style>
</head>
<body>
<header>
  <h1>AccessGrab Bilgisayar (NVDA) Kablosuz Köprüsü</h1>
  <p>Telefonunuzdaki indirilen medyalara kablo veya bulut kullanmadan doğrudan bilgisayarınızdan erişin. Tüm kontroller NVDA ve JAWS ekran okuyucularıyla tam uyumludur.</p>
</header>

<main>
  <div id="liveStatus" role="status" aria-live="polite" style="background:#1F2937;color:#A7F3D0;padding:10px 14px;border-radius:10px;margin-bottom:18px;">
    Bağlantı hazır. Telefon kütüphanenizde toplam ${files.size} adet medya listeleniyor.
  </div>

  <section class="card" aria-labelledby="uploadHeading">
    <h2 id="uploadHeading" style="margin-top:0;">Bilgisayardan Telefona Medya Gönder (MP3 / M4A / MP4)</h2>
    <p>Bilgisayarınızdaki ses veya video dosyalarını seçip doğrudan telefonunuzun AccessGrab Kütüphanesi'ne kablosuz aktarabilirsiniz.</p>
    <div style="display:flex;flex-wrap:wrap;gap:12px;align-items:center;">
      <label for="pcFiles" style="font-weight:bold;">Dosya Seçin:</label>
      <input id="pcFiles" type="file" accept=".mp3,.m4a,.mp4,audio/*,video/*" multiple />
      <button type="button" id="sendBtn" class="btn-primary" onclick="uploadSelectedFiles()">Seçilenleri Telefona Gönder</button>
    </div>
  </section>

  <section aria-labelledby="libHeading">
    <h2 id="libHeading">Telefondaki Kütüphanem (${files.size} Dosya)</h2>
    <div style="display:flex;flex-wrap:wrap;gap:10px;align-items:center;margin-bottom:16px;">
      <label for="searchBox" style="font-weight:bold;">Kütüphanede Ara:</label>
      <input id="searchBox" type="search" placeholder="Şarkı veya video adı yazın…" oninput="applyFilter()" />
      <button type="button" class="btn-filter" id="fltAll" aria-pressed="true" onclick="setKindFilter('all')">Tümü</button>
      <button type="button" class="btn-filter" id="fltAudio" aria-pressed="false" onclick="setKindFilter('audio')">Sadece Ses</button>
      <button type="button" class="btn-filter" id="fltVideo" aria-pressed="false" onclick="setKindFilter('video')">Sadece Video</button>
    </div>
    $itemsHtml
  </section>
</main>

<script>
let activeKind = 'all';
function announce(msg) {
  const el = document.getElementById('liveStatus');
  if (el) el.textContent = msg;
}
function setKindFilter(k) {
  activeKind = k;
  document.getElementById('fltAll').setAttribute('aria-pressed', k === 'all');
  document.getElementById('fltAudio').setAttribute('aria-pressed', k === 'audio');
  document.getElementById('fltVideo').setAttribute('aria-pressed', k === 'video');
  applyFilter();
}
function applyFilter() {
  const q = (document.getElementById('searchBox')?.value || '').toLowerCase().trim();
  const items = document.querySelectorAll('.media-item');
  let shown = 0;
  items.forEach(li => {
    const k = li.getAttribute('data-kind');
    const t = li.getAttribute('data-title') || '';
    const ok = (activeKind === 'all' || k === activeKind) && (!q || t.includes(q));
    li.style.display = ok ? '' : 'none';
    if (ok) shown++;
  });
  announce(shown + ' dosya görüntüleniyor.');
}
function togglePlay(idx, kind, title) {
  const box = document.getElementById('playerBox_' + idx);
  if (!box) return;
  if (box.style.display !== 'none' && box.innerHTML !== '') {
    box.innerHTML = '';
    box.style.display = 'none';
    announce(title + ' oynatıcısı kapatıldı.');
    return;
  }
  document.querySelectorAll('[id^="playerBox_"]').forEach(other => {
    other.innerHTML = '';
    other.style.display = 'none';
  });
  box.style.display = 'block';
  if (kind === 'audio') {
    box.innerHTML = '<audio controls autoplay style="width:100%;" src="/stream/' + idx + '"></audio>';
  } else {
    box.innerHTML = '<video controls autoplay style="width:100%;max-height:420px;background:#000;border-radius:10px;" src="/stream/' + idx + '"></video>';
  }
  const mediaEl = box.querySelector(kind);
  if (mediaEl) mediaEl.focus();
  announce(title + ' oynatılıyor.');
}
async function uploadSelectedFiles() {
  const input = document.getElementById('pcFiles');
  const btn = document.getElementById('sendBtn');
  if (!input || !input.files || input.files.length === 0) {
    announce('Lütfen önce bilgisayarınızdan en az bir MP3, M4A veya MP4 dosyası seçin.');
    return;
  }
  btn.disabled = true;
  const files = Array.from(input.files);
  let doneCount = 0;
  for (let i = 0; i < files.length; i++) {
    const file = files[i];
    announce('(' + (i + 1) + '/' + files.length + ') ' + file.name + ' telefona gönderiliyor…');
    try {
      const ok = await new Promise((resolve) => {
        const xhr = new XMLHttpRequest();
        xhr.open('PUT', '/upload?name=' + encodeURIComponent(file.name), true);
        xhr.upload.onprogress = (ev) => {
          if (ev.lengthComputable) {
            const pct = Math.round((ev.loaded * 100) / ev.total);
            if (pct % 25 === 0) announce(file.name + ' yükleniyor: %' + pct);
          }
        };
        xhr.onload = () => resolve(xhr.status === 200);
        xhr.onerror = () => resolve(false);
        xhr.send(file);
      });
      if (ok) doneCount++;
    } catch (e) {}
  }
  btn.disabled = false;
  if (doneCount > 0) {
    announce(doneCount + ' dosya telefonunuzun AccessGrab Kütüphanesi\\'ne başarıyla eklendi! Sayfa yenileniyor…');
    setTimeout(() => window.location.reload(), 1200);
  } else {
    announce('Dosya gönderilemedi. Yalnızca MP3, M4A veya MP4 seçtiğinizden emin olun.');
  }
}
</script>
</body>
</html>
        """.trimIndent()
    }
}
