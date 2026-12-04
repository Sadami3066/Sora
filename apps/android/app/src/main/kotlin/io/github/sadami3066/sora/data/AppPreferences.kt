package io.github.sadami3066.sora.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.sadami3066.sora.runtime.SuperRuntime
import io.github.sadami3066.sora.runtime.SuperRuntimeSettings
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

private val Context.appPreferencesDataStore by preferencesDataStore(name = "app_preferences")

enum class SendWhileRunning {
    STEER,
    QUEUE,
}

enum class ProcessDetail {
    DETAILED,
    COMPACT,
}

data class UiPreferences(
    val autoRetry: Boolean = true,
    val backgroundJobWake: Boolean = true,
    val pinnedWorkspaceIds: Set<String> = emptySet(),
    val chatFontScale: Float = CHAT_FONT_SCALE_DEFAULT,
    val sendWhileRunning: SendWhileRunning = SendWhileRunning.STEER,
    val processDetail: ProcessDetail = ProcessDetail.DETAILED,
    val compactionTriggerPercent: Int = COMPACTION_TRIGGER_DEFAULT,
    val activeChatTarget: String = DEFAULT_CHAT_TARGET,
    val soraAvatarPresetId: String = DEFAULT_SORA_AVATAR_PRESET_ID,
    val superStallTimeoutMinutes: Int = SUPER_STALL_TIMEOUT_DEFAULT_MINUTES,
    val superQuestionTimeoutMinutes: Int = SUPER_QUESTION_TIMEOUT_DEFAULT_MINUTES,
    val superCoalesceWindowMs: Long = SUPER_COALESCE_WINDOW_DEFAULT_MS,
    val superReceiptMaxChars: Int = SUPER_RECEIPT_CHARS_DEFAULT,
) {
    val isSoraActive: Boolean
        get() = activeChatTarget == SORA_CHAT_TARGET

    val activeGroupId: String?
        get() = activeGroupIdFromTarget(activeChatTarget)
}

fun activeGroupIdFromTarget(target: String): String? =
    target.takeIf { it.startsWith(GROUP_CHAT_TARGET_PREFIX) }
        ?.removePrefix(GROUP_CHAT_TARGET_PREFIX)
        ?.takeIf { it.isNotBlank() }

fun groupChatTarget(groupId: String): String = "$GROUP_CHAT_TARGET_PREFIX$groupId"

fun UiPreferences.toSuperRuntimeSettings(): SuperRuntimeSettings = SuperRuntimeSettings(
    stallTimeoutMs = normalizeSuperStallTimeoutMinutes(superStallTimeoutMinutes) * 60_000L,
    questionTimeoutMs = normalizeSuperQuestionTimeoutMinutes(superQuestionTimeoutMinutes) * 60_000L,
    coalesceWindowMs = normalizeSuperCoalesceWindowMs(superCoalesceWindowMs),
    receiptMaxChars = normalizeSuperReceiptMaxChars(superReceiptMaxChars),
)

const val SORA_CHAT_TARGET = SuperRuntime.SORA_TIMER_TARGET
const val DEFAULT_CHAT_TARGET = "home"
const val GROUP_CHAT_TARGET_PREFIX = "group:"
const val DEFAULT_SORA_AVATAR_PRESET_ID = "01-star"

const val CHAT_FONT_SCALE_MIN = 0.85f
const val CHAT_FONT_SCALE_MAX = 1.4f
const val CHAT_FONT_SCALE_STEP = 0.05f
const val CHAT_FONT_SCALE_DEFAULT = 1f

const val COMPACTION_TRIGGER_MIN = 50
const val COMPACTION_TRIGGER_MAX = 95
const val COMPACTION_TRIGGER_STEP = 5
const val COMPACTION_TRIGGER_DEFAULT = 75

val SUPER_STALL_TIMEOUT_OPTIONS_MINUTES = listOf(0, 3, 5, 10, 15, 30, 60)
const val SUPER_STALL_TIMEOUT_DEFAULT_MINUTES = 10

val SUPER_QUESTION_TIMEOUT_OPTIONS_MINUTES = listOf(0, 1, 2, 3, 5, 10, 30, 60, 120, 180)
const val SUPER_QUESTION_TIMEOUT_DEFAULT_MINUTES = 3

val SUPER_COALESCE_WINDOW_OPTIONS_MS = listOf(0L, 1_000L, 1_500L, 3_000L, 5_000L, 10_000L)
const val SUPER_COALESCE_WINDOW_DEFAULT_MS = 1_500L

val SUPER_RECEIPT_CHARS_OPTIONS = listOf(500, 1_000, 1_500, 3_000, 5_000, 10_000)
const val SUPER_RECEIPT_CHARS_DEFAULT = 1_500

internal fun normalizeSuperStallTimeoutMinutes(value: Int): Int =
    SUPER_STALL_TIMEOUT_OPTIONS_MINUTES.minByOrNull { kotlin.math.abs(it - value) }
        ?: SUPER_STALL_TIMEOUT_DEFAULT_MINUTES

internal fun normalizeSuperQuestionTimeoutMinutes(value: Int): Int =
    SUPER_QUESTION_TIMEOUT_OPTIONS_MINUTES.minByOrNull { kotlin.math.abs(it - value) }
        ?: SUPER_QUESTION_TIMEOUT_DEFAULT_MINUTES

internal fun normalizeSuperCoalesceWindowMs(value: Long): Long =
    SUPER_COALESCE_WINDOW_OPTIONS_MS.minByOrNull { kotlin.math.abs(it - value) }
        ?: SUPER_COALESCE_WINDOW_DEFAULT_MS

internal fun normalizeSuperReceiptMaxChars(value: Int): Int =
    SUPER_RECEIPT_CHARS_OPTIONS.minByOrNull { kotlin.math.abs(it - value) }
        ?: SUPER_RECEIPT_CHARS_DEFAULT

internal fun normalizeCompactionTriggerPercent(value: Int): Int {
    val clamped = value.coerceIn(COMPACTION_TRIGGER_MIN, COMPACTION_TRIGGER_MAX)
    val offset = clamped - COMPACTION_TRIGGER_MIN
    val rounded = ((offset + COMPACTION_TRIGGER_STEP / 2) / COMPACTION_TRIGGER_STEP) * COMPACTION_TRIGGER_STEP
    return (COMPACTION_TRIGGER_MIN + rounded).coerceIn(COMPACTION_TRIGGER_MIN, COMPACTION_TRIGGER_MAX)
}

internal fun normalizeChatFontScale(value: Float): Float {
    if (!value.isFinite()) return CHAT_FONT_SCALE_DEFAULT
    val percent = (value * 100f).roundToInt().coerceIn(
        (CHAT_FONT_SCALE_MIN * 100f).roundToInt(),
        (CHAT_FONT_SCALE_MAX * 100f).roundToInt(),
    )
    val roundedPercent = (percent / (CHAT_FONT_SCALE_STEP * 100f)).roundToInt() * (CHAT_FONT_SCALE_STEP * 100f).roundToInt()
    return roundedPercent / 100f
}

enum class UiToggle {
    AUTO_RETRY,
    BACKGROUND_JOB_WAKE,
}

class AppPreferences(context: Context) {
    private val store = context.applicationContext.appPreferencesDataStore
    private val autoRetryKey = booleanPreferencesKey("auto_retry")
    private val backgroundJobWakeKey = booleanPreferencesKey("background_job_wake")
    private val pinnedWorkspacesKey = stringSetPreferencesKey("pinned_workspace_ids")
    private val chatFontScaleKey = floatPreferencesKey("chat_font_scale")
    private val sendWhileRunningKey = stringPreferencesKey("send_while_running")
    private val processDetailKey = stringPreferencesKey("process_detail")
    private val compactionTriggerPercentKey = intPreferencesKey("compaction_trigger_percent")
    private val activeChatTargetKey = stringPreferencesKey("active_chat_target")
    private val soraAvatarPresetIdKey = stringPreferencesKey("sora_avatar_preset_id")
    private val superStallTimeoutMinutesKey = intPreferencesKey("super_stall_timeout_minutes")
    private val superQuestionTimeoutMinutesKey = intPreferencesKey("super_question_timeout_minutes")
    private val superCoalesceWindowMsKey = longPreferencesKey("super_coalesce_window_ms")
    private val superReceiptMaxCharsKey = intPreferencesKey("super_receipt_max_chars")

    val preferences: Flow<UiPreferences> = store.data
        .map { values ->
            UiPreferences(
                autoRetry = values[autoRetryKey] ?: true,
                backgroundJobWake = values[backgroundJobWakeKey] ?: true,
                pinnedWorkspaceIds = values[pinnedWorkspacesKey] ?: emptySet(),
                chatFontScale = normalizeChatFontScale(values[chatFontScaleKey] ?: CHAT_FONT_SCALE_DEFAULT),
                sendWhileRunning = values[sendWhileRunningKey]
                    ?.let { stored -> SendWhileRunning.entries.firstOrNull { it.name == stored } }
                    ?: SendWhileRunning.STEER,
                processDetail = values[processDetailKey]
                    ?.let { stored -> ProcessDetail.entries.firstOrNull { it.name == stored } }
                    ?: ProcessDetail.DETAILED,
                compactionTriggerPercent = normalizeCompactionTriggerPercent(
                    values[compactionTriggerPercentKey] ?: COMPACTION_TRIGGER_DEFAULT,
                ),
                activeChatTarget = values[activeChatTargetKey]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: DEFAULT_CHAT_TARGET,
                soraAvatarPresetId = values[soraAvatarPresetIdKey]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: DEFAULT_SORA_AVATAR_PRESET_ID,
                superStallTimeoutMinutes = normalizeSuperStallTimeoutMinutes(
                    values[superStallTimeoutMinutesKey] ?: SUPER_STALL_TIMEOUT_DEFAULT_MINUTES,
                ),
                superQuestionTimeoutMinutes = normalizeSuperQuestionTimeoutMinutes(
                    values[superQuestionTimeoutMinutesKey] ?: SUPER_QUESTION_TIMEOUT_DEFAULT_MINUTES,
                ),
                superCoalesceWindowMs = normalizeSuperCoalesceWindowMs(
                    values[superCoalesceWindowMsKey] ?: SUPER_COALESCE_WINDOW_DEFAULT_MS,
                ),
                superReceiptMaxChars = normalizeSuperReceiptMaxChars(
                    values[superReceiptMaxCharsKey] ?: SUPER_RECEIPT_CHARS_DEFAULT,
                ),
            )
        }
        .catch { error ->
            if (error is IOException) emit(UiPreferences()) else throw error
        }

    suspend fun read(): UiPreferences = preferences.first()

    suspend fun set(toggle: UiToggle, enabled: Boolean) {
        store.edit { values ->
            when (toggle) {
                UiToggle.AUTO_RETRY -> values[autoRetryKey] = enabled
                UiToggle.BACKGROUND_JOB_WAKE -> values[backgroundJobWakeKey] = enabled
            }
        }
    }

    suspend fun setChatFontScale(value: Float) {
        store.edit { it[chatFontScaleKey] = normalizeChatFontScale(value) }
    }

    suspend fun setSendWhileRunning(value: SendWhileRunning) {
        store.edit { it[sendWhileRunningKey] = value.name }
    }

    suspend fun setProcessDetail(value: ProcessDetail) {
        store.edit { it[processDetailKey] = value.name }
    }

    suspend fun setCompactionTriggerPercent(value: Int) {
        store.edit { values ->
            values[compactionTriggerPercentKey] = normalizeCompactionTriggerPercent(value)
        }
    }

    suspend fun setActiveChatTarget(target: String) {
        val clean = target.trim().ifEmpty { DEFAULT_CHAT_TARGET }
        store.edit { values ->
            values[activeChatTargetKey] = clean
        }
    }

    suspend fun setSoraAvatarPresetId(presetId: String) {
        val clean = presetId.trim().ifEmpty { DEFAULT_SORA_AVATAR_PRESET_ID }
        store.edit { values ->
            values[soraAvatarPresetIdKey] = clean
        }
    }

    suspend fun setSuperStallTimeoutMinutes(value: Int) {
        store.edit { it[superStallTimeoutMinutesKey] = normalizeSuperStallTimeoutMinutes(value) }
    }

    suspend fun setSuperQuestionTimeoutMinutes(value: Int) {
        store.edit { it[superQuestionTimeoutMinutesKey] = normalizeSuperQuestionTimeoutMinutes(value) }
    }

    suspend fun setSuperCoalesceWindowMs(value: Long) {
        store.edit { it[superCoalesceWindowMsKey] = normalizeSuperCoalesceWindowMs(value) }
    }

    suspend fun setSuperReceiptMaxChars(value: Int) {
        store.edit { it[superReceiptMaxCharsKey] = normalizeSuperReceiptMaxChars(value) }
    }

    suspend fun resetSuperDefaults() {
        store.edit { values ->
            values.remove(superStallTimeoutMinutesKey)
            values.remove(superQuestionTimeoutMinutesKey)
            values.remove(superCoalesceWindowMsKey)
            values.remove(superReceiptMaxCharsKey)
        }
    }

    suspend fun setWorkspacePinned(workspaceId: String, pinned: Boolean) {
        if (workspaceId.isBlank()) return
        store.edit { values ->
            val current = values[pinnedWorkspacesKey] ?: emptySet()
            values[pinnedWorkspacesKey] = if (pinned) current + workspaceId else current - workspaceId
        }
    }
}
