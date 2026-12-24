package com.example.moonvm.ssh

import com.example.moonvm.model.AuthMethod
import com.example.moonvm.model.FileEntry
import com.example.moonvm.qemu.QemuSanitizer
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import com.example.moonvm.model.SshSessionMode
import java.util.Properties
import java.util.Vector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class SshConnectionConfig(
    val host: String,
    val port: Int,
    val username: String,
    val authMethod: AuthMethod,
    val password: String? = null,
    val privateKey: String? = null,
    val passphrase: String? = null,
    val timeoutSec: Int = 15
)

enum class SshSessionStatus(val label: String) {
    DISCONNECTED("Disconnected"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    ERROR("Error")
}

data class SshTab(
    val id: String,
    val title: String,
    val host: String,
    val port: Int,
    val username: String,
    val mode: SshSessionMode = SshSessionMode.HOST_SSH,
    val status: SshSessionStatus = SshSessionStatus.DISCONNECTED,
    val latencyMs: Long? = null,
    val output: String = "",
    val errorMessage: String? = null
)

object SshSafety {
    private val dangerousPatterns: List<Pair<Regex, String>> = listOf(
        Regex("""\brm\s+-[a-zA-Z]*r[a-zA-Z]*f?\s+(/|\*|~)""") to "Recursive delete targeting root, wildcard, or home directory.",
        Regex("""\bmkfs(\.\w+)?\b""") to "Formats a block device or filesystem, destroying existing data.",
        Regex("""\bdd\b.*\bof=/dev/""") to "Writes raw data directly to a block device.",
        Regex("""\biptables\s+(-F|--flush|-X)""") to "Flushes firewall rules and may lock out SSH access.",
        Regex("""\bkill\s+-9\s+(-1|1)\b""") to "Force-kills critical system processes.",
        Regex("""\b(shutdown|poweroff|reboot|halt)\b""") to "Powers off or reboots the host machine immediately.",
        Regex("""\bchmod\s+-R\s+777\s+/""") to "Weakens permissions recursively across the filesystem."
    )

    fun detectDangerousCommand(command: String): String? {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return null
        return dangerousPatterns.firstOrNull { (regex, _) -> regex.containsMatchIn(trimmed) }?.second
    }
}

class SshManager(private val knownHostsPath: String? = null) {

    private val activeShells = ConcurrentHashMap<String, LiveShell>()
    private val _tabs = MutableStateFlow<List<SshTab>>(emptyList())
    val tabs: StateFlow<List<SshTab>> = _tabs.asStateFlow()

    private class LiveShell(
        val session: Session,
        val channel: ChannelShell,
        val inputStream: OutputStream,
        val readerJob: Job
    )

    private fun buildSession(cfg: SshConnectionConfig): Session {
        val jsch = JSch()
        if (!knownHostsPath.isNullOrBlank()) {
            try { jsch.setKnownHosts(knownHostsPath) } catch (_: Exception) { }
        }
        if (cfg.authMethod == AuthMethod.KEY && !cfg.privateKey.isNullOrBlank()) {
            val keyBytes = cfg.privateKey.toByteArray(StandardCharsets.UTF_8)
            val passBytes = cfg.passphrase?.takeIf { it.isNotEmpty() }?.toByteArray(StandardCharsets.UTF_8)
            jsch.addIdentity("moonvm-key", keyBytes, null, passBytes)
        }
        val session = jsch.getSession(cfg.username, cfg.host, cfg.port.coerceIn(1, 65535))
        if (cfg.authMethod == AuthMethod.PASSWORD && !cfg.password.isNullOrEmpty()) {
            session.setPassword(cfg.password)
        }
        val props = Properties()
        // Allow interactive self-hosted Termux/LAN setups without failing on first connect
        props["StrictHostKeyChecking"] = "no"
        props["PreferredAuthentications"] = if (cfg.authMethod == AuthMethod.KEY) {
            "publickey,keyboard-interactive,password"
        } else {
            "password,keyboard-interactive,publickey"
        }
        session.setConfig(props)
        session.timeout = cfg.timeoutSec.coerceIn(3, 120) * 1000
        return session
    }

    fun openShellTab(
        scope: CoroutineScope,
        tabId: String,
        title: String,
        cfg: SshConnectionConfig,
        mode: SshSessionMode = SshSessionMode.HOST_SSH,
        cols: Int = 80,
        rows: Int = 28,
        onLog: (String) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        closeShellTab(tabId, removeTab = false)
        val initialTab = SshTab(
            id = tabId,
            title = title,
            host = cfg.host,
            port = cfg.port,
            username = cfg.username,
            mode = mode,
            status = SshSessionStatus.CONNECTING,
            output = "[${mode.label}] Connecting to ${cfg.username}@${cfg.host}:${cfg.port}...\n" +
                "[Notice] Host key auto-accept is active for self-hosted LAN/Termux setups. Verify host identity on untrusted networks.\n"
        )
        upsertTab(initialTab)

        scope.launch(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            try {
                val session = buildSession(cfg)
                session.connect(cfg.timeoutSec.coerceIn(3, 120) * 1000)
                val latency = System.currentTimeMillis() - startedAt

                val channel = session.openChannel("shell") as ChannelShell
                channel.setPty(true)
                channel.setPtyType("xterm-256color")
                channel.setPtySize(cols, rows, 0, 0)
                val stdin = channel.outputStream
                val stdout = channel.inputStream
                channel.connect(8000)

                onLog("SSH session '$title' connected (${latency}ms)")
                updateTab(tabId) {
                    it.copy(
                        status = SshSessionStatus.CONNECTED,
                        latencyMs = latency,
                        errorMessage = null,
                        output = it.output + "Connected (${latency}ms).\n"
                    )
                }

                val readerJob = launch(Dispatchers.IO) {
                    val buf = ByteArray(4096)
                    try {
                        while (isActive && !channel.isClosed) {
                            val read = stdout.read(buf)
                            if (read <= 0) break
                            val chunk = stripControlOsc(String(buf, 0, read, StandardCharsets.UTF_8))
                            updateTab(tabId) { cur ->
                                val combined = (cur.output + chunk)
                                val trimmed = if (combined.length > MAX_SCROLLBACK) {
                                    combined.takeLast(MAX_SCROLLBACK)
                                } else combined
                                cur.copy(output = trimmed)
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        onLog("SSH '$title' stream closed: ${e.message}")
                    } finally {
                        updateTab(tabId) { cur ->
                            if (cur.status == SshSessionStatus.CONNECTED) {
                                cur.copy(status = SshSessionStatus.DISCONNECTED, output = cur.output + "\n[Session closed]\n")
                            } else cur
                        }
                    }
                }

                activeShells[tabId] = LiveShell(session, channel, stdin, readerJob)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "SSH connection failed"
                onLog("SSH '$title' failed: $msg")
                onError(msg)
                updateTab(tabId) {
                    it.copy(
                        status = SshSessionStatus.ERROR,
                        errorMessage = msg,
                        output = it.output + "\n[Connection failed: $msg]\n"
                    )
                }
            }
        }
    }

    fun sendInput(scope: CoroutineScope, tabId: String, data: String) {
        val shell = activeShells[tabId] ?: return
        scope.launch(Dispatchers.IO) {
            try {
                shell.inputStream.write(data.toByteArray(StandardCharsets.UTF_8))
                shell.inputStream.flush()
            } catch (_: Exception) { }
        }
    }

    fun resizePty(tabId: String, cols: Int, rows: Int) {
        val shell = activeShells[tabId] ?: return
        try {
            shell.channel.setPtySize(cols.coerceIn(20, 240), rows.coerceIn(10, 120), 0, 0)
        } catch (_: Exception) { }
    }

    fun renameTab(tabId: String, newTitle: String) {
        updateTab(tabId) { it.copy(title = newTitle.trim().ifEmpty { it.title }.take(40)) }
    }

    fun clearTabOutput(tabId: String) {
        updateTab(tabId) { it.copy(output = "") }
    }

    fun disconnectTab(tabId: String) {
        closeShellTab(tabId, removeTab = false)
        updateTab(tabId) { it.copy(status = SshSessionStatus.DISCONNECTED) }
    }

    fun closeShellTab(tabId: String, removeTab: Boolean = true) {
        activeShells.remove(tabId)?.let { live ->
            live.readerJob.cancel()
            try { live.channel.disconnect() } catch (_: Exception) { }
            try { live.session.disconnect() } catch (_: Exception) { }
        }
        if (removeTab) {
            _tabs.value = _tabs.value.filterNot { it.id == tabId }
        }
    }

    fun closeAll() {
        val ids = activeShells.keys.toList()
        ids.forEach { closeShellTab(it, removeTab = false) }
    }

    suspend fun execCommand(cfg: SshConnectionConfig, command: String): Result<String> =
        withContext(Dispatchers.IO) {
            var session: Session? = null
            var channel: ChannelExec? = null
            try {
                session = buildSession(cfg)
                session.connect(cfg.timeoutSec.coerceIn(3, 60) * 1000)
                channel = session.openChannel("exec") as ChannelExec
                channel.setCommand(command)
                val out = ByteArrayOutputStream()
                val err = ByteArrayOutputStream()
                channel.outputStream = out
                channel.setErrStream(err)
                channel.connect(8000)
                while (!channel.isClosed) {
                    Thread.sleep(40)
                }
                val stdoutStr = out.toString(StandardCharsets.UTF_8.name()).trim()
                val stderrStr = err.toString(StandardCharsets.UTF_8.name()).trim()
                val combined = listOf(stdoutStr, stderrStr).filter { it.isNotBlank() }.joinToString("\n")
                if (channel.exitStatus != 0) {
                    Result.failure(IllegalStateException(combined.ifBlank { "Exit code ${channel.exitStatus}" }))
                } else {
                    Result.success(stdoutStr.ifBlank { stderrStr })
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                try { channel?.disconnect() } catch (_: Exception) { }
                try { session?.disconnect() } catch (_: Exception) { }
            }
        }

    /**
     * Executes a command over SSH while streaming combined stdout and stderr lines in real time.
     * Returns exit output on exit code 0, or Result.failure with last stderr/stdout lines otherwise.
     */
    suspend fun execCommandStreaming(
        cfg: SshConnectionConfig,
        command: String,
        onLine: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        var session: Session? = null
        var channel: ChannelExec? = null
        val tail = ArrayDeque<String>()
        fun pushLine(line: String) {
            val clean = stripControlOsc(line).trimEnd()
            if (clean.isEmpty()) return
            synchronized(tail) {
                tail.addLast(clean)
                while (tail.size > 60) tail.removeFirst()
            }
            onLine(clean)
        }
        try {
            session = buildSession(cfg)
            session.connect(cfg.timeoutSec.coerceIn(3, 60) * 1000)
            channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(command)
            val stdout = channel.inputStream
            val stderr = channel.errStream
            channel.connect(10000)

            val outBuf = StringBuilder()
            val errBuf = StringBuilder()
            val tmp = ByteArray(2048)

            fun drain(stream: InputStream, buf: StringBuilder) {
                while (stream.available() > 0) {
                    val n = stream.read(tmp, 0, minOf(tmp.size, stream.available()))
                    if (n <= 0) break
                    buf.append(String(tmp, 0, n, StandardCharsets.UTF_8))
                    while (true) {
                        val nl = buf.indexOf("\n")
                        val cr = buf.indexOf("\r")
                        val idx = listOf(nl, cr).filter { it >= 0 }.minOrNull() ?: break
                        pushLine(buf.substring(0, idx))
                        buf.delete(0, idx + 1)
                    }
                }
            }

            while (!channel.isClosed) {
                drain(stdout, outBuf)
                drain(stderr, errBuf)
                Thread.sleep(60)
            }
            // Final drain after channel close
            drain(stdout, outBuf)
            drain(stderr, errBuf)
            if (outBuf.isNotEmpty()) pushLine(outBuf.toString())
            if (errBuf.isNotEmpty()) pushLine(errBuf.toString())

            val summary = synchronized(tail) { tail.joinToString("\n") }
            val exitCode = channel.exitStatus
            if (exitCode != 0) {
                Result.failure(IllegalStateException(summary.takeLast(600).ifBlank { "Exit code $exitCode" }))
            } else {
                Result.success(summary)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try { channel?.disconnect() } catch (_: Exception) { }
            try { session?.disconnect() } catch (_: Exception) { }
        }
    }

    /**
     * Uploads raw bytes directly to a remote path over SFTP (expanding a leading `~/` via sftp.home).
     */
    suspend fun sftpUploadBytes(
        cfg: SshConnectionConfig,
        remotePath: String,
        bytes: ByteArray
    ): Result<String> = withSftp(cfg) { sftp ->
        val safePath = QemuSanitizer.safePath(remotePath)
        val resolved = if (safePath.startsWith("~/")) {
            sftp.home.trimEnd('/') + "/" + safePath.removePrefix("~/")
        } else safePath
        // Ensure parent directories exist
        val parent = resolved.substringBeforeLast('/', "")
        if (parent.isNotEmpty()) {
            var current = if (parent.startsWith("/")) "" else "."
            parent.split('/').filter { it.isNotEmpty() }.forEach { part ->
                current = if (current == "" || current == ".") (if (parent.startsWith("/")) "/$part" else part) else "$current/$part"
                try { sftp.stat(current) } catch (_: Exception) {
                    try { sftp.mkdir(current) } catch (_: Exception) { }
                }
            }
        }
        sftp.put(resolved).use { it.write(bytes) }
        resolved
    }

    // --- Real SFTP Operations ---
    private suspend fun <T> withSftp(cfg: SshConnectionConfig, block: (ChannelSftp) -> T): Result<T> =
        withContext(Dispatchers.IO) {
            var session: Session? = null
            var sftp: ChannelSftp? = null
            try {
                session = buildSession(cfg)
                session.connect(cfg.timeoutSec.coerceIn(3, 60) * 1000)
                sftp = session.openChannel("sftp") as ChannelSftp
                sftp.connect(8000)
                Result.success(block(sftp))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SftpException) {
                Result.failure(IllegalStateException("SFTP error (${e.id}): ${e.message}"))
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                try { sftp?.disconnect() } catch (_: Exception) { }
                try { session?.disconnect() } catch (_: Exception) { }
            }
        }

    suspend fun sftpList(cfg: SshConnectionConfig, remoteDir: String): Result<Pair<String, List<FileEntry>>> =
        withSftp(cfg) { sftp ->
            val target = if (remoteDir.isBlank()) sftp.home else QemuSanitizer.safePath(remoteDir)
            @Suppress("UNCHECKED_CAST")
            val entries = sftp.ls(target) as Vector<ChannelSftp.LsEntry>
            val list = entries
                .filter { it.filename != "." && it.filename != ".." }
                .map { entry ->
                    val attrs = entry.attrs
                    val sep = if (target.endsWith("/")) "" else "/"
                    FileEntry(
                        name = entry.filename,
                        path = "$target$sep${entry.filename}",
                        isDirectory = attrs.isDir,
                        sizeBytes = attrs.size,
                        modifiedMs = attrs.mTime.toLong() * 1000L,
                        permissions = attrs.permissionsString ?: "",
                        isGuest = true
                    )
                }
                .sortedWith(compareByDescending<FileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            target to list
        }

    suspend fun sftpMkdir(cfg: SshConnectionConfig, dirPath: String): Result<Unit> =
        withSftp(cfg) { sftp -> sftp.mkdir(QemuSanitizer.safePath(dirPath)) }

    suspend fun sftpDelete(cfg: SshConnectionConfig, path: String, isDir: Boolean): Result<Unit> =
        withSftp(cfg) { sftp ->
            val safe = QemuSanitizer.safePath(path)
            if (isDir) sftp.rmdir(safe) else sftp.rm(safe)
        }

    suspend fun sftpRename(cfg: SshConnectionConfig, oldPath: String, newPath: String): Result<Unit> =
        withSftp(cfg) { sftp ->
            sftp.rename(QemuSanitizer.safePath(oldPath), QemuSanitizer.safePath(newPath))
        }

    suspend fun sftpUpload(
        cfg: SshConnectionConfig,
        remotePath: String,
        inputStream: InputStream,
        cancelFlag: AtomicBoolean,
        onProgress: (Long, Long) -> Unit
    ): Result<Long> = withSftp(cfg) { sftp ->
        val safeRemote = QemuSanitizer.safePath(remotePath)
        val out = sftp.put(safeRemote)
        var transferred = 0L
        val startMs = System.currentTimeMillis()
        val buf = ByteArray(32 * 1024)
        out.use { stream ->
            inputStream.use { inp ->
                while (true) {
                    if (cancelFlag.get()) throw CancellationException("Transfer cancelled")
                    val n = inp.read(buf)
                    if (n < 0) break
                    stream.write(buf, 0, n)
                    transferred += n
                    val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
                    onProgress(transferred, (transferred / elapsedSec).toLong())
                }
            }
        }
        transferred
    }

    suspend fun sftpDownload(
        cfg: SshConnectionConfig,
        remotePath: String,
        outputStream: OutputStream,
        cancelFlag: AtomicBoolean,
        onProgress: (Long, Long, Long) -> Unit
    ): Result<Long> = withSftp(cfg) { sftp ->
        val safeRemote = QemuSanitizer.safePath(remotePath)
        val total = try { sftp.stat(safeRemote).size } catch (_: Exception) { 0L }
        val inp = sftp.get(safeRemote)
        var transferred = 0L
        val startMs = System.currentTimeMillis()
        val buf = ByteArray(32 * 1024)
        inp.use { stream ->
            outputStream.use { out ->
                while (true) {
                    if (cancelFlag.get()) throw CancellationException("Transfer cancelled")
                    val n = stream.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    transferred += n
                    val elapsedSec = ((System.currentTimeMillis() - startMs).coerceAtLeast(1L)) / 1000.0
                    onProgress(transferred, total, (transferred / elapsedSec).toLong())
                }
            }
        }
        transferred
    }

    @Synchronized
    private fun upsertTab(tab: SshTab) {
        val cur = _tabs.value.toMutableList()
        val idx = cur.indexOfFirst { it.id == tab.id }
        if (idx >= 0) cur[idx] = tab else cur.add(tab)
        _tabs.value = cur
    }

    @Synchronized
    private fun updateTab(tabId: String, transform: (SshTab) -> SshTab) {
        _tabs.value = _tabs.value.map { if (it.id == tabId) transform(it) else it }
    }

    // Strip basic ANSI CSI/OSC sequences so plain/colored display stays crisp
    private fun stripControlOsc(raw: String): String {
        val withoutOsc = raw.replace(Regex("\u001B\\][^\u0007\u001B]*(\u0007|\u001B\\\\)"), "")
        return withoutOsc.replace("\r\n", "\n").replace('\r', '\n')
    }

    companion object {
        private const val MAX_SCROLLBACK = 64_000
    }
}
