package com.example.moonvm.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.moonvm.audio.VmAudioPlayer
import com.example.moonvm.audio.VmAudioState
import com.example.moonvm.auth.LocalAccount
import com.example.moonvm.auth.LocalAccountManager
import com.example.moonvm.auth.MoonVmAccountRole
import com.example.moonvm.automation.AutomationEngine
import com.example.moonvm.automation.AutomationTask
import com.example.moonvm.automation.AutomationTaskType
import com.example.moonvm.automation.AutoSetupUiState
import com.example.moonvm.automation.TermuxAutoSetupRunner
import com.example.moonvm.backend.DebianPrepState
import com.example.moonvm.backend.NativeQemuRuntimeProbe
import com.example.moonvm.backend.NativeRuntimeReport
import com.example.moonvm.data.MoonVmRepository
import com.example.moonvm.error.AppErrorRecord
import com.example.moonvm.error.ErrorManager
import com.example.moonvm.localapi.DeployEnvInfo
import com.example.moonvm.localapi.DeployExecResult
import com.example.moonvm.localapi.DeployRecord
import com.example.moonvm.localapi.LocalAutomationClient
import com.example.moonvm.localapi.LocalIsoRecord
import com.example.moonvm.localapi.LocalServerStatus
import com.example.moonvm.localapi.LocalSystemInfo
import com.example.moonvm.localapi.LocalTaskRecord
import com.example.moonvm.localapi.LocalVmRecord
import com.example.moonvm.localapi.MirrorEntry
import com.example.moonvm.localapi.OsCatalogEntry
import com.example.moonvm.localapi.RemoteApiFile
import com.example.moonvm.localapi.TermuxBridge
import com.example.moonvm.localapi.TermuxEnvStatus
import com.example.moonvm.localvm.InAppDownloadState
import com.example.moonvm.localvm.InAppImageFile
import com.example.moonvm.localvm.InAppImageStore
import com.example.moonvm.localvm.InAppVm
import com.example.moonvm.localvm.InAppVmStore
import com.example.moonvm.localvm.SelfHostSite
import com.example.moonvm.localvm.SelfHostedWebServer
import com.example.moonvm.service.MoonVmKeepAliveService
import com.example.moonvm.model.AdapterType
import com.example.moonvm.model.AuthMethod
import com.example.moonvm.model.DiskFormat
import com.example.moonvm.model.FileEntry
import com.example.moonvm.model.HostProfile
import com.example.moonvm.model.HostTelemetry
import com.example.moonvm.model.IsoImage
import com.example.moonvm.model.LogCategory
import com.example.moonvm.model.LogEntry
import com.example.moonvm.model.LogLevel
import com.example.moonvm.model.ManagedProcess
import com.example.moonvm.model.SshBookmark
import com.example.moonvm.model.SshSessionMode
import com.example.moonvm.model.TransferItem
import com.example.moonvm.model.TransferStatus
import com.example.moonvm.model.UiState
import com.example.moonvm.model.VirtualDisk
import com.example.moonvm.model.VmConfig
import com.example.moonvm.model.VmSnapshot
import com.example.moonvm.model.VmStatus
import com.example.moonvm.model.WorkspacePrefs
import com.example.moonvm.monitor.DeviceTelemetry
import com.example.moonvm.qemu.QemuCommands
import com.example.moonvm.security.SecretVault
import com.example.moonvm.ssh.SshConnectionConfig
import com.example.moonvm.ssh.SshManager
import com.example.moonvm.ssh.SshTab
import com.example.moonvm.vnc.RfbClient
import com.example.moonvm.vnc.VncConnectionState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class MoonVmViewModel(
    private val appContext: Context,
    private val repository: MoonVmRepository,
    val vault: SecretVault
) : ViewModel() {

    val sshManager = SshManager(File(appContext.filesDir, "moonvm_known_hosts").absolutePath)
    val rfbClient = RfbClient()
    val audioPlayer = VmAudioPlayer()
    val accountManager = LocalAccountManager(appContext)
    val inAppVmStore = InAppVmStore(appContext)
    val inAppImageStore = InAppImageStore(appContext)
    val selfHostedWebServer = SelfHostedWebServer(appContext)
    private var inAppDownloadJob: Job? = null
    val automationEngine = AutomationEngine()
    val errorManager = ErrorManager()
    val autoSetupRunner = TermuxAutoSetupRunner(appContext, sshManager)
    private var autoSetupJob: Job? = null
    val localApi = LocalAutomationClient().apply {
        baseUrl = vault.getSecret("local_api_url")?.takeIf { it.isNotBlank() } ?: "http://127.0.0.1:7788"
        apiToken = vault.getSecret("local_api_token").orEmpty()
    }
    private val localPrefs = appContext.getSharedPreferences("moonvm_runtime_prefs", Context.MODE_PRIVATE)

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val logSeq = AtomicLong(1L)

    // Firestore-backed streams with safe two-tier CancellationException unwrapping
    val hostsState: StateFlow<UiState<List<HostProfile>>> = wrapUiState(repository.observeHosts())
    val vmsState: StateFlow<UiState<List<VmConfig>>> = wrapUiState(repository.observeVms())
    val disksState: StateFlow<UiState<List<VirtualDisk>>> = wrapUiState(repository.observeDisks())
    val isosState: StateFlow<UiState<List<IsoImage>>> = wrapUiState(repository.observeIsos())
    val snapshotsState: StateFlow<UiState<List<VmSnapshot>>> = wrapUiState(repository.observeSnapshots())
    val bookmarksState: StateFlow<UiState<List<SshBookmark>>> = wrapUiState(repository.observeSshBookmarks())
    val prefsState: StateFlow<UiState<WorkspacePrefs?>> = wrapUiState(repository.observePrefs())

    val sshTabs: StateFlow<List<SshTab>> = sshManager.tabs
    val vncState: StateFlow<VncConnectionState> = rfbClient.state
    val vncFrameVersion: StateFlow<Long> = rfbClient.frameVersion
    val vncClipboard: StateFlow<String?> = rfbClient.clipboardText
    val automationTasks: StateFlow<List<AutomationTask>> = automationEngine.tasks
    val autoSetupState: StateFlow<AutoSetupUiState> = autoSetupRunner.state
    val errorRecords: StateFlow<List<AppErrorRecord>> = errorManager.errors
    val localServerStatus: StateFlow<LocalServerStatus> = localApi.status
    val localSystemInfo: StateFlow<LocalSystemInfo?> = localApi.systemInfo
    val localVms: StateFlow<List<LocalVmRecord>> = localApi.localVms
    val localIsos: StateFlow<List<LocalIsoRecord>> = localApi.localIsos
    val localTasks: StateFlow<List<LocalTaskRecord>> = localApi.localTasks
    val localWsEvents: StateFlow<List<String>> = localApi.wsEvents
    val audioState: StateFlow<VmAudioState> = audioPlayer.state
    val localAccounts: StateFlow<List<LocalAccount>> = accountManager.accounts
    val activeLocalAccountId: StateFlow<String?> = accountManager.activeAccountId
    val inAppVms: StateFlow<List<InAppVm>> = inAppVmStore.vms
    val inAppImages: StateFlow<List<InAppImageFile>> = inAppImageStore.images
    val inAppDownloadState: StateFlow<InAppDownloadState> = inAppImageStore.downloadState
    val selfHostSites: StateFlow<List<SelfHostSite>> = selfHostedWebServer.sites
    private val _vmDeployRootMap = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val vmDeployRootMap: StateFlow<Map<String, Boolean>> = _vmDeployRootMap.asStateFlow()

    private val _backgroundEnabled = MutableStateFlow(localPrefs.getBoolean("bg_service_enabled", false))
    val backgroundEnabled: StateFlow<Boolean> = _backgroundEnabled.asStateFlow()

    private val _termuxEnv = MutableStateFlow(TermuxBridge.inspectDevice(appContext))
    val termuxEnv: StateFlow<TermuxEnvStatus> = _termuxEnv.asStateFlow()

    private val _selectedHostId = MutableStateFlow<String?>(null)
    val selectedHostId: StateFlow<String?> = _selectedHostId.asStateFlow()

    private val _localTelemetry = MutableStateFlow(DeviceTelemetry.collectLocalAndroid(appContext))
    val localTelemetry: StateFlow<HostTelemetry> = _localTelemetry.asStateFlow()

    private val _nativeRuntimeReport = MutableStateFlow(NativeQemuRuntimeProbe.probe(appContext))
    val nativeRuntimeReport: StateFlow<NativeRuntimeReport> = _nativeRuntimeReport.asStateFlow()

    private val _remoteTelemetry = MutableStateFlow<HostTelemetry?>(null)
    val remoteTelemetry: StateFlow<HostTelemetry?> = _remoteTelemetry.asStateFlow()

    private val _isProbing = MutableStateFlow(false)
    val isProbing: StateFlow<Boolean> = _isProbing.asStateFlow()

    private val _deploys = MutableStateFlow<List<DeployRecord>>(emptyList())
    val deploys: StateFlow<List<DeployRecord>> = _deploys.asStateFlow()

    private val _deployEnv = MutableStateFlow(DeployEnvInfo())
    val deployEnv: StateFlow<DeployEnvInfo> = _deployEnv.asStateFlow()

    private val _deployBusy = MutableStateFlow(false)
    val deployBusy: StateFlow<Boolean> = _deployBusy.asStateFlow()

    private val _processes = MutableStateFlow<List<ManagedProcess>>(emptyList())
    val processes: StateFlow<List<ManagedProcess>> = _processes.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _globalSearch = MutableStateFlow("")
    val globalSearch: StateFlow<String> = _globalSearch.asStateFlow()

    // File Manager State (strictly separated Host SAF vs Guest SFTP)
    private val _hostTreeUri = MutableStateFlow<Uri?>(null)
    val hostTreeUri: StateFlow<Uri?> = _hostTreeUri.asStateFlow()

    private val _hostFiles = MutableStateFlow<List<FileEntry>>(emptyList())
    val hostFiles: StateFlow<List<FileEntry>> = _hostFiles.asStateFlow()

    // Stack of (docId, displayName) for navigating subfolders inside SAF tree
    private val _hostFolderStack = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    val hostFolderStack: StateFlow<List<Pair<String, String>>> = _hostFolderStack.asStateFlow()

    private val _guestDir = MutableStateFlow("")
    val guestDir: StateFlow<String> = _guestDir.asStateFlow()

    private val _guestFiles = MutableStateFlow<List<FileEntry>>(emptyList())
    val guestFiles: StateFlow<List<FileEntry>> = _guestFiles.asStateFlow()

    private val _guestFilesLoading = MutableStateFlow(false)
    val guestFilesLoading: StateFlow<Boolean> = _guestFilesLoading.asStateFlow()

    private val _guestFilesError = MutableStateFlow<String?>(null)
    val guestFilesError: StateFlow<String?> = _guestFilesError.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferItem>>(emptyList())
    val transfers: StateFlow<List<TransferItem>> = _transfers.asStateFlow()
    private val transferCancelFlags = mutableMapOf<String, AtomicBoolean>()

    private val _activeSshTabId = MutableStateFlow<String?>(null)
    val activeSshTabId: StateFlow<String?> = _activeSshTabId.asStateFlow()

    private val _showWizardOverride = MutableStateFlow(false)
    val showWizardOverride: StateFlow<Boolean> = _showWizardOverride.asStateFlow()

    private val _selectedVmIdForDetails = MutableStateFlow<String?>(null)
    val selectedVmIdForDetails: StateFlow<String?> = _selectedVmIdForDetails.asStateFlow()

    init {
        addLog(LogCategory.SYSTEM, LogLevel.INFO, "MoonVM workstation initialized (${_localTelemetry.value.osVersion}, ${_localTelemetry.value.arch})")
        refreshLocalTelemetry()
    }

    private fun <T> wrapUiState(flow: Flow<T>): StateFlow<UiState<T>> =
        flow.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                addLog(LogCategory.SYSTEM, LogLevel.ERROR, "Firestore sync error: ${root.message}")
                errorManager.recordClassified(
                    component = "Cloud Sync",
                    title = "Firestore Sync Error",
                    rawMessage = root.message ?: "Cloud sync error",
                    relatedLogs = _logs.value.takeLast(5).map { "${it.timestamp} ${it.message}" }
                )
                emit(UiState.Error(root.message ?: "Cloud sync error"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    fun clearToast() { _toastMessage.value = null }
    fun notify(msg: String) { _toastMessage.value = msg }
    fun setGlobalSearch(query: String) { _globalSearch.value = query }
    fun selectHost(hostId: String?) { _selectedHostId.value = hostId }
    fun setShowWizard(show: Boolean) { _showWizardOverride.value = show }
    fun openVmDetails(vmId: String?) { _selectedVmIdForDetails.value = vmId }

    fun addLog(category: LogCategory, level: LogLevel, message: String) {
        val entry = LogEntry(
            id = logSeq.getAndIncrement(),
            timestamp = timeFmt.format(Date()),
            category = category,
            level = level,
            message = message
        )
        val retention = (prefsState.value as? UiState.Success)?.data?.logRetentionLines?.toInt() ?: 2000
        val current = _logs.value
        val next = if (current.size >= retention) current.drop(1) + entry else current + entry
        _logs.value = next
    }

    fun clearLogs() { _logs.value = emptyList() }

    fun refreshLocalTelemetry() {
        val warnMb = (prefsState.value as? UiState.Success)?.data?.lowMemoryWarnMb ?: 768L
        _localTelemetry.value = DeviceTelemetry.collectLocalAndroid(appContext, warnMb)
        _nativeRuntimeReport.value = NativeQemuRuntimeProbe.probe(appContext)
    }

    fun buildSshConfigForHost(host: HostProfile): SshConnectionConfig? {
        val method = host.authMethodEnum()
        val pwd = vault.getPassword(host.id)
        val key = vault.getPrivateKey(host.id)
        val pass = vault.getPassphrase(host.id)
        if (method == AuthMethod.PASSWORD && pwd.isNullOrEmpty()) return null
        if (method == AuthMethod.KEY && key.isNullOrEmpty()) return null
        return SshConnectionConfig(
            host = host.address,
            port = host.sshPort.toInt(),
            username = host.username,
            authMethod = method,
            password = pwd,
            privateKey = key,
            passphrase = pass
        )
    }

    fun probeRemoteHost(host: HostProfile) {
        val cfg = buildSshConfigForHost(host)
        if (cfg == null) {
            notify("Add local SSH credentials for ${host.name} first.")
            addLog(LogCategory.SSH, LogLevel.WARN, "Probe skipped for ${host.name}: no local credentials in Keystore vault.")
            return
        }
        val adapter = QemuCommands.adapterFor(host.adapterEnum())
        val storageRoot = host.storageRoot?.ifBlank { adapter.defaultStorageRoot } ?: adapter.defaultStorageRoot
        automationEngine.launchTask(
            scope = viewModelScope,
            type = AutomationTaskType.ENV_AUDIT,
            title = "Environment Audit: ${host.name}",
            target = "${host.address}:${host.sshPort}",
            totalSteps = 3,
            onError = { title, err ->
                errorManager.recordClassified("Diagnostics", title, err, _logs.value.takeLast(6).map { it.message })
            }
        ) { ctx ->
            _isProbing.value = true
            try {
                ctx.advanceStep(0, "Connecting & running host probe...", "Running full probe on ${host.address}:${host.sshPort}")
                val result = sshManager.execCommand(cfg, QemuCommands.buildProbeEnvironment(storageRoot))
                val out = result.getOrThrow()
                val warnMb = (prefsState.value as? UiState.Success)?.data?.lowMemoryWarnMb ?: 768L
                val parsed = DeviceTelemetry.parseRemoteProbe(out, host.name, warnMb)
                ctx.advanceStep(1, "Checking configured VM ports...", "OS=${parsed.osVersion}, Arch=${parsed.arch}, QEMU=${parsed.qemuVersion ?: "N/A"}")

                val vmsForHost = ((vmsState.value as? UiState.Success)?.data ?: emptyList()).filter { it.hostId == host.id }
                val portsToCheck = vmsForHost.flatMap { listOf(it.vncPort.toInt(), it.qmpPort.toInt()) }.filter { it > 0 }
                val busyPorts = if (portsToCheck.isNotEmpty()) {
                    sshManager.execCommand(cfg, QemuCommands.buildCheckPortConflicts(portsToCheck))
                        .getOrNull()
                        ?.lineSequence()
                        ?.firstOrNull { it.startsWith("BUSY_PORTS=") }
                        ?.removePrefix("BUSY_PORTS=")
                        ?.split(",")
                        ?.mapNotNull { it.trim().toIntOrNull() }
                        ?: emptyList()
                } else emptyList()

                val enriched = parsed.copy(busyPorts = busyPorts)
                _remoteTelemetry.value = enriched
                addLog(LogCategory.SYSTEM, LogLevel.INFO, "Probe OK: ${enriched.osVersion} (${enriched.arch}), QEMU=${enriched.qemuVersion ?: "N/A"}, KVM=${enriched.kvmAvailable}")

                if (enriched.missingDependencies.isNotEmpty()) {
                    errorManager.recordClassified(
                        component = "Dependencies",
                        title = "Missing Dependencies on ${host.name}",
                        rawMessage = "MISSING_DEPS: ${enriched.missingDependencies.joinToString(", ")}",
                        relatedLogs = listOf("Host: ${host.address}", "OS: ${enriched.osVersion}")
                    )
                }

                ctx.advanceStep(2, "Updating host summary & processes...", "Busy ports: ${busyPorts.ifEmpty { listOf("none") }}")
                repository.saveHost(
                    host.copy(
                        architecture = enriched.arch.take(32),
                        kvmAvailable = enriched.kvmAvailable == true,
                        lastSeenSummary = "QEMU: ${enriched.qemuVersion ?: "N/A"} • KVM: ${if (enriched.kvmAvailable == true) "Yes" else "No"}"
                    ),
                    existingId = host.id
                )
                refreshRemoteProcesses(host)
                notify("Probed ${host.name} successfully")
                "Verified ${enriched.osVersion} (${enriched.arch})"
            } finally {
                _isProbing.value = false
            }
        }
    }

    fun runInitStorageTask(host: HostProfile) {
        val cfg = buildSshConfigForHost(host) ?: run { notify("Missing SSH credentials for ${host.name}"); return }
        val adapter = QemuCommands.adapterFor(host.adapterEnum())
        val storageRoot = host.storageRoot?.ifBlank { adapter.defaultStorageRoot } ?: adapter.defaultStorageRoot
        automationEngine.launchTask(
            scope = viewModelScope,
            type = AutomationTaskType.INIT_STORAGE,
            title = "Initialize Storage on ${host.name}",
            target = storageRoot,
            totalSteps = 2,
            onError = { title, err ->
                errorManager.recordClassified("Storage", title, err, _logs.value.takeLast(5).map { it.message })
            }
        ) { ctx ->
            ctx.advanceStep(0, "Creating MoonVM folders...", "Target root: $storageRoot")
            val out = sshManager.execCommand(cfg, QemuCommands.buildInitializeStorage(storageRoot)).getOrThrow()
            if (!out.contains("STORAGE_INIT_OK")) {
                throw IllegalStateException("Storage root is not writable or creation failed: $out")
            }
            ctx.advanceStep(1, "Re-verifying host telemetry...", "Folders initialized and writable")
            addLog(LogCategory.SYSTEM, LogLevel.INFO, "Storage initialized at $storageRoot on ${host.name}")
            probeRemoteHost(host)
            notify("Storage directories ready on ${host.name}")
            "Initialized $storageRoot"
        }
    }

    fun runPortConflictScanTask(host: HostProfile) {
        val cfg = buildSshConfigForHost(host) ?: run { notify("Missing SSH credentials for ${host.name}"); return }
        val vmsForHost = ((vmsState.value as? UiState.Success)?.data ?: emptyList()).filter { it.hostId == host.id }
        val ports = (vmsForHost.flatMap { listOf(it.vncPort.toInt(), it.qmpPort.toInt()) } + listOf(22, 8022, 5900, 4444))
            .filter { it in 1..65535 }.distinct()
        automationEngine.launchTask(
            scope = viewModelScope,
            type = AutomationTaskType.PORT_CHECK,
            title = "Port Conflict Scan: ${host.name}",
            target = "${ports.size} port(s)",
            totalSteps = 1,
            onError = { title, err ->
                errorManager.recordClassified("Network", title, err)
            }
        ) { ctx ->
            ctx.advanceStep(0, "Scanning listening TCP ports...", "Ports: ${ports.joinToString(", ")}")
            val out = sshManager.execCommand(cfg, QemuCommands.buildCheckPortConflicts(ports)).getOrThrow()
            val busy = out.lineSequence()
                .firstOrNull { it.startsWith("BUSY_PORTS=") }
                ?.removePrefix("BUSY_PORTS=")
                ?.split(",")
                ?.mapNotNull { it.trim().toIntOrNull() }
                ?: emptyList()
            _remoteTelemetry.value = _remoteTelemetry.value?.copy(busyPorts = busy)
            val summary = if (busy.isEmpty()) "All checked ports are clear" else "Listening: ${busy.joinToString(", ")}"
            ctx.log(summary)
            notify(summary)
            summary
        }
    }

    fun refreshRemoteProcesses(host: HostProfile) {
        val cfg = buildSshConfigForHost(host) ?: return
        viewModelScope.launch {
            sshManager.execCommand(cfg, QemuCommands.buildListQemuProcesses())
                .onSuccess { out ->
                    _processes.value = DeviceTelemetry.parseProcessList(out)
                }
                .onFailure { err ->
                    addLog(LogCategory.SYSTEM, LogLevel.WARN, "Process list failed: ${err.message}")
                }
        }
    }

    fun stopProcess(host: HostProfile, pid: String, force: Boolean) {
        val cfg = buildSshConfigForHost(host) ?: run { notify("Missing SSH credentials"); return }
        if (pid.toIntOrNull() == null) return
        val signal = if (force) "KILL" else "TERM"
        viewModelScope.launch {
            sshManager.execCommand(cfg, "kill -$signal $pid 2>/dev/null || true")
                .onSuccess {
                    addLog(LogCategory.SYSTEM, LogLevel.INFO, "Sent SIG$signal to MoonVM-managed PID $pid")
                    notify("Sent SIG$signal to PID $pid")
                    refreshRemoteProcesses(host)
                }
                .onFailure { notify("Stop failed: ${it.message}") }
        }
    }

    // --- Host CRUD ---
    fun saveHost(
        profile: HostProfile,
        existingId: String?,
        password: String?,
        privateKey: String?,
        passphrase: String?,
        onDone: (String) -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.saveHost(profile, existingId).onSuccess { id ->
                vault.saveCredentialBundle(
                    refId = id,
                    password = password?.takeIf { it.isNotEmpty() },
                    privateKey = privateKey?.takeIf { it.isNotEmpty() },
                    passphrase = passphrase?.takeIf { it.isNotEmpty() }
                )
                _selectedHostId.value = id
                addLog(LogCategory.SYSTEM, LogLevel.INFO, "Saved host '${profile.name}' (secrets stored locally in Keystore)")
                notify("Host saved")
                val savedHost = profile.copy(id = id)
                if (savedHost.adapterEnum() == AdapterType.TERMUX ||
                    savedHost.address.trim().lowercase() in listOf("127.0.0.1", "localhost")
                ) {
                    syncTermuxTokenFromHost(savedHost, silentIfMissing = false)
                }
                onDone(id)
            }.onFailure { err ->
                notify("Failed to save host: ${err.message}")
            }
        }
    }

    fun deleteHost(hostId: String) {
        viewModelScope.launch {
            repository.deleteHost(hostId).onSuccess {
                vault.removeSecret("${hostId}_pwd")
                vault.removeSecret("${hostId}_key")
                vault.removeSecret("${hostId}_pass")
                if (_selectedHostId.value == hostId) _selectedHostId.value = null
                notify("Host removed")
            }.onFailure { notify("Delete failed: ${it.message}") }
        }
    }

    // --- VM Lifecycle & CRUD ---
    fun saveVm(vm: VmConfig, existingId: String? = null, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.saveVm(vm, existingId).onSuccess {
                addLog(LogCategory.QEMU, LogLevel.INFO, "Saved VM config '${vm.name}' (${vm.cpuCores} vCPU, ${vm.ramMb} MB RAM)")
                notify("VM configuration saved")
                onDone()
            }.onFailure { notify("VM save failed: ${it.message}") }
        }
    }

    fun deleteVm(vmId: String) {
        viewModelScope.launch {
            repository.deleteVm(vmId).onSuccess {
                accountManager.deleteAccountsForVm(vmId)
                addLog(LogCategory.QEMU, LogLevel.INFO, "Removed VM config $vmId")
                notify("VM configuration deleted")
            }.onFailure { notify("Delete failed: ${it.message}") }
        }
    }

    fun cloneVm(vm: VmConfig) {
        val cloned = vm.copy(
            id = "",
            name = "${vm.name} Copy",
            status = VmStatus.STOPPED.name,
            vncPort = (vm.vncPort + 1L).coerceAtMost(65535L),
            qmpPort = if (vm.qmpPort > 0L) (vm.qmpPort + 1L).coerceAtMost(65535L) else 0L
        )
        saveVm(cloned)
    }

    fun validateVmResources(
        vm: VmConfig,
        existingVms: List<VmConfig>,
        existingId: String? = null
    ): List<String> {
        val warnings = mutableListOf<String>()
        val tel = _remoteTelemetry.value ?: _localTelemetry.value
        val availRamMb = tel.ramAvailableBytes?.div(1024L * 1024L)
        val totalRamMb = tel.ramTotalBytes?.div(1024L * 1024L)
        val hostCores = tel.cpuCores

        if (vm.ramMb < 64L) warnings += "RAM must be at least 64 MB."
        if (availRamMb != null && availRamMb > 0L && vm.ramMb > availRamMb) {
            warnings += "Requested RAM (${vm.ramMb} MB) exceeds currently available RAM (${availRamMb} MB)."
        } else if (totalRamMb != null && totalRamMb > 0L && vm.ramMb > totalRamMb) {
            warnings += "Requested RAM (${vm.ramMb} MB) exceeds total host RAM (${totalRamMb} MB)."
        }

        if (hostCores != null && hostCores > 0 && vm.cpuCores > hostCores.toLong()) {
            warnings += "Requested vCPUs (${vm.cpuCores}) exceed host CPU cores ($hostCores)."
        }

        val freeDiskGb = tel.storageFreeBytes?.div(1024L * 1024L * 1024L)
        if (freeDiskGb != null && freeDiskGb < 2L) {
            warnings += "Low free host storage (${freeDiskGb} GB remaining)."
        }

        val others = existingVms.filter { it.id != existingId && it.hostId == vm.hostId }
        val vncConflict = others.firstOrNull { !it.headless && !vm.headless && it.vncPort == vm.vncPort }
        if (vncConflict != null) {
            warnings += "VNC port ${vm.vncPort} conflicts with VM '${vncConflict.name}'."
        }
        if (vm.qmpPort > 0L) {
            val qmpConflict = others.firstOrNull { it.qmpPort == vm.qmpPort }
            if (qmpConflict != null) {
                warnings += "QMP port ${vm.qmpPort} conflicts with VM '${qmpConflict.name}'."
            }
        }
        if (vm.diskPath.isBlank()) {
            warnings += "Virtual disk path is required."
        } else {
            val lowerDisk = vm.diskPath.trim().lowercase()
            if (lowerDisk.endsWith(".qcow2") && vm.diskFormatEnum() != DiskFormat.QCOW2) {
                warnings += "Disk path ends with .qcow2, but format is set to ${vm.diskFormat}. Change format to QCOW2."
            } else if ((lowerDisk.endsWith(".raw") || lowerDisk.endsWith(".img")) && vm.diskFormatEnum() == DiskFormat.QCOW2) {
                warnings += "Disk path ends with .raw/.img, but format is set to QCOW2. Verify actual format with qemu-img info."
            }
        }
        val iso = vm.isoPath?.trim().orEmpty()
        if (iso.isNotEmpty() && (iso.endsWith("/") || !iso.contains("."))) {
            warnings += "ISO path '$iso' looks like a directory. Specify a full .iso file path (or leave blank)."
        }
        if (vm.architecture.lowercase().let { it.contains("aarch64") || it.contains("arm64") } &&
            vm.firmwareEnum() == com.example.moonvm.model.FirmwareType.BIOS
        ) {
            warnings += "ARM64 (-machine virt) does not support x86 BIOS. Use UEFI firmware (edk2-aarch64-code.fd) to boot ISOs."
        }
        return warnings
    }

    fun findVmUsingDisk(disk: VirtualDisk): VmConfig? {
        val vms = (vmsState.value as? UiState.Success)?.data ?: emptyList()
        return vms.firstOrNull {
            it.id == disk.attachedVmId || (disk.path.isNotBlank() && it.diskPath.trim() == disk.path.trim())
        }
    }

    fun isDiskInUse(disk: VirtualDisk): Boolean = findVmUsingDisk(disk) != null

    fun executeVmAction(vm: VmConfig, host: HostProfile, action: String) {
        val cfg = buildSshConfigForHost(host)
        if (cfg == null) {
            notify("Add local SSH credentials for ${host.name} to run QEMU commands")
            errorManager.recordClassified("SSH", "Missing Credentials", "No local credentials found for host '${host.name}'.")
            return
        }
        val adapter = QemuCommands.adapterFor(host.adapterEnum())
        val storageRoot = host.storageRoot?.ifBlank { adapter.defaultStorageRoot } ?: adapter.defaultStorageRoot
        val command = when (action) {
            "START" -> adapter.buildStartCommand(vm, host)
            "STOP" -> QemuCommands.buildGracefulStop(vm.name, storageRoot)
            "FORCE_STOP" -> QemuCommands.buildForceStop(vm.name, storageRoot)
            "RESTART" -> QemuCommands.buildQmpRestart(vm.qmpPort.toInt())
            "PAUSE" -> QemuCommands.buildPauseOrResume(vm.qmpPort.toInt(), pause = true)
            "RESUME" -> QemuCommands.buildPauseOrResume(vm.qmpPort.toInt(), pause = false)
            else -> return
        }

        if (action == "START") {
            val allVms = (vmsState.value as? UiState.Success)?.data ?: emptyList()
            val warnings = validateVmResources(vm, allVms, existingId = vm.id)
            warnings.forEach { w -> addLog(LogCategory.VM_BOOT, LogLevel.WARN, "Pre-flight '${vm.name}': $w") }
        }

        automationEngine.launchTask(
            scope = viewModelScope,
            type = AutomationTaskType.VM_LIFECYCLE,
            title = "$action VM: ${vm.name}",
            target = "${host.name} (${host.address})",
            totalSteps = if (action == "START") 2 else 1,
            onError = { title, err ->
                errorManager.recordClassified(
                    component = "QEMU",
                    title = title,
                    rawMessage = err,
                    relatedLogs = _logs.value.takeLast(8).map { "${it.timestamp} ${it.message}" }
                )
            }
        ) { ctx ->
            addLog(LogCategory.QEMU, LogLevel.INFO, "[$action] ${vm.name}: $command")
            val nextStatus = when (action) {
                "START" -> VmStatus.RUNNING
                "STOP", "FORCE_STOP" -> VmStatus.STOPPED
                "PAUSE" -> VmStatus.PAUSED
                "RESUME", "RESTART" -> VmStatus.RUNNING
                else -> vm.statusEnum()
            }
            if (action == "START") {
                repository.updateVmStatus(vm.id, VmStatus.STARTING)
                ctx.advanceStep(0, "Checking duplicate PID & launching QEMU...", "Executing safe launch command")
            } else {
                ctx.advanceStep(0, "Sending $action signal...", command.take(120))
            }

            val res = sshManager.execCommand(cfg, command)
            if (res.isFailure) {
                val msg = res.exceptionOrNull()?.message ?: "QEMU command failed"
                if (!msg.contains("already running with PID")) {
                    repository.updateVmStatus(vm.id, VmStatus.ERROR)
                }
                addLog(LogCategory.VM_BOOT, LogLevel.ERROR, "${vm.name} $action failed: $msg")
                notify("Action failed: ${msg.take(220)}")
                throw IllegalStateException(msg)
            }

            val out = res.getOrNull().orEmpty()
            if (action == "START") {
                if (out.contains("ERROR:")) {
                    repository.updateVmStatus(vm.id, VmStatus.ERROR)
                    throw IllegalStateException(out.trim())
                }
                ctx.advanceStep(1, "Verifying live QEMU PID...", out.trim().take(120))
                val pidCheck = sshManager.execCommand(cfg, QemuCommands.buildCheckPidAlive(vm.name, storageRoot)).getOrNull().orEmpty()
                if (!pidCheck.contains("ALIVE:")) {
                    repository.updateVmStatus(vm.id, VmStatus.ERROR)
                    throw IllegalStateException("QEMU exited early (no live PID found). Check VM logs.")
                }
            }

            repository.updateVmStatus(vm.id, nextStatus)
            addLog(LogCategory.VM_BOOT, LogLevel.INFO, "${vm.name} -> ${nextStatus.label} ${out.take(200)}")
            notify("${vm.name}: ${nextStatus.label}")
            refreshRemoteProcesses(host)
            "${vm.name} is ${nextStatus.label}"
        }
    }

    // --- Disks, ISOs, Snapshots ---
    fun createDisk(disk: VirtualDisk, host: HostProfile, runOnHost: Boolean) {
        viewModelScope.launch {
            if (runOnHost) {
                val cfg = buildSshConfigForHost(host)
                if (cfg == null) {
                    notify("Missing SSH credentials for ${host.name}")
                    return@launch
                }
                val cmd = QemuCommands.buildCreateDisk(disk.path, disk.formatEnum(), disk.capacityGb.toInt())
                addLog(LogCategory.QEMU, LogLevel.INFO, "Creating disk: $cmd")
                val res = sshManager.execCommand(cfg, cmd)
                if (res.isFailure) {
                    val msg = res.exceptionOrNull()?.message ?: "qemu-img failed"
                    addLog(LogCategory.QEMU, LogLevel.ERROR, msg)
                    notify("Disk creation failed: $msg")
                    return@launch
                }
            }
            repository.saveDisk(disk).onSuccess {
                notify("Disk '${disk.name}' registered")
            }.onFailure { notify("Save failed: ${it.message}") }
        }
    }

    fun inspectDisk(disk: VirtualDisk, host: HostProfile, onResult: (String) -> Unit) {
        val cfg = buildSshConfigForHost(host) ?: run { notify("Missing SSH credentials"); return }
        viewModelScope.launch {
            sshManager.execCommand(cfg, QemuCommands.buildInspectDisk(disk.path))
                .onSuccess { out ->
                    addLog(LogCategory.QEMU, LogLevel.INFO, "Inspected ${disk.name}")
                    onResult(out.ifBlank { "No output returned by qemu-img info" })
                }
                .onFailure { onResult("Error: ${it.message}") }
        }
    }

    fun resizeDisk(disk: VirtualDisk, host: HostProfile, newGb: Int) {
        val cfg = buildSshConfigForHost(host) ?: run { notify("Missing SSH credentials"); return }
        viewModelScope.launch {
            val cmd = QemuCommands.buildResizeDisk(disk.path, newGb)
            sshManager.execCommand(cfg, cmd)
                .onSuccess {
                    repository.saveDisk(disk.copy(capacityGb = newGb.toLong()), existingId = disk.id)
                    addLog(LogCategory.QEMU, LogLevel.INFO, "Resized ${disk.name} to ${newGb}G")
                    notify("Disk resized to ${newGb} GB")
                }
                .onFailure { notify("Resize failed: ${it.message}") }
        }
    }

    fun deleteDiskRecord(diskId: String) {
        val disks = (disksState.value as? UiState.Success)?.data ?: emptyList()
        val disk = disks.firstOrNull { it.id == diskId }
        if (disk != null) {
            val usingVm = findVmUsingDisk(disk)
            if (usingVm != null) {
                val msg = "Cannot delete '${disk.name}': disk is currently attached to VM '${usingVm.name}'."
                notify(msg)
                addLog(LogCategory.QEMU, LogLevel.WARN, msg)
                errorManager.recordClassified("Storage", "Disk In Use", msg)
                return
            }
        }
        viewModelScope.launch {
            repository.deleteDisk(diskId).onSuccess { notify("Disk entry removed") }
        }
    }

    fun saveIso(iso: IsoImage, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.saveIso(iso).onSuccess {
                addLog(LogCategory.FILES, LogLevel.INFO, "Registered ISO '${iso.filename}'")
                notify("ISO added to library")
                onDone()
            }.onFailure { notify("ISO save failed: ${it.message}") }
        }
    }

    fun deleteIso(isoId: String) {
        viewModelScope.launch {
            repository.deleteIso(isoId).onSuccess { notify("ISO removed from library") }
        }
    }

    fun attachIsoToVm(vmId: String, isoPath: String?) {
        viewModelScope.launch {
            repository.attachIsoToVm(vmId, isoPath).onSuccess {
                notify(if (isoPath.isNullOrBlank()) "ISO ejected" else "ISO attached to VM")
            }.onFailure { notify("Failed: ${it.message}") }
        }
    }

    fun createSnapshot(vm: VmConfig, host: HostProfile, name: String, description: String) {
        val cfg = buildSshConfigForHost(host)
        viewModelScope.launch {
            if (cfg != null) {
                val cmd = QemuCommands.buildCreateSnapshot(vm.diskPath, name)
                addLog(LogCategory.QEMU, LogLevel.INFO, "Creating snapshot '$name' on ${vm.name}")
                sshManager.execCommand(cfg, cmd).onFailure { err ->
                    addLog(LogCategory.QEMU, LogLevel.ERROR, "Snapshot error: ${err.message}")
                    notify("Host snapshot error: ${err.message}")
                    return@launch
                }
            } else {
                addLog(LogCategory.QEMU, LogLevel.WARN, "No SSH credentials; saving snapshot record only.")
            }
            repository.saveSnapshot(
                VmSnapshot(
                    vmId = vm.id,
                    hostId = host.id,
                    name = name,
                    description = description,
                    sizeNote = if (cfg != null) "Captured via qemu-img" else "Metadata record"
                )
            ).onSuccess { notify("Snapshot '$name' created") }
        }
    }

    fun restoreSnapshot(snap: VmSnapshot, vm: VmConfig, host: HostProfile) {
        val cfg = buildSshConfigForHost(host) ?: run { notify("Missing SSH credentials"); return }
        viewModelScope.launch {
            val cmd = QemuCommands.buildApplySnapshot(vm.diskPath, snap.name)
            sshManager.execCommand(cfg, cmd)
                .onSuccess {
                    addLog(LogCategory.QEMU, LogLevel.INFO, "Restored snapshot '${snap.name}' on ${vm.name}")
                    notify("Restored snapshot '${snap.name}'")
                }
                .onFailure { notify("Restore failed: ${it.message}") }
        }
    }

    fun deleteSnapshot(snap: VmSnapshot, vm: VmConfig?, host: HostProfile?) {
        viewModelScope.launch {
            if (vm != null && host != null) {
                buildSshConfigForHost(host)?.let { cfg ->
                    sshManager.execCommand(cfg, QemuCommands.buildDeleteSnapshot(vm.diskPath, snap.name))
                }
            }
            repository.deleteSnapshot(snap.id).onSuccess { notify("Snapshot deleted") }
        }
    }

    // --- SSH Terminal Tabs & Bookmarks ---
    fun openSshSession(
        label: String,
        host: String,
        port: Int,
        username: String,
        authMethod: AuthMethod,
        password: String?,
        privateKey: String?,
        passphrase: String?,
        timeoutSec: Int = 15,
        saveBookmark: Boolean = false,
        mode: SshSessionMode = SshSessionMode.HOST_SSH
    ) {
        val tabId = "tab_${UUID.randomUUID().toString().take(8)}"
        _activeSshTabId.value = tabId
        val cfg = SshConnectionConfig(host, port, username, authMethod, password, privateKey, passphrase, timeoutSec)
        sshManager.openShellTab(
            scope = viewModelScope,
            tabId = tabId,
            title = label,
            cfg = cfg,
            mode = mode,
            onLog = { msg -> addLog(LogCategory.SSH, LogLevel.INFO, msg) },
            onError = { err ->
                errorManager.recordClassified("SSH", "SSH Connection Failed ($label)", err)
            }
        )
        if (host.trim().lowercase() in listOf("127.0.0.1", "localhost") &&
            (!localServerStatus.value.authorized || localApi.apiToken.isBlank())
        ) {
            val tempHost = HostProfile(
                id = "",
                name = label,
                address = host,
                sshPort = port.toLong(),
                username = username,
                authMethod = authMethod.name,
                adapter = AdapterType.TERMUX.name
            )
            viewModelScope.launch {
                syncTermuxTokenFromHost(tempHost, overrideCfg = cfg, silentIfMissing = true)
            }
        }
        if (saveBookmark) {
            viewModelScope.launch {
                val bm = SshBookmark(
                    label = label,
                    host = host,
                    port = port.toLong(),
                    username = username,
                    authMethod = authMethod.name,
                    timeoutSec = timeoutSec.toLong()
                )
                repository.saveSshBookmark(bm).onSuccess { id ->
                    vault.saveCredentialBundle(id, password, privateKey, passphrase)
                }
            }
        }
    }

    fun openBookmarkSession(bm: SshBookmark, overridePassword: String? = null) {
        val pwd = overridePassword?.takeIf { it.isNotEmpty() } ?: vault.getPassword(bm.secretRefId ?: bm.id)
        val key = vault.getPrivateKey(bm.secretRefId ?: bm.id)
        val pass = vault.getPassphrase(bm.secretRefId ?: bm.id)
        openSshSession(
            label = bm.label,
            host = bm.host,
            port = bm.port.toInt(),
            username = bm.username,
            authMethod = bm.authMethodEnum(),
            password = pwd,
            privateKey = key,
            passphrase = pass,
            timeoutSec = bm.timeoutSec.toInt(),
            saveBookmark = false
        )
    }

    fun selectSshTab(tabId: String) { _activeSshTabId.value = tabId }
    fun sendSshInput(tabId: String, input: String) = sshManager.sendInput(viewModelScope, tabId, input)
    fun renameSshTab(tabId: String, title: String) = sshManager.renameTab(tabId, title)
    fun clearSshTab(tabId: String) = sshManager.clearTabOutput(tabId)
    fun disconnectSshTab(tabId: String) = sshManager.disconnectTab(tabId)
    fun closeSshTab(tabId: String) {
        sshManager.closeShellTab(tabId, removeTab = true)
        if (_activeSshTabId.value == tabId) {
            _activeSshTabId.value = sshTabs.value.firstOrNull()?.id
        }
    }
    fun deleteBookmark(id: String) {
        viewModelScope.launch { repository.deleteSshBookmark(id) }
    }

    // --- VNC Controls ---
    fun connectVnc(host: String, port: Int, password: String?, vaultRefId: String? = null) {
        val resolvedPwd = password?.takeIf { it.isNotEmpty() } ?: vaultRefId?.let { vault.getVncPassword(it) }
        if (!vaultRefId.isNullOrBlank() && !password.isNullOrEmpty()) {
            vault.putSecret("${vaultRefId}_vnc", password)
        }
        rfbClient.connect(viewModelScope, host, port, resolvedPwd) { msg ->
            addLog(LogCategory.VNC, LogLevel.INFO, msg)
            if (msg.contains("failed", ignoreCase = true) || msg.contains("error", ignoreCase = true)) {
                errorManager.recordClassified("VNC", "VNC Connection Error", msg)
            }
        }
    }

    fun disconnectVnc() {
        rfbClient.disconnect()
        addLog(LogCategory.VNC, LogLevel.INFO, "VNC disconnected")
    }

    // --- Host SAF File Manager (Zero broad storage permissions) ---
    fun setHostTreeUri(uri: Uri) {
        try {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Exception) { }
        _hostTreeUri.value = uri
        _hostFolderStack.value = emptyList()
        refreshHostFiles(uri, docIdOverride = null)
        viewModelScope.launch {
            val current = (prefsState.value as? UiState.Success)?.data ?: WorkspacePrefs()
            repository.savePrefs(current.copy(safTreeUri = uri.toString()))
        }
    }

    fun openHostSubfolder(entry: FileEntry) {
        if (!entry.isDirectory) return
        val treeUri = _hostTreeUri.value ?: return
        val entryUri = entry.safUriString?.let { Uri.parse(it) } ?: return
        val docId = try {
            DocumentsContract.getDocumentId(entryUri)
        } catch (_: Exception) {
            return
        }
        _hostFolderStack.value = _hostFolderStack.value + (docId to entry.name)
        refreshHostFiles(treeUri, docIdOverride = docId)
    }

    fun navigateHostUp() {
        val treeUri = _hostTreeUri.value ?: return
        val stack = _hostFolderStack.value
        if (stack.isEmpty()) return
        val next = stack.dropLast(1)
        _hostFolderStack.value = next
        refreshHostFiles(treeUri, docIdOverride = next.lastOrNull()?.first)
    }

    fun refreshHostFiles(treeUri: Uri? = _hostTreeUri.value, docIdOverride: String? = _hostFolderStack.value.lastOrNull()?.first) {
        val uri = treeUri ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val docId = docIdOverride ?: DocumentsContract.getTreeDocumentId(uri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, docId)
                val projection = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                )
                val list = mutableListOf<FileEntry>()
                appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        val name = cursor.getString(1) ?: continue
                        val mime = cursor.getString(2) ?: ""
                        val size = cursor.getLong(3)
                        val modified = cursor.getLong(4)
                        val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        val itemUri = DocumentsContract.buildDocumentUriUsingTree(uri, id)
                        list.add(
                            FileEntry(
                                name = name,
                                path = itemUri.toString(),
                                isDirectory = isDir,
                                sizeBytes = size,
                                modifiedMs = modified,
                                permissions = if (isDir) "drwxr-xr-x" else "-rw-r--r--",
                                safUriString = itemUri.toString(),
                                isGuest = false
                            )
                        )
                    }
                }
                _hostFiles.value = list.sortedWith(compareByDescending<FileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
                addLog(LogCategory.FILES, LogLevel.INFO, "Loaded ${_hostFiles.value.size} host SAF items")
            } catch (e: Exception) {
                addLog(LogCategory.FILES, LogLevel.ERROR, "SAF browse error: ${e.message}")
                errorManager.recordClassified("File Manager", "Host Folder Read Error", e.message ?: "SAF browse error")
                notify("Host folder error: ${e.message}")
            }
        }
    }

    fun createHostFolder(name: String) {
        val treeUri = _hostTreeUri.value ?: return
        val parentDocId = _hostFolderStack.value.lastOrNull()?.first ?: DocumentsContract.getTreeDocumentId(treeUri)
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
                DocumentsContract.createDocument(appContext.contentResolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
                refreshHostFiles(treeUri, docIdOverride = parentDocId)
                withContext(Dispatchers.Main) { notify("Folder '$name' created") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { notify("Create folder failed: ${e.message}") }
            }
        }
    }

    fun deleteHostFile(entry: FileEntry) {
        val uri = entry.safUriString?.let { Uri.parse(it) } ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                DocumentsContract.deleteDocument(appContext.contentResolver, uri)
                refreshHostFiles()
                withContext(Dispatchers.Main) { notify("Deleted '${entry.name}'") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { notify("Delete failed: ${e.message}") }
            }
        }
    }

    // --- Guest SFTP File Manager ---
    fun listGuestFiles(host: HostProfile, dir: String = _guestDir.value) {
        val cfg = buildSshConfigForHost(host)
        if (cfg == null) {
            _guestFilesError.value = "Add local SSH credentials for ${host.name} to browse Guest SFTP files."
            return
        }
        viewModelScope.launch {
            _guestFilesLoading.value = true
            _guestFilesError.value = null
            sshManager.sftpList(cfg, dir)
                .onSuccess { (resolvedDir, entries) ->
                    _guestDir.value = resolvedDir
                    _guestFiles.value = entries
                    addLog(LogCategory.SFTP, LogLevel.INFO, "SFTP listed $resolvedDir (${entries.size} items)")
                }
                .onFailure { err ->
                    _guestFilesError.value = err.message ?: "SFTP error"
                    addLog(LogCategory.SFTP, LogLevel.ERROR, "SFTP list failed: ${err.message}")
                }
            _guestFilesLoading.value = false
        }
    }

    fun createGuestFolder(host: HostProfile, folderName: String) {
        val cfg = buildSshConfigForHost(host) ?: return
        val base = _guestDir.value.ifBlank { "." }
        val sep = if (base.endsWith("/")) "" else "/"
        viewModelScope.launch {
            sshManager.sftpMkdir(cfg, "$base$sep$folderName")
                .onSuccess {
                    listGuestFiles(host, base)
                    notify("Created guest folder '$folderName'")
                }
                .onFailure { notify("mkdir failed: ${it.message}") }
        }
    }

    fun deleteGuestEntry(host: HostProfile, entry: FileEntry) {
        val cfg = buildSshConfigForHost(host) ?: return
        viewModelScope.launch {
            sshManager.sftpDelete(cfg, entry.path, entry.isDirectory)
                .onSuccess {
                    listGuestFiles(host, _guestDir.value)
                    notify("Deleted '${entry.name}'")
                }
                .onFailure { notify("Delete failed: ${it.message}") }
        }
    }

    fun renameGuestEntry(host: HostProfile, entry: FileEntry, newName: String) {
        val cfg = buildSshConfigForHost(host) ?: return
        val parent = entry.path.substringBeforeLast('/', "")
        val newPath = "$parent/${newName.trim()}"
        viewModelScope.launch {
            sshManager.sftpRename(cfg, entry.path, newPath)
                .onSuccess {
                    listGuestFiles(host, _guestDir.value)
                    notify("Renamed to '$newName'")
                }
                .onFailure { notify("Rename failed: ${it.message}") }
        }
    }

    fun uploadUriToGuest(host: HostProfile, uri: Uri, filename: String) {
        val cfg = buildSshConfigForHost(host) ?: run { notify("Missing SSH credentials"); return }
        val baseDir = _guestDir.value.ifBlank { "." }
        val sep = if (baseDir.endsWith("/")) "" else "/"
        val remotePath = "$baseDir$sep$filename"
        val tid = "tx_${UUID.randomUUID().toString().take(8)}"
        val cancelFlag = AtomicBoolean(false)
        transferCancelFlags[tid] = cancelFlag

        val totalEst = try {
            appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }.takeIf { (it ?: -1L) > 0L } ?: 0L
        } catch (_: Exception) { 0L }

        upsertTransfer(
            TransferItem(
                id = tid,
                filename = filename,
                sourcePath = "Host SAF",
                destinationPath = remotePath,
                direction = "UPLOAD",
                totalBytes = totalEst,
                safUriString = uri.toString(),
                status = TransferStatus.TRANSFERRING
            )
        )

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Unable to read selected file")
                val res = sshManager.sftpUpload(cfg, remotePath, input, cancelFlag) { done, speed ->
                    updateTransfer(tid) { it.copy(bytesTransferred = done, speedBytesPerSec = speed) }
                }
                res.onSuccess { bytes ->
                    updateTransfer(tid) {
                        it.copy(bytesTransferred = bytes, totalBytes = maxOf(it.totalBytes, bytes), status = TransferStatus.COMPLETED)
                    }
                    addLog(LogCategory.SFTP, LogLevel.INFO, "Uploaded '$filename' ($bytes bytes) -> $remotePath")
                    listGuestFiles(host, baseDir)
                }.onFailure { err ->
                    val status = if (cancelFlag.get()) TransferStatus.CANCELLED else TransferStatus.FAILED
                    updateTransfer(tid) { it.copy(status = status, error = err.message) }
                    addLog(LogCategory.SFTP, LogLevel.ERROR, "Upload failed for '$filename': ${err.message}")
                }
            } catch (e: Exception) {
                updateTransfer(tid) { it.copy(status = TransferStatus.FAILED, error = e.message) }
            }
        }
    }

    fun downloadGuestFileToUri(host: HostProfile, entry: FileEntry, destUri: Uri) {
        val cfg = buildSshConfigForHost(host) ?: run { notify("Missing SSH credentials"); return }
        val tid = "tx_${UUID.randomUUID().toString().take(8)}"
        val cancelFlag = AtomicBoolean(false)
        transferCancelFlags[tid] = cancelFlag

        upsertTransfer(
            TransferItem(
                id = tid,
                filename = entry.name,
                sourcePath = entry.path,
                destinationPath = "Host SAF",
                direction = "DOWNLOAD",
                totalBytes = entry.sizeBytes,
                safUriString = destUri.toString(),
                status = TransferStatus.TRANSFERRING
            )
        )

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val out = appContext.contentResolver.openOutputStream(destUri)
                    ?: throw IllegalStateException("Unable to open destination file")
                val res = sshManager.sftpDownload(cfg, entry.path, out, cancelFlag) { done, total, speed ->
                    updateTransfer(tid) { it.copy(bytesTransferred = done, totalBytes = total, speedBytesPerSec = speed) }
                }
                res.onSuccess { bytes ->
                    updateTransfer(tid) {
                        it.copy(bytesTransferred = bytes, totalBytes = maxOf(it.totalBytes, bytes), status = TransferStatus.COMPLETED)
                    }
                    addLog(LogCategory.SFTP, LogLevel.INFO, "Downloaded '${entry.name}' ($bytes bytes)")
                }.onFailure { err ->
                    val status = if (cancelFlag.get()) TransferStatus.CANCELLED else TransferStatus.FAILED
                    updateTransfer(tid) { it.copy(status = status, error = err.message) }
                }
            } catch (e: Exception) {
                updateTransfer(tid) { it.copy(status = TransferStatus.FAILED, error = e.message) }
            }
        }
    }

    fun cancelTransfer(id: String) {
        transferCancelFlags[id]?.set(true)
        updateTransfer(id) { it.copy(status = TransferStatus.CANCELLED) }
    }

    fun retryTransfer(id: String, host: HostProfile) {
        val item = _transfers.value.firstOrNull { it.id == id } ?: return
        val uriStr = item.safUriString ?: run {
            notify("Please re-select the file to retry this transfer")
            return
        }
        val uri = Uri.parse(uriStr)
        if (item.direction == "UPLOAD") {
            uploadUriToGuest(host, uri, item.filename)
        } else {
            val fakeEntry = FileEntry(
                name = item.filename,
                path = item.sourcePath,
                isDirectory = false,
                sizeBytes = item.totalBytes,
                modifiedMs = 0L,
                isGuest = true
            )
            downloadGuestFileToUri(host, fakeEntry, uri)
        }
    }

    private fun upsertTransfer(item: TransferItem) {
        _transfers.value = listOf(item) + _transfers.value.filterNot { it.id == item.id }
    }

    private fun updateTransfer(id: String, transform: (TransferItem) -> TransferItem) {
        _transfers.value = _transfers.value.map { if (it.id == id) transform(it) else it }
    }

    // --- Preferences ---
    fun savePreferences(prefs: WorkspacePrefs, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.savePrefs(prefs).onSuccess {
                _showWizardOverride.value = false
                notify("Workspace preferences synced")
                onDone()
            }.onFailure { notify("Failed to save preferences: ${it.message}") }
        }
    }

    fun buildDiagnosticReport(): String {
        val local = _localTelemetry.value
        val remote = _remoteTelemetry.value
        val hosts = (hostsState.value as? UiState.Success)?.data ?: emptyList()
        val vms = (vmsState.value as? UiState.Success)?.data ?: emptyList()
        val checks = DeviceTelemetry.buildDiagnosticChecks(local, remote, hosts.size)
        return buildString {
            appendLine("=== MoonVM Diagnostic Report ===")
            appendLine("Generated: ${Date()}")
            appendLine("Local OS: ${local.osVersion}")
            appendLine("Local Arch: ${local.arch} (${local.cpuCores ?: 0} cores)")
            appendLine("Local RAM: ${DeviceTelemetry.formatBytes(local.ramAvailableBytes)} / ${DeviceTelemetry.formatBytes(local.ramTotalBytes)}")
            appendLine("Local Storage: ${DeviceTelemetry.formatBytes(local.storageFreeBytes)} / ${DeviceTelemetry.formatBytes(local.storageTotalBytes)}")
            appendLine("Termux Installed: ${local.termuxDetected}")
            val nr = _nativeRuntimeReport.value
            appendLine("--- Native Android QEMU Runtime ---")
            appendLine("Readiness: ${nr.readinessLabel} | Primary ABI: ${nr.primaryAbi} | Cores: ${nr.cpuCores}")
            appendLine("RAM: ${DeviceTelemetry.formatBytes(nr.availableRamBytes)} / ${DeviceTelemetry.formatBytes(nr.totalRamBytes)}")
            appendLine("App Storage: ${DeviceTelemetry.formatBytes(nr.appStorageFreeBytes)} / ${DeviceTelemetry.formatBytes(nr.appStorageTotalBytes)}")
            appendLine("QEMU Libs: aarch64=${nr.qemuAarch64LibFound}, x86_64=${nr.qemuX8664LibFound}, img=${nr.qemuImgLibFound}")
            appendLine("UEFI Firmware: arm64=${nr.uefiAarch64FirmwareFound}, x86_64=${nr.uefiX8664FirmwareFound} | KVM: ${nr.kvmAccessible}")
            nr.missingRequirements.forEach { appendLine("Missing Native Requirement: $it") }
            val debVm = localVms.value.firstOrNull { it.desktopPreset || it.osId?.startsWith("debian-12-desktop") == true }
            val debState = DebianPrepState.fromRaw(debVm?.desktopStatus)
            appendLine("Debian 12 Desktop State: ${debState.name} (${debState.label})")
            appendLine("Sober Compatibility: INCOMPATIBLE (${NativeQemuRuntimeProbe.DebianSuiteSpec.soberCompatibilityNote})")
            appendLine("Hosts: ${hosts.size}, VMs: ${vms.size}")
            if (remote != null) {
                appendLine("--- Remote Probe (${remote.sourceLabel}) ---")
                appendLine("Hostname: ${remote.hostname}")
                appendLine("OS: ${remote.osVersion} | Kernel: ${remote.kernelVersion}")
                appendLine("Arch: ${remote.arch} | CPU: ${remote.cpuModel} (${remote.cpuCores ?: 0} cores)")
                appendLine("QEMU: ${remote.qemuVersion ?: "N/A"} | Binary: ${remote.qemuBinaryPath ?: "N/A"}")
                appendLine("Accels: ${remote.qemuAccelerators.joinToString(", ").ifEmpty { "N/A" }} | KVM: ${remote.kvmAvailable}")
                appendLine("Root: ${remote.hasRoot} | Sudo: ${remote.hasSudo} | systemd: ${remote.hasSystemd} | Docker: ${remote.hasDocker}")
                appendLine("RAM: ${DeviceTelemetry.formatBytes(remote.ramAvailableBytes)} / ${DeviceTelemetry.formatBytes(remote.ramTotalBytes)}")
                appendLine("Interfaces: ${remote.networkInterfaces.joinToString(", ").ifEmpty { "N/A" }}")
                if (remote.missingDependencies.isNotEmpty()) {
                    appendLine("Missing Deps: ${remote.missingDependencies.joinToString(", ")}")
                }
                if (remote.busyPorts.isNotEmpty()) {
                    appendLine("Busy Ports: ${remote.busyPorts.joinToString(", ")}")
                }
            }
            appendLine("--- Checks ---")
            checks.forEach { appendLine("[${if (it.ok) "OK" else "WARN"}] ${it.name}: ${it.status} — ${it.detail}") }
            val activeErrs = errorManager.errors.value.filterNot { it.resolved }
            appendLine("--- Active Errors (${activeErrs.size}) ---")
            activeErrs.take(15).forEach { appendLine("[${it.code}] ${it.title}: ${it.description}") }
            appendLine("--- Recent Automation Tasks (${automationEngine.tasks.value.size}) ---")
            automationEngine.tasks.value.take(10).forEach {
                appendLine("[${it.status.label}] ${it.title} (${it.completedSteps}/${it.totalSteps}) — ${it.currentStepLabel}")
            }
            appendLine("--- Recent Logs ---")
            _logs.value.takeLast(80).forEach { appendLine("${it.timestamp} [${it.category.label}/${it.level}] ${it.message}") }
        }
    }

    fun refreshTermuxStatus() {
        _termuxEnv.value = TermuxBridge.inspectDevice(appContext)
    }

    fun saveLocalApiConfig(url: String, token: String) {
        val cleanUrl = url.trim().ifBlank { "http://127.0.0.1:7788" }
        val cleanToken = token.trim()
        vault.putSecret("local_api_url", cleanUrl)
        if (cleanToken.isNotEmpty()) vault.putSecret("local_api_token", cleanToken)
        localApi.baseUrl = cleanUrl
        localApi.apiToken = cleanToken
        addLog(LogCategory.SYSTEM, LogLevel.INFO, "Updated Local Automation Server endpoint: $cleanUrl")
        checkLocalServer()
    }

    fun checkLocalServer() {
        refreshTermuxStatus()
        viewModelScope.launch {
            val health = localApi.pingHealth()
            if (health.isSuccess && localApi.apiToken.isNotBlank()) {
                val res = localApi.refreshAll()
                res.onSuccess {
                    addLog(LogCategory.SYSTEM, LogLevel.INFO, "Connected to Local Automation Server (${localApi.baseUrl})")
                }.onFailure { err ->
                    addLog(LogCategory.SYSTEM, LogLevel.WARN, "Local Automation Server auth/sync issue: ${err.message}")
                }
            }
        }
    }

    /**
     * Automatically reads ~/MoonVM/config/server.token over SSH (deploying the bundled server and
     * starting it if missing or stopped) so the user never has to copy tokens manually.
     */
    fun syncTermuxTokenFromHost(
        host: HostProfile,
        overrideCfg: SshConnectionConfig? = null,
        silentIfMissing: Boolean = false
    ) {
        val cfg = overrideCfg ?: buildSshConfigForHost(host) ?: run {
            if (!silentIfMissing) notify("Add Termux SSH credentials first to auto-sync API token.")
            return
        }
        viewModelScope.launch {
            addLog(LogCategory.SETUP, LogLevel.INFO, "Auto-syncing MoonVM API token from Termux SSH (${host.address}:${host.sshPort})...")
            val checkCmd = """
                if [ -s "${'$'}HOME/MoonVM/config/server.token" ] && curl -fsS http://127.0.0.1:7788/api/health >/dev/null 2>&1; then
                  echo "MOONVM_TOKEN=${'$'}(cat "${'$'}HOME/MoonVM/config/server.token")"
                elif [ -f "${'$'}HOME/MoonVM/server/moonvm-server.mjs" ] && [ -f "${'$'}HOME/MoonVM/scripts/start-termux.sh" ]; then
                  echo "MOONVM_NEED_START"
                else
                  echo "MOONVM_NEED_DEPLOY"
                fi
            """.trimIndent()
            val probe = sshManager.execCommand(cfg, checkCmd).getOrNull().orEmpty()
            val tokenLine = probe.lines().firstOrNull { it.startsWith("MOONVM_TOKEN=") }
            val syncedToken = when {
                tokenLine != null -> tokenLine.removePrefix("MOONVM_TOKEN=").trim()
                probe.contains("MOONVM_NEED_START") -> {
                    autoSetupRunner.startServerAndReadToken(cfg).getOrNull()
                }
                probe.contains("MOONVM_NEED_DEPLOY") -> {
                    if (autoSetupRunner.deployScriptsAndServer(cfg).isSuccess) {
                        autoSetupRunner.startServerAndReadToken(cfg).getOrNull()
                    } else null
                }
                else -> null
            }
            if (!syncedToken.isNullOrBlank() && syncedToken.length >= 16) {
                saveLocalApiConfig("http://127.0.0.1:7788", syncedToken)
                addLog(LogCategory.SETUP, LogLevel.INFO, "Auto-synced Termux API token automatically (length ${syncedToken.length}).")
                notify("API token synced automatically from Termux SSH!")
            } else if (!silentIfMissing) {
                addLog(LogCategory.SETUP, LogLevel.WARN, "Could not auto-sync Termux API token over SSH. Verify Termux sshd is running and nodejs-lts is installed.")
                notify("Auto-sync failed — check Termux SSH or tap Run Full Auto Setup.")
            }
        }
    }

    fun syncTermuxTokenFromActiveHost() {
        val hosts = (hostsState.value as? UiState.Success)?.data ?: emptyList()
        val target = hosts.firstOrNull { it.id == _selectedHostId.value } ?: hosts.firstOrNull()
        if (target == null) {
            notify("Add a Termux SSH host first so MoonVM can sync the API token automatically.")
            return
        }
        syncTermuxTokenFromHost(target, silentIfMissing = false)
    }

    fun resizeLocalVmDisk(vmId: String, newDiskGb: Int) {
        viewModelScope.launch {
            localApi.resizeVmDisk(vmId, newDiskGb)
                .onSuccess { vm ->
                    notify("Expanded '${vm.name}' disk to ${vm.diskGb} GB")
                    localApi.refreshAll()
                }
                .onFailure { err ->
                    notify("Disk resize failed: ${err.message}")
                }
        }
    }

    fun dispatchTermuxBootstrap() {
        val res = TermuxBridge.dispatchTermuxBootstrap(appContext, TermuxBridge.ONE_LINE_BOOTSTRAP_CMD)
        res.onSuccess {
            addLog(LogCategory.SETUP, LogLevel.INFO, it)
            notify(it)
        }.onFailure { err ->
            addLog(LogCategory.SETUP, LogLevel.ERROR, err.message ?: "Termux launch failed")
            errorManager.recordClassified("Termux", "Automatic Bootstrap Blocked", err.message ?: "Permission denied")
            notify(err.message ?: "Termux launch failed")
        }
    }

    fun installLocalDependencies() {
        viewModelScope.launch {
            localApi.installDependencies()
                .onSuccess {
                    addLog(LogCategory.SETUP, LogLevel.INFO, "Started dependency installation task ($it)")
                    notify("Installing dependencies on Termux...")
                    localApi.fetchTasks()
                }
                .onFailure { err ->
                    errorManager.recordClassified("Dependencies", "Install Failed", err.message ?: "Failed")
                    notify("Install failed: ${err.message}")
                }
        }
    }

    fun startOsAutoInstall(
        entry: OsCatalogEntry,
        vmName: String,
        cpuCores: Int,
        ramMb: Int,
        diskGb: Int,
        customUrl: String? = null
    ) {
        val url = customUrl?.trim()?.takeIf { it.isNotEmpty() } ?: entry.officialIsoUrl
        if (url.isNullOrBlank()) {
            notify(
                if (entry.isoIndexUrl != null) "Use Auto Setup (Step 4) to auto-resolve the latest ${entry.name} URL."
                else "Please provide an official HTTPS ISO URL for ${entry.name}"
            )
            return
        }
        viewModelScope.launch {
            val sys = localApi.fetchSystem().getOrNull()
            if (sys == null) {
                errorManager.recordClassified("Automation", "Automation Server Offline", "Start the Termux Automation Server on 127.0.0.1:7788 first.")
                notify("Automation Server offline. Initialize MoonVM first.")
                return@launch
            }
            val allowCustom = !customUrl.isNullOrBlank()
            val isDiskImage = entry.imageFormat.lowercase() != "iso"
            val isOverlay = entry.usesOverlayDisk && !entry.overlaySubdir.isNullOrBlank()
            val targetDir = if (isDiskImage) "disks" else "isos"
            val archTag = if (entry.architecture.contains("x86") || entry.architecture.contains("amd64")) "amd64" else "arm64"
            val baseFileName = if (isOverlay) "base-$archTag.qcow2" else entry.isoFilename
            val safeDiskPath = if (isOverlay) {
                "${sys.storageRoot.trimEnd('/')}/VirtualDisks/Debian12/$baseFileName"
            } else {
                "${sys.storageRoot.trimEnd('/')}/VirtualDisks/$baseFileName"
            }

            if (isDiskImage && isOverlay) {
                val baseDir = "${sys.storageRoot.trimEnd('/')}/VirtualDisks/Debian12"
                val alreadyExists = localApi.listApiFiles(baseDir).getOrNull()?.second?.any { file ->
                    !file.isDirectory && file.name == baseFileName && file.sizeBytes > 10_000_000L
                } ?: false
                if (!alreadyExists) {
                    notify("Downloading Debian 12 base QCOW2 image (first time only)...")
                    val dlRes = localApi.startIsoDownload(
                        url = url,
                        filename = baseFileName,
                        sha256 = entry.sha256,
                        allowCustomHttps = allowCustom,
                        targetDir = "debian12"
                    )
                    dlRes.onFailure { err ->
                        errorManager.recordClassified("Image Download", "Download Failed", err.message ?: "Image download failed")
                        notify("Image download failed: ${err.message}")
                        return@launch
                    }
                    addLog(LogCategory.SETUP, LogLevel.INFO, "Queued Debian 12 base image download -> $safeDiskPath")
                    notify("Downloading Debian 12 base QCOW2. Tap Create VM again once complete to create your overlay VM.")
                    localApi.refreshAll()
                    return@launch
                }
                if (!entry.checksumIndexUrl.isNullOrBlank()) {
                    localApi.verifyImageChecksum(safeDiskPath, entry.isoFilename, entry.checksumIndexUrl)
                        .onSuccess { ok ->
                            addLog(LogCategory.SETUP, if (ok) LogLevel.INFO else LogLevel.WARN, "Checksum verify for ${entry.isoFilename}: ${if (ok) "VALID (SHA-512)" else "MISMATCH"}")
                        }
                }
                val vmRes = localApi.createVm(
                    name = vmName.trim().ifEmpty { entry.name },
                    osId = entry.id,
                    osPreset = entry.name,
                    architecture = entry.architecture,
                    cpuCores = cpuCores,
                    ramMb = ramMb,
                    diskGb = diskGb,
                    isoPath = null,
                    firmware = entry.firmware,
                    autoStart = false,
                    existingDiskPath = safeDiskPath,
                    useOverlay = true,
                    desktopSetup = entry.isDesktopPreset,
                    cloudInitSeed = true,
                    cloudInitUser = if (entry.isDesktopPreset) "debian" else "moonvm",
                    cloudInitPass = "moonvm"
                )
                vmRes.onSuccess { vm ->
                    notify("Created '${vm.name}' overlay VM! Tap Start to boot directly into XFCE Desktop.")
                    localApi.refreshAll()
                }.onFailure { err ->
                    errorManager.recordClassified("QEMU", "Overlay Creation Failed", err.message ?: "Overlay failed")
                    notify("Overlay creation failed: ${err.message}")
                }
                return@launch
            }

            val dlRes = localApi.startIsoDownload(url, entry.isoFilename, entry.sha256, allowCustomHttps = allowCustom, targetDir = targetDir)
            dlRes.onSuccess { taskId ->
                addLog(LogCategory.SETUP, LogLevel.INFO, "Queued ${entry.imageFormat.uppercase()} download for ${entry.name} (task $taskId)")
                if (isDiskImage) {
                    val loginMsg = entry.defaultLogin?.let { " • Login: $it" }.orEmpty()
                    val diskPath = "${sys.storageRoot.trimEnd('/')}/VirtualDisks/${entry.isoFilename}"
                    val needsSeed = entry.isDesktopPreset ||
                        entry.isoFilename.contains("generic", ignoreCase = true) ||
                        entry.isoFilename.contains("cloudimg", ignoreCase = true)
                    localApi.createVm(
                        name = vmName.trim().ifEmpty { entry.name },
                        osId = entry.id,
                        osPreset = entry.name,
                        architecture = entry.architecture,
                        cpuCores = cpuCores,
                        ramMb = ramMb,
                        diskGb = diskGb,
                        isoPath = null,
                        firmware = entry.firmware,
                        autoStart = false,
                        existingDiskPath = diskPath,
                        desktopSetup = entry.isDesktopPreset,
                        cloudInitSeed = needsSeed,
                        cloudInitUser = if (entry.isDesktopPreset) "debian" else "moonvm",
                        cloudInitPass = "moonvm"
                    )
                    notify("Downloading ${entry.isoFilename} to VirtualDisks$loginMsg")
                    localApi.refreshAll()
                    return@onSuccess
                }
                val isoPath = "${sys.storageRoot.trimEnd('/')}/ISOs/${entry.isoFilename}"
                val vmRes = localApi.createVm(
                    name = vmName.trim().ifEmpty { entry.name },
                    osId = entry.id,
                    osPreset = entry.name,
                    architecture = entry.architecture,
                    cpuCores = cpuCores,
                    ramMb = ramMb,
                    diskGb = diskGb,
                    isoPath = isoPath,
                    firmware = entry.firmware,
                    autoStart = false
                )
                vmRes.onSuccess { vm ->
                    notify("Downloading ISO & created VM '${vm.name}'. Boot it once download finishes.")
                    localApi.refreshAll()
                }.onFailure { err ->
                    errorManager.recordClassified("QEMU", "VM Creation Failed", err.message ?: "createVm failed")
                    notify("VM creation failed: ${err.message}")
                }
            }.onFailure { err ->
                errorManager.recordClassified("ISO Download", "Download Failed", err.message ?: "Image download failed")
                notify("Image download failed: ${err.message}")
            }
        }
    }

    fun downloadImageUrlToLocal(url: String, customFilename: String?, saveToDisks: Boolean) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("https://")) {
            notify("Only HTTPS URLs are supported for image downloads.")
            return
        }
        val derivedName = customFilename?.trim()?.takeIf { it.isNotEmpty() }
            ?: cleanUrl.substringBefore('?').substringBefore('#').substringAfterLast('/')
                .takeIf { it.contains('.') }
            ?: if (saveToDisks) "image.img" else "image.iso"
        val targetDir = if (saveToDisks) "disks" else "isos"
        viewModelScope.launch {
            val sys = localApi.fetchSystem().getOrNull()
            if (sys == null) {
                errorManager.recordClassified("Automation", "Automation Server Offline", "Start the Termux Automation Server on 127.0.0.1:7788 first.")
                notify("Automation Server offline. Initialize MoonVM first.")
                return@launch
            }
            localApi.startIsoDownload(
                url = cleanUrl,
                filename = derivedName,
                sha256 = null,
                allowCustomHttps = true,
                targetDir = targetDir
            ).onSuccess { taskId ->
                val folder = if (saveToDisks) "VirtualDisks" else "ISOs"
                addLog(LogCategory.SETUP, LogLevel.INFO, "Queued image download '$derivedName' -> ~/MoonVM/$folder/ (task $taskId)")
                notify("Downloading '$derivedName' to ~/MoonVM/$folder/")
                localApi.refreshAll()
            }.onFailure { err ->
                errorManager.recordClassified("Image Download", "Download Failed", err.message ?: "Image download failed")
                notify("Download failed: ${err.message}")
            }
        }
    }

    fun localVmAction(endpoint: String, vmId: String, force: Boolean = false, deleteDisk: Boolean = false) {
        viewModelScope.launch {
            localApi.vmLifecycle(endpoint, vmId, force, deleteDisk)
                .onSuccess {
                    localApi.fetchVms()
                    notify("VM action completed ($endpoint)")
                }
                .onFailure { err ->
                    errorManager.recordClassified("QEMU", "Local VM Action Failed", err.message ?: endpoint)
                    notify("Action failed: ${err.message}")
                }
        }
    }

    fun cancelLocalTask(taskId: String) {
        viewModelScope.launch {
            localApi.cancelTask(taskId)
                .onSuccess {
                    localApi.fetchTasks()
                    notify("Cancelled local task")
                }
                .onFailure { err ->
                    notify("Cancel failed: ${err.message}")
                }
        }
    }

    // --- Termux Auto Setup (Real SSH + SFTP Automation) ---
    fun clearAutoSetupLogs() = autoSetupRunner.clearOutput()

    fun cancelAutoSetup() {
        autoSetupJob?.cancel()
        autoSetupJob = null
        notify("Auto Setup cancelled")
    }

    private fun requireTermuxSsh(host: HostProfile): SshConnectionConfig? {
        val cfg = buildSshConfigForHost(host)
        if (cfg == null) {
            val msg = "Missing SSH credentials for '${host.name}'. Edit the host on Dashboard and enter password/key first."
            errorManager.recordClassified("Auto Setup", "Missing SSH Credentials", msg)
            notify(msg)
        }
        return cfg
    }

    fun runAutoSetupPackages(host: HostProfile) {
        val cfg = requireTermuxSsh(host) ?: return
        autoSetupJob?.cancel()
        autoSetupJob = viewModelScope.launch {
            autoSetupRunner.installPackages(cfg)
                .onSuccess { notify("Termux packages & folders ready") }
                .onFailure { notify("Package setup failed: ${it.message?.take(140)}") }
        }
    }

    fun runAutoDeployScripts(host: HostProfile) {
        val cfg = requireTermuxSsh(host) ?: return
        autoSetupJob?.cancel()
        autoSetupJob = viewModelScope.launch {
            autoSetupRunner.deployScriptsAndServer(cfg)
                .onSuccess { notify("Deployed moonvm-server.mjs & Termux scripts") }
                .onFailure { notify("Script deploy failed: ${it.message?.take(140)}") }
        }
    }

    fun runAutoStartServer(host: HostProfile) {
        val cfg = requireTermuxSsh(host) ?: return
        autoSetupJob?.cancel()
        autoSetupJob = viewModelScope.launch {
            autoSetupRunner.startServerAndReadToken(cfg)
                .onSuccess { token ->
                    saveLocalApiConfig("http://127.0.0.1:7788", token)
                    notify("Automation Server ONLINE & token connected automatically")
                }
                .onFailure { notify("Server start failed: ${it.message?.take(140)}") }
        }
    }

    fun runAutoStopServer(host: HostProfile) {
        val cfg = requireTermuxSsh(host) ?: return
        autoSetupJob?.cancel()
        autoSetupJob = viewModelScope.launch {
            autoSetupRunner.stopServer(cfg)
                .onSuccess {
                    checkLocalServer()
                    notify("Automation Server stopped")
                }
                .onFailure { notify("Stop failed: ${it.message?.take(140)}") }
        }
    }

    fun runAutoProvisionOs(
        host: HostProfile,
        entry: OsCatalogEntry,
        vmName: String,
        cpuCores: Int,
        ramMb: Int,
        diskGb: Int
    ) {
        val cfg = requireTermuxSsh(host) ?: return
        autoSetupJob?.cancel()
        autoSetupJob = viewModelScope.launch {
            autoSetupRunner.downloadOsAndCreateDisk(cfg, entry, diskGb, vmName)
                .onSuccess { (diskPath, isoPath) ->
                    saveOrUpdateProvisionedVm(host, entry, vmName, cpuCores, ramMb, diskPath, isoPath)
                }
                .onFailure { notify("OS setup failed: ${it.message?.take(140)}") }
        }
    }

    fun runFullAutoSetup(
        host: HostProfile,
        entry: OsCatalogEntry,
        vmName: String,
        cpuCores: Int,
        ramMb: Int,
        diskGb: Int
    ) {
        val cfg = requireTermuxSsh(host) ?: return
        autoSetupJob?.cancel()
        autoSetupJob = viewModelScope.launch {
            if (autoSetupRunner.installPackages(cfg).isFailure) {
                notify("Auto Setup stopped at Step 1 (Packages)")
                return@launch
            }
            if (autoSetupRunner.deployScriptsAndServer(cfg).isFailure) {
                notify("Auto Setup stopped at Step 2 (Scripts & Server)")
                return@launch
            }
            val tokenRes = autoSetupRunner.startServerAndReadToken(cfg)
            if (tokenRes.isFailure) {
                notify("Auto Setup stopped at Step 3 (Start Server)")
                return@launch
            }
            saveLocalApiConfig("http://127.0.0.1:7788", tokenRes.getOrThrow())
            val osRes = autoSetupRunner.downloadOsAndCreateDisk(cfg, entry, diskGb, vmName)
            if (osRes.isFailure) {
                notify("Auto Setup stopped at Step 4 (OS ISO & Disk)")
                return@launch
            }
            val (diskPath, isoPath) = osRes.getOrThrow()
            saveOrUpdateProvisionedVm(host, entry, vmName, cpuCores, ramMb, diskPath, isoPath)
            notify("Full Auto Setup complete! '${vmName.ifBlank { entry.name }}' is ready to Start.")
        }
    }

    private fun saveOrUpdateProvisionedVm(
        host: HostProfile,
        entry: OsCatalogEntry,
        vmName: String,
        cpuCores: Int,
        ramMb: Int,
        diskPath: String,
        isoPath: String
    ) {
        val cleanName = vmName.trim().ifBlank { entry.name }
        val existingVms = (vmsState.value as? UiState.Success)?.data ?: emptyList()
        val match = existingVms.firstOrNull { it.hostId == host.id && it.name.equals(cleanName, ignoreCase = true) }
        val vm = VmConfig(
            id = match?.id.orEmpty(),
            hostId = host.id,
            name = cleanName,
            osPreset = entry.name,
            architecture = entry.architecture,
            cpuCores = cpuCores.toLong().coerceIn(1L, 16L),
            ramMb = ramMb.toLong().coerceIn(256L, 16384L),
            diskPath = diskPath,
            diskFormat = DiskFormat.QCOW2.name,
            isoPath = isoPath,
            bootOrder = if (isoPath.isBlank()) "c" else "dc",
            firmware = entry.firmware,
            networkMode = match?.networkMode ?: "USER",
            portForwards = match?.portForwards ?: "2222:22",
            displayAdapter = if (entry.architecture == "aarch64") "virtio-gpu-pci" else "virtio-vga",
            vncPort = match?.vncPort ?: 5900L,
            qmpPort = match?.qmpPort ?: 4444L,
            headless = false,
            lowMemoryMode = ramMb <= 1024,
            usbTablet = true,
            status = VmStatus.STOPPED.name
        )
        saveVm(vm, existingId = match?.id)
        val loginNote = entry.defaultLogin?.let { " | Login: $it" }.orEmpty()
        addLog(LogCategory.SETUP, LogLevel.INFO, "Auto-configured VM '$cleanName' ($diskPath${if (isoPath.isNotBlank()) " + $isoPath" else ""})$loginNote")
    }

    fun runAutoCustomCommand(host: HostProfile, command: String) {
        val cfg = requireTermuxSsh(host) ?: return
        autoSetupJob?.cancel()
        autoSetupJob = viewModelScope.launch {
            autoSetupRunner.runCustomCommand(cfg, command)
                .onSuccess { notify("Termux command finished (exit 0)") }
                .onFailure { notify("Command failed: ${it.message?.take(140)}") }
        }
    }

    fun runInstallFullXfceDesktop(host: HostProfile) {
        val cfg = requireTermuxSsh(host) ?: return
        autoSetupJob?.cancel()
        autoSetupJob = viewModelScope.launch {
            autoSetupRunner.installFullXfceDesktop(cfg)
                .onSuccess { notify("Full XFCE4 Desktop installed (Chromium, Terminal F4, Text Editor, Audio — NO noVNC)") }
                .onFailure { notify("XFCE setup failed: ${it.message?.take(140)}") }
        }
    }

    fun startRemoteVmAudio(host: HostProfile?) {
        viewModelScope.launch {
            // Try Local API first, fallback to SSH
            val apiRes = localApi.setRemoteAudio(true)
            if (apiRes.isSuccess) {
                audioPlayer.connect(viewModelScope, "127.0.0.1", 4714)
                notify("VM Audio enabled (PulseAudio TCP :4714)")
                return@launch
            }
            val cfg = host?.let { buildSshConfigForHost(it) }
            if (cfg != null) {
                autoSetupRunner.startPulseAudioTcp(cfg)
                    .onSuccess {
                        audioPlayer.connect(viewModelScope, "127.0.0.1", 4714)
                        notify("VM Audio stream started")
                    }
                    .onFailure { notify("Audio start failed: ${it.message}") }
            } else {
                audioPlayer.connect(viewModelScope, "127.0.0.1", 4714)
                notify("Attempting direct PCM audio stream on 127.0.0.1:4714...")
            }
        }
    }

    fun toggleVmAudio(connectIfOff: Boolean, host: String = "127.0.0.1", port: Int = 4714) {
        if (audioState.value.connected || audioState.value.connecting) {
            audioPlayer.disconnect("Audio Muted / Off")
        } else if (connectIfOff) {
            audioPlayer.connect(viewModelScope, host, port)
        }
    }

    fun setBackgroundRunning(enabled: Boolean) {
        _backgroundEnabled.value = enabled
        localPrefs.edit().putBoolean("bg_service_enabled", enabled).apply()
        if (enabled) {
            MoonVmKeepAliveService.start(appContext, "Keeping MoonVM connections active")
            notify("Background Running turned ON")
        } else {
            MoonVmKeepAliveService.stop(appContext)
            notify("Background Running turned OFF")
        }
    }

    // --- In-App Self-Hosted VMs & App-Private Image Storage (No Termux Required) ---
    fun downloadImageToAppStorage(url: String, filename: String? = null) {
        inAppDownloadJob?.cancel()
        inAppDownloadJob = viewModelScope.launch {
            notify("Downloading image to app storage...")
            inAppImageStore.downloadFromHttps(url, filename)
                .onSuccess { img ->
                    addLog(LogCategory.SETUP, LogLevel.INFO, "Saved ${img.name} (${img.sizeBytes} bytes) inside app storage")
                    notify("Saved '${img.name}' inside MoonVM app storage")
                }
                .onFailure { err ->
                    if (err !is kotlinx.coroutines.CancellationException) {
                        addLog(LogCategory.SETUP, LogLevel.ERROR, "App image download failed: ${err.message}")
                        notify("Download failed: ${err.message}")
                    }
                }
        }
    }

    fun importImageUriToAppStorage(uri: Uri) {
        inAppDownloadJob?.cancel()
        inAppDownloadJob = viewModelScope.launch {
            notify("Importing image into app storage...")
            inAppImageStore.importFromUri(uri)
                .onSuccess { img ->
                    addLog(LogCategory.FILES, LogLevel.INFO, "Imported ${img.name} (${img.sizeBytes} bytes) into app storage")
                    notify("Imported '${img.name}' into MoonVM app storage")
                }
                .onFailure { err ->
                    if (err !is kotlinx.coroutines.CancellationException) {
                        notify("Import failed: ${err.message}")
                    }
                }
        }
    }

    fun cancelInAppImageDownload() {
        inAppDownloadJob?.cancel()
        inAppImageStore.cancelDownload()
        notify("Download cancelled")
    }

    fun deleteInAppImage(name: String) {
        val ok = inAppImageStore.deleteImage(name)
        if (ok) {
            // Detach from any In-App VM referencing the deleted image
            inAppVmStore.vms.value.filter { it.attachedImagePath?.endsWith("/$name") == true }.forEach { vm ->
                inAppVmStore.attachImage(vm.id, null)
            }
            notify("Deleted '$name' from app storage")
        } else {
            notify("Could not delete '$name'")
        }
    }

    fun attachImageToInAppVm(vmId: String, imagePath: String?) {
        inAppVmStore.attachImage(vmId, imagePath)
        notify(if (imagePath.isNullOrBlank()) "Detached image from VM" else "Attached '${imagePath.substringAfterLast('/')}'")
    }

    fun createInAppVm(
        name: String,
        osPreset: String,
        arch: String,
        cpuCores: Int,
        ramMb: Int,
        diskGb: Int,
        audio: Boolean,
        attachedImagePath: String? = null
    ): InAppVm {
        val vm = inAppVmStore.createVm(
            name = name,
            osPreset = osPreset,
            architecture = arch,
            cpuCores = cpuCores,
            ramMb = ramMb,
            diskGb = diskGb,
            audioEnabled = audio,
            defaultUser = "user",
            attachedImagePath = attachedImagePath
        )
        addLog(LogCategory.QEMU, LogLevel.INFO, "Created self-hosted In-App VM '${vm.name}' (stored inside app)")
        notify("Created VM '${vm.name}' inside app storage")
        return vm
    }

    fun setInAppVmStatus(vmId: String, running: Boolean) {
        inAppVmStore.setStatus(vmId, if (running) "RUNNING" else "STOPPED")
        notify(if (running) "VM started" else "VM stopped")
    }

    fun deleteInAppVm(vmId: String) {
        inAppVmStore.deleteVm(vmId)
        accountManager.deleteAccountsForVm(vmId)
        notify("VM and its users deleted")
    }

    fun createInAppSnapshot(vmId: String, snapName: String) {
        inAppVmStore.createSnapshot(vmId, snapName)
            .onSuccess { notify("Snapshot '${it.name}' saved inside app storage") }
            .onFailure { notify("Snapshot failed: ${it.message}") }
    }

    // --- Per-VM Accounts (root / administrator / user strictly isolated per VM) ---
    fun createLocalAccount(
        username: String,
        email: String,
        password: String,
        role: MoonVmAccountRole,
        targetVmId: String
    ): Result<LocalAccount> {
        val res = accountManager.createAccount(username, email, password, role, vmId = targetVmId)
        res.onSuccess { acc ->
            if (inAppVmStore.vms.value.any { it.id == targetVmId }) {
                runCatching { inAppVmStore.provisionUser(targetVmId, acc.username, acc.role) }
            }
            addLog(LogCategory.SYSTEM, LogLevel.INFO, "Created VM user '${acc.username}' (${acc.role.cliName}) for VM=$targetVmId")
            notify("Created ${acc.role.label} '${acc.username}' for this VM")
        }
        return res
    }

    fun provisionAccountToInAppVm(vmId: String, account: LocalAccount) {
        runCatching { inAppVmStore.provisionUser(vmId, account.username, account.role) }
            .onSuccess { notify("Added '${account.username}' (${account.role.cliName}) to VM") }
            .onFailure { notify("Failed to add VM user: ${it.message}") }
    }

    fun selectLocalAccount(id: String) {
        accountManager.setActiveAccount(id)
    }

    fun deleteLocalAccount(id: String) {
        val target = accountManager.accounts.value.firstOrNull { it.id == id }
        accountManager.deleteAccount(id)
        if (target != null && inAppVmStore.vms.value.any { it.id == target.vmId }) {
            runCatching { inAppVmStore.removeUser(target.vmId, target.username, target.role) }
        }
        notify("Deleted VM user")
    }

    // --- Direct Mirror Browser & Arbitrary Path Upload/Download ---
    suspend fun browseMirrorDirectory(url: String): Result<Pair<String, List<MirrorEntry>>> =
        localApi.listMirrorDirectory(url)

    suspend fun listApiPathFiles(dirPath: String): Result<Pair<String, List<RemoteApiFile>>> =
        localApi.listApiFiles(dirPath)

    fun uploadUriToApiPath(uri: Uri, targetDir: String, filename: String, onDone: () -> Unit = {}) {
        val cleanDir = targetDir.trim().ifBlank { "~/MoonVM/Shared" }.trimEnd('/')
        val destPath = "$cleanDir/$filename"
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Cannot read selected file")
                val res = localApi.uploadBytesToApi(destPath, bytes)
                withContext(Dispatchers.Main) {
                    res.onSuccess { sz ->
                        addLog(LogCategory.FILES, LogLevel.INFO, "Uploaded $filename ($sz bytes) -> $destPath")
                        notify("Uploaded $filename to $destPath")
                        onDone()
                    }.onFailure { err ->
                        notify("Upload failed: ${err.message}")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { notify("Upload failed: ${e.message}") }
            }
        }
    }

    fun uploadUriToInAppVm(vmId: String?, uri: Uri, targetSubPath: String, filename: String, onDone: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val dir = inAppVmStore.resolveSafePath(vmId, targetSubPath)
                dir.mkdirs()
                val dest = File(dir, filename)
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Cannot read selected file")
                var total = 0L
                input.use { src ->
                    dest.outputStream().use { dst ->
                        total = src.copyTo(dst)
                    }
                }
                withContext(Dispatchers.Main) {
                    notify("Saved $filename ($total bytes) into In-App VM storage")
                    onDone()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { notify("In-App upload failed: ${e.message}") }
            }
        }
    }

    fun downloadApiFileToUri(filePath: String, destUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val out = appContext.contentResolver.openOutputStream(destUri)
                    ?: throw IllegalStateException("Cannot open destination URI")
                val res = localApi.downloadFileFromApi(filePath, out)
                withContext(Dispatchers.Main) {
                    res.onSuccess { bytes -> notify("Downloaded ($bytes bytes)") }
                        .onFailure { err -> notify("Download failed: ${err.message}") }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { notify("Download failed: ${e.message}") }
            }
        }
    }

    fun downloadInAppFileToUri(file: File, destUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val out = appContext.contentResolver.openOutputStream(destUri)
                    ?: throw IllegalStateException("Cannot open destination URI")
                var total = 0L
                file.inputStream().use { src ->
                    out.use { dst -> total = src.copyTo(dst) }
                }
                withContext(Dispatchers.Main) { notify("Exported ${file.name} ($total bytes)") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { notify("Export failed: ${e.message}") }
            }
        }
    }

    /** Stops all MoonVM VMs, Termux server/QEMU/PulseAudio, background service, and triggers app exit. */
    fun killAllAndPrepareExit(host: HostProfile?, onReadyToExit: () -> Unit) {
        viewModelScope.launch {
            runCatching { selfHostedWebServer.stopAll() }
            runCatching { inAppVmStore.stopAll() }
            runCatching { audioPlayer.disconnect("Stopped") }
            runCatching { rfbClient.disconnect() }
            runCatching { sshManager.closeAll() }
            runCatching { MoonVmKeepAliveService.stop(appContext) }
            _backgroundEnabled.value = false
            localPrefs.edit().putBoolean("bg_service_enabled", false).apply()

            runCatching { localApi.killAllRemote() }
            val cfg = host?.let { buildSshConfigForHost(it) }
            if (cfg != null) {
                runCatching { autoSetupRunner.killAllRemote(cfg) }
            }
            localApi.close()
            onReadyToExit()
        }
    }

    fun isVmDeployRootEnabled(vmId: String): Boolean {
        val key = vmId.ifBlank { "host" }
        return _vmDeployRootMap.value[key] ?: localPrefs.getBoolean("deploy_root_vm_$key", true)
    }

    fun setVmDeployRoot(vmId: String, enabled: Boolean) {
        val key = vmId.ifBlank { "host" }
        localPrefs.edit().putBoolean("deploy_root_vm_$key", enabled).apply()
        _vmDeployRootMap.value = _vmDeployRootMap.value + (key to enabled)
    }

    fun deploySelfHostStatic(
        repoUrl: String,
        branch: String,
        port: Int,
        targetVmId: String,
        targetVmName: String
    ) {
        selfHostedWebServer.deployGitHubStatic(repoUrl, branch, port, targetVmId, targetVmName)
            .onSuccess { notify("In-App Deploy started: ${it.name} (:${it.port})") }
            .onFailure { notify("In-App Deploy failed: ${it.message}") }
    }

    fun startSelfHostSite(id: String) {
        selfHostedWebServer.startSite(id)
    }

    fun stopSelfHostSite(id: String) {
        selfHostedWebServer.stopSite(id)
        notify("Stopped in-app site")
    }

    fun deleteSelfHostSite(id: String) {
        selfHostedWebServer.deleteSite(id)
        notify("Deleted in-app site")
    }

    fun getDeviceLanIp(): String = selfHostedWebServer.getDeviceLanIp()

    fun refreshDeploys() {
        viewModelScope.launch {
            localApi.listDeploys()
                .onSuccess { (list, env) ->
                    _deploys.value = list
                    _deployEnv.value = env
                }
        }
    }

    fun autoProvisionDeployEnvOverSsh(
        installDebianRootfs: Boolean = true,
        installQemuTools: Boolean = false,
        onDone: (Result<Unit>) -> Unit = {}
    ) {
        val hosts = (hostsState.value as? UiState.Success)?.data ?: emptyList()
        val host = hosts.firstOrNull { it.id == _selectedHostId.value } ?: hosts.firstOrNull()
        val cfg = host?.let { buildSshConfigForHost(it) }
        if (host == null || cfg == null) {
            val err = IllegalStateException("Connect a Termux SSH host first.")
            notify(err.message ?: "SSH host required")
            onDone(Result.failure(err))
            return
        }
        viewModelScope.launch {
            _deployBusy.value = true
            addLog(LogCategory.SETUP, LogLevel.INFO, "Auto-provisioning real root Deploy env over SSH (${host.address}:${host.sshPort})...")
            val provRes = autoSetupRunner.provisionDeployRootEnv(cfg, installDebianRootfs, installQemuTools)
            if (provRes.isSuccess) {
                if (autoSetupRunner.deployScriptsAndServer(cfg).isSuccess) {
                    val token = autoSetupRunner.restartServerAndReadToken(cfg).getOrNull()
                    if (!token.isNullOrBlank()) {
                        saveLocalApiConfig("http://127.0.0.1:7788", token)
                    }
                }
                runCatching { localApi.pingHealth() }
                runCatching { localApi.fetchSystem() }
                refreshDeploys()
                notify("Termux root environment ready (server v$REQUIRED_SERVER_VERSION)!")
            } else {
                notify("Provisioning failed: ${provRes.exceptionOrNull()?.message?.take(120)}")
            }
            _deployBusy.value = false
            onDone(provRes)
        }
    }

    /**
     * Checks whether the Termux automation server is running the required version (2.2.0+).
     * If offline or stale and an SSH host is configured, automatically uploads the latest
     * scripts/server, force-restarts it via --restart, syncs the Bearer token, and refreshes health.
     */
    private suspend fun ensureLatestServerOverSsh(): Boolean {
        if (localServerStatus.value.authorized) {
            runCatching { localApi.pingHealth() }
            if (localServerStatus.value.serverVersion == REQUIRED_SERVER_VERSION) return true
        }
        val hosts = (hostsState.value as? UiState.Success)?.data ?: emptyList()
        val host = hosts.firstOrNull { it.id == _selectedHostId.value } ?: hosts.firstOrNull()
        val cfg = host?.let { buildSshConfigForHost(it) } ?: return localServerStatus.value.authorized
        val wasOutdated = localServerStatus.value.authorized &&
            localServerStatus.value.serverVersion != REQUIRED_SERVER_VERSION
        if (wasOutdated) {
            notify("Upgrading Termux server v${localServerStatus.value.serverVersion} → v$REQUIRED_SERVER_VERSION...")
            addLog(
                LogCategory.SETUP,
                LogLevel.INFO,
                "Auto-upgrading stale Termux server (v${localServerStatus.value.serverVersion} → v$REQUIRED_SERVER_VERSION) over SSH..."
            )
        } else {
            notify("Connecting Termux SSH & launching automation server v$REQUIRED_SERVER_VERSION...")
        }
        val deployed = autoSetupRunner.deployScriptsAndServer(cfg)
        if (deployed.isFailure) {
            addLog(LogCategory.SETUP, LogLevel.ERROR, "Server upload failed: ${deployed.exceptionOrNull()?.message}")
            return localServerStatus.value.authorized
        }
        val token = autoSetupRunner.restartServerAndReadToken(cfg).getOrNull()
        if (!token.isNullOrBlank()) {
            localApi.baseUrl = "http://127.0.0.1:7788"
            localApi.apiToken = token
            localPrefs.edit()
                .putString("local_api_url", localApi.baseUrl)
                .putString("local_api_token", token)
                .apply()
            runCatching { localApi.pingHealth() }
            runCatching { localApi.fetchSystem() }
            return true
        }
        return localServerStatus.value.authorized
    }

    fun upgradeTermuxServerOverSsh() {
        viewModelScope.launch {
            _deployBusy.value = true
            val ok = ensureLatestServerOverSsh()
            _deployBusy.value = false
            if (ok && localServerStatus.value.serverVersion == REQUIRED_SERVER_VERSION) {
                refreshDeploys()
                notify("Termux server upgraded to v$REQUIRED_SERVER_VERSION!")
            } else {
                notify("Could not upgrade Termux server — verify SSH host is connected.")
            }
        }
    }

    fun launchTermuxBootstrapDirect() {
        val res = TermuxBridge.dispatchTermuxCommand(appContext, TermuxBridge.ONE_LINE_BOOTSTRAP_CMD)
        res.onSuccess { msg ->
            addLog(LogCategory.SETUP, LogLevel.INFO, "Sent bootstrap command directly to Termux: $msg")
            notify(msg)
        }.onFailure { err ->
            val msg = err.message ?: "Failed to launch Termux command"
            addLog(LogCategory.SETUP, LogLevel.WARN, msg)
            notify(msg)
        }
    }

    fun hasActiveSshHost(): Boolean {
        val hosts = (hostsState.value as? UiState.Success)?.data ?: emptyList()
        val target = hosts.firstOrNull { it.id == _selectedHostId.value } ?: hosts.firstOrNull()
        return target != null && buildSshConfigForHost(target) != null
    }

    fun activeSshSummary(): String {
        val hosts = (hostsState.value as? UiState.Success)?.data ?: emptyList()
        val target = hosts.firstOrNull { it.id == _selectedHostId.value } ?: hosts.firstOrNull() ?: return "No SSH host configured"
        return "${target.username}@${target.address}:${target.sshPort}"
    }

    fun startDeploy(
        repoUrl: String,
        branch: String,
        type: String,
        port: Int,
        tunnelMode: String,
        cloudflareToken: String,
        runAsRoot: Boolean,
        commandBlocks: List<com.example.moonvm.localapi.DeployCommandBlock>,
        runtimeMode: String = "AUTO_DETECT",
        customUpScript: String = "",
        name: String = "",
        targetVmId: String = "host",
        targetVmName: String = "Host",
        onStarted: (DeployRecord) -> Unit = {}
    ) {
        viewModelScope.launch {
            _deployBusy.value = true
            setVmDeployRoot(targetVmId, runAsRoot)
            // Auto-deploy or auto-upgrade stale Termux automation server over SSH before deploying
            ensureLatestServerOverSsh()
            val res = localApi.startDeploy(
                repoUrl = repoUrl,
                branch = branch,
                type = type,
                port = port,
                tunnelMode = tunnelMode,
                cloudflareToken = cloudflareToken,
                runAsRoot = runAsRoot,
                commandBlocks = commandBlocks,
                runtimeMode = runtimeMode,
                customUpScript = customUpScript,
                name = name,
                targetVmId = targetVmId,
                targetVmName = targetVmName
            )
            _deployBusy.value = false
            res.onSuccess { dep ->
                _deploys.value = listOf(dep) + _deploys.value.filterNot { it.id == dep.id }
                addLog(LogCategory.SYSTEM, LogLevel.INFO, "Deploy started: ${dep.name} [$runtimeMode] root=$runAsRoot")
                notify("Deploying ${dep.name}...")
                onStarted(dep)
                refreshDeploys()
            }.onFailure { err ->
                addLog(LogCategory.SYSTEM, LogLevel.ERROR, "Deploy failed: ${err.message}")
                notify("Deploy failed: ${err.message}")
            }
        }
    }

    fun restartDeploy(id: String, cloudflareToken: String = "") {
        viewModelScope.launch {
            _deployBusy.value = true
            ensureLatestServerOverSsh()
            _deployBusy.value = false
            localApi.restartDeploy(id, cloudflareToken)
                .onSuccess { dep ->
                    _deploys.value = _deploys.value.map { if (it.id == dep.id) dep else it }
                    notify("Restarting ${dep.name}...")
                    refreshDeploys()
                }
                .onFailure { notify("Restart failed: ${it.message}") }
        }
    }

    fun rebuildDeploy(id: String, cloudflareToken: String = "") {
        viewModelScope.launch {
            _deployBusy.value = true
            ensureLatestServerOverSsh()
            _deployBusy.value = false
            localApi.rebuildDeploy(id, cloudflareToken)
                .onSuccess { dep ->
                    _deploys.value = _deploys.value.map { if (it.id == dep.id) dep else it }
                    notify("Rebuilding ${dep.name}...")
                    refreshDeploys()
                }
                .onFailure { notify("Rebuild failed: ${it.message}") }
        }
    }

    fun saveDeployBlocks(
        id: String,
        commandBlocks: List<com.example.moonvm.localapi.DeployCommandBlock>,
        customUpScript: String,
        onDone: (Result<DeployRecord>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = localApi.saveDeployBlocks(id, commandBlocks, customUpScript)
            res.onSuccess { dep ->
                _deploys.value = _deploys.value.map { if (it.id == dep.id) dep else it }
                notify("Saved command blocks")
            }.onFailure { notify("Save failed: ${it.message}") }
            onDone(res)
        }
    }

    suspend fun listDeployFiles(id: String, subPath: String = "") = localApi.listDeployFiles(id, subPath)
    suspend fun readDeployFile(id: String, relPath: String) = localApi.readDeployFile(id, relPath)
    suspend fun writeDeployFile(id: String, relPath: String, content: String) = localApi.writeDeployFile(id, relPath, content)
    suspend fun mkdirDeploy(id: String, relPath: String) = localApi.mkdirDeploy(id, relPath)
    suspend fun deleteDeployFile(id: String, relPath: String) = localApi.deleteDeployFile(id, relPath)
    suspend fun getDeployEnv(id: String) = localApi.getDeployEnv(id)
    suspend fun saveDeployEnv(id: String, entries: List<com.example.moonvm.localapi.DeployEnvVar>) = localApi.saveDeployEnv(id, entries)
    suspend fun getDeployGit(id: String) = localApi.getDeployGit(id)
    suspend fun runDeployGitAction(id: String, action: String, branch: String = "") = localApi.runDeployGitAction(id, action, branch)
    suspend fun getDeployPorts(id: String) = localApi.getDeployPorts(id)

    fun setDeployRoot(id: String, runAsRoot: Boolean) {
        viewModelScope.launch {
            localApi.setDeployRoot(id, runAsRoot)
                .onSuccess { dep ->
                    _deploys.value = _deploys.value.map { if (it.id == dep.id) dep else it }
                    setVmDeployRoot(dep.targetVmId, runAsRoot)
                    notify("Root on ${dep.targetVmName}: ${if (runAsRoot) "ON" else "OFF"}")
                }
                .onFailure { notify("Failed to update root: ${it.message}") }
        }
    }

    fun execDeployCommand(
        id: String,
        command: String,
        runAsRoot: Boolean,
        terminalName: String,
        cwd: String = "",
        onResult: (Result<DeployExecResult>) -> Unit
    ) {
        viewModelScope.launch {
            val res = localApi.execDeployCommand(id, command, runAsRoot, terminalName, cwd)
            onResult(res)
            refreshDeploys()
        }
    }

    fun stopDeploy(id: String) {
        viewModelScope.launch {
            localApi.stopDeploy(id)
                .onSuccess { dep ->
                    _deploys.value = _deploys.value.map { if (it.id == dep.id) dep else it }
                    notify("Stopped ${dep.name}")
                }
                .onFailure { notify("Stop failed: ${it.message}") }
        }
    }

    fun deleteDeploy(id: String) {
        viewModelScope.launch {
            localApi.deleteDeploy(id)
                .onSuccess {
                    _deploys.value = _deploys.value.filterNot { it.id == id }
                    notify("Deleted deployment")
                }
                .onFailure { notify("Delete failed: ${it.message}") }
        }
    }

    override fun onCleared() {
        autoSetupJob?.cancel()
        selfHostedWebServer.stopAll()
        audioPlayer.disconnect()
        localApi.close()
        sshManager.closeAll()
        rfbClient.disconnect()
        super.onCleared()
    }

    companion object {
        const val REQUIRED_SERVER_VERSION = "2.3.0"
    }
}
