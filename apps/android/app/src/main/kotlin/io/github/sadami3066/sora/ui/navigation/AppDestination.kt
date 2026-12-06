package io.github.sadami3066.sora.ui.navigation

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

sealed interface AppDestination {
    val routeKey: String
    val depth: Int

    data object Chat : AppDestination {
        override val routeKey: String = "chat"
        override val depth: Int = 0
    }

    data object Settings : AppDestination {
        override val routeKey: String = "settings"
        override val depth: Int = 1
    }

    data object Providers : AppDestination {
        override val routeKey: String = "providers"
        override val depth: Int = 2
    }

    data class ProviderDetail(val id: String) : AppDestination {
        override val routeKey: String = "providers/$id"
        override val depth: Int = 3
    }

    data class CustomProviderEditor(val id: String? = null) : AppDestination {
        override val routeKey: String = if (id == null) CUSTOM_PROVIDER_NEW_ROUTE else "$CUSTOM_PROVIDER_PREFIX$id"
        override val depth: Int = 3
    }

    data class BotCreate(val initialTargetDeviceId: String? = null) : AppDestination {
        override val routeKey: String = if (initialTargetDeviceId.isNullOrBlank()) {
            BOT_CREATE_ROUTE
        } else {
            "$BOT_CREATE_PREFIX${encodeRoutePath(initialTargetDeviceId)}"
        }
        override val depth: Int = 1
    }

    data class BotArchives(val botId: String) : AppDestination {
        override val routeKey: String = "$BOT_ARCHIVES_PREFIX${encodeRoutePath(botId)}$BOT_ARCHIVES_SUFFIX"
        override val depth: Int = 2
    }

    data object Mcp : AppDestination {
        override val routeKey: String = "mcp"
        override val depth: Int = 1
    }

    data object SystemAccess : AppDestination {
        override val routeKey: String = "settings/access"
        override val depth: Int = 2
    }

    data object Personalization : AppDestination {
        override val routeKey: String = "settings/personalization"
        override val depth: Int = 2
    }

    data object Theme : AppDestination {
        override val routeKey: String = "settings/theme"
        override val depth: Int = 2
    }

    data object Fonts : AppDestination {
        override val routeKey: String = "settings/fonts"
        override val depth: Int = 2
    }

    data object ChatSettings : AppDestination {
        override val routeKey: String = "settings/chat"
        override val depth: Int = 2
    }

    data object Scan : AppDestination {
        override val routeKey: String = "settings/scan"
        override val depth: Int = 2
    }

    data object Privacy : AppDestination {
        override val routeKey: String = "settings/privacy"
        override val depth: Int = 2
    }

    data object AndroidSettings : AppDestination {
        override val routeKey: String = "settings/android"
        override val depth: Int = 2
    }

    data object AgentSettings : AppDestination {
        override val routeKey: String = "settings/agent"
        override val depth: Int = 2
    }

    data object SuperSettings : AppDestination {
        override val routeKey: String = "settings/super"
        override val depth: Int = 2
    }

    data object MemorySettings : AppDestination {
        override val routeKey: String = "settings/memory"
        override val depth: Int = 2
    }

    data object WebSearch : AppDestination {
        override val routeKey: String = "settings/web-search"
        override val depth: Int = 3
    }

    data object Update : AppDestination {
        override val routeKey: String = "settings/update"
        override val depth: Int = 2
    }

    data class Files(
        val rootPath: String,
        val deviceId: String? = null,
        val title: String? = null,
    ) : AppDestination {
        override val routeKey: String = buildString {
            append(FILES_PREFIX)
            append(encodeRoutePath(rootPath))
            val dev = deviceId?.trim()?.takeIf { it.isNotEmpty() }
            val label = title?.trim()?.takeIf { it.isNotEmpty() }
            if (dev != null || label != null) {
                var sep = '?'
                if (dev != null) {
                    append("${sep}device=")
                    append(encodeRoutePath(dev))
                    sep = '&'
                }
                if (label != null) {
                    append("${sep}title=")
                    append(encodeRoutePath(label))
                }
            }
        }
        override val depth: Int = 1
    }

    data class RemoteFiles(
        val deviceId: String,
        val deviceName: String,
        val botId: String,
        val botName: String,
    ) : AppDestination {
        override val routeKey: String = listOf(
            encodeRoutePath(deviceId),
            encodeRoutePath(deviceName),
            encodeRoutePath(botId),
            encodeRoutePath(botName),
        ).joinToString(separator = "/", prefix = REMOTE_FILES_PREFIX)
        override val depth: Int = 1
    }

    data object Skills : AppDestination {
        override val routeKey: String = "skills"
        override val depth: Int = 1
    }

    data object Timers : AppDestination {
        override val routeKey: String = "timers"
        override val depth: Int = 1
    }

    data object Memory : AppDestination {
        override val routeKey: String = "memory"
        override val depth: Int = 1
    }

    data object Plugins : AppDestination {
        override val routeKey: String = "plugins"
        override val depth: Int = 1
    }

    data object Relay : AppDestination {
        override val routeKey: String = "relay"
        override val depth: Int = 1
    }

    data object Miniapp : AppDestination {
        override val routeKey: String = "miniapp"
        override val depth: Int = 1
    }

    data class MiniappDetail(val id: String) : AppDestination {
        override val routeKey: String = "miniapp/$id"
        override val depth: Int = 2
    }

    data class PluginPage(
        val pluginId: String,
        val pageId: String,
        val arguments: JsonObject = JsonObject(emptyMap()),
        val title: String = "",
    ) : AppDestination {
        override val routeKey: String = buildString {
            append(PLUGIN_DETAIL_PREFIX)
            append(pluginId)
            append(PLUGIN_PAGE_MARKER)
            append(encodeRoutePath(pageId))
            if (arguments.isNotEmpty()) {
                append(PLUGIN_ARGUMENTS_QUERY)
                append(encodePluginArguments(arguments))
            }
        }
        override val depth: Int = 2
    }

    data class WorkspaceSettings(val workspaceId: String) : AppDestination {
        override val routeKey: String = "workspaces/$workspaceId/settings"
        override val depth: Int = 1
    }

    data object SuperTeam : AppDestination {
        override val routeKey: String = "super/team"
        override val depth: Int = 1
    }

    data object GroupCreate : AppDestination {
        override val routeKey: String = GROUP_CREATE_ROUTE
        override val depth: Int = 1
    }

    data class GroupChat(val groupId: String) : AppDestination {
        override val routeKey: String = "$GROUP_PREFIX$groupId"
        override val depth: Int = 1
    }

    data class GroupMemberChat(val groupId: String, val botId: String) : AppDestination {
        override val routeKey: String = "$GROUP_PREFIX$groupId$GROUP_MEMBER_INFIX${encodeRoutePath(botId)}"
        override val depth: Int = 1
    }

    data class GroupSettings(val groupId: String) : AppDestination {
        override val routeKey: String = "$GROUP_PREFIX$groupId$GROUP_SETTINGS_SUFFIX"
        override val depth: Int = 1
    }

    companion object {
        private const val GROUP_CREATE_ROUTE = "groups/create"
        private const val GROUP_PREFIX = "groups/"
        private const val GROUP_MEMBER_INFIX = "/members/"
        private const val GROUP_SETTINGS_SUFFIX = "/settings"
        private const val FILES_PREFIX = "files/"
        private const val FILES_TITLE_PARAM = "title="
        private const val FILES_DEVICE_PARAM = "device="
        private const val REMOTE_FILES_PREFIX = "remote-files/"
        private const val BOT_CREATE_ROUTE = "bots/create"
        private const val BOT_CREATE_PREFIX = "bots/create/"
        private const val BOT_ARCHIVES_PREFIX = "bots/"
        private const val BOT_ARCHIVES_SUFFIX = "/archives"
        private const val PROVIDER_DETAIL_PREFIX = "providers/"
        private const val CUSTOM_PROVIDER_PREFIX = "providers/custom/"
        private const val CUSTOM_PROVIDER_NEW_ROUTE = "providers/custom"
        private const val PLUGIN_DETAIL_PREFIX = "plugins/"
        private const val MINIAPP_DETAIL_PREFIX = "miniapp/"
        private const val WORKSPACE_SETTINGS_PREFIX = "workspaces/"
        private const val WORKSPACE_SETTINGS_SUFFIX = "/settings"
        private const val PLUGIN_PAGE_MARKER = "/page/"
        private const val PLUGIN_ARGUMENTS_QUERY = "?args="
        private val MINIAPP_ID_REGEX = Regex("[a-z0-9][a-z0-9_-]{0,47}")

        fun encodeRoutePath(path: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(path.toByteArray(Charsets.UTF_8))

        fun decodeRoutePath(value: String): String? = runCatching {
            String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
        }.getOrNull()?.takeIf { it.isNotBlank() }

        fun encodePluginArguments(arguments: JsonObject): String =
            Base64.getUrlEncoder().withoutPadding()
                .encodeToString(arguments.toString().toByteArray(Charsets.UTF_8))

        fun decodePluginArguments(value: String): JsonObject? = runCatching {
            val raw = String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
            Json.parseToJsonElement(raw).jsonObject
        }.getOrNull()

        fun fromRouteKey(routeKey: String): AppDestination? = when {
            routeKey == Chat.routeKey -> Chat
            routeKey == Settings.routeKey -> Settings
            routeKey == Providers.routeKey -> Providers
            routeKey == BOT_CREATE_ROUTE -> BotCreate()
            routeKey.startsWith(BOT_CREATE_PREFIX) ->
                decodeRoutePath(routeKey.removePrefix(BOT_CREATE_PREFIX))?.let(::BotCreate)

            routeKey.startsWith(BOT_ARCHIVES_PREFIX) && routeKey.endsWith(BOT_ARCHIVES_SUFFIX) ->
                decodeRoutePath(
                    routeKey.removePrefix(BOT_ARCHIVES_PREFIX).removeSuffix(BOT_ARCHIVES_SUFFIX),
                )?.let(::BotArchives)

            routeKey == SystemAccess.routeKey -> SystemAccess
            routeKey == Personalization.routeKey -> Personalization
            routeKey == Theme.routeKey -> Theme
            routeKey == Fonts.routeKey -> Fonts
            routeKey == ChatSettings.routeKey -> ChatSettings
            routeKey == Scan.routeKey -> Scan
            routeKey == "settings/assistant" -> AndroidSettings
            routeKey == Privacy.routeKey -> Privacy
            routeKey == AndroidSettings.routeKey -> AndroidSettings
            routeKey == AgentSettings.routeKey -> AgentSettings
            routeKey == SuperSettings.routeKey -> SuperSettings
            routeKey == MemorySettings.routeKey -> MemorySettings
            routeKey == WebSearch.routeKey -> WebSearch
            routeKey == Update.routeKey -> Update
            routeKey == Skills.routeKey -> Skills
            routeKey == Mcp.routeKey -> Mcp
            routeKey == Timers.routeKey -> Timers
            routeKey == Memory.routeKey -> Memory
            routeKey == Plugins.routeKey -> Plugins
            routeKey == Relay.routeKey -> Relay
            routeKey == SuperTeam.routeKey -> SuperTeam
            routeKey == GROUP_CREATE_ROUTE -> GroupCreate

            routeKey.startsWith(GROUP_PREFIX) && routeKey.endsWith(GROUP_SETTINGS_SUFFIX) -> {
                val id = routeKey.removePrefix(GROUP_PREFIX).removeSuffix(GROUP_SETTINGS_SUFFIX)
                GroupSettings(id).takeIf { id.isNotBlank() && '/' !in id }
            }

            routeKey.startsWith(GROUP_PREFIX) && GROUP_MEMBER_INFIX in routeKey -> {
                val rest = routeKey.removePrefix(GROUP_PREFIX)
                val groupId = rest.substringBefore(GROUP_MEMBER_INFIX)
                val encodedBotId = rest.substringAfter(GROUP_MEMBER_INFIX)
                val botId = decodeRoutePath(encodedBotId)
                if (groupId.isNotBlank() && '/' !in groupId && botId != null) {
                    GroupMemberChat(groupId = groupId, botId = botId)
                } else {
                    null
                }
            }

            routeKey.startsWith(GROUP_PREFIX) -> {
                val id = routeKey.removePrefix(GROUP_PREFIX)
                GroupChat(id).takeIf { id.isNotBlank() && '/' !in id }
            }

            routeKey == Miniapp.routeKey -> Miniapp
            routeKey.startsWith(MINIAPP_DETAIL_PREFIX) -> {
                val id = routeKey.removePrefix(MINIAPP_DETAIL_PREFIX)
                MiniappDetail(id).takeIf { id.matches(MINIAPP_ID_REGEX) }
            }

            routeKey.startsWith(PLUGIN_DETAIL_PREFIX) && PLUGIN_PAGE_MARKER in routeKey -> {
                val encodedArguments = routeKey.substringAfter(PLUGIN_ARGUMENTS_QUERY, "")
                val base = routeKey.substringBefore(PLUGIN_ARGUMENTS_QUERY)
                val rest = base.removePrefix(PLUGIN_DETAIL_PREFIX)
                val pluginId = rest.substringBefore(PLUGIN_PAGE_MARKER)
                val pageId = decodeRoutePath(rest.substringAfter(PLUGIN_PAGE_MARKER))
                val arguments = if (encodedArguments.isEmpty()) {
                    JsonObject(emptyMap())
                } else {
                    decodePluginArguments(encodedArguments)
                }
                if (pluginId.isNotBlank() &&
                    !pluginId.contains('/') &&
                    pageId != null &&
                    (encodedArguments.isEmpty() || arguments != null)
                ) {
                    PluginPage(pluginId, pageId, arguments ?: JsonObject(emptyMap()))
                } else {
                    null
                }
            }

            routeKey.startsWith(FILES_PREFIX) -> {
                val raw = routeKey.removePrefix(FILES_PREFIX)
                val queryIdx = raw.indexOf('?')
                if (queryIdx < 0) {
                    decodeRoutePath(raw)?.let(::Files)
                } else {
                    val path = decodeRoutePath(raw.substring(0, queryIdx))
                    val params = raw.substring(queryIdx + 1).split('&')
                    var dev: String? = null
                    var title: String? = null
                    var valid = path != null
                    for (part in params) {
                        when {
                            part.startsWith(FILES_DEVICE_PARAM) -> {
                                val parsed = decodeRoutePath(part.removePrefix(FILES_DEVICE_PARAM))
                                if (parsed == null) valid = false else dev = parsed
                            }
                            part.startsWith(FILES_TITLE_PARAM) -> {
                                val parsed = decodeRoutePath(part.removePrefix(FILES_TITLE_PARAM))
                                if (parsed == null) valid = false else title = parsed
                            }
                        }
                    }
                    if (valid && path != null) Files(path, dev, title) else null
                }
            }

            routeKey.startsWith(REMOTE_FILES_PREFIX) -> {
                val parts = routeKey.removePrefix(REMOTE_FILES_PREFIX).split('/')
                if (parts.size == 4) {
                    val deviceId = decodeRoutePath(parts[0])
                    val deviceName = decodeRoutePath(parts[1])
                    val botId = decodeRoutePath(parts[2])
                    val botName = decodeRoutePath(parts[3])
                    if (deviceId != null && deviceName != null && botId != null && botName != null) {
                        RemoteFiles(deviceId, deviceName, botId, botName)
                    } else {
                        null
                    }
                } else {
                    null
                }
            }

            routeKey == CUSTOM_PROVIDER_NEW_ROUTE -> CustomProviderEditor()

            routeKey.startsWith(CUSTOM_PROVIDER_PREFIX) ->
                routeKey.removePrefix(CUSTOM_PROVIDER_PREFIX)
                    .takeIf { it.isNotBlank() }
                    ?.let { id -> CustomProviderEditor(id) }

            routeKey.startsWith(PROVIDER_DETAIL_PREFIX) ->
                ProviderDetail(routeKey.removePrefix(PROVIDER_DETAIL_PREFIX))

            routeKey.startsWith(WORKSPACE_SETTINGS_PREFIX) && routeKey.endsWith(WORKSPACE_SETTINGS_SUFFIX) -> {
                val id = routeKey
                    .removePrefix(WORKSPACE_SETTINGS_PREFIX)
                    .removeSuffix(WORKSPACE_SETTINGS_SUFFIX)
                WorkspaceSettings(id).takeIf { id.isNotBlank() }
            }

            else -> null
        }
    }
}
