package com.example.moonvm.data

import android.content.Context
import com.example.R
import com.example.moonvm.model.HostProfile
import com.example.moonvm.model.IsoImage
import com.example.moonvm.model.SshBookmark
import com.example.moonvm.model.VirtualDisk
import com.example.moonvm.model.VmConfig
import com.example.moonvm.model.VmSnapshot
import com.example.moonvm.model.VmStatus
import com.example.moonvm.model.WorkspacePrefs
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class MoonVmRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Please sign in with Google to sync MoonVM profiles.")

    private fun userRoot(uid: String) = db.collection("users").document(uid)

    private fun safeDocId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    private inline fun <reified T : Any> observeSubcollection(sub: String): Flow<List<T>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/$sub"
        emitAll(
            userRoot(uid).collection(sub)
                .snapshots()
                .map { snap ->
                    snap.toObjects(T::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeHosts(): Flow<List<HostProfile>> = observeSubcollection("hosts")
    fun observeVms(): Flow<List<VmConfig>> = observeSubcollection("vms")
    fun observeDisks(): Flow<List<VirtualDisk>> = observeSubcollection("disks")
    fun observeIsos(): Flow<List<IsoImage>> = observeSubcollection("isos")
    fun observeSnapshots(): Flow<List<VmSnapshot>> = observeSubcollection("snapshots")
    fun observeSshBookmarks(): Flow<List<SshBookmark>> = observeSubcollection("sshBookmarks")

    fun observePrefs(): Flow<WorkspacePrefs?> = flow {
        val uid = requireUserId()
        val path = "users/$uid/preferences/settings"
        emitAll(
            userRoot(uid).collection("preferences").document("settings")
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(WorkspacePrefs::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveHost(profile: HostProfile, existingId: String? = null): Result<String> {
        var path = "users/unknown/hosts"
        return try {
            val uid = requireUserId()
            val id = existingId?.takeIf { it.isNotBlank() } ?: safeDocId("host")
            val ref = userRoot(uid).collection("hosts").document(id)
            path = ref.path

            val name = profile.name.trim().take(80)
            require(name.isNotEmpty()) { "Host name is required" }
            val address = profile.address.trim().take(253)
            require(address.isNotEmpty()) { "Host address is required" }
            val username = profile.username.trim().take(64)
            require(username.isNotEmpty()) { "SSH username is required" }

            val baseMap = mutableMapOf<String, Any?>(
                "name" to name,
                "adapter" to profile.adapterEnum().name,
                "address" to address,
                "sshPort" to profile.sshPort.coerceIn(1L, 65535L),
                "username" to username,
                "apiPort" to profile.apiPort.coerceIn(0L, 65535L),
                "vncPortBase" to profile.vncPortBase.coerceIn(1L, 65535L),
                "architecture" to profile.architecture.trim().ifEmpty { "aarch64" }.take(32),
                "authMethod" to profile.authMethodEnum().name,
                "notes" to profile.notes?.take(500),
                "storageRoot" to profile.storageRoot?.take(300),
                "qemuBinary" to profile.qemuBinary?.take(200),
                "kvmAvailable" to profile.kvmAvailable,
                "lastSeenSummary" to profile.lastSeenSummary?.take(300),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingId.isNullOrBlank()) {
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                ref.set(baseMap.filterValues { it != null }).await()
            } else {
                ref.update(baseMap.filterValues { it != null }).await()
            }
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteHost(hostId: String): Result<Unit> = deleteDoc("hosts", hostId)

    suspend fun saveVm(vm: VmConfig, existingId: String? = null): Result<String> {
        var path = "users/unknown/vms"
        return try {
            val uid = requireUserId()
            val id = existingId?.takeIf { it.isNotBlank() } ?: safeDocId("vm")
            val ref = userRoot(uid).collection("vms").document(id)
            path = ref.path

            val name = vm.name.trim().take(80)
            require(name.isNotEmpty()) { "VM name is required" }
            require(vm.hostId.isNotBlank()) { "Please select a target host" }
            val diskPath = vm.diskPath.trim().take(512)
            require(diskPath.isNotEmpty()) { "Disk path is required" }

            val baseMap = mutableMapOf<String, Any?>(
                "hostId" to vm.hostId.take(128),
                "name" to name,
                "osPreset" to vm.osPreset.trim().ifEmpty { "Linux" }.take(64),
                "architecture" to vm.architecture.trim().ifEmpty { "aarch64" }.take(32),
                "cpuCores" to vm.cpuCores.coerceIn(1L, 64L),
                "ramMb" to vm.ramMb.coerceIn(64L, 65536L),
                "diskPath" to diskPath,
                "diskFormat" to vm.diskFormatEnum().name,
                "isoPath" to vm.isoPath?.takeIf { it.isNotBlank() }?.take(512),
                "bootOrder" to vm.bootOrder.trim().ifEmpty { "dc" }.take(32),
                "firmware" to vm.firmwareEnum().name,
                "networkMode" to vm.networkModeEnum().name,
                "portForwards" to vm.portForwards?.takeIf { it.isNotBlank() }?.take(500),
                "displayAdapter" to vm.displayAdapter.trim().ifEmpty { "virtio-gpu-pci" }.take(32),
                "vncPort" to vm.vncPort.coerceIn(5900L, 65535L),
                "qmpPort" to vm.qmpPort.coerceIn(0L, 65535L),
                "headless" to vm.headless,
                "lowMemoryMode" to vm.lowMemoryMode,
                "audioEnabled" to vm.audioEnabled,
                "usbTablet" to vm.usbTablet,
                "status" to vm.statusEnum().name,
                "notes" to vm.notes?.takeIf { it.isNotBlank() }?.take(500),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingId.isNullOrBlank()) {
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                ref.set(baseMap.filterValues { it != null }).await()
            } else {
                ref.update(baseMap.filterValues { it != null }).await()
            }
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateVmStatus(vmId: String, status: VmStatus): Result<Unit> {
        var path = "users/unknown/vms/$vmId"
        return try {
            val uid = requireUserId()
            val ref = userRoot(uid).collection("vms").document(vmId)
            path = ref.path
            ref.update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun attachIsoToVm(vmId: String, isoPath: String?): Result<Unit> {
        var path = "users/unknown/vms/$vmId"
        return try {
            val uid = requireUserId()
            val ref = userRoot(uid).collection("vms").document(vmId)
            path = ref.path
            val updateMap = if (isoPath.isNullOrBlank()) {
                mapOf("isoPath" to FieldValue.delete(), "updatedAt" to FieldValue.serverTimestamp())
            } else {
                mapOf("isoPath" to isoPath.take(512), "updatedAt" to FieldValue.serverTimestamp())
            }
            ref.update(updateMap).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteVm(vmId: String): Result<Unit> = deleteDoc("vms", vmId)

    suspend fun saveDisk(disk: VirtualDisk, existingId: String? = null): Result<String> {
        var path = "users/unknown/disks"
        return try {
            val uid = requireUserId()
            val id = existingId?.takeIf { it.isNotBlank() } ?: safeDocId("disk")
            val ref = userRoot(uid).collection("disks").document(id)
            path = ref.path
            val baseMap = mutableMapOf<String, Any?>(
                "hostId" to disk.hostId.take(128),
                "name" to disk.name.trim().take(120),
                "path" to disk.path.trim().take(512),
                "format" to disk.formatEnum().name,
                "capacityGb" to disk.capacityGb.coerceIn(1L, 4096L),
                "actualBytes" to disk.actualBytes.coerceAtLeast(0L),
                "backingFile" to disk.backingFile?.takeIf { it.isNotBlank() }?.take(512),
                "attachedVmId" to disk.attachedVmId?.takeIf { it.isNotBlank() }?.take(128),
                "health" to disk.health.trim().ifEmpty { "Unknown" }.take(64),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingId.isNullOrBlank()) {
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                ref.set(baseMap.filterValues { it != null }).await()
            } else {
                ref.update(baseMap.filterValues { it != null }).await()
            }
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteDisk(diskId: String): Result<Unit> = deleteDoc("disks", diskId)

    suspend fun saveIso(iso: IsoImage, existingId: String? = null): Result<String> {
        var path = "users/unknown/isos"
        return try {
            val uid = requireUserId()
            val id = existingId?.takeIf { it.isNotBlank() } ?: safeDocId("iso")
            val ref = userRoot(uid).collection("isos").document(id)
            path = ref.path
            val baseMap = mutableMapOf<String, Any?>(
                "hostId" to iso.hostId.take(128),
                "filename" to iso.filename.trim().take(160),
                "path" to iso.path.trim().take(512),
                "sizeBytes" to iso.sizeBytes.coerceAtLeast(0L),
                "architecture" to iso.architecture.trim().ifEmpty { "aarch64" }.take(32),
                "attachedVmId" to iso.attachedVmId?.takeIf { it.isNotBlank() }?.take(128),
                "sha256" to iso.sha256?.takeIf { it.isNotBlank() }?.take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingId.isNullOrBlank()) {
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                ref.set(baseMap.filterValues { it != null }).await()
            } else {
                ref.update(baseMap.filterValues { it != null }).await()
            }
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteIso(isoId: String): Result<Unit> = deleteDoc("isos", isoId)

    suspend fun saveSnapshot(snapshot: VmSnapshot, existingId: String? = null): Result<String> {
        var path = "users/unknown/snapshots"
        return try {
            val uid = requireUserId()
            val id = existingId?.takeIf { it.isNotBlank() } ?: safeDocId("snap")
            val ref = userRoot(uid).collection("snapshots").document(id)
            path = ref.path
            val baseMap = mutableMapOf<String, Any?>(
                "vmId" to snapshot.vmId.take(128),
                "hostId" to snapshot.hostId?.takeIf { it.isNotBlank() }?.take(128),
                "name" to snapshot.name.trim().take(80),
                "description" to snapshot.description.trim().take(500),
                "sizeNote" to snapshot.sizeNote.trim().take(64),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingId.isNullOrBlank()) {
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                ref.set(baseMap.filterValues { it != null }).await()
            } else {
                ref.update(baseMap.filterValues { it != null }).await()
            }
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSnapshot(snapshotId: String): Result<Unit> = deleteDoc("snapshots", snapshotId)

    suspend fun saveSshBookmark(bookmark: SshBookmark, existingId: String? = null): Result<String> {
        var path = "users/unknown/sshBookmarks"
        return try {
            val uid = requireUserId()
            val id = existingId?.takeIf { it.isNotBlank() } ?: safeDocId("ssh")
            val ref = userRoot(uid).collection("sshBookmarks").document(id)
            path = ref.path
            val baseMap = mutableMapOf<String, Any?>(
                "label" to bookmark.label.trim().take(80),
                "host" to bookmark.host.trim().take(253),
                "port" to bookmark.port.coerceIn(1L, 65535L),
                "username" to bookmark.username.trim().take(64),
                "authMethod" to bookmark.authMethodEnum().name,
                "timeoutSec" to bookmark.timeoutSec.coerceIn(3L, 120L),
                "hostId" to bookmark.hostId?.takeIf { it.isNotBlank() }?.take(128),
                "secretRefId" to (bookmark.secretRefId ?: id).take(128),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingId.isNullOrBlank()) {
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                ref.set(baseMap.filterValues { it != null }).await()
            } else {
                ref.update(baseMap.filterValues { it != null }).await()
            }
            Result.success(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSshBookmark(bookmarkId: String): Result<Unit> = deleteDoc("sshBookmarks", bookmarkId)

    suspend fun savePrefs(prefs: WorkspacePrefs): Result<Unit> {
        var path = "users/unknown/preferences/settings"
        return try {
            val uid = requireUserId()
            val ref = userRoot(uid).collection("preferences").document("settings")
            path = ref.path
            val exists = ref.get().await().exists()
            val baseMap = mutableMapOf<String, Any?>(
                "setupCompleted" to prefs.setupCompleted,
                "defaultScaling" to prefs.scalingEnum().name,
                "terminalFontSp" to prefs.terminalFontSp.coerceIn(9L, 24L),
                "lowMemoryWarnMb" to prefs.lowMemoryWarnMb.coerceIn(128L, 8192L),
                "logRetentionLines" to prefs.logRetentionLines.coerceIn(100L, 10000L),
                "defaultAdapter" to prefs.adapterEnum().name,
                "defaultHostId" to prefs.defaultHostId?.takeIf { it.isNotBlank() }?.take(128),
                "safTreeUri" to prefs.safTreeUri?.takeIf { it.isNotBlank() }?.take(512),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!exists) {
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                ref.set(baseMap.filterValues { it != null }).await()
            } else {
                ref.update(baseMap.filterValues { it != null }).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun deleteDoc(subcollection: String, docId: String): Result<Unit> {
        var path = "users/unknown/$subcollection/$docId"
        return try {
            val uid = requireUserId()
            val ref = userRoot(uid).collection(subcollection).document(docId)
            path = ref.path
            ref.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
