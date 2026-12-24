package com.example.moonvm.localapi

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import androidx.core.content.ContextCompat

data class TermuxEnvStatus(
    val termuxInstalled: Boolean,
    val runCommandPermissionGranted: Boolean,
    val androidVersion: String,
    val cpuArch: String,
    val freeStorageGb: Long,
    val detail: String
)

/**
 * Real Termux integration bridge.
 * Never claims installation succeeded unless the local Automation Server responds on /api/health.
 */
object TermuxBridge {
    const val TERMUX_PACKAGE = "com.termux"
    const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"
    private const val RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND"
    private const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"

    fun inspectDevice(context: Context): TermuxEnvStatus {
        val installed = try {
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
        val permGranted = ContextCompat.checkSelfPermission(
            context,
            RUN_COMMAND_PERMISSION
        ) == PackageManager.PERMISSION_GRANTED

        val freeGb = try {
            val st = StatFs(Environment.getDataDirectory().path)
            (st.availableBlocksLong * st.blockSizeLong) / (1024L * 1024L * 1024L)
        } catch (_: Exception) { 0L }

        val detail = when {
            !installed -> "Termux is not installed. Install Termux from F-Droid or GitHub Releases to host local QEMU VMs."
            !permGranted -> "Termux detected. Grant 'Run commands in Termux environment' permission in Android App Settings and add 'allow-external-apps = true' in ~/.termux/termux.properties."
            else -> "Termux detected and RUN_COMMAND permission granted."
        }

        return TermuxEnvStatus(
            termuxInstalled = installed,
            runCommandPermissionGranted = permGranted,
            androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            cpuArch = Build.SUPPORTED_ABIS.firstOrNull() ?: "N/A",
            freeStorageGb = freeGb,
            detail = detail
        )
    }

    /**
     * Attempts to run a script inside Termux via its official RUN_COMMAND Intent service.
     * Returns failure honestly if Termux is missing or permission is denied.
     */
    fun dispatchTermuxBootstrap(context: Context, scriptContent: String): Result<String> {
        val status = inspectDevice(context)
        if (!status.termuxInstalled) {
            return Result.failure(IllegalStateException("Termux is not installed on this device."))
        }
        if (!status.runCommandPermissionGranted) {
            return Result.failure(IllegalStateException("Missing com.termux.permission.RUN_COMMAND permission. Use the one-line bootstrap command below inside Termux."))
        }
        return try {
            val intent = Intent(RUN_COMMAND_ACTION).apply {
                setClassName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
                putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", scriptContent))
                putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            Result.success("Dispatched MoonVM setup command to Termux. Waiting for Automation Server on 127.0.0.1:7788...")
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Termux blocked external command: ${e.message}. Ensure 'allow-external-apps = true' is set in ~/.termux/termux.properties."))
        }
    }

    fun openTermuxApp(context: Context): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    fun openTermuxDownloadPage(context: Context) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun dispatchTermuxCommand(context: Context, command: String): Result<String> =
        dispatchTermuxBootstrap(context, command)

    const val ONE_LINE_BOOTSTRAP_CMD =
        "mkdir -p ~/MoonVM/{VirtualDisks,ISOs,Snapshots,Backups,logs,config,server,scripts} && pkg update -y && pkg install -y nodejs-lts qemu-utils qemu-common qemu-system-aarch64-headless curl netcat-openbsd openssh && echo '[MoonVM] Packages ready. Now tap Deploy Scripts inside MoonVM Auto Setup.'"
}
