package com.example.moonvm.localapi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class LocalServerStatus(
    val reachable: Boolean = false,
    val authorized: Boolean = false,
    val serverVersion: String = "N/A",
    val wsConnected: Boolean = false,
    val error: String? = null
)

data class LocalDepItem(
    val name: String,
    val packageName: String,
    val required: Boolean,
    val installed: Boolean,
    val path: String?
)

data class LocalSystemInfo(
    val platform: String = "N/A",
    val isTermux: Boolean = false,
    val arch: String = "N/A",
    val cpuCores: Int = 0,
    val cpuUsagePct: Int? = null,
    val ramTotalBytes: Long = 0L,
    val ramFreeBytes: Long = 0L,
    val diskTotalBytes: Long = 0L,
    val diskFreeBytes: Long = 0L,
    val kvmAvailable: Boolean = false,
    val qemuAvailable: Boolean = false,
    val qemuArm64: Boolean = false,
    val qemuX86_64: Boolean = false,
    val qemuImgAvailable: Boolean = false,
    val qemuVersion: String? = null,
    val cloudInitIsoTool: String? = null,
    val qemuDisplays: List<String> = emptyList(),
    val totalVms: Int = 0,
    val runningVms: Int = 0,
    val storageRoot: String = "~/MoonVM",
    val dependencies: List<LocalDepItem> = emptyList()
)

data class LocalVmRecord(
    val id: String,
    val name: String,
    val osId: String? = null,
    val osPreset: String,
    val architecture: String,
    val cpuCores: Int,
    val ramMb: Int,
    val diskGb: Int,
    val diskPath: String,
    val overlayBackingFile: String? = null,
    val isoPath: String?,
    val seedIsoPath: String? = null,
    val desktopPreset: Boolean = false,
    val desktopStatus: String? = null,
    val vncPort: Int,
    val qmpPort: Int,
    val sshForwardPort: Int,
    val status: String,
    val pid: Int?,
    val startedAt: String?
)

data class LocalIsoRecord(
    val filename: String,
    val path: String,
    val sizeBytes: Long,
    val sha256: String?
)

data class LocalTaskRecord(
    val id: String,
    val type: String,
    val title: String,
    val status: String,
    val progressPct: Int,
    val message: String,
    val speedBps: Long,
    val etaSec: Long?,
    val error: String?,
    val startedAt: String
)

data class MirrorEntry(
    val name: String,
    val url: String,
    val isDir: Boolean
)

data class RemoteApiFile(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedMs: Long
)

data class DeployEnvInfo(
    val lanIp: String = "127.0.0.1",
    val isRoot: Boolean = false,
    val hasSudo: Boolean = false,
    val hasGit: Boolean = false,
    val hasNode: Boolean = false,
    val hasNpm: Boolean = false,
    val hasPython: Boolean = false,
    val hasDocker: Boolean = false,
    val hasCloudflared: Boolean = false
)

data class DeployRecord(
    val id: String,
    val name: String,
    val repoUrl: String,
    val branch: String,
    val dir: String,
    val type: String,
    val port: Int,
    val runAsRoot: Boolean,
    val targetVmId: String = "host",
    val targetVmName: String = "Host",
    val customSteps: List<String> = emptyList(),
    val tunnelMode: String,
    val localUrl: String,
    val lanUrl: String,
    val publicUrl: String?,
    val status: String,
    val tunnelStatus: String,
    val pid: Int?,
    val logs: List<String> = emptyList(),
    val error: String? = null
)

data class DeployExecResult(
    val ok: Boolean,
    val exitCode: Int,
    val output: String,
    val command: String,
    val terminalName: String
)

/**
 * Real OkHttp REST + WebSocket client for the MoonVM Local Automation Server (127.0.0.1:7788).
 */
class LocalAutomationClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private var webSocket: WebSocket? = null

    @Volatile
    var baseUrl: String = "http://127.0.0.1:7788"

    @Volatile
    var apiToken: String = ""

    private val _status = MutableStateFlow(LocalServerStatus())
    val status: StateFlow<LocalServerStatus> = _status.asStateFlow()

    private val _systemInfo = MutableStateFlow<LocalSystemInfo?>(null)
    val systemInfo: StateFlow<LocalSystemInfo?> = _systemInfo.asStateFlow()

    private val _localVms = MutableStateFlow<List<LocalVmRecord>>(emptyList())
    val localVms: StateFlow<List<LocalVmRecord>> = _localVms.asStateFlow()

    private val _localIsos = MutableStateFlow<List<LocalIsoRecord>>(emptyList())
    val localIsos: StateFlow<List<LocalIsoRecord>> = _localIsos.asStateFlow()

    private val _localTasks = MutableStateFlow<List<LocalTaskRecord>>(emptyList())
    val localTasks: StateFlow<List<LocalTaskRecord>> = _localTasks.asStateFlow()

    private val _wsEvents = MutableStateFlow<List<String>>(emptyList())
    val wsEvents: StateFlow<List<String>> = _wsEvents.asStateFlow()

    private fun authRequest(path: String, method: String = "GET", body: JSONObject? = null): Request {
        val builder = Request.Builder().url("${baseUrl.trimEnd('/')}$path")
        if (apiToken.isNotBlank()) {
            builder.header("Authorization", "Bearer $apiToken")
        }
        return when (method) {
            "POST" -> builder.post((body?.toString() ?: "{}").toRequestBody(jsonMedia)).build()
            else -> builder.get().build()
        }
    }

    suspend fun pingHealth(): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("${baseUrl.trimEnd('/')}/api/health").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    _status.value = LocalServerStatus(reachable = false, error = "HTTP ${resp.code}")
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                _status.value = _status.value.copy(
                    reachable = json.optBoolean("ok", false),
                    serverVersion = json.optString("version", "N/A"),
                    error = null
                )
                Result.success(json.optBoolean("ok", false))
            }
        } catch (e: Exception) {
            _status.value = LocalServerStatus(reachable = false, authorized = false, error = e.message ?: "Offline")
            Result.failure(e)
        }
    }

    suspend fun fetchSystem(): Result<LocalSystemInfo> = withContext(Dispatchers.IO) {
        try {
            client.newCall(authRequest("/api/system")).execute().use { resp ->
                if (resp.code == 401) {
                    _status.value = _status.value.copy(reachable = true, authorized = false, error = "Invalid API token")
                    return@withContext Result.failure(IllegalStateException("Unauthorized (401): check server.token"))
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                val depsArr = json.optJSONArray("dependencies") ?: JSONArray()
                val deps = (0 until depsArr.length()).map { idx ->
                    val d = depsArr.getJSONObject(idx)
                    LocalDepItem(
                        name = d.optString("name"),
                        packageName = d.optString("package"),
                        required = d.optBoolean("required"),
                        installed = d.optBoolean("installed"),
                        path = d.optString("path").takeIf { it.isNotBlank() && it != "null" }
                    )
                }
                val displaysArr = json.optJSONArray("qemuDisplays") ?: JSONArray()
                val displays = (0 until displaysArr.length()).mapNotNull { displaysArr.optString(it).takeIf(String::isNotBlank) }
                val info = LocalSystemInfo(
                    platform = json.optString("platform", "N/A"),
                    isTermux = json.optBoolean("isTermux", false),
                    arch = json.optString("unameArch", json.optString("arch", "N/A")),
                    cpuCores = json.optInt("cpuCores", 0),
                    cpuUsagePct = if (json.isNull("cpuUsagePct")) null else json.optInt("cpuUsagePct"),
                    ramTotalBytes = json.optLong("ramTotalBytes", 0L),
                    ramFreeBytes = json.optLong("ramFreeBytes", 0L),
                    diskTotalBytes = json.optLong("diskTotalBytes", 0L),
                    diskFreeBytes = json.optLong("diskFreeBytes", 0L),
                    kvmAvailable = json.optBoolean("kvmAvailable", false),
                    qemuAvailable = json.optBoolean("qemuAvailable", false),
                    qemuArm64 = json.optBoolean("qemuArm64", false),
                    qemuX86_64 = json.optBoolean("qemuX86_64", false),
                    qemuImgAvailable = json.optBoolean("qemuImgAvailable", false),
                    qemuVersion = json.optString("qemuVersion").takeIf { it.isNotBlank() && it != "null" },
                    cloudInitIsoTool = json.optString("cloudInitIsoTool").takeIf { it.isNotBlank() && it != "null" },
                    qemuDisplays = displays,
                    totalVms = json.optInt("totalVms", 0),
                    runningVms = json.optInt("runningVms", 0),
                    storageRoot = json.optString("storageRoot", "~/MoonVM"),
                    dependencies = deps
                )
                _systemInfo.value = info
                _status.value = _status.value.copy(reachable = true, authorized = true, error = null)
                Result.success(info)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun refreshAll(): Result<Unit> = withContext(Dispatchers.IO) {
        val sysRes = fetchSystem()
        if (sysRes.isFailure) return@withContext Result.failure(sysRes.exceptionOrNull()!!)
        fetchVms()
        fetchIsos()
        fetchTasks()
        connectWebSocket()
        Result.success(Unit)
    }

    suspend fun fetchVms(): Result<List<LocalVmRecord>> = withContext(Dispatchers.IO) {
        try {
            client.newCall(authRequest("/api/vms")).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("vms") ?: JSONArray()
                val list = (0 until arr.length()).map { parseVm(arr.getJSONObject(it)) }
                _localVms.value = list
                Result.success(list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchIsos(): Result<List<LocalIsoRecord>> = withContext(Dispatchers.IO) {
        try {
            client.newCall(authRequest("/api/isos")).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("isos") ?: JSONArray()
                val list = (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    LocalIsoRecord(
                        filename = o.optString("filename"),
                        path = o.optString("path"),
                        sizeBytes = o.optLong("sizeBytes", 0L),
                        sha256 = o.optString("sha256").takeIf { s -> s.isNotBlank() && s != "null" }
                    )
                }
                _localIsos.value = list
                Result.success(list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchTasks(): Result<List<LocalTaskRecord>> = withContext(Dispatchers.IO) {
        try {
            client.newCall(authRequest("/api/automation")).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("tasks") ?: JSONArray()
                val list = (0 until arr.length()).map { parseTask(arr.getJSONObject(it)) }
                _localTasks.value = list
                Result.success(list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun installDependencies(): Result<String> = postAction("/api/system/dependencies", JSONObject())
        .map { it.optString("taskId") }

    suspend fun startIsoDownload(
        url: String,
        filename: String,
        sha256: String?,
        allowCustomHttps: Boolean = false,
        targetDir: String = "isos"
    ): Result<String> =
        postAction(
            "/api/isos/download",
            JSONObject()
                .put("url", url)
                .put("filename", filename)
                .put("sha256", sha256 ?: JSONObject.NULL)
                .put("allowCustomHttps", allowCustomHttps)
                .put("targetDir", targetDir)
        ).map { it.optString("taskId") }

    suspend fun createVm(
        name: String,
        osPreset: String,
        architecture: String,
        cpuCores: Int,
        ramMb: Int,
        diskGb: Int,
        isoPath: String?,
        firmware: String = "UEFI",
        headless: Boolean = false,
        autoStart: Boolean = true,
        existingDiskPath: String? = null,
        cloudInitSeed: Boolean = false,
        osId: String? = null,
        useOverlay: Boolean = false,
        desktopSetup: Boolean = false,
        cloudInitUser: String? = null,
        cloudInitPass: String? = null
    ): Result<LocalVmRecord> = postAction(
        "/api/vms/create",
        JSONObject()
            .put("name", name)
            .put("osId", osId ?: JSONObject.NULL)
            .put("osPreset", osPreset)
            .put("architecture", architecture)
            .put("cpuCores", cpuCores)
            .put("ramMb", ramMb)
            .put("diskGb", diskGb)
            .put("isoPath", isoPath ?: JSONObject.NULL)
            .put("existingDiskPath", existingDiskPath ?: JSONObject.NULL)
            .put("useOverlay", useOverlay)
            .put("desktopSetup", desktopSetup)
            .put("cloudInitSeed", cloudInitSeed)
            .put("cloudInitUser", cloudInitUser ?: JSONObject.NULL)
            .put("cloudInitPass", cloudInitPass ?: JSONObject.NULL)
            .put("firmware", firmware)
            .put("headless", headless)
            .put("autoStart", autoStart)
    ).map { parseVm(it.getJSONObject("vm")) }

    suspend fun resizeVmDisk(vmId: String, newDiskGb: Int): Result<LocalVmRecord> =
        postAction("/api/vms/resize-disk", JSONObject().put("id", vmId).put("diskGb", newDiskGb))
            .map { parseVm(it.getJSONObject("vm")) }

    suspend fun verifyImageChecksum(path: String, filename: String, checksumIndexUrl: String): Result<Boolean> =
        postAction(
            "/api/images/verify-checksum",
            JSONObject()
                .put("path", path)
                .put("filename", filename)
                .put("checksumIndexUrl", checksumIndexUrl)
        ).map { it.optBoolean("ok", false) }

    suspend fun vmLifecycle(endpoint: String, vmId: String, force: Boolean = false, deleteDisk: Boolean = false): Result<JSONObject> =
        postAction(
            endpoint,
            JSONObject()
                .put("id", vmId)
                .put("force", force)
                .put("deleteDisk", deleteDisk)
        )

    suspend fun cancelTask(taskId: String): Result<JSONObject> =
        postAction("/api/automation/cancel", JSONObject().put("taskId", taskId))

    suspend fun setRemoteAudio(enable: Boolean): Result<JSONObject> =
        postAction("/api/system/audio", JSONObject().put("enable", enable))

    suspend fun killAllRemote(): Result<JSONObject> =
        postAction("/api/system/kill-all", JSONObject())

    suspend fun listMirrorDirectory(url: String): Result<Pair<String, List<MirrorEntry>>> = withContext(Dispatchers.IO) {
        try {
            val encoded = java.net.URLEncoder.encode(url, "UTF-8")
            client.newCall(authRequest("/api/mirrors/list?url=$encoded")).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException(json.optString("error", "HTTP ${resp.code}")))
                }
                val resolvedUrl = json.optString("url", url)
                val arr = json.optJSONArray("entries") ?: JSONArray()
                val list = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    MirrorEntry(
                        name = o.optString("name"),
                        url = o.optString("url"),
                        isDir = o.optBoolean("isDir", false)
                    )
                }
                Result.success(resolvedUrl to list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun listApiFiles(dirPath: String): Result<Pair<String, List<RemoteApiFile>>> = withContext(Dispatchers.IO) {
        try {
            val encoded = java.net.URLEncoder.encode(dirPath, "UTF-8")
            client.newCall(authRequest("/api/files/list?path=$encoded")).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException(json.optString("error", "HTTP ${resp.code}")))
                }
                val resolvedDir = json.optString("dir", dirPath)
                val arr = json.optJSONArray("files") ?: JSONArray()
                val list = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    RemoteApiFile(
                        name = o.optString("name"),
                        path = o.optString("path"),
                        isDirectory = o.optBoolean("isDirectory", false),
                        sizeBytes = o.optLong("sizeBytes", 0L),
                        modifiedMs = o.optLong("modifiedMs", 0L)
                    )
                }
                Result.success(resolvedDir to list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadBytesToApi(destPath: String, bytes: ByteArray): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val encoded = java.net.URLEncoder.encode(destPath, "UTF-8")
            val body = bytes.toRequestBody("application/octet-stream".toMediaType())
            val reqBuilder = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/files/upload?path=$encoded")
                .post(body)
            if (apiToken.isNotBlank()) reqBuilder.header("Authorization", "Bearer $apiToken")
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException(json.optString("error", "HTTP ${resp.code}")))
                }
                Result.success(json.optLong("sizeBytes", bytes.size.toLong()))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadFileFromApi(filePath: String, output: java.io.OutputStream): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val encoded = java.net.URLEncoder.encode(filePath, "UTF-8")
            client.newCall(authRequest("/api/files/download?path=$encoded")).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                }
                val input = resp.body?.byteStream() ?: return@withContext Result.failure(IllegalStateException("Empty body"))
                var total = 0L
                val buf = ByteArray(16384)
                output.use { out ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        total += n
                    }
                    out.flush()
                }
                Result.success(total)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun listDeploys(): Result<Pair<List<DeployRecord>, DeployEnvInfo>> = withContext(Dispatchers.IO) {
        try {
            client.newCall(authRequest("/api/deploys")).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = runCatching { JSONObject(raw).optString("error") }.getOrNull().orEmpty()
                    return@withContext Result.failure(IllegalStateException(err.ifBlank { "HTTP ${resp.code}" }))
                }
                val json = JSONObject(raw)
                val arr = json.optJSONArray("deploys") ?: JSONArray()
                val list = (0 until arr.length()).map { i -> parseDeploy(arr.getJSONObject(i)) }
                val e = json.optJSONObject("env") ?: JSONObject()
                val env = DeployEnvInfo(
                    lanIp = e.optString("lanIp", "127.0.0.1"),
                    isRoot = e.optBoolean("isRoot", false),
                    hasSudo = e.optBoolean("hasSudo", false),
                    hasGit = e.optBoolean("hasGit", false),
                    hasNode = e.optBoolean("hasNode", false),
                    hasNpm = e.optBoolean("hasNpm", false),
                    hasPython = e.optBoolean("hasPython", false),
                    hasDocker = e.optBoolean("hasDocker", false),
                    hasCloudflared = e.optBoolean("hasCloudflared", false)
                )
                Result.success(list to env)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun startDeploy(
        repoUrl: String,
        branch: String,
        type: String,
        port: Int,
        tunnelMode: String,
        cloudflareToken: String,
        runAsRoot: Boolean,
        commands: List<String>,
        targetVmId: String = "host",
        targetVmName: String = "Host"
    ): Result<DeployRecord> {
        val payload = JSONObject()
            .put("repoUrl", repoUrl.trim())
            .put("branch", branch.trim())
            .put("type", type)
            .put("port", port)
            .put("tunnelMode", tunnelMode)
            .put("cloudflareToken", cloudflareToken.trim())
            .put("runAsRoot", runAsRoot)
            .put("targetVmId", targetVmId)
            .put("targetVmName", targetVmName)
            .put("commands", JSONArray(commands.filter { it.isNotBlank() }))
        return postAction("/api/deploys/start", payload).map { json ->
            parseDeploy(json.getJSONObject("deploy"))
        }
    }

    suspend fun execDeployCommand(
        id: String,
        command: String,
        runAsRoot: Boolean,
        terminalName: String
    ): Result<DeployExecResult> {
        val payload = JSONObject()
            .put("id", id)
            .put("command", command)
            .put("runAsRoot", runAsRoot)
            .put("terminalName", terminalName)
        return postAction("/api/deploys/exec", payload).map { json ->
            DeployExecResult(
                ok = json.optBoolean("ok", false),
                exitCode = json.optInt("exitCode", -1),
                output = json.optString("output"),
                command = json.optString("command", command),
                terminalName = json.optString("terminalName", terminalName)
            )
        }
    }

    suspend fun stopDeploy(id: String): Result<DeployRecord> =
        postAction("/api/deploys/stop", JSONObject().put("id", id)).map { parseDeploy(it.getJSONObject("deploy")) }

    suspend fun setDeployRoot(id: String, runAsRoot: Boolean): Result<DeployRecord> =
        postAction("/api/deploys/root", JSONObject().put("id", id).put("runAsRoot", runAsRoot))
            .map { parseDeploy(it.getJSONObject("deploy")) }

    suspend fun deleteDeploy(id: String): Result<Unit> =
        postAction("/api/deploys/delete", JSONObject().put("id", id)).map { }

    private suspend fun postAction(path: String, payload: JSONObject): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            client.newCall(authRequest(path, method = "POST", body = payload)).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException(json.optString("error", "HTTP ${resp.code}")))
                }
                Result.success(json)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun connectWebSocket() {
        if (apiToken.isBlank()) return
        webSocket?.cancel()
        val wsUrl = baseUrl.trimEnd('/')
            .replaceFirst("http://", "ws://")
            .replaceFirst("https://", "wss://") + "/ws?token=$apiToken"
        val req = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _status.value = _status.value.copy(wsConnected = true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val obj = JSONObject(text)
                    when (obj.optString("type")) {
                        "vm" -> {
                            val vm = parseVm(obj.getJSONObject("vm"))
                            _localVms.value = listOf(vm) + _localVms.value.filterNot { it.id == vm.id }
                        }
                        "task" -> {
                            val task = parseTask(obj.getJSONObject("task"))
                            _localTasks.value = listOf(task) + _localTasks.value.filterNot { it.id == task.id }
                        }
                        "log" -> {
                            val line = "${obj.optString("ts").takeLast(12)} [${obj.optString("level")}] ${obj.optString("message")}"
                            _wsEvents.value = (listOf(line) + _wsEvents.value).take(60)
                        }
                    }
                } catch (_: Exception) { /* ignore malformed ws frame */ }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _status.value = _status.value.copy(wsConnected = false)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _status.value = _status.value.copy(wsConnected = false)
            }
        })
    }

    fun close() {
        webSocket?.close(1000, "Closing")
        webSocket = null
    }

    private fun parseVm(o: JSONObject): LocalVmRecord = LocalVmRecord(
        id = o.optString("id"),
        name = o.optString("name"),
        osId = o.optString("osId").takeIf { it.isNotBlank() && it != "null" },
        osPreset = o.optString("osPreset"),
        architecture = o.optString("architecture"),
        cpuCores = o.optInt("cpuCores", 2),
        ramMb = o.optInt("ramMb", 1024),
        diskGb = o.optInt("diskGb", 16),
        diskPath = o.optString("diskPath"),
        overlayBackingFile = o.optString("overlayBackingFile").takeIf { it.isNotBlank() && it != "null" },
        isoPath = o.optString("isoPath").takeIf { it.isNotBlank() && it != "null" },
        seedIsoPath = o.optString("seedIsoPath").takeIf { it.isNotBlank() && it != "null" },
        desktopPreset = o.optBoolean("desktopPreset", false),
        desktopStatus = o.optString("desktopStatus").takeIf { it.isNotBlank() && it != "null" },
        vncPort = o.optInt("vncPort", 5900),
        qmpPort = o.optInt("qmpPort", 4444),
        sshForwardPort = o.optInt("sshForwardPort", 2222),
        status = o.optString("status", "STOPPED"),
        pid = if (o.isNull("pid")) null else o.optInt("pid"),
        startedAt = o.optString("startedAt").takeIf { it.isNotBlank() && it != "null" }
    )

    private fun parseTask(o: JSONObject): LocalTaskRecord = LocalTaskRecord(
        id = o.optString("id"),
        type = o.optString("type"),
        title = o.optString("title"),
        status = o.optString("status", "RUNNING"),
        progressPct = o.optInt("progressPct", 0),
        message = o.optString("message"),
        speedBps = o.optLong("speedBps", 0L),
        etaSec = if (o.isNull("etaSec")) null else o.optLong("etaSec"),
        error = o.optString("error").takeIf { it.isNotBlank() && it != "null" },
        startedAt = o.optString("startedAt")
    )

    private fun parseDeploy(o: JSONObject): DeployRecord {
        val stepsArr = o.optJSONArray("customSteps") ?: JSONArray()
        val logsArr = o.optJSONArray("logs") ?: JSONArray()
        return DeployRecord(
            id = o.optString("id"),
            name = o.optString("name"),
            repoUrl = o.optString("repoUrl"),
            branch = o.optString("branch", "default"),
            dir = o.optString("dir"),
            type = o.optString("type", "AUTO"),
            port = o.optInt("port", 8080),
            runAsRoot = o.optBoolean("runAsRoot", true),
            targetVmId = o.optString("targetVmId", "host").ifBlank { "host" },
            targetVmName = o.optString("targetVmName", "Host").ifBlank { "Host" },
            customSteps = (0 until stepsArr.length()).map { stepsArr.optString(it) },
            tunnelMode = o.optString("tunnelMode", "LOCAL"),
            localUrl = o.optString("localUrl", "http://127.0.0.1:8080"),
            lanUrl = o.optString("lanUrl", "http://127.0.0.1:8080"),
            publicUrl = o.optString("publicUrl").takeIf { it.isNotBlank() && it != "null" },
            status = o.optString("status", "STOPPED"),
            tunnelStatus = o.optString("tunnelStatus", "OFF"),
            pid = if (o.isNull("pid")) null else o.optInt("pid"),
            logs = (0 until logsArr.length()).map { logsArr.optString(it) },
            error = o.optString("error").takeIf { it.isNotBlank() && it != "null" }
        )
    }
}
