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
    val qemuVersion: String? = null,
    val totalVms: Int = 0,
    val runningVms: Int = 0,
    val storageRoot: String = "~/MoonVM",
    val dependencies: List<LocalDepItem> = emptyList()
)

data class LocalVmRecord(
    val id: String,
    val name: String,
    val osPreset: String,
    val architecture: String,
    val cpuCores: Int,
    val ramMb: Int,
    val diskGb: Int,
    val diskPath: String,
    val isoPath: String?,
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
                    qemuVersion = json.optString("qemuVersion").takeIf { it.isNotBlank() && it != "null" },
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

    suspend fun startIsoDownload(url: String, filename: String, sha256: String?, allowCustomHttps: Boolean = false): Result<String> =
        postAction(
            "/api/isos/download",
            JSONObject()
                .put("url", url)
                .put("filename", filename)
                .put("sha256", sha256 ?: JSONObject.NULL)
                .put("allowCustomHttps", allowCustomHttps)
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
        autoStart: Boolean = true
    ): Result<LocalVmRecord> = postAction(
        "/api/vms/create",
        JSONObject()
            .put("name", name)
            .put("osPreset", osPreset)
            .put("architecture", architecture)
            .put("cpuCores", cpuCores)
            .put("ramMb", ramMb)
            .put("diskGb", diskGb)
            .put("isoPath", isoPath ?: JSONObject.NULL)
            .put("firmware", firmware)
            .put("headless", headless)
            .put("autoStart", autoStart)
    ).map { parseVm(it.getJSONObject("vm")) }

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
        osPreset = o.optString("osPreset"),
        architecture = o.optString("architecture"),
        cpuCores = o.optInt("cpuCores", 2),
        ramMb = o.optInt("ramMb", 1024),
        diskGb = o.optInt("diskGb", 16),
        diskPath = o.optString("diskPath"),
        isoPath = o.optString("isoPath").takeIf { it.isNotBlank() && it != "null" },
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
}
