package io.github.sadami3066.sora.service

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object AppVisibility {
    private val mainActivities = AtomicInteger(0)
    private val overlayActivities = AtomicInteger(0)
    private val mainForegroundState = MutableStateFlow(false)
    private val overlayOpenState = MutableStateFlow(false)
    private val floatingSurfaceVisibleState = MutableStateFlow(false)
    private val floatingBubbleEnabledState = MutableStateFlow(false)
    private val foregroundState = MutableStateFlow(false)

    val foreground: Boolean get() = foregroundState.value

    val foregroundFlow: StateFlow<Boolean> = foregroundState.asStateFlow()

    val isMainForeground: Boolean get() = mainForegroundState.value

    val isOverlayOpen: Boolean get() = overlayOpenState.value

    val isFloatingSurfaceVisible: Boolean get() = floatingSurfaceVisibleState.value

    val floatingSurfaceVisibleFlow: StateFlow<Boolean> = floatingSurfaceVisibleState.asStateFlow()

    val isFloatingBubbleEnabled: Boolean get() = floatingBubbleEnabledState.value

    @Volatile
    var taskId: Int? = null

    fun activityStarted() = mainActivityStarted()

    fun activityStopped() = mainActivityStopped()

    fun mainActivityStarted() {
        mainForegroundState.value = mainActivities.incrementAndGet() > 0
        recomputeForeground()
    }

    fun mainActivityStopped() {
        mainForegroundState.value =
            mainActivities.updateAndGet { count -> if (count > 0) count - 1 else 0 } > 0
        recomputeForeground()
    }

    fun overlayStarted() {
        overlayOpenState.value = overlayActivities.incrementAndGet() > 0
        recomputeForeground()
    }

    fun overlayStopped() {
        overlayOpenState.value =
            overlayActivities.updateAndGet { count -> if (count > 0) count - 1 else 0 } > 0
        recomputeForeground()
    }

    fun setFloatingSurfaceVisible(visible: Boolean) {
        floatingSurfaceVisibleState.value = visible
    }

    fun setFloatingBubbleEnabled(enabled: Boolean) {
        floatingBubbleEnabledState.value = enabled
    }

    fun shouldSuppressCompletionNotifications(): Boolean =
        mainForegroundState.value ||
            overlayOpenState.value ||
            floatingSurfaceVisibleState.value ||
            floatingBubbleEnabledState.value

    fun shouldSuppressBlockingQuestionNotifications(): Boolean =
        mainForegroundState.value ||
            overlayOpenState.value ||
            floatingSurfaceVisibleState.value

    internal fun resetForTest() {
        mainActivities.set(0)
        overlayActivities.set(0)
        mainForegroundState.value = false
        overlayOpenState.value = false
        floatingSurfaceVisibleState.value = false
        floatingBubbleEnabledState.value = false
        foregroundState.value = false
        taskId = null
    }

    private fun recomputeForeground() {
        foregroundState.value = mainForegroundState.value || overlayOpenState.value
    }

    @Suppress("DEPRECATION")
    fun bringToFront(context: Context) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(ActivityManager::class.java)
        val task = taskId
        if (task != null) {
            val moved = runCatching {
                manager.moveTaskToFront(task, ActivityManager.MOVE_TASK_NO_USER_ACTION)
            }.isSuccess
            if (moved) return
        }
        val intent = appContext.packageManager.getLaunchIntentForPackage(appContext.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { appContext.startActivity(intent) }
    }
}
