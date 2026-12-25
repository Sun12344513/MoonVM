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
import java.util.UUID

enum class AppAuthProvider {
    LOCAL, GOOGLE
}

data class AppUserAccount(
    val uid: String,
    val username: String,
    val email: String = "",
    val provider: AppAuthProvider,
    val passwordHash: String = "",
    val passwordSalt: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class AppSession(
    val uid: String,
    val username: String,
    val email: String,
    val provider: AppAuthProvider
)

/**
 * MoonVM app account store.
 * - Cloud sign-in uses Firebase Google Sign-In (Credential Manager) and asks for a username only once.
 * - Local app accounts require: Username (3..20 chars), Email (valid & unique), and Password (min 6 chars),
 *   stored strictly as a salted SHA-256 hash.
 */
class AppAccountStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val rng = SecureRandom()

    private val _accounts = MutableStateFlow(loadAccounts())
    val accounts: StateFlow<List<AppUserAccount>> = _accounts.asStateFlow()

    private val _activeSession = MutableStateFlow(loadSession())
    val activeSession: StateFlow<AppSession?> = _activeSession.asStateFlow()

    fun isUsernameTaken(username: String, excludeUid: String? = null): Boolean {
        val clean = username.trim()
        return _accounts.value.any {
            it.uid != excludeUid && it.username.equals(clean, ignoreCase = true)
        }
    }

    fun isEmailTaken(email: String, excludeUid: String? = null): Boolean {
        val clean = email.trim()
        if (clean.isEmpty()) return false
        return _accounts.value.any {
            it.uid != excludeUid && it.email.equals(clean, ignoreCase = true)
        }
    }

    fun findByIdentifier(identifier: String): AppUserAccount? {
        val clean = identifier.trim()
        return _accounts.value.firstOrNull {
            it.username.equals(clean, ignoreCase = true) ||
                (it.email.isNotBlank() && it.email.equals(clean, ignoreCase = true))
        }
    }

    fun generateEmailOtp(): String = (rng.nextInt(900_000) + 100_000).toString()

    /** Creates a local app account. Username (3..20), Email, and Password (min 6) are all REQUIRED. */
    fun registerLocal(username: String, email: String, password: String): Result<AppSession> {
        val cleanUser = username.trim()
        val cleanEmail = email.trim()
        val uCheck = AccountValidator.validateUsername(cleanUser)
        if (!uCheck.valid) return Result.failure(IllegalArgumentException(uCheck.error ?: "Invalid username"))
        if (isUsernameTaken(cleanUser)) {
            return Result.failure(IllegalArgumentException("Username '$cleanUser' is already taken."))
        }
        val eErr = AccountValidator.validateEmail(cleanEmail)
        if (eErr != null) return Result.failure(IllegalArgumentException(eErr))
        if (isEmailTaken(cleanEmail)) {
            return Result.failure(IllegalArgumentException("Email '$cleanEmail' is already registered."))
        }
        if (password.isBlank()) {
            return Result.failure(IllegalArgumentException("Password is required."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }

        val salt = Base64.encodeToString(ByteArray(16).also { rng.nextBytes(it) }, Base64.NO_WRAP)
        val hash = hashPassword(password, salt)

        val account = AppUserAccount(
            uid = "local_" + UUID.randomUUID().toString().take(12),
            username = cleanUser,
            email = cleanEmail,
            provider = AppAuthProvider.LOCAL,
            passwordHash = hash,
            passwordSalt = salt
        )
        val next = _accounts.value + account
        saveAccounts(next)
        _accounts.value = next

        val session = AppSession(account.uid, account.username, account.email, AppAuthProvider.LOCAL)
        setSession(session)
        return Result.success(session)
    }

    /** Signs into a local app account by username OR email. Password is always required. */
    fun signInLocal(identifier: String, password: String): Result<AppSession> {
        val clean = identifier.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Enter your username or email."))
        if (password.isEmpty()) return Result.failure(IllegalArgumentException("Enter your password."))

        val acc = findByIdentifier(clean)
            ?: return Result.failure(IllegalArgumentException("Account not found."))
        if (acc.provider == AppAuthProvider.GOOGLE) {
            return Result.failure(IllegalArgumentException("Use Sign in with Google for this account."))
        }
        if (acc.passwordHash.isEmpty()) {
            return Result.failure(IllegalArgumentException("Please register a new account with a password."))
        }
        if (hashPassword(password, acc.passwordSalt) != acc.passwordHash) {
            return Result.failure(IllegalArgumentException("Incorrect password."))
        }
        val session = AppSession(acc.uid, acc.username, acc.email, AppAuthProvider.LOCAL)
        setSession(session)
        return Result.success(session)
    }

    fun updateUsername(uid: String, newUsername: String): Result<AppSession> {
        val cleanUser = newUsername.trim()
        val check = AccountValidator.validateUsername(cleanUser)
        if (!check.valid) return Result.failure(IllegalArgumentException(check.error ?: "Invalid username"))
        if (isUsernameTaken(cleanUser, excludeUid = uid)) {
            return Result.failure(IllegalArgumentException("Username '$cleanUser' is already taken."))
        }
        val existing = _accounts.value.firstOrNull { it.uid == uid }
        if (existing != null) {
            val updated = existing.copy(username = cleanUser)
            val next = _accounts.value.map { if (it.uid == uid) updated else it }
            saveAccounts(next)
            _accounts.value = next
            if (existing.provider == AppAuthProvider.GOOGLE) {
                prefs.edit().putString("google_user_$uid", cleanUser).apply()
            }
            val session = AppSession(updated.uid, updated.username, updated.email, updated.provider)
            if (_activeSession.value?.uid == uid) setSession(session)
            return Result.success(session)
        } else {
            // Google user without local record yet
            prefs.edit().putString("google_user_$uid", cleanUser).apply()
            val cur = _activeSession.value
            val session = AppSession(uid, cleanUser, cur?.email.orEmpty(), AppAuthProvider.GOOGLE)
            setSession(session)
            return Result.success(session)
        }
    }

    fun updatePassword(uid: String, currentPassword: String, newPassword: String): Result<Unit> {
        val acc = _accounts.value.firstOrNull { it.uid == uid }
            ?: return Result.failure(IllegalArgumentException("Account not found."))
        if (acc.provider == AppAuthProvider.GOOGLE) {
            return Result.failure(IllegalArgumentException("Manage password in your Google account."))
        }
        if (acc.passwordHash.isNotEmpty() && hashPassword(currentPassword, acc.passwordSalt) != acc.passwordHash) {
            return Result.failure(IllegalArgumentException("Current password is incorrect."))
        }
        if (newPassword.length < 6) {
            return Result.failure(IllegalArgumentException("New password must be at least 6 characters."))
        }
        val salt = Base64.encodeToString(ByteArray(16).also { rng.nextBytes(it) }, Base64.NO_WRAP)
        val hash = hashPassword(newPassword, salt)
        val next = _accounts.value.map {
            if (it.uid == uid) it.copy(passwordHash = hash, passwordSalt = salt) else it
        }
        saveAccounts(next)
        _accounts.value = next
        return Result.success(Unit)
    }

    fun updateEmail(uid: String, newEmail: String): Result<AppSession> {
        val cleanEmail = newEmail.trim()
        val eErr = AccountValidator.validateEmail(cleanEmail)
        if (eErr != null) return Result.failure(IllegalArgumentException(eErr))
        if (isEmailTaken(cleanEmail, excludeUid = uid)) {
            return Result.failure(IllegalArgumentException("Email '$cleanEmail' is already registered."))
        }
        val acc = _accounts.value.firstOrNull { it.uid == uid }
            ?: return Result.failure(IllegalArgumentException("Account not found."))
        val updated = acc.copy(email = cleanEmail)
        val next = _accounts.value.map { if (it.uid == uid) updated else it }
        saveAccounts(next)
        _accounts.value = next
        val session = AppSession(updated.uid, updated.username, updated.email, updated.provider)
        if (_activeSession.value?.uid == uid) setSession(session)
        return Result.success(session)
    }

    fun getGoogleUsername(googleUid: String): String? =
        prefs.getString("google_user_$googleUid", null)?.takeIf { it.isNotBlank() }

    fun saveGoogleUsername(googleUid: String, email: String, username: String): Result<AppSession> {
        val cleanUser = username.trim()
        val uCheck = AccountValidator.validateUsername(cleanUser)
        if (!uCheck.valid) return Result.failure(IllegalArgumentException(uCheck.error ?: "Invalid username"))
        if (isUsernameTaken(cleanUser, excludeUid = googleUid)) {
            return Result.failure(IllegalArgumentException("Username '$cleanUser' is already taken."))
        }

        val existing = _accounts.value.firstOrNull { it.uid == googleUid }
        val next = if (existing != null) {
            _accounts.value.map { if (it.uid == googleUid) it.copy(username = cleanUser, email = email) else it }
        } else {
            _accounts.value + AppUserAccount(
                uid = googleUid,
                username = cleanUser,
                email = email.trim(),
                provider = AppAuthProvider.GOOGLE
            )
        }
        saveAccounts(next)
        _accounts.value = next
        prefs.edit().putString("google_user_$googleUid", cleanUser).apply()

        val session = AppSession(googleUid, cleanUser, email.trim(), AppAuthProvider.GOOGLE)
        setSession(session)
        return Result.success(session)
    }

    fun signOut() {
        setSession(null)
    }

    fun deleteAccount(uid: String) {
        val next = _accounts.value.filterNot { it.uid == uid }
        saveAccounts(next)
        _accounts.value = next
        prefs.edit().remove("google_user_$uid").apply()
        if (_activeSession.value?.uid == uid) {
            setSession(null)
        }
    }

    private fun setSession(session: AppSession?) {
        _activeSession.value = session
        if (session == null) {
            prefs.edit().remove(KEY_SESSION).apply()
        } else {
            val obj = JSONObject()
                .put("uid", session.uid)
                .put("username", session.username)
                .put("email", session.email)
                .put("provider", session.provider.name)
            prefs.edit().putString(KEY_SESSION, obj.toString()).apply()
        }
    }

    private fun loadSession(): AppSession? {
        val raw = prefs.getString(KEY_SESSION, null) ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val provider = AppAuthProvider.entries.firstOrNull { it.name == o.optString("provider") }
                ?: AppAuthProvider.LOCAL
            AppSession(
                uid = o.getString("uid"),
                username = o.getString("username"),
                email = o.optString("email"),
                provider = provider
            )
        }.getOrNull()
    }

    private fun hashPassword(password: String, saltBase64: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(saltBase64.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(md.digest(password.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun loadAccounts(): List<AppUserAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val provider = AppAuthProvider.entries.firstOrNull { it.name == o.optString("provider") }
                    ?: AppAuthProvider.LOCAL
                AppUserAccount(
                    uid = o.getString("uid"),
                    username = o.getString("username"),
                    email = o.optString("email"),
                    provider = provider,
                    passwordHash = o.optString("passwordHash"),
                    passwordSalt = o.optString("passwordSalt"),
                    createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis())
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveAccounts(list: List<AppUserAccount>) {
        val arr = JSONArray()
        list.forEach { acc ->
            arr.put(
                JSONObject()
                    .put("uid", acc.uid)
                    .put("username", acc.username)
                    .put("email", acc.email)
                    .put("provider", acc.provider.name)
                    .put("passwordHash", acc.passwordHash)
                    .put("passwordSalt", acc.passwordSalt)
                    .put("createdAtMs", acc.createdAtMs)
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "moonvm_app_accounts"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_SESSION = "active_session_json"
    }
}
