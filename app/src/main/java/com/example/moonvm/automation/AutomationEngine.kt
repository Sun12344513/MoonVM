package com.example.moonvm.automation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class AutomationTaskStatus(val label: String) {
    PENDING("Pending"),
    RUNNING("Running"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

enum class AutomationTaskType(val label: String, val requiresConfirmation: Boolean) {
    ENV_AUDIT("Environment Audit", false),
    PORT_CHECK("Port Conflict Scan", false),
    QEMU_CAPABILITIES("QEMU Capabilities Probe", false),
    INIT_STORAGE("Initialize Storage Directories", true),
    INSTALL_DEPS("Check / Install Dependencies", true),
    VM_PREFLIGHT("VM Pre-flight Check", false),
    VM_LIFECYCLE("VM Lifecycle Action", false),
    SNAPSHOT_OP("Snapshot Operation", false),
    DISK_OP("Virtual Disk Operation", true),
    SERVICE_RECOVERY("Service Recovery Check", false)
}

data class AutomationTask(
    val id: String,
    val type: AutomationTaskType,
    val title: String,
    val target: String,
    val status: AutomationTaskStatus = AutomationTaskStatus.PENDING,
    val completedSteps: Int = 0,
    val totalSteps: Int = 1,
    val currentStepLabel: String = "Queued",
    val startedAt: String = "—",
    val finishedAt: String = "—",
    val logs: List<String> = emptyList(),
    val errorMessage: String? = null
) {
    val progressFraction: Float
        get() = if (totalSteps <= 0) 0f else (completedSteps.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
}

class AutomationTaskContext(
    private val taskId: String,
    private val engine: AutomationEngine
) {
    fun advanceStep(completed: Int, label: String, logLine: String? = null) {
        engine.updateProgress(taskId, completed, label, logLine)
    }

    fun log(message: String) {
        engine.appendLog(taskId, message)
    }
}

/**
 * Dedicated Automation Engine managing real background operations with exact
 * step-based progress (no fabricated percentages), logs, cancellation, and error capture.
 */
class AutomationEngine {

    private val _tasks = MutableStateFlow<List<AutomationTask>>(emptyList())
    val tasks: StateFlow<List<AutomationTask>> = _tasks.asStateFlow()

    private val jobs = ConcurrentHashMap<String, Job>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun now(): String = timeFmt.format(Date())

    fun launchTask(
        scope: CoroutineScope,
        type: AutomationTaskType,
        title: String,
        target: String,
        totalSteps: Int,
        onError: (title: String, detail: String) -> Unit = { _, _ -> },
        block: suspend (AutomationTaskContext) -> String
    ): String {
        val id = UUID.randomUUID().toString()
        val safeTotal = totalSteps.coerceAtLeast(1)
        val initial = AutomationTask(
            id = id,
            type = type,
            title = title,
            target = target,
            status = AutomationTaskStatus.RUNNING,
            completedSteps = 0,
            totalSteps = safeTotal,
            currentStepLabel = "Starting...",
            startedAt = now(),
            logs = listOf("[${now()}] Task started: $title ($target)")
        )
        prependTask(initial)

        val ctx = AutomationTaskContext(id, this)
        val job = scope.launch {
            try {
                val summary = block(ctx)
                finishTask(id, AutomationTaskStatus.COMPLETED, safeTotal, summary, null)
            } catch (_: CancellationException) {
                finishTask(id, AutomationTaskStatus.CANCELLED, null, "Cancelled by user", null)
            } catch (e: Exception) {
                val err = e.localizedMessage ?: "Task failed unexpectedly"
                finishTask(id, AutomationTaskStatus.FAILED, null, "Failed", err)
                onError(title, err)
            } finally {
                jobs.remove(id)
            }
        }
        jobs[id] = job
        return id
    }

    fun cancelTask(taskId: String) {
        jobs[taskId]?.cancel()
        jobs.remove(taskId)
        updateTask(taskId) { task ->
            if (task.status == AutomationTaskStatus.RUNNING || task.status == AutomationTaskStatus.PENDING) {
                task.copy(
                    status = AutomationTaskStatus.CANCELLED,
                    currentStepLabel = "Cancelled",
                    finishedAt = now(),
                    logs = task.logs + "[${now()}] Cancellation requested by user"
                )
            } else task
        }
    }

    fun clearFinished() {
        _tasks.value = _tasks.value.filter {
            it.status == AutomationTaskStatus.RUNNING || it.status == AutomationTaskStatus.PENDING
        }
    }

    internal fun updateProgress(taskId: String, completed: Int, label: String, logLine: String?) {
        updateTask(taskId) { task ->
            val clamped = completed.coerceIn(0, task.totalSteps)
            val updatedLogs = if (!logLine.isNullOrBlank()) {
                (task.logs + "[${now()}] $logLine").takeLast(MAX_LOGS_PER_TASK)
            } else task.logs
            task.copy(
                completedSteps = clamped,
                currentStepLabel = label,
                logs = updatedLogs
            )
        }
    }

    internal fun appendLog(taskId: String, message: String) {
        updateTask(taskId) { task ->
            task.copy(logs = (task.logs + "[${now()}] $message").takeLast(MAX_LOGS_PER_TASK))
        }
    }

    private fun finishTask(
        taskId: String,
        status: AutomationTaskStatus,
        completedOverride: Int?,
        label: String,
        error: String?
    ) {
        updateTask(taskId) { task ->
            val line = when (status) {
                AutomationTaskStatus.COMPLETED -> "[${now()}] COMPLETED: $label"
                AutomationTaskStatus.CANCELLED -> "[${now()}] CANCELLED: $label"
                AutomationTaskStatus.FAILED -> "[${now()}] FAILED: ${error ?: label}"
                else -> "[${now()}] $label"
            }
            task.copy(
                status = status,
                completedSteps = completedOverride ?: task.completedSteps,
                currentStepLabel = label,
                finishedAt = now(),
                errorMessage = error,
                logs = (task.logs + line).takeLast(MAX_LOGS_PER_TASK)
            )
        }
    }

    @Synchronized
    private fun prependTask(task: AutomationTask) {
        _tasks.value = (listOf(task) + _tasks.value).take(MAX_TASKS)
    }

    @Synchronized
    private fun updateTask(taskId: String, transform: (AutomationTask) -> AutomationTask) {
        _tasks.value = _tasks.value.map { if (it.id == taskId) transform(it) else it }
    }

    companion object {
        private const val MAX_TASKS = 80
        private const val MAX_LOGS_PER_TASK = 120
    }
}
