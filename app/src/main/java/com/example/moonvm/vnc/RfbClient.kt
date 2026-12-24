package com.example.moonvm.vnc

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

sealed class VncConnectionState {
    data object Disconnected : VncConnectionState()
    data class Connecting(val target: String) : VncConnectionState()
    data class Connected(
        val desktopName: String,
        val width: Int,
        val height: Int,
        val host: String,
        val port: Int
    ) : VncConnectionState()
    data class Error(val message: String) : VncConnectionState()
}

/**
 * Native Kotlin TCP RFB 3.3 / 3.8 VNC Client.
 * Connects directly to a real QEMU VNC server (no screenshots, no WebView hack).
 * Supports None & VNCAuth (DES), Raw, CopyRect, and DesktopSize pseudo-encoding.
 */
class RfbClient {

    private val _state = MutableStateFlow<VncConnectionState>(VncConnectionState.Disconnected)
    val state: StateFlow<VncConnectionState> = _state.asStateFlow()

    private val _frameVersion = MutableStateFlow(0L)
    val frameVersion: StateFlow<Long> = _frameVersion.asStateFlow()

    private val _clipboardText = MutableStateFlow<String?>(null)
    val clipboardText: StateFlow<String?> = _clipboardText.asStateFlow()

    @Volatile
    var framebuffer: Bitmap? = null
        private set

    private var socket: Socket? = null
    private var output: DataOutputStream? = null
    private var readerJob: Job? = null
    private var writerJob: Job? = null
    private var writeChannel: Channel<suspend () -> Unit>? = null
    private var logCallback: ((String) -> Unit)? = null
    private val writeLock = Any()

    fun connect(
        scope: CoroutineScope,
        host: String,
        port: Int,
        password: String?,
        onLog: (String) -> Unit = {}
    ) {
        disconnect()
        logCallback = onLog
        _state.value = VncConnectionState.Connecting("$host:$port")
        readerJob = scope.launch(Dispatchers.IO) {
            try {
                onLog("Opening RFB TCP socket to $host:$port...")
                val s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), 8000)
                s.soTimeout = 0
                socket = s

                val input = DataInputStream(BufferedInputStream(s.getInputStream(), 65536))
                val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 16384))
                output = out

                // 1. ProtocolVersion handshake
                val serverVerBytes = ByteArray(12)
                input.readFully(serverVerBytes)
                val serverVer = String(serverVerBytes, StandardCharsets.US_ASCII)
                val minor = if (serverVer.contains("008") || serverVer.contains("007")) 8 else 3
                val clientVer = "RFB 003.00$minor\n".toByteArray(StandardCharsets.US_ASCII)
                out.write(clientVer)
                out.flush()
                onLog("Negotiated RFB 3.$minor (server: ${serverVer.trim()})")

                // 2. Security handshake
                val chosenSec = if (minor >= 7) {
                    val numTypes = input.readUnsignedByte()
                    if (numTypes == 0) {
                        val reasonLen = input.readInt()
                        val reason = ByteArray(reasonLen.coerceAtMost(4096))
                        input.readFully(reason)
                        throw IllegalStateException("VNC rejected: ${String(reason, StandardCharsets.UTF_8)}")
                    }
                    val types = IntArray(numTypes) { input.readUnsignedByte() }
                    val sec = when {
                        types.contains(1) && password.isNullOrEmpty() -> 1
                        types.contains(2) -> 2
                        types.contains(1) -> 1
                        else -> throw IllegalStateException("Unsupported VNC security types: ${types.joinToString()}")
                    }
                    out.writeByte(sec)
                    out.flush()
                    sec
                } else {
                    input.readInt()
                }

                when (chosenSec) {
                    0 -> throw IllegalStateException("VNC connection failed during security negotiation")
                    1 -> {
                        if (minor == 8) {
                            val res = input.readInt()
                            if (res != 0) throw IllegalStateException("VNC None auth failed ($res)")
                        }
                    }
                    2 -> {
                        val challenge = ByteArray(16)
                        input.readFully(challenge)
                        val encrypted = encryptVncChallenge(password.orEmpty(), challenge)
                        out.write(encrypted)
                        out.flush()
                        val res = input.readInt()
                        if (res != 0) {
                            val reason = if (minor == 8) {
                                try {
                                    val len = input.readInt().coerceIn(0, 1024)
                                    val b = ByteArray(len)
                                    input.readFully(b)
                                    String(b, StandardCharsets.UTF_8)
                                } catch (_: Exception) {
                                    "Authentication rejected"
                                }
                            } else "Authentication failed"
                            throw IllegalStateException("VNCAuth error: $reason")
                        }
                    }
                    else -> throw IllegalStateException("Unsupported security type: $chosenSec")
                }

                // 3. ClientInit (shared = 1)
                out.writeByte(1)
                out.flush()

                // 4. ServerInit
                val width = input.readUnsignedShort().coerceIn(1, 4096)
                val height = input.readUnsignedShort().coerceIn(1, 4096)
                val pixelFormat = ByteArray(16)
                input.readFully(pixelFormat)
                val nameLen = input.readInt().coerceIn(0, 1024)
                val nameBytes = ByteArray(nameLen)
                input.readFully(nameBytes)
                val desktopName = String(nameBytes, StandardCharsets.UTF_8).ifBlank { "QEMU Desktop" }

                allocateFramebuffer(width, height)

                // Request 32-bit little-endian true-color format matching Android ARGB_8888
                synchronized(writeLock) {
                    out.writeByte(0) // SetPixelFormat
                    out.write(byteArrayOf(0, 0, 0)) // padding
                    out.writeByte(32) // bpp
                    out.writeByte(24) // depth
                    out.writeByte(0) // big-endian flag = 0 (little-endian)
                    out.writeByte(1) // true-color = 1
                    out.writeShort(255) // red max
                    out.writeShort(255) // green max
                    out.writeShort(255) // blue max
                    out.writeByte(16) // red shift
                    out.writeByte(8) // green shift
                    out.writeByte(0) // blue shift
                    out.write(byteArrayOf(0, 0, 0)) // padding

                    // SetEncodings: Raw (0), CopyRect (1), DesktopSize (-223)
                    out.writeByte(2)
                    out.writeByte(0)
                    out.writeShort(3)
                    out.writeInt(0)
                    out.writeInt(1)
                    out.writeInt(-223)
                    out.flush()
                }

                val ch = Channel<suspend () -> Unit>(Channel.UNLIMITED)
                writeChannel = ch
                writerJob = scope.launch(Dispatchers.IO) {
                    for (op in ch) {
                        try {
                            op()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            onLog("VNC input write error: ${e.localizedMessage ?: "broken pipe"}")
                        }
                    }
                }

                _state.value = VncConnectionState.Connected(desktopName, width, height, host, port)
                onLog("Connected to $desktopName (${width}x${height})")

                // Request full initial framebuffer
                requestFramebufferUpdate(incremental = false, width = width, height = height)

                var rowBuf = IntArray(width)
                var rawBytes = ByteArray(width * 4)

                while (isActive && !s.isClosed) {
                    val msgType = input.readUnsignedByte()
                    when (msgType) {
                        0 -> { // FramebufferUpdate
                            input.readUnsignedByte() // padding
                            val numRects = input.readUnsignedShort()
                            val currentBmp = framebuffer
                            var curW = currentBmp?.width ?: width
                            var curH = currentBmp?.height ?: height

                            for (i in 0 until numRects) {
                                val rx = input.readUnsignedShort()
                                val ry = input.readUnsignedShort()
                                val rw = input.readUnsignedShort()
                                val rh = input.readUnsignedShort()
                                val enc = input.readInt()

                                when (enc) {
                                    0 -> { // Raw encoding
                                        val bmp = framebuffer ?: continue
                                        if (rw > rowBuf.size) rowBuf = IntArray(rw)
                                        if (rw * 4 > rawBytes.size) rawBytes = ByteArray(rw * 4)
                                        val strideBytes = rw * 4
                                        for (line in 0 until rh) {
                                            input.readFully(rawBytes, 0, strideBytes)
                                            val destY = ry + line
                                            if (destY !in 0 until bmp.height) continue
                                            var p = 0
                                            for (col in 0 until rw) {
                                                val b = rawBytes[p].toInt() and 0xFF
                                                val g = rawBytes[p + 1].toInt() and 0xFF
                                                val r = rawBytes[p + 2].toInt() and 0xFF
                                                rowBuf[col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                                                p += 4
                                            }
                                            val safeW = rw.coerceAtMost(bmp.width - rx).coerceAtLeast(0)
                                            if (rx >= 0 && safeW > 0) {
                                                synchronized(bmp) {
                                                    if (!bmp.isRecycled) {
                                                        bmp.setPixels(rowBuf, 0, rw, rx, destY, safeW, 1)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    1 -> { // CopyRect
                                        val srcX = input.readUnsignedShort()
                                        val srcY = input.readUnsignedShort()
                                        val bmp = framebuffer ?: continue
                                        synchronized(bmp) {
                                            val copy = Bitmap.createBitmap(
                                                bmp,
                                                srcX.coerceIn(0, bmp.width - 1),
                                                srcY.coerceIn(0, bmp.height - 1),
                                                rw.coerceAtMost(bmp.width - srcX).coerceAtLeast(1),
                                                rh.coerceAtMost(bmp.height - srcY).coerceAtLeast(1)
                                            )
                                            Canvas(bmp).drawBitmap(
                                                copy,
                                                null,
                                                Rect(rx, ry, rx + copy.width, ry + copy.height),
                                                null
                                            )
                                            copy.recycle()
                                        }
                                    }
                                    -223 -> { // DesktopSize pseudo-encoding
                                        curW = rw.coerceIn(1, 4096)
                                        curH = rh.coerceIn(1, 4096)
                                        allocateFramebuffer(curW, curH)
                                        _state.value = VncConnectionState.Connected(desktopName, curW, curH, host, port)
                                        onLog("Remote resolution resized to ${curW}x${curH}")
                                    }
                                    else -> {
                                        onLog("Skipping unsupported RFB encoding: $enc")
                                    }
                                }
                            }
                            _frameVersion.value = _frameVersion.value + 1L
                            requestFramebufferUpdate(incremental = true, width = curW, height = curH)
                        }
                        1 -> { // SetColorMapEntries
                            input.readUnsignedByte()
                            input.readUnsignedShort()
                            val count = input.readUnsignedShort()
                            input.skipBytes(count * 6)
                        }
                        2 -> { /* Bell */ }
                        3 -> { // ServerCutText
                            input.readByte(); input.readByte(); input.readByte()
                            val len = input.readInt().coerceIn(0, 65536)
                            val txt = ByteArray(len)
                            input.readFully(txt)
                            _clipboardText.value = String(txt, StandardCharsets.ISO_8859_1)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "VNC connection closed"
                onLog("VNC error: $msg")
                _state.value = VncConnectionState.Error(msg)
            } finally {
                closeSocketQuietly()
            }
        }
    }

    private fun allocateFramebuffer(width: Int, height: Int) {
        framebuffer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    private suspend fun requestFramebufferUpdate(incremental: Boolean, width: Int, height: Int) =
        withContext(Dispatchers.IO) {
            val out = output ?: return@withContext
            synchronized(writeLock) {
                out.writeByte(3)
                out.writeByte(if (incremental) 1 else 0)
                out.writeShort(0)
                out.writeShort(0)
                out.writeShort(width)
                out.writeShort(height)
                out.flush()
            }
        }

    fun requestFullRefresh() {
        val ch = writeChannel ?: return
        ch.trySend {
            val bmp = framebuffer ?: return@trySend
            requestFramebufferUpdate(incremental = false, width = bmp.width, height = bmp.height)
        }
    }

    private fun writeKeyPacket(out: DataOutputStream, keySym: Int, down: Boolean) {
        synchronized(writeLock) {
            out.writeByte(4)
            out.writeByte(if (down) 1 else 0)
            out.writeShort(0)
            out.writeInt(keySym)
            out.flush()
        }
    }

    fun sendPointerEvent(scope: CoroutineScope, x: Int, y: Int, buttonMask: Int) {
        val ch = writeChannel ?: return
        ch.trySend {
            val out = output ?: return@trySend
            val bmp = framebuffer ?: return@trySend
            synchronized(writeLock) {
                out.writeByte(5)
                out.writeByte(buttonMask and 0xFF)
                out.writeShort(x.coerceIn(0, bmp.width - 1))
                out.writeShort(y.coerceIn(0, bmp.height - 1))
                out.flush()
            }
        }
    }

    fun sendKey(scope: CoroutineScope, keySym: Int, down: Boolean) {
        val ch = writeChannel ?: return
        ch.trySend {
            val out = output ?: return@trySend
            writeKeyPacket(out, keySym, down)
        }
    }

    fun tapKey(scope: CoroutineScope, keySym: Int) {
        val ch = writeChannel ?: return
        ch.trySend {
            val out = output ?: return@trySend
            writeKeyPacket(out, keySym, true)
            delay(30)
            writeKeyPacket(out, keySym, false)
        }
    }

    fun sendKeyCombo(scope: CoroutineScope, modifiers: List<Int>, keySym: Int) {
        val ch = writeChannel ?: return
        ch.trySend {
            val out = output ?: return@trySend
            modifiers.forEach { mod -> writeKeyPacket(out, mod, true) }
            delay(15)
            writeKeyPacket(out, keySym, true)
            delay(30)
            writeKeyPacket(out, keySym, false)
            delay(15)
            modifiers.asReversed().forEach { mod -> writeKeyPacket(out, mod, false) }
        }
    }

    fun sendClipboard(scope: CoroutineScope, text: String) {
        val ch = writeChannel ?: return
        ch.trySend {
            val out = output ?: return@trySend
            val bytes = text.toByteArray(StandardCharsets.ISO_8859_1)
            synchronized(writeLock) {
                out.writeByte(6)
                out.writeByte(0); out.writeByte(0); out.writeByte(0)
                out.writeInt(bytes.size)
                out.write(bytes)
                out.flush()
            }
        }
    }

    fun disconnect() {
        writeChannel?.close()
        writeChannel = null
        writerJob?.cancel()
        writerJob = null
        readerJob?.cancel()
        readerJob = null
        closeSocketQuietly()
        logCallback = null
        if (_state.value !is VncConnectionState.Disconnected) {
            _state.value = VncConnectionState.Disconnected
        }
    }

    private fun closeSocketQuietly() {
        try { output?.close() } catch (_: Exception) { }
        try { socket?.close() } catch (_: Exception) { }
        output = null
        socket = null
    }

    // Standard RFB VNCAuth uses bit-reversed DES key bytes
    private fun encryptVncChallenge(password: String, challenge: ByteArray): ByteArray {
        val keyBytes = ByteArray(8)
        val pwdBytes = password.toByteArray(StandardCharsets.ISO_8859_1)
        for (i in 0 until 8) {
            val b = if (i < pwdBytes.size) pwdBytes[i].toInt() and 0xFF else 0
            keyBytes[i] = reverseBits(b).toByte()
        }
        val cipher = Cipher.getInstance("DES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "DES"))
        return cipher.doFinal(challenge)
    }

    private fun reverseBits(b: Int): Int {
        var input = b
        var output = 0
        for (i in 0 until 8) {
            output = (output shl 1) or (input and 1)
            input = input ushr 1
        }
        return output
    }
}

object X11KeySyms {
    const val BACKSPACE = 0xFF08
    const val TAB = 0xFF09
    const val RETURN = 0xFF0D
    const val PAUSE = 0xFF13
    const val ESCAPE = 0xFF1B
    const val DELETE = 0xFFFF
    const val HOME = 0xFF50
    const val LEFT = 0xFF51
    const val UP = 0xFF52
    const val RIGHT = 0xFF53
    const val DOWN = 0xFF54
    const val PAGE_UP = 0xFF55
    const val PAGE_DOWN = 0xFF56
    const val END = 0xFF57
    const val PRINT = 0xFF61
    const val INSERT = 0xFF63
    const val MENU = 0xFF67
    const val SPACE = 0x0020
    const val SHIFT_L = 0xFFE1
    const val SHIFT_R = 0xFFE2
    const val CTRL_L = 0xFFE3
    const val CTRL_R = 0xFFE4
    const val CAPS_LOCK = 0xFFE5
    const val ALT_L = 0xFFE9
    const val ALT_R = 0xFFEA
    const val SUPER_L = 0xFFEB
    const val SUPER_R = 0xFFEC
    const val F1 = 0xFFBE
    fun fKey(num: Int): Int = F1 + (num.coerceIn(1, 12) - 1)
    fun fromChar(c: Char): Int = when (c) {
        '\n', '\r' -> RETURN
        '\t' -> TAB
        '\b' -> BACKSPACE
        else -> c.code
    }
}
