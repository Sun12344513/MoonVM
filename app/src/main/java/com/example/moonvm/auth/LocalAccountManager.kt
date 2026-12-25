package com.example.moonvm.auth

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

enum class MoonVmAccountRole(val cliName: String, val label: String, val description: String) {
    USER("user", "User", "Standard guest OS account inside a Virtual Machine"),
    ADMINISTRATOR("administrator", "Administrator", "Guest OS account with sudo / admin privileges inside a VM"),
    ROOT("root", "Root", "Superuser (root) account identity inside a VM shell")
}

data class LocalAccount(
    val id: String,
    val username: String,
    val email: String,
    val role: MoonVmAccountRole,
    val passwordHash: String,
    val passwordSalt: String,
    val verified: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
    val vmId: String = ""
) {
    val hasPassword: Boolean
        get() = passwordHash.isNotEmpty()

    fun buildGuestProvisionCommand(passwordPlaceholder: String = "<YOUR_PASSWORD>"): String = when (role) {
        MoonVmAccountRole.ROOT ->
            if (hasPassword) "echo \"root:$passwordPlaceholder\" | sudo chpasswd && echo \"[OK] root password updated\""
            else "sudo passwd -d root && echo \"[OK] root password cleared\""
        MoonVmAccountRole.ADMINISTRATOR ->
            if (hasPassword) "sudo useradd -m -s /bin/bash \"$username\" && echo \"$username:$passwordPlaceholder\" | sudo chpasswd && (sudo usermod -aG sudo \"$username\" 2>/dev/null || sudo usermod -aG wheel \"$username\" 2>/dev/null || true) && echo \"[OK] admin '$username' ready\""
            else "sudo useradd -m -s /bin/bash \"$username\" && sudo passwd -d \"$username\" && (sudo usermod -aG sudo \"$username\" 2>/dev/null || sudo usermod -aG wheel \"$username\" 2>/dev/null || true) && echo \"[OK] admin '$username' ready (no password)\""
        MoonVmAccountRole.USER ->
            if (hasPassword) "sudo useradd -m -s /bin/bash \"$username\" && echo \"$username:$passwordPlaceholder\" | sudo chpasswd && echo \"[OK] user '$username' ready\""
            else "sudo useradd -m -s /bin/bash \"$username\" && sudo passwd -d \"$username\" && echo \"[OK] user '$username' ready (no password)\""
    }
}

data class UsernameCheckResult(
    val valid: Boolean,
    val error: String? = null
)

object AccountValidator {
    private val usernameRegex = Regex("^(?=[A-Za-z0-9_]{3,20}$)[A-Za-z0-9]+(?:_[A-Za-z0-9]+)?$")
    private val emailRegex = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")

    fun validateUsername(raw: String): UsernameCheckResult {
        val u = raw.trim()
        return when {
            u.isEmpty() -> UsernameCheckResult(false, "Username is required")
            u.length < 3 -> UsernameCheckResult(false, "Minimum 3 characters")
            u.length > 20 -> UsernameCheckResult(false, "Maximum 20 characters")
            u.any { !it.isLetterOrDigit() || it.code > 127 } && u.any { it != '_' && (!it.isLetterOrDigit() || it.code > 127) } ->
                UsernameCheckResult(false, "Use A-Z, a-z, 0-9, and one '_'")
            u.startsWith("_") -> UsernameCheckResult(false, "Cannot start with '_'")
            u.endsWith("_") -> UsernameCheckResult(false, "Cannot end with '_'")
            u.count { it == '_' } > 1 -> UsernameCheckResult(false, "Only one '_' allowed")
            !usernameRegex.matches(u) -> UsernameCheckResult(false, "Invalid username format")
            else -> UsernameCheckResult(true, null)
        }
    }

    fun validateEmail(raw: String): String? {
        val e = raw.trim()
        return if (emailRegex.matches(e)) null else "Enter a valid email address"
    }

    fun generateCaptcha(length: Int = 6): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rng = SecureRandom()
        return buildString {
            repeat(length) {
                append(alphabet[rng.nextInt(alphabet.length)])
            }
        }
    }
}

/**
 * Per-VM guest OS account store supporting Root, Administrator, and User identities.
 * Password is OPTIONAL for VM guest accounts; no email is required.
 * When set, passwords are stored strictly as salted SHA-256 hashes (never plaintext).
 */
class LocalAccountManager(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val rng = SecureRandom()

    private val _accounts = MutableStateFlow(loadAccounts())
    val accounts: StateFlow<List<LocalAccount>> = _accounts.asStateFlow()

    private val _activeAccountId = MutableStateFlow(prefs.getString(KEY_ACTIVE_ID, null))
    val activeAccountId: StateFlow<String?> = _activeAccountId.asStateFlow()

    fun activeAccount(): LocalAccount? {
        val list = _accounts.value
        val activeId = _activeAccountId.value
        return list.firstOrNull { it.id == activeId } ?: list.firstOrNull()
    }

    fun accountsForVm(vmId: String): List<LocalAccount> =
        _accounts.value.filter { it.vmId == vmId }

    fun createAccount(
        username: String,
        email: String = "",
        password: String,
        role: MoonVmAccountRole,
        vmId: String = ""
    ): Result<LocalAccount> {
        val cleanUser = username.trim()
        val cleanEmail = email.trim()
        val cleanVmId = vmId.trim()
        val userCheck = AccountValidator.validateUsername(cleanUser)
        if (!userCheck.valid) return Result.failure(IllegalArgumentException(userCheck.error ?: "Invalid username"))
        if (cleanEmail.isNotEmpty()) {
            val emailErr = AccountValidator.validateEmail(cleanEmail)
            if (emailErr != null) return Result.failure(IllegalArgumentException(emailErr))
        }
        if (password.isNotEmpty() && password.length < 4) {
            return Result.failure(IllegalArgumentException("Password must be at least 4 characters, or leave blank"))
        }
        val sameVm = _accounts.value.filter { it.vmId == cleanVmId }
        if (sameVm.any { it.username.equals(cleanUser, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("Username '$cleanUser' already exists in this VM"))
        }
        if (cleanEmail.isNotEmpty() && sameVm.any { it.email.equals(cleanEmail, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("Email '$cleanEmail' already exists in this VM"))
        }

        val salt = if (password.isNotEmpty()) {
            Base64.encodeToString(ByteArray(16).also { rng.nextBytes(it) }, Base64.NO_WRAP)
        } else ""
        val hash = if (password.isNotEmpty()) hashPassword(password, salt) else ""

        val account = LocalAccount(
            id = "acc_" + java.util.UUID.randomUUID().toString().take(8),
            username = cleanUser,
            email = cleanEmail,
            role = role,
            passwordHash = hash,
            passwordSalt = salt,
            verified = true,
            createdAtMs = System.currentTimeMillis(),
            vmId = cleanVmId
        )
        val next = _accounts.value + account
        saveAccounts(next)
        _accounts.value = next
        setActiveAccount(account.id)
        return Result.success(account)
    }

    fun verifyPassword(account: LocalAccount, password: String): Boolean =
        if (!account.hasPassword) true else hashPassword(password, account.passwordSalt) == account.passwordHash

    fun setActiveAccount(id: String?) {
        _activeAccountId.value = id
        prefs.edit().putString(KEY_ACTIVE_ID, id).apply()
    }

    fun updateRole(accountId: String, role: MoonVmAccountRole) {
        val next = _accounts.value.map { if (it.id == accountId) it.copy(role = role) else it }
        saveAccounts(next)
        _accounts.value = next
    }

    fun deleteAccount(accountId: String) {
        val next = _accounts.value.filterNot { it.id == accountId }
        saveAccounts(next)
        _accounts.value = next
        if (_activeAccountId.value == accountId) {
            setActiveAccount(next.firstOrNull()?.id)
        }
    }

    fun deleteAccountsForVm(vmId: String) {
        val next = _accounts.value.filterNot { it.vmId == vmId }
        saveAccounts(next)
        _accounts.value = next
        if (_activeAccountId.value != null && next.none { it.id == _activeAccountId.value }) {
            setActiveAccount(next.firstOrNull()?.id)
        }
    }

    fun deleteAllAccounts() {
        saveAccounts(emptyList())
        _accounts.value = emptyList()
        setActiveAccount(null)
    }

    private fun hashPassword(password: String, saltBase64: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(saltBase64.toByteArray(Charsets.UTF_8))
        val digest = md.digest(password.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(digest, Base64.NO_WRAP)
    }

    private fun loadAccounts(): List<LocalAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val roleName = o.optString("role", MoonVmAccountRole.USER.name)
                val role = MoonVmAccountRole.entries.firstOrNull { it.name == roleName } ?: MoonVmAccountRole.USER
                LocalAccount(
                    id = o.optString("id"),
                    username = o.optString("username"),
                    email = o.optString("email"),
                    role = role,
                    passwordHash = o.optString("passwordHash"),
                    passwordSalt = o.optString("passwordSalt"),
                    verified = o.optBoolean("verified", true),
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                    vmId = o.optString("vmId", "")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveAccounts(list: List<LocalAccount>) {
        val arr = JSONArray()
        list.forEach { acc ->
            arr.put(
                JSONObject()
                    .put("id", acc.id)
                    .put("username", acc.username)
                    .put("email", acc.email)
                    .put("role", acc.role.name)
                    .put("passwordHash", acc.passwordHash)
                    .put("passwordSalt", acc.passwordSalt)
                    .put("verified", acc.verified)
                    .put("createdAtMs", acc.createdAtMs)
                    .put("vmId", acc.vmId)
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "moonvm_local_accounts"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_ACTIVE_ID = "active_account_id"
    }
}
