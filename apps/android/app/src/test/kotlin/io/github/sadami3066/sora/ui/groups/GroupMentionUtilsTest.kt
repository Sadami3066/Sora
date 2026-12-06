package io.github.sadami3066.sora.ui.groups

import io.github.sadami3066.sora.runtime.RemoteBotRef
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupMentionUtilsTest {
    private fun localBot(id: String, name: String) = RuntimeWorkspace(
        id = id,
        name = name,
        cwd = "/bots/$id",
        isHome = false,
        remote = null,
    )

    private fun remoteBot(id: String, name: String, deviceId: String, deviceName: String) = RuntimeWorkspace(
        id = "remote:$deviceId:$id",
        name = name,
        cwd = "/remote/$id",
        isHome = false,
        remote = RemoteBotRef(deviceId = deviceId, botId = id, botName = name, deviceName = deviceName, online = true),
    )

    @Test
    fun disambiguatesSameNameAcrossAndWithinDevicesWithoutLocalLeak() {
        val options = buildGroupMentionOptions(
            members = listOf(
                localBot("coder1", "Coder"),
                localBot("coder2", "Coder"),
                remoteBot("qa", "QA", "dev-phone", "Phone"),
            ),
            selfDeviceId = "dev-pc",
            localDeviceName = "Workstation",
        )
        assertEquals(
            listOf(
                "Coder (Workstation · #coder1)",
                "Coder (Workstation · #coder2)",
                "QA",
            ),
            options.map { it.insertName },
        )
    }

    @Test
    fun supportsChineseNoSpaceMentionTriggerAndKeepsUnmatchedTagsBroadcast() {
        val options = buildGroupMentionOptions(
            members = listOf(
                localBot("qa", "QA"),
                remoteBot("coder", "Coder", "dev-phone", "Phone"),
            ),
            selfDeviceId = "dev-pc",
            localDeviceName = "Workstation",
        )
        val trigger = detectMentionTrigger("请@qa看下", cursor = 4, options = options)
        assertEquals(MentionTrigger(startIndex = 1, endIndex = 4, query = "qa"), trigger)
        assertNull(detectMentionTrigger("user@example.com", cursor = 10, options = options))

        val matched = extractMentionTargets("请@QA看下，顺便看看@Composable", options)
        assertEquals(listOf("bot:dev-pc:qa"), matched)

        val broadcast = extractMentionTargets("检查 @Composable 与 @sora/web", options)
        assertEquals(emptyList<String>(), broadcast)
    }

    @Test
    fun neverLeaksRawDeviceIdWhenDeviceNameIsBlank() {
        val options = buildGroupMentionOptions(
            members = listOf(
                localBot("coder1", "Coder"),
                remoteBot("coder2", "Coder", "dev_abc12345", ""),
            ),
            selfDeviceId = "dev_pc001",
            localDeviceName = "",
        )
        assertEquals(
            listOf("Coder (#coder1)", "Coder (#coder2)"),
            options.map { it.insertName },
        )

        val colliding = buildGroupMentionOptions(
            members = listOf(
                localBot("coder", "Coder"),
                remoteBot("coder", "Coder", "dev_abc12345", ""),
            ),
            selfDeviceId = "dev_pc001",
            localDeviceName = "",
        )
        assertEquals(
            listOf("Coder (#coder)", "Coder (#coder-2)"),
            colliding.map { it.insertName },
        )
    }
}
