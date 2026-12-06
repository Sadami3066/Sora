package io.github.sadami3066.sora.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.sadami3066.sora.runtime.Personalization
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.personalizationDataStore by preferencesDataStore(name = "personalization")

data class PersonalizationUi(
    val nickname: String = "",
    val instruction: String = "",
    val profileUpdatedAt: Long = 0L,
) {
    fun toRuntime(): Personalization = Personalization(
        nickname = nickname.trim(),
        instruction = instruction,
    )
}

class PersonalizationStore(context: Context) {
    private val store = context.applicationContext.personalizationDataStore
    private val nicknameKey = stringPreferencesKey("nickname")
    private val instructionKey = stringPreferencesKey("instruction")
    private val profileUpdatedAtKey = longPreferencesKey("profile_updated_at")

    val personalization: Flow<PersonalizationUi> = store.data
        .map { values ->
            PersonalizationUi(
                nickname = values[nicknameKey].orEmpty(),
                instruction = values[instructionKey].orEmpty(),
                profileUpdatedAt = values[profileUpdatedAtKey] ?: 0L,
            )
        }
        .catch { error ->
            if (error is IOException) emit(PersonalizationUi()) else throw error
        }

    suspend fun read(): PersonalizationUi = personalization.first()

    suspend fun readProfileUpdatedAt(): Long = read().profileUpdatedAt

    suspend fun save(value: PersonalizationUi) {
        store.edit { values ->
            values[nicknameKey] = value.nickname.take(MAX_NICKNAME_LENGTH)
            values[instructionKey] = value.instruction.take(MAX_INSTRUCTION_LENGTH)
            if (value.profileUpdatedAt > 0L) {
                values[profileUpdatedAtKey] = value.profileUpdatedAt
            }
        }
    }

    suspend fun saveProfileSync(nickname: String, updatedAt: Long) {
        store.edit { values ->
            values[nicknameKey] = nickname.take(MAX_NICKNAME_LENGTH)
            if (updatedAt > 0L) {
                values[profileUpdatedAtKey] = updatedAt
            }
        }
    }

    suspend fun touchProfileUpdatedAt(updatedAt: Long) {
        if (updatedAt <= 0L) return
        store.edit { values ->
            values[profileUpdatedAtKey] = updatedAt
        }
    }

    companion object {
        const val MAX_NICKNAME_LENGTH = 40
        const val MAX_INSTRUCTION_LENGTH = 4_000
    }
}
