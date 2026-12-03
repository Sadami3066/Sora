package io.github.sadami3066.sora.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.sadami3066.sora.data.relay.RelayStore
import io.github.sadami3066.sora.runtime.TimerStore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Restores scheduled alarms and conditionally wakes [AgentService] after device reboot or app
 * update — ONLY when the user actually has pending background work (enabled timers, active goals,
 * or a paired multi-device relay account).
 */
class SoraBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val appContext = context.applicationContext ?: context
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(HANDLE_TIMEOUT_MS) {
                    val timers = runCatching {
                        TimerStore(TimerStore.prepareDataDirectory(appContext.filesDir)).list()
                    }.getOrDefault(emptyList())
                    TimerAlarmScheduler.syncNextAlarm(appContext, timers)
                    val hasEnabledTimers = timers.any { it.enabled }

                    val hasActiveGoals = hasActiveGoalsInFile(File(appContext.filesDir, "state/goals.json"))

                    val hasPairedRelay = runCatching {
                        RelayStore(appContext).read() != null
                    }.getOrDefault(false)

                    if (shouldStartOnBoot(
                            hasEnabledTimers = hasEnabledTimers,
                            hasActiveGoals = hasActiveGoals,
                            hasPairedRelay = hasPairedRelay,
                        )
                    ) {
                        AgentService.startSafely(appContext, reason = action)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                Diagnostics.log(appContext, "boot: recovery check failed for $action", error)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val HANDLE_TIMEOUT_MS = 8_000L
        private val json = Json { ignoreUnknownKeys = true }

        internal fun shouldStartOnBoot(
            hasEnabledTimers: Boolean,
            hasActiveGoals: Boolean,
            hasPairedRelay: Boolean,
        ): Boolean = hasEnabledTimers || hasActiveGoals || hasPairedRelay

        internal fun hasActiveGoalsInFile(file: File): Boolean {
            if (!file.isFile) return false
            return runCatching {
                val root = json.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonObject ?: return@runCatching false
                val goals = (root["entries"] as? JsonArray) ?: (root["goals"] as? JsonArray) ?: return@runCatching false
                goals.any { element ->
                    val obj = element as? JsonObject ?: return@any false
                    (obj["phase"] as? JsonPrimitive)?.contentOrNull == "ACTIVE"
                }
            }.getOrDefault(false)
        }
    }
}
