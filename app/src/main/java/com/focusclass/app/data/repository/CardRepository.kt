package com.focusclass.app.data.repository

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class TeacherCardRow(
    val id: String,
    @SerialName("teacher_id") val teacherId: String,
    val label: String = "كارت المدرس",
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("created_at") val createdAt: String? = null
)

@Singleton
class CardRepository @Inject constructor(
    private val supabase: SupabaseClient
) {
    suspend fun registerCard(
        rawCardToken: String,
        label: String = "الكارت الأساسي"
    ): Result<String> = runCatching {
        val params = buildJsonObject {
            put("p_raw_token", rawCardToken.trim())
            put("p_label", label.trim().ifBlank { "الكارت الأساسي" })
        }
        supabase.postgrest
            .rpc("register_teacher_card", params)
            .decodeAs<String>()
    }

    suspend fun getActiveCard(): Result<TeacherCardRow?> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: return@runCatching null
        supabase.postgrest
            .from("teacher_cards")
            .select {
                filter {
                    eq("teacher_id", uid)
                    eq("is_active", true)
                }
                order("created_at", Order.DESCENDING)
                limit(1)
            }
            .decodeSingleOrNull<TeacherCardRow>()
    }

    suspend fun deactivateActiveCards(): Result<Unit> = runCatching {
        val uid = supabase.auth.currentUserOrNull()?.id ?: error("يجب تسجيل الدخول أولاً")
        val payload = buildJsonObject {
            put("is_active", false)
        }
        supabase.postgrest
            .from("teacher_cards")
            .update(payload) {
                filter {
                    eq("teacher_id", uid)
                    eq("is_active", true)
                }
            }
    }
}
