package com.example.moonvm.localvm

import android.content.Context
import com.example.moonvm.auth.MoonVmAccountRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class InAppVm(
    val id: String,
    val name: String,
    val osPreset: String,
    val architecture: String,
    val cpuCores: Int,
    val ramMb: Int,
    val diskGb: Int,
    val audioEnabled: Boolean,
    val status: String, // STOPPED, RUNNING
    val defaultUser: String,
    val createdAtMs: Long,
    val rootfsPath: String,
    val diskFilePath: String,
    val attachedImagePath: String? = null
)

data class InAppSnapshot(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val sizeBytes: Long
)

/**
 * Fully local, zero-Termux VM workspace persisted directly inside the app's private storage
 * (filesDir/moonvm/local_vms/). Stores VM configs, real sandboxed rootfs directories,
 * uploaded/downloaded files, and filesystem snapshots independently of Termux.
 */
class InAppVmStore(context: Context) {

    private val baseDir = File(context.filesDir, "moonvm/local_vms").apply { mkdirs() }
    private val indexFile = File(baseDir, "vms.json")

    private val _vms = MutableStateFlow(loadVms())
    val vms: StateFlow<List<InAppVm>> = _vms.asStateFlow()

    fun rootfsDir(vmId: String): File = File(baseDir, "$vmId/rootfs").apply { mkdirs() }
    fun snapshotsDir(vmId: String): File = File(baseDir, "$vmId/snapshots").apply { mkdirs() }
    fun sharedDir(): File = File(baseDir, "_shared").apply { mkdirs() }

    fun createVm(
        name: String,
        osPreset: String,
        architecture: String,
        cpuCores: Int,
        ramMb: Int,
        diskGb: Int,
        audioEnabled: Boolean,
        defaultUser: String,
        attachedImagePath: String? = null
    ): InAppVm {
        val id = "inapp_" + UUID.randomUUID().toString().take(8)
        val vmDir = File(baseDir, id).apply { mkdirs() }
        val rootfs = File(vmDir, "rootfs").apply { mkdirs() }
        val diskFile = File(vmDir, "disk.meta.img")

        // Seed standard Linux-style directory hierarchy inside the sandboxed VM rootfs
        listOf("bin", "etc", "home/$defaultUser/Desktop", "home/$defaultUser/Downloads", "root", "tmp", "var/log", "shared")
            .forEach { File(rootfs, it).mkdirs() }

        File(rootfs, "etc/os-release").writeText(
            """
            NAME="$osPreset"
            ID=moonvm-inapp
            ARCH=$architecture
            MODE="In-App Sandboxed (No Termux)"
            """.trimIndent() + "\n"
        )
        File(rootfs, "etc/hostname").writeText(name.replace(Regex("[^a-zA-Z0-9-]"), "-").lowercase() + "\n")
        File(rootfs, "home/$defaultUser/README.txt").writeText(
            "Welcome to $name ($osPreset)!\n" +
                "Saved directly inside MoonVM app storage (No Termux required).\n" +
                "Upload/download files directly from the File Manager -> API / In-App Path tab.\n"
        )
        diskFile.writeText("MOONVM_INAPP_DISK v1 name=$name os=$osPreset arch=$architecture sizeGb=$diskGb\n")

        val vm = InAppVm(
            id = id,
            name = name.trim(),
            osPreset = osPreset.trim().ifBlank { "Debian 12 (In-App)" },
            architecture = architecture.trim().ifBlank { "aarch64" },
            cpuCores = cpuCores.coerceIn(1, 16),
            ramMb = ramMb.coerceIn(128, 16384),
            diskGb = diskGb.coerceIn(1, 256),
            audioEnabled = audioEnabled,
            status = "STOPPED",
            defaultUser = defaultUser.ifBlank { "user" },
            createdAtMs = System.currentTimeMillis(),
            rootfsPath = rootfs.absolutePath,
            diskFilePath = diskFile.absolutePath,
            attachedImagePath = attachedImagePath?.takeIf { it.isNotBlank() }
        )
        val next = listOf(vm) + _vms.value
        saveVms(next)
        _vms.value = next
        return vm
    }

    fun setStatus(vmId: String, status: String) {
        val next = _vms.value.map { if (it.id == vmId) it.copy(status = status) else it }
        saveVms(next)
        _vms.value = next
    }

    fun attachImage(vmId: String, imagePath: String?) {
        val next = _vms.value.map {
            if (it.id == vmId) it.copy(attachedImagePath = imagePath?.takeIf { p -> p.isNotBlank() }) else it
        }
        saveVms(next)
        _vms.value = next
    }

    fun vmSizeBytes(vmId: String): Long = folderSize(File(baseDir, vmId))

    fun totalStorageBytes(): Long = folderSize(baseDir)

    fun stopAll() {
        val next = _vms.value.map { if (it.status == "RUNNING") it.copy(status = "STOPPED") else it }
        saveVms(next)
        _vms.value = next
    }

    fun deleteVm(vmId: String) {
        val dir = File(baseDir, vmId)
        if (dir.exists()) dir.deleteRecursively()
        val next = _vms.value.filterNot { it.id == vmId }
        saveVms(next)
        _vms.value = next
    }

    /** Seeds a real guest OS account directory & passwd/group entry inside this In-App VM's rootfs. */
    fun provisionUser(vmId: String, username: String, role: MoonVmAccountRole) {
        val rootfs = rootfsDir(vmId)
        val homeDir = if (role == MoonVmAccountRole.ROOT) {
            File(rootfs, "root")
        } else {
            File(rootfs, "home/$username")
        }
        File(homeDir, "Desktop").mkdirs()
        File(homeDir, "Downloads").mkdirs()

        val etcDir = File(rootfs, "etc").apply { mkdirs() }
        val passwdFile = File(etcDir, "passwd")
        val existingPasswd = if (passwdFile.exists()) passwdFile.readText() else "root:x:0:0:root:/root:/bin/bash\n"
        if (role != MoonVmAccountRole.ROOT && !existingPasswd.lines().any { it.startsWith("$username:") }) {
            val uid = 1000 + existingPasswd.lines().count { it.isNotBlank() }
            val comment = if (role == MoonVmAccountRole.ADMINISTRATOR) "VM Administrator" else "VM User"
            passwdFile.writeText(existingPasswd.trimEnd() + "\n$username:x:$uid:$uid:$comment:/home/$username:/bin/bash\n")
        }

        if (role == MoonVmAccountRole.ADMINISTRATOR) {
            val groupFile = File(etcDir, "group")
            val existingGroup = if (groupFile.exists()) groupFile.readText() else "root:x:0:\nsudo:x:27:\n"
            val updated = existingGroup.lines().map { line ->
                if (line.startsWith("sudo:")) {
                    val members = line.substringAfterLast(':')
                        .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
                    members.add(username)
                    line.substringBeforeLast(':') + ":" + members.joinToString(",")
                } else line
            }.joinToString("\n")
            groupFile.writeText(updated.trimEnd() + "\n")
        }
    }

    /** Removes a provisioned guest OS user entry (except root) from this specific In-App VM's passwd/group files. */
    fun removeUser(vmId: String, username: String, role: MoonVmAccountRole) {
        if (role == MoonVmAccountRole.ROOT) return
        val rootfs = rootfsDir(vmId)
        val etcDir = File(rootfs, "etc")
        val passwdFile = File(etcDir, "passwd")
        if (passwdFile.exists()) {
            val filtered = passwdFile.readLines().filterNot { it.startsWith("$username:") }
            passwdFile.writeText(filtered.joinToString("\n").trimEnd() + "\n")
        }
        val groupFile = File(etcDir, "group")
        if (groupFile.exists()) {
            val updated = groupFile.readLines().map { line ->
                if (line.startsWith("sudo:")) {
                    val members = line.substringAfterLast(':')
                        .split(',').map { it.trim() }.filter { it.isNotEmpty() && it != username }
                    line.substringBeforeLast(':') + ":" + members.joinToString(",")
                } else line
            }
            groupFile.writeText(updated.joinToString("\n").trimEnd() + "\n")
        }
    }

    fun createSnapshot(vmId: String, snapName: String): Result<InAppSnapshot> = runCatching {
        val clean = snapName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "snap_${System.currentTimeMillis()}" }
        val src = rootfsDir(vmId)
        val dest = File(snapshotsDir(vmId), clean)
        if (dest.exists()) dest.deleteRecursively()
        src.copyRecursively(dest, overwrite = true)
        InAppSnapshot(
            id = clean,
            name = clean,
            createdAtMs = System.currentTimeMillis(),
            sizeBytes = folderSize(dest)
        )
    }

    fun listSnapshots(vmId: String): List<InAppSnapshot> {
        val dir = snapshotsDir(vmId)
        return (dir.listFiles() ?: emptyArray())
            .filter { it.isDirectory }
            .map { InAppSnapshot(it.name, it.name, it.lastModified(), folderSize(it)) }
            .sortedByDescending { it.createdAtMs }
    }

    fun restoreSnapshot(vmId: String, snapName: String): Result<Unit> = runCatching {
        val src = File(snapshotsDir(vmId), snapName)
        require(src.exists() && src.isDirectory) { "Snapshot '$snapName' not found" }
        val dest = rootfsDir(vmId)
        dest.deleteRecursively()
        src.copyRecursively(dest, overwrite = true)
    }

    fun resolveSafePath(vmId: String?, relativeOrVirtual: String): File {
        val base = if (vmId.isNullOrBlank()) sharedDir() else rootfsDir(vmId)
        val cleaned = relativeOrVirtual.trim()
            .removePrefix("~/MoonVM/")
            .removePrefix("/")
            .replace("\\", "/")
        val candidate = File(base, cleaned).canonicalFile
        val baseCanonical = base.canonicalFile
        require(candidate.path == baseCanonical.path || candidate.path.startsWith(baseCanonical.path + File.separator)) {
            "Path escapes VM storage root"
        }
        return candidate
    }

    fun listFiles(vmId: String?, subPath: String): List<File> {
        val dir = resolveSafePath(vmId, subPath)
        if (!dir.exists()) dir.mkdirs()
        return (dir.listFiles() ?: emptyArray())
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun folderSize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun loadVms(): List<InAppVm> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(indexFile.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                InAppVm(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    osPreset = o.optString("osPreset", "Debian 12 (In-App)"),
                    architecture = o.optString("architecture", "aarch64"),
                    cpuCores = o.optInt("cpuCores", 2),
                    ramMb = o.optInt("ramMb", 1024),
                    diskGb = o.optInt("diskGb", 8),
                    audioEnabled = o.optBoolean("audioEnabled", true),
                    status = o.optString("status", "STOPPED"),
                    defaultUser = o.optString("defaultUser", "user"),
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                    rootfsPath = o.optString("rootfsPath"),
                    diskFilePath = o.optString("diskFilePath"),
                    attachedImagePath = o.optString("attachedImagePath").takeIf { it.isNotBlank() }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveVms(list: List<InAppVm>) {
        val arr = JSONArray()
        list.forEach { vm ->
            arr.put(
                JSONObject()
                    .put("id", vm.id)
                    .put("name", vm.name)
                    .put("osPreset", vm.osPreset)
                    .put("architecture", vm.architecture)
                    .put("cpuCores", vm.cpuCores)
                    .put("ramMb", vm.ramMb)
                    .put("diskGb", vm.diskGb)
                    .put("audioEnabled", vm.audioEnabled)
                    .put("status", vm.status)
                    .put("defaultUser", vm.defaultUser)
                    .put("createdAtMs", vm.createdAtMs)
                    .put("rootfsPath", vm.rootfsPath)
                    .put("diskFilePath", vm.diskFilePath)
                    .put("attachedImagePath", vm.attachedImagePath ?: "")
            )
        }
        indexFile.writeText(arr.toString(2))
    }
}
