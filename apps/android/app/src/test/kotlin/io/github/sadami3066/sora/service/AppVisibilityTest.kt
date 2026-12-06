package io.github.sadami3066.sora.service

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppVisibilityTest {
    @Before
    fun setUp() {
        AppVisibility.resetForTest()
    }

    @After
    fun tearDown() {
        AppVisibility.resetForTest()
    }

    @Test
    fun tracksStartedActivitiesWithoutGoingNegative() {
        assertFalse(AppVisibility.foreground)
        AppVisibility.activityStopped()
        assertFalse(AppVisibility.foreground)
        AppVisibility.activityStarted()
        assertTrue(AppVisibility.foreground)
        AppVisibility.activityStarted()
        assertTrue(AppVisibility.foreground)
        AppVisibility.activityStopped()
        assertTrue(AppVisibility.foreground)
        AppVisibility.activityStopped()
        assertFalse(AppVisibility.foreground)
        AppVisibility.activityStopped()
        assertFalse(AppVisibility.foreground)
    }

    @Test
    fun suppressionMatrixSeparatesBubbleCompletionsFromQuestions() {
        assertFalse(AppVisibility.shouldSuppressCompletionNotifications())
        assertFalse(AppVisibility.shouldSuppressBlockingQuestionNotifications())

        AppVisibility.setFloatingBubbleEnabled(true)
        assertTrue(AppVisibility.shouldSuppressCompletionNotifications())
        assertFalse(AppVisibility.shouldSuppressBlockingQuestionNotifications())

        AppVisibility.setFloatingSurfaceVisible(true)
        assertTrue(AppVisibility.shouldSuppressCompletionNotifications())
        assertTrue(AppVisibility.shouldSuppressBlockingQuestionNotifications())

        AppVisibility.setFloatingSurfaceVisible(false)
        AppVisibility.setFloatingBubbleEnabled(false)
        assertFalse(AppVisibility.shouldSuppressCompletionNotifications())
        assertFalse(AppVisibility.shouldSuppressBlockingQuestionNotifications())

        AppVisibility.overlayStarted()
        assertTrue(AppVisibility.foreground)
        assertTrue(AppVisibility.shouldSuppressCompletionNotifications())
        assertTrue(AppVisibility.shouldSuppressBlockingQuestionNotifications())

        AppVisibility.overlayStopped()
        assertFalse(AppVisibility.foreground)
        assertFalse(AppVisibility.shouldSuppressCompletionNotifications())
        assertFalse(AppVisibility.shouldSuppressBlockingQuestionNotifications())
    }
}
