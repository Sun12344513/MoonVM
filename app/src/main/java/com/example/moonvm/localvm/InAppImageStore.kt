package com.example.moonvm.localvm

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class InAppImageFile(
    val name: String,
    val path: String,
    val extension: String,
    val sizeBytes: Long,
    val modifiedMs: Long
)

data class InAppDownloadState(
    val active: Boolean = false,
    val filename: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val progressPct: Int = 0,
    val error: String? = null
)

/**
 * Stores ISO, IMG, and QCOW2 images strictly inside Android app-private storage
 * (filesDir/moonvm/images/). No Termux or external storage permission is required.
 * Uninstalling MoonVM or clearing app data automatically removes all stored images.
 */
class InAppImageStore(private val context: Context) {

    val imagesDir: File = File(context.filesDir, "moonvm/images").apply { mkdirs() }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _images = MutableStateFlow(scanImages())
    val images: StateFlow<List<InAppImageFile>> = _images.asStateFlow()

    private val _downloadState = MutableStateFlow(InAppDownloadState())
    val downloadState: StateFlow<InAppDownloadState> = _downloadState.asStateFlow()

    @Volatile
    private var activeCall: okhttp3.Call? = null

    fun refresh() {
        _images.value = scanImages()
    }

    fun totalSizeBytes(): Long = _images.value.sumOf { it.sizeBytes }

    fun freeSpaceBytes(): Long = runCatching { imagesDir.usableSpace }.getOrDefault(0L)

    fun cancelDownload() {
        activeCall?.cancel()
        _downloadState.value = InAppDownloadState()
    }

    fun deleteImage(name: String): Boolean {
        val safe = sanitizeFilename(name)
        val target = File(imagesDir, safe)
        val deleted = target.exists() && target.delete()
        refresh()
        return deleted
    }

    suspend fun importFromUri(uri: Uri): Result<InAppImageFile> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveDisplayName(uri) ?: "image_${System.currentTimeMillis()}.img"
            val safeName = sanitizeFilename(rawName)
            val dest = File(imagesDir, safeName)
            val part = File(imagesDir, "$safeName.part")
            if (part.exists()) part.delete()

            val total = resolveSize(uri) ?: -1L
            _downloadState.value = InAppDownloadState(
                active = true,
                filename = safeName,
                totalBytes = total,
                progressPct = 0
            )
            var copied = 0L
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (!coroutineContext.isActive) throw CancellationException("Import cancelled")
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            copied += n
                            val pct = if (total > 0) ((copied * 100L) / total).toInt().coerceIn(0, 99) else 0
                            _downloadState.value = InAppDownloadState(
                                active = true,
                                filename = safeName,
                                downloadedBytes = copied,
                                totalBytes = total,
                                progressPct = pct
                            )
                        }
                        out.flush()
                    }
                } ?: throw IllegalStateException("Cannot open selected file")

                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) {
                    part.copyTo(dest, overwrite = true)
                    part.delete()
                }
                refresh()
                _downloadState.value = InAppDownloadState()
                toModel(dest)
            } catch (e: Exception) {
                if (part.exists()) part.delete()
                _downloadState.value = InAppDownloadState(error = e.message)
                throw e
            }
        }
    }

    suspend fun downloadFromHttps(url: String, preferredName: String? = null): Result<InAppImageFile> =
        withContext(Dispatchers.IO) {
            val cleanUrl = url.trim()
            if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
                return@withContext Result.failure(IllegalArgumentException("Only HTTPS URLs are allowed."))
            }
            val urlName = cleanUrl.substringAfterLast('/').substringBefore('?').ifBlank { "image.img" }
            val safeName = sanitizeFilename(preferredName?.trim().takeUnless { it.isNullOrEmpty() } ?: urlName)
            val dest = File(imagesDir, safeName)
            val part = File(imagesDir, "$safeName.part")
            if (part.exists()) part.delete()

            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "MoonVM-Android")
                .build()

            val call = httpClient.newCall(req)
            activeCall = call
            _downloadState.value = InAppDownloadState(active = true, filename = safeName, progressPct = 0)

            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code}: ${resp.message}")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty download response")
                    val total = body.contentLength()
                    var downloaded = 0L
                    var lastEmit = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(part).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (!coroutineContext.isActive) {
                                    throw CancellationException("Download cancelled")
                                }
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                downloaded += n
                                val now = System.currentTimeMillis()
                                if (now - lastEmit > 150L || (total > 0 && downloaded >= total)) {
                                    lastEmit = now
                                    val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                                    _downloadState.value = InAppDownloadState(
                                        active = true,
                                        filename = safeName,
                                        downloadedBytes = downloaded,
                                        totalBytes = total,
                                        progressPct = pct
                                    )
                                }
                            }
                            out.flush()
                        }
                    }
                }
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) {
                    part.copyTo(dest, overwrite = true)
                    part.delete()
                }
                refresh()
                _downloadState.value = InAppDownloadState()
                Result.success(toModel(dest))
            } catch (e: Exception) {
                if (part.exists()) part.delete()
                _downloadState.value = InAppDownloadState(
                    active = false,
                    error = if (e is CancellationException) null else (e.message ?: "Download failed")
                )
                Result.failure(e)
            } finally {
                if (activeCall === call) activeCall = null
            }
        }

    private fun scanImages(): List<InAppImageFile> =
        (imagesDir.listFiles() ?: emptyArray())
            .filter { it.isFile && !it.name.endsWith(".part") }
            .map { toModel(it) }
            .sortedByDescending { it.modifiedMs }

    private fun toModel(file: File): InAppImageFile = InAppImageFile(
        name = file.name,
        path = file.absolutePath,
        extension = file.extension.lowercase().ifBlank { "bin" },
        sizeBytes = file.length(),
        modifiedMs = file.lastModified()
    )

    private fun sanitizeFilename(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
        return base.ifBlank { "image_${System.currentTimeMillis()}.img" }
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun resolveSize(uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()
}
