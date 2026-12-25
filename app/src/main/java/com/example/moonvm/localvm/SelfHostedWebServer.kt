package com.example.moonvm.localvm

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

data class SelfHostSite(
    val id: String,
    val name: String,
    val repoUrl: String,
    val branch: String,
    val port: Int,
    val siteDir: String,
    val targetVmId: String = "host",
    val targetVmName: String = "In-App",
    val status: String = "STOPPED", // STOPPED | DEPLOYING | RUNNING | ERROR
    val localUrl: String = "http://127.0.0.1:$port",
    val lanUrl: String = "http://127.0.0.1:$port",
    val logs: List<String> = emptyList(),
    val error: String? = null
)

/**
 * Real, pure-Kotlin embedded HTTP static server running directly inside MoonVM
 * with zero Termux dependency. Downloads public GitHub repositories via HTTPS ZIP,
 * extracts safely into app-private storage (filesDir/moonvm/selfhost/), and serves
 * real HTTP traffic on 127.0.0.1:<port> and the device LAN IP.
 */
class SelfHostedWebServer(context: Context) {

    private val baseDir = File(context.filesDir, "moonvm/selfhost").apply { mkdirs() }
    private val indexFile = File(baseDir, "sites.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sockets = ConcurrentHashMap<String, ServerSocket>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _sites = MutableStateFlow(loadSites().map { it.copy(status = "STOPPED") })
    val sites: StateFlow<List<SelfHostSite>> = _sites.asStateFlow()

    fun getDeviceLanIp(): String {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull() ?: "127.0.0.1"
    }

    fun deployGitHubStatic(
        repoUrl: String,
        branch: String,
        port: Int,
        targetVmId: String,
        targetVmName: String
    ): Result<SelfHostSite> {
        val cleanUrl = repoUrl.trim()
        val match = GITHUB_URL_REGEX.matchEntire(cleanUrl)
            ?: return Result.failure(IllegalArgumentException("Enter a valid GitHub URL: https://github.com/owner/repo"))
        val owner = match.groupValues[1]
        val repo = match.groupValues[2]
        val cleanBranch = branch.trim()
        if (cleanBranch.isNotEmpty() && !BRANCH_REGEX.matches(cleanBranch)) {
            return Result.failure(IllegalArgumentException("Invalid branch name."))
        }
        val safePort = port.coerceIn(1024, 65535)
        val id = "self_" + UUID.randomUUID().toString().take(8)
        val siteDir = File(baseDir, id).apply { mkdirs() }
        val lanIp = getDeviceLanIp()

        val initial = SelfHostSite(
            id = id,
            name = repo,
            repoUrl = cleanUrl,
            branch = cleanBranch.ifBlank { "auto" },
            port = safePort,
            siteDir = siteDir.absolutePath,
            targetVmId = targetVmId,
            targetVmName = targetVmName,
            status = "DEPLOYING",
            localUrl = "http://127.0.0.1:$safePort",
            lanUrl = "http://$lanIp:$safePort",
            logs = listOf("[${now()}] Fetching $owner/$repo...")
        )
        upsertSite(initial)

        scope.launch {
            try {
                val branchesToTry = if (cleanBranch.isNotBlank()) listOf(cleanBranch) else listOf("main", "master")
                var downloadedBranch: String? = null
                var lastErr: String? = null

                for (br in branchesToTry) {
                    val zipUrl = "https://github.com/$owner/$repo/archive/refs/heads/$br.zip"
                    appendLog(id, "GET $zipUrl")
                    val res = downloadAndExtractZip(zipUrl, siteDir)
                    if (res.isSuccess) {
                        downloadedBranch = br
                        appendLog(id, "Extracted ${res.getOrDefault(0)} files (branch: $br)")
                        break
                    } else {
                        lastErr = res.exceptionOrNull()?.message
                    }
                }

                if (downloadedBranch == null) {
                    throw IllegalStateException(lastErr ?: "Could not download repository archive (check repo visibility/branch).")
                }

                val rootDir = findWebRoot(siteDir)
                updateSite(id) {
                    it.copy(
                        branch = downloadedBranch,
                        siteDir = rootDir.absolutePath
                    )
                }
                startSocketServer(id)
            } catch (e: Exception) {
                appendLog(id, "ERROR: ${e.message}")
                updateSite(id) { it.copy(status = "ERROR", error = e.message) }
            }
        }
        return Result.success(initial)
    }

    fun startSite(id: String) {
        val site = _sites.value.firstOrNull { it.id == id } ?: return
        if (sockets.containsKey(id)) return
        scope.launch { startSocketServer(id) }
    }

    fun stopSite(id: String) {
        sockets.remove(id)?.let { sock ->
            runCatching { sock.close() }
        }
        appendLog(id, "Server stopped.")
        updateSite(id) { it.copy(status = "STOPPED") }
    }

    fun stopAll() {
        val ids = sockets.keys.toList()
        ids.forEach { id ->
            sockets.remove(id)?.let { runCatching { it.close() } }
        }
        val next = _sites.value.map { if (it.status == "RUNNING") it.copy(status = "STOPPED") else it }
        _sites.value = next
        saveSites(next)
    }

    fun deleteSite(id: String) {
        stopSite(id)
        val dir = File(baseDir, id)
        if (dir.exists()) dir.deleteRecursively()
        val next = _sites.value.filterNot { it.id == id }
        _sites.value = next
        saveSites(next)
    }

    private fun startSocketServer(id: String) {
        val site = _sites.value.firstOrNull { it.id == id } ?: return
        val webRoot = File(site.siteDir).canonicalFile
        if (!webRoot.exists()) {
            updateSite(id) { it.copy(status = "ERROR", error = "Site folder missing") }
            return
        }
        sockets.remove(id)?.let { runCatching { it.close() } }

        try {
            val server = ServerSocket(site.port)
            sockets[id] = server
            val lanIp = getDeviceLanIp()
            updateSite(id) {
                it.copy(
                    status = "RUNNING",
                    error = null,
                    localUrl = "http://127.0.0.1:${site.port}",
                    lanUrl = "http://$lanIp:${site.port}"
                )
            }
            appendLog(id, "Listening on http://127.0.0.1:${site.port} (LAN: http://$lanIp:${site.port})")

            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                scope.launch { handleClient(id, webRoot, client) }
            }
        } catch (e: Exception) {
            sockets.remove(id)
            appendLog(id, "Bind failed on :${site.port}: ${e.message}")
            updateSite(id) { it.copy(status = "ERROR", error = e.message) }
        }
    }

    private fun handleClient(id: String, webRoot: File, socket: Socket) {
        socket.use { s ->
            runCatching {
                s.soTimeout = 10_000
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val requestLine = reader.readLine() ?: return
                // Drain remaining headers
                while (true) {
                    val h = reader.readLine() ?: break
                    if (h.isEmpty()) break
                }
                val parts = requestLine.split(" ")
                val method = parts.getOrNull(0) ?: "GET"
                val rawPath = parts.getOrNull(1)?.substringBefore('?') ?: "/"
                val decoded = URLDecoder.decode(rawPath, "UTF-8").ifBlank { "/" }
                val relative = if (decoded == "/") "index.html" else decoded.trimStart('/')
                var target = File(webRoot, relative).canonicalFile
                if (!target.path.startsWith(webRoot.path) || !target.exists() || target.isDirectory) {
                    val nestedIndex = File(target, "index.html").canonicalFile
                    target = if (target.path.startsWith(webRoot.path) && nestedIndex.exists()) {
                        nestedIndex
                    } else {
                        File(webRoot, "index.html").canonicalFile
                    }
                }

                val out = BufferedOutputStream(s.getOutputStream())
                if (!target.exists() || !target.isFile || !target.path.startsWith(webRoot.path)) {
                    val body = "404 Not Found".toByteArray(Charsets.UTF_8)
                    val header = "HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    out.write(header.toByteArray(Charsets.US_ASCII))
                    out.write(body)
                    out.flush()
                    appendLog(id, "$method $rawPath -> 404")
                    return
                }

                val bytes = target.readBytes()
                val mime = guessMime(target.name)
                val header = "HTTP/1.1 200 OK\r\nContent-Type: $mime\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                out.write(header.toByteArray(Charsets.US_ASCII))
                if (method != "HEAD") out.write(bytes)
                out.flush()
                appendLog(id, "$method $rawPath -> 200 (${bytes.size}B)")
            }
        }
    }

    private fun downloadAndExtractZip(zipUrl: String, destDir: File): Result<Int> = runCatching {
        if (destDir.exists()) destDir.listFiles()?.forEach { it.deleteRecursively() }
        destDir.mkdirs()

        val conn = (URL(zipUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "MoonVM-Android")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code from $zipUrl")
            var count = 0
            val canonicalDest = destDir.canonicalFile
            ZipInputStream(conn.inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    val outFile = File(canonicalDest, name).canonicalFile
                    if (!outFile.path.startsWith(canonicalDest.path + File.separator)) {
                        throw SecurityException("Blocked unsafe zip entry: $name")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { fos -> zis.copyTo(fos) }
                        count++
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            count
        } finally {
            conn.disconnect()
        }
    }

    private fun findWebRoot(extractedDir: File): File {
        val children = extractedDir.listFiles()?.filter { it.isDirectory } ?: emptyList()
        val rootCandidate = if (children.size == 1) children.first() else extractedDir
        // Prefer dist/ or public/ if present and contains index.html
        listOf("public", "dist", "docs").forEach { sub ->
            val f = File(rootCandidate, sub)
            if (File(f, "index.html").exists()) return f
        }
        return rootCandidate
    }

    private fun guessMime(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "js", "mjs" -> "application/javascript; charset=utf-8"
        "json" -> "application/json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "ico" -> "image/x-icon"
        "woff2" -> "font/woff2"
        "wasm" -> "application/wasm"
        "txt", "md" -> "text/plain; charset=utf-8"
        else -> "application/octet-stream"
    }

    private fun now(): String = timeFmt.format(Date())

    private fun upsertSite(site: SelfHostSite) {
        val next = listOf(site) + _sites.value.filterNot { it.id == site.id }
        _sites.value = next
        saveSites(next)
    }

    private fun updateSite(id: String, transform: (SelfHostSite) -> SelfHostSite) {
        val next = _sites.value.map { if (it.id == id) transform(it) else it }
        _sites.value = next
        saveSites(next)
    }

    private fun appendLog(id: String, line: String) {
        val stamped = "[${now()}] $line"
        updateSite(id) { s -> s.copy(logs = (s.logs + stamped).takeLast(80)) }
    }

    private fun loadSites(): List<SelfHostSite> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val logsArr = o.optJSONArray("logs") ?: JSONArray()
                SelfHostSite(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    repoUrl = o.optString("repoUrl"),
                    branch = o.optString("branch", "main"),
                    port = o.optInt("port", 8080),
                    siteDir = o.optString("siteDir"),
                    targetVmId = o.optString("targetVmId", "host"),
                    targetVmName = o.optString("targetVmName", "In-App"),
                    status = "STOPPED",
                    localUrl = o.optString("localUrl", "http://127.0.0.1:${o.optInt("port", 8080)}"),
                    lanUrl = o.optString("lanUrl", "http://127.0.0.1:${o.optInt("port", 8080)}"),
                    logs = (0 until logsArr.length()).map { logsArr.optString(it) },
                    error = o.optString("error").takeIf { it.isNotBlank() && it != "null" }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveSites(list: List<SelfHostSite>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("repoUrl", s.repoUrl)
                    .put("branch", s.branch)
                    .put("port", s.port)
                    .put("siteDir", s.siteDir)
                    .put("targetVmId", s.targetVmId)
                    .put("targetVmName", s.targetVmName)
                    .put("localUrl", s.localUrl)
                    .put("lanUrl", s.lanUrl)
                    .put("logs", JSONArray(s.logs.takeLast(80)))
                    .put("error", s.error ?: "")
            )
        }
        runCatching { indexFile.writeText(arr.toString(2)) }
    }

    companion object {
        private val GITHUB_URL_REGEX = Regex("^https://github\\.com/([a-zA-Z0-9._-]+)/([a-zA-Z0-9._-]+?)(\\.git)?/?$")
        private val BRANCH_REGEX = Regex("^[a-zA-Z0-9._/\\-]{1,80}$")
    }
}
