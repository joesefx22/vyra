package com.focusclass.app.data.repository

import com.focusclass.app.data.model.UserProfile
import com.focusclass.app.data.model.UserRole
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val supabase: SupabaseClient
) {
    val sessionStatus: StateFlow<SessionStatus>
        get() = supabase.auth.sessionStatus

    fun currentUserId(): String? = supabase.auth.currentUserOrNull()?.id

    fun isLoggedIn(): Boolean = currentUserId() != null

    suspend fun signIn(
        email: String,
        password: String
    ): Result<UserProfile> = runCatching {
        val cleanEmail = email.trim().lowercase()
        require(cleanEmail.isNotBlank()) { "يرجى إدخال البريد الإلكتروني" }
        require(password.length >= 6) { "كلمة المرور يجب أن تكون 6 أحرف على الأقل" }

        supabase.auth.signInWith(Email) {
            this.email = cleanEmail
            this.password = password
        }

        fetchCurrentProfileInternal()
    }.recoverCatching { throw mapAuthError(it) }

    suspend fun signUp(
        fullName: String,
        email: String,
        password: String,
        role: UserRole
    ): Result<UserProfile> = runCatching {
        val cleanName = fullName.trim()
        val cleanEmail = email.trim().lowercase()

        require(cleanName.length >= 2) { "يرجى إدخال الاسم الكامل" }
        require(cleanEmail.contains("@")) { "صيغة البريد الإلكتروني غير صحيحة" }
        require(password.length >= 6) { "كلمة المرور يجب أن تكون 6 أحرف على الأقل" }

        supabase.auth.signUpWith(Email) {
            this.email = cleanEmail
            this.password = password
            data = buildJsonObject {
                put("full_name", cleanName)
                put("role", role.name)
            }
        }

        if (supabase.auth.currentUserOrNull() == null) {
            error("تم إنشاء الحساب. يرجى تأكيد البريد الإلكتروني ثم تسجيل الدخول.")
        }

        delay(250L)
        fetchCurrentProfileInternal()
    }.recoverCatching { throw mapAuthError(it) }

    suspend fun getCurrentProfile(): Result<UserProfile> = runCatching {
        fetchCurrentProfileInternal()
    }.recoverCatching { throw mapAuthError(it) }

    suspend fun signOut(): Result<Unit> = runCatching {
        supabase.auth.signOut()
    }

    private suspend fun fetchCurrentProfileInternal(): UserProfile {
        val uid = currentUserId() ?: error("المستخدم غير مسجل الدخول")
        return supabase.postgrest
            .from("profiles")
            .select {
                filter { eq("id", uid) }
            }
            .decodeSingle<UserProfile>()
    }

    private fun mapAuthError(error: Throwable): Throwable {
        val raw = error.message.orEmpty()
        val friendly = when {
            raw.contains("Invalid login credentials", ignoreCase = true) ->
                "البريد الإلكتروني أو كلمة المرور غير صحيحة"
            raw.contains("User already registered", ignoreCase = true) ->
                "هذا البريد الإلكتروني مسجل مسبقاً، جرب تسجيل الدخول"
            raw.contains("Email not confirmed", ignoreCase = true) ->
                "يرجى تأكيد بريدك الإلكتروني أولاً"
            raw.contains("Unable to resolve host", ignoreCase = true) ||
                raw.contains("timeout", ignoreCase = true) ->
                "تحقق من اتصال الإنترنت وحاول مرة أخرى"
            else -> raw.ifBlank { "حدث خطأ غير متوقع أثناء المصادقة" }
        }
        return IllegalStateException(friendly, error)
    }
}
