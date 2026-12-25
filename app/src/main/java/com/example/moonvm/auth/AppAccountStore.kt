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
    val email: String,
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
 * Local persistent app account registry enabling:
 * - Sign Up with OTP verification before creating the account
 * - Sign In with Email OR Username
 * - Forgot Account / Password recovery (Email -> OTP -> Reset)
 * - One-time Username setup for Google Sign-In (never asked again once saved)
 *
 * Passwords are stored strictly as salted SHA-256 hashes (never plaintext).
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
        return _accounts.value.any {
            it.uid != excludeUid && it.email.equals(clean, ignoreCase = true)
        }
    }

    fun findByEmail(email: String): AppUserAccount? {
        val clean = email.trim()
        return _accounts.value.firstOrNull { it.email.equals(clean, ignoreCase = true) }
    }

    fun findByIdentifier(identifier: String): AppUserAccount? {
        val clean = identifier.trim()
        return _accounts.value.firstOrNull {
            it.email.equals(clean, ignoreCase = true) || it.username.equals(clean, ignoreCase = true)
        }
    }

    fun validateRegistrationDraft(username: String, email: String, password: String): String? {
        val userCheck = AccountValidator.validateUsername(username)
        if (!userCheck.valid) return userCheck.error ?: "Invalid username"
        val emailErr = AccountValidator.validateEmail(email)
        if (emailErr != null) return emailErr
        if (password.length < 6) return "Password must be at least 6 characters."
        if (isUsernameTaken(username)) return "Username '${username.trim()}' is already taken."
        if (isEmailTaken(email)) return "Email '${email.trim()}' is already registered."
        return null
    }

    /** Creates the verified account (call ONLY after OTP passes) and signs the user in immediately. */
    fun registerAfterOtp(username: String, email: String, password: String): Result<AppSession> {
        val err = validateRegistrationDraft(username, email, password)
        if (err != null) return Result.failure(IllegalArgumentException(err))

        val saltBytes = ByteArray(16).also { rng.nextBytes(it) }
        val salt = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
        val hash = hashPassword(password, salt)
        val account = AppUserAccount(
            uid = "local_" + UUID.randomUUID().toString().take(12),
            username = username.trim(),
            email = email.trim(),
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

    /** Authenticates by either Email OR Username. */
    fun signIn(identifier: String, password: String): Result<AppSession> {
        val clean = identifier.trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Enter your email or username."))
        if (password.isEmpty()) return Result.failure(IllegalArgumentException("Enter your password."))

        val acc = findByIdentifier(clean)
            ?: return Result.failure(IllegalArgumentException("Account not found."))
        if (acc.provider == AppAuthProvider.GOOGLE) {
            return Result.failure(IllegalArgumentException("This account uses Sign in with Google."))
        }
        if (hashPassword(password, acc.passwordSalt) != acc.passwordHash) {
            return Result.failure(IllegalArgumentException("Incorrect password."))
        }
        val session = AppSession(acc.uid, acc.username, acc.email, AppAuthProvider.LOCAL)
        setSession(session)
        return Result.success(session)
    }

    /** Resets password and optionally updates username after OTP verification. */
    fun recoverAndReset(email: String, newUsername: String?, newPassword: String): Result<AppSession> {
        val acc = findByEmail(email)
            ?: return Result.failure(IllegalArgumentException("No account found for this email."))
        if (acc.provider == AppAuthProvider.GOOGLE) {
            return Result.failure(IllegalArgumentException("Google accounts are managed via Sign in with Google."))
        }
        if (newPassword.length < 6) {
            return Result.failure(IllegalArgumentException("New password must be at least 6 characters."))
        }
        val finalUsername = newUsername?.trim().takeUnless { it.isNullOrEmpty() } ?: acc.username
        val uCheck = AccountValidator.validateUsername(finalUsername)
        if (!uCheck.valid) return Result.failure(IllegalArgumentException(uCheck.error ?: "Invalid username"))
        if (isUsernameTaken(finalUsername, excludeUid = acc.uid)) {
            return Result.failure(IllegalArgumentException("Username '$finalUsername' is already taken."))
        }

        val saltBytes = ByteArray(16).also { rng.nextBytes(it) }
        val salt = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
        val hash = hashPassword(newPassword, salt)
        val updated = acc.copy(username = finalUsername, passwordHash = hash, passwordSalt = salt)

        val next = _accounts.value.map { if (it.uid == acc.uid) updated else it }
        saveAccounts(next)
        _accounts.value = next

        val session = AppSession(updated.uid, updated.username, updated.email, AppAuthProvider.LOCAL)
        setSession(session)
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
