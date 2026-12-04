package io.github.sadami3066.sora.ui.plugins

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.ui.common.rememberHapticFeedback
import io.github.sadami3066.sora.design.DdAlpha
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdEmptyState
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdMenu
import io.github.sadami3066.sora.design.DdMenuItem
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdPrimaryButton
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSearchField
import io.github.sadami3066.sora.design.DdSegmented
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSwitch
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.plugin.manager.ExternalInspectionUi
import io.github.sadami3066.sora.ui.common.DdSubPageHost
import io.github.sadami3066.sora.plugin.manager.PluginAvailabilityUi
import io.github.sadami3066.sora.plugin.manager.PluginManagerFacade
import io.github.sadami3066.sora.plugin.manager.PluginPhaseUi
import io.github.sadami3066.sora.plugin.manager.PluginSnapshot
import io.github.sadami3066.sora.plugin.manager.PluginsUiState
import io.github.sadami3066.sora.market.MarketEntryType
import io.github.sadami3066.sora.market.MarketRequiredAccess
import io.github.sadami3066.sora.market.MarketRepository
import io.github.sadami3066.sora.market.MarketState
import io.github.sadami3066.sora.runtime.host.HostAccess
import io.github.sadami3066.sora.ui.common.market.MARKET_TAB_MARKET
import io.github.sadami3066.sora.ui.common.DelayedLoadingBlock
import io.github.sadami3066.sora.ui.common.market.MarketAccessTag
import io.github.sadami3066.sora.ui.common.market.MarketRefreshButton
import io.github.sadami3066.sora.ui.common.market.MarketTab
import io.github.sadami3066.sora.ui.common.market.satisfiedBy
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PluginsScreen(
    manager: PluginManagerFacade,
    marketRepository: MarketRepository,
    hostAccess: HostAccess,
    onBack: () -> Unit,
    onOpenPluginPage: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    pluginsRoot: File? = null,
    pendingImportUri: String? = null,
    onPendingImportHandled: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val haptic = rememberHapticFeedback()
    val context = LocalContext.current
    val resolvedPluginsRoot = pluginsRoot ?: remember(context) { File(context.filesDir, "plugins") }
    val holder = remember(manager) { PluginsStateHolder(manager, scope) }
    val state by manager.state.collectAsStateWithLifecycle()
    val query by holder.query.collectAsStateWithLifecycle()
    val togglingIds by holder.togglingIds.collectAsStateWithLifecycle()
    val updatingIds by holder.updatingIds.collectAsStateWithLifecycle()
    var inspection by remember { mutableStateOf<ExternalInspectionUi?>(null) }
    var trustPublisher by remember { mutableStateOf(false) }
    var importBusy by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<Boolean?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    var uninstallTarget by remember { mutableStateOf<PluginSnapshot?>(null) }
    var detailPluginId by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf(MARKET_TAB_MARKET) }
    var marketQuery by rememberSaveable { mutableStateOf("") }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val file = withContext(Dispatchers.IO) { copyToCache(context, uri) } ?: return@launch
            inspection = holder.inspectExternal(file)
            trustPublisher = false
            importError = null
        }
    }

    val unreadableMessage = stringResource(R.string.plugins_import_unreadable)
    val invalidMessage = stringResource(R.string.plugins_import_invalid)
    val importFailedMessage = stringResource(R.string.plugins_import_failed)
    LaunchedEffect(pendingImportUri) {
        val uri = pendingImportUri?.let(Uri::parse) ?: return@LaunchedEffect
        val file = withContext(Dispatchers.IO) { copyToCache(context, uri) }
        if (file == null) {
            Toast.makeText(context, unreadableMessage, Toast.LENGTH_SHORT).show()
        } else {
            val inspected = holder.inspectExternal(file)
            if (inspected == null) {
                Toast.makeText(context, invalidMessage, Toast.LENGTH_SHORT).show()
            } else {
                inspection = inspected
                trustPublisher = false
                importError = null
            }
        }
        onPendingImportHandled()
    }

    LaunchedEffect(Unit) { holder.load() }
    LifecycleResumeEffect(holder) {
        holder.refresh()
        onPauseOrDispose { }
    }

    PluginsContent(
        state = state,
        query = query,
        togglingIds = togglingIds,
        pluginsRoot = resolvedPluginsRoot,
        onBack = onBack,
        tab = tab,
        onTabSelect = { tab = it },
        marketQuery = marketQuery,
        onMarketQueryChange = { marketQuery = it },
        onQueryChange = holder::setQuery,
        onRefresh = holder::refresh,
        onOpenPluginPage = onOpenPluginPage,
        onOpenDetail = { snapshot -> detailPluginId = snapshot.id },
        onSetEnabled = { snapshot, enabled -> holder.setEnabled(snapshot.id, enabled) },
        onRetryActivation = { snapshot -> scope.launch { holder.retryActivation(snapshot.id) } },
        onRollback = { snapshot -> scope.launch { holder.rollback(snapshot.id) } },
        onUninstall = { snapshot -> uninstallTarget = snapshot },
        onImport = { importPicker.launch(arrayOf("*/*")) },
        marketRepository = marketRepository,
        hostAccess = hostAccess,
        onMarketInstalled = { holder.refresh() },
        modifier = modifier,
    )

    val detailSnapshot = detailPluginId?.let { id -> state.plugins.firstOrNull { it.id == id } }
    detailSnapshot?.let { snapshot ->
        PluginDetailSheet(
            snapshot = snapshot,
            pluginsRoot = resolvedPluginsRoot,
            applyingUpdate = snapshot.id in updatingIds,
            onApplyUpdate = { holder.applyPendingUpdate(snapshot.id) },
            onDismiss = { detailPluginId = null },
        )
    }

    inspection?.let { current ->
        PluginImportDialog(
            inspection = current,
            trustPublisher = trustPublisher,
            busy = importBusy,
            error = importError,
            onTrustChange = { trustPublisher = it },
            onConfirm = {
                scope.launch {
                    importBusy = true
                    importError = null
                    val result = holder.installExternal(current.file, current.trusted || trustPublisher)
                    importBusy = false
                    when {
                        result.success -> {
                            haptic(HapticFeedbackType.Confirm)
                            inspection = null
                            importResult = result.restartRequired
                        }

                        result.requiresConfirmation -> trustPublisher = true
                        else -> {
                            haptic(HapticFeedbackType.Reject)
                            importError = result.error?.takeIf { it.isNotBlank() } ?: importFailedMessage
                        }
                    }
                }
            },
            onDismiss = { inspection = null },
        )
    }

    importResult?.let { restartRequired ->
        PluginImportResultDialog(restartRequired = restartRequired, onDismiss = { importResult = null })
    }

    uninstallTarget?.let { target ->
        DdDialog(
            onDismissRequest = { uninstallTarget = null },
            title = stringResource(R.string.plugins_delete_title),
            content = {
                Text(
                    text = stringResource(R.string.plugins_delete_message, target.name),
                    style = DdType.bodySmall,
                    color = soraColors().inkSecondary,
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.plugins_cancel),
                    onClick = { uninstallTarget = null },
                    color = soraColors().inkSecondary,
                )
                DdTextAction(
                    text = stringResource(R.string.plugins_delete_confirm),
                    onClick = {
                        haptic(HapticFeedbackType.Reject)
                        uninstallTarget = null
                        holder.uninstall(target.id)
                    },
                    color = soraColors().danger,
                )
            },
        )
    }
}

@Composable
private fun PluginsContent(
    state: PluginsUiState,
    query: String,
    togglingIds: Set<String>,
    pluginsRoot: File?,
    onBack: () -> Unit,
    tab: Int,
    onTabSelect: (Int) -> Unit,
    marketQuery: String,
    onMarketQueryChange: (String) -> Unit,
    onQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenPluginPage: (String, String) -> Unit,
    onOpenDetail: (PluginSnapshot) -> Unit,
    onSetEnabled: (PluginSnapshot, Boolean) -> Unit,
    onRetryActivation: (PluginSnapshot) -> Unit,
    onRollback: (PluginSnapshot) -> Unit,
    onUninstall: (PluginSnapshot) -> Unit,
    onImport: () -> Unit,
    marketRepository: MarketRepository,
    hostAccess: HostAccess,
    onMarketInstalled: suspend () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val haptic = rememberHapticFeedback()
    val marketState by marketRepository.state.collectAsStateWithLifecycle()
    val requiredAccessById = remember(marketState) {
        (marketState as? MarketState.Ready)?.registry?.entries.orEmpty()
            .mapNotNull { entry -> entry.plugin?.requiredAccess?.let { access -> entry.id to access } }
            .toMap()
    }
    val visible = filterPlugins(state.plugins, query)
    val interactive = pluginListInteractive(state)
    val showMarket = tab == MARKET_TAB_MARKET

    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onBack,
                contentDescription = stringResource(R.string.plugins_back),
                tint = colors.ink,
                iconSize = 21.dp,
            )
            Spacer(Modifier.width(DdSpacing.Xs))
            Text(
                text = stringResource(R.string.plugins_title),
                modifier = Modifier.weight(1f),
                style = DdType.heading,
                color = colors.ink,
            )
            if (!showMarket) {
                DdIconButton(
                    icon = DdIcons.Plus,
                    onClick = onImport,
                    contentDescription = stringResource(R.string.plugins_import_title),
                    modifier = Modifier.testTag("plugins_import"),
                    tint = colors.ink,
                    iconSize = 21.dp,
                )
            } else {
                MarketRefreshButton(repository = marketRepository)
            }
        },
        modifier = modifier.testTag("plugins_screen"),
    ) {
        DdSegmented(
            options = listOf(
                stringResource(R.string.market_tab_market),
                stringResource(R.string.market_tab_mine),
            ),
            selectedIndex = tab,
            onSelect = { index ->
                haptic(HapticFeedbackType.SegmentTick)
                onTabSelect(index)
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = DdSpacing.Lg, end = DdSpacing.Lg, top = DdSpacing.Xs),
            testTags = listOf("plugins_tab_market", "plugins_tab_mine"),
        )
        DdSearchField(
            query = if (showMarket) marketQuery else query,
            onQueryChange = if (showMarket) onMarketQueryChange else onQueryChange,
            placeholder = stringResource(R.string.plugins_search_placeholder),
            modifier = Modifier.fillMaxWidth().padding(horizontal = DdSpacing.Lg, vertical = DdSpacing.Sm),
            clearContentDescription = stringResource(R.string.search_clear),
            fieldTestTag = "plugins_search_field",
            clearTestTag = "plugins_search_clear",
        )
        if (showMarket) {
            MarketTab(
                repository = marketRepository,
                type = MarketEntryType.Plugin,
                query = marketQuery,
                testTagPrefix = "plugins",
                modifier = Modifier.fillMaxWidth().weight(1f),
                onInstalled = onMarketInstalled,
                hostAccess = hostAccess,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = DdSpacing.Lg, end = DdSpacing.Lg, top = DdSpacing.Sm, bottom = DdSpacing.Huge),
            ) {
                when {
                    state.loading && state.plugins.isEmpty() -> item {
                        DelayedLoadingBlock(
                            loading = true,
                            modifier = Modifier.padding(top = 96.dp),
                        )
                    }

                    visible.isEmpty() -> {
                        if (state.plugins.isEmpty()) {
                            if (state.error == null) {
                                item {
                                    EmptyPlugins(onOpenMarket = { onTabSelect(MARKET_TAB_MARKET) })
                                }
                            }
                        } else {
                            item {
                                DdEmptyState(
                                    text = stringResource(R.string.search_no_match),
                                    icon = DdIcons.Search,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 48.dp)
                                        .testTag("plugins_search_empty"),
                                )
                            }
                        }
                    }

                    else -> itemsIndexed(visible, key = { _, snapshot -> snapshot.id }) { index, snapshot ->
                        Column(Modifier.animateItem()) {
                            if (index > 0) DdRowDivider(leadingInset = 42.dp)
                            PluginRow(
                                snapshot = snapshot,
                                pluginsRoot = pluginsRoot,
                                requiredAccess = requiredAccessById[snapshot.id],
                                hostAccess = hostAccess,
                                interactive = interactive && snapshot.id !in togglingIds,
                                onOpenPage = {
                                    snapshot.pages.firstOrNull()?.let { page ->
                                        onOpenPluginPage(snapshot.id, page.id)
                                    }
                                },
                                onOpenDetail = { onOpenDetail(snapshot) },
                                onSetEnabled = { enabled -> onSetEnabled(snapshot, enabled) },
                                onRetryActivation = { onRetryActivation(snapshot) },
                                onRollback = { onRollback(snapshot) },
                                onUninstall = { onUninstall(snapshot) },
                            )
                        }
                    }
                }
                state.error?.let { error ->
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp, start = DdSpacing.Xs, end = DdSpacing.Xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = error,
                                modifier = Modifier.weight(1f).testTag("plugins_error"),
                                style = DdType.bodySmall,
                                color = colors.danger,
                            )
                            DdTextAction(
                                text = stringResource(R.string.assistant_retry),
                                onClick = onRefresh,
                                modifier = Modifier.testTag("plugins_error_retry"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyPlugins(onOpenMarket: () -> Unit) {
    DdEmptyState(
        text = stringResource(R.string.plugins_empty),
        icon = DdIcons.Puzzle,
        modifier = Modifier.fillMaxWidth().padding(top = 72.dp).testTag("plugins_empty"),
        action = {
            DdTextAction(
                text = stringResource(R.string.plugins_empty_action),
                onClick = onOpenMarket,
                modifier = Modifier.testTag("plugins_empty_market"),
            )
        },
    )
}

@Composable
private fun PluginRow(
    snapshot: PluginSnapshot,
    pluginsRoot: File?,
    requiredAccess: MarketRequiredAccess?,
    hostAccess: HostAccess,
    interactive: Boolean,
    onOpenPage: () -> Unit,
    onOpenDetail: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
    onRetryActivation: () -> Unit,
    onRollback: () -> Unit,
    onUninstall: () -> Unit,
) {
    val colors = soraColors()
    val available = snapshot.availability is PluginAvailabilityUi.Available
    val retryable = snapshot.phase == PluginPhaseUi.FAILED ||
        snapshot.phase == PluginPhaseUi.DEGRADED ||
        (snapshot.phase == PluginPhaseUi.DISABLED && snapshot.lastError != null)
    val failure = snapshot.lastError?.takeIf { retryable }
    val switchDescription = stringResource(R.string.plugins_switch_description, snapshot.name)
    val description = when {
        !available -> (snapshot.availability as? PluginAvailabilityUi.Unavailable)?.reason
            ?: snapshot.summary
        snapshot.phase == PluginPhaseUi.PENDING_RESTART -> stringResource(R.string.plugins_phase_pending_restart)
        else -> snapshot.summary
    }
    val accessHint = if (requiredAccess != null && !requiredAccess.satisfiedBy(hostAccess)) {
        stringResource(R.string.market_access_insufficient)
    } else {
        null
    }
    var menuOpen by remember(snapshot.id) { mutableStateOf(false) }
    DdPressable(
        onClick = { if (snapshot.enabled && snapshot.hasPages) onOpenPage() else onOpenDetail() },
        modifier = Modifier.fillMaxWidth().testTag("plugin_row_${snapshot.id}"),
        shape = DdShapes.Row,
        enabled = true,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(vertical = DdSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PluginIcon(
                icon = snapshot.icon,
                assetsDir = pluginAssetsDir(pluginsRoot, snapshot),
                tint = colors.ink,
                size = 28.dp,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = snapshot.name,
                        modifier = Modifier.weight(1f, fill = false),
                        style = DdType.body,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (requiredAccess != null && requiredAccess != MarketRequiredAccess.Normal) {
                        Spacer(Modifier.width(DdSpacing.Xs))
                        MarketAccessTag(requiredAccess)
                    }
                }
                Spacer(Modifier.height(5.dp))
                if (retryable) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = failure ?: description,
                            modifier = Modifier.weight(1f),
                            style = DdType.bodySmall,
                            color = colors.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        DdTextAction(
                            text = stringResource(R.string.plugins_recovery_retry),
                            onClick = onRetryActivation,
                            modifier = Modifier.testTag("plugin_retry_${snapshot.id}"),
                            enabled = interactive,
                        )
                    }
                } else {
                    Text(
                        text = accessHint ?: description,
                        style = DdType.bodySmall,
                        color = if (accessHint != null) colors.warning else colors.inkTertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(DdSpacing.Xs))
            DdSwitch(
                checked = snapshot.enabled,
                onCheckedChange = onSetEnabled,
                modifier = Modifier
                    .semantics { contentDescription = switchDescription }
                    .testTag("plugin_switch_${snapshot.id}"),
                enabled = interactive,
            )
            Spacer(Modifier.width(DdSpacing.Xs))
            Box {
                DdIconButton(
                    icon = DdIcons.More,
                    onClick = { menuOpen = true },
                    contentDescription = stringResource(R.string.plugins_menu_more),
                    modifier = Modifier.testTag("plugin_menu_${snapshot.id}"),
                    size = 44.dp,
                    iconSize = 18.dp,
                    tint = colors.inkTertiary,
                    enabled = interactive,
                )
                DdMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    menuWidth = 176.dp,
                ) {
                    DdMenuItem(
                        text = stringResource(R.string.plugins_menu_info),
                        onClick = {
                            menuOpen = false
                            onOpenDetail()
                        },
                        icon = DdIcons.Info,
                        testTag = "plugin_menu_info_${snapshot.id}",
                    )
                    if (retryable || failure != null) {
                        DdMenuItem(
                            text = stringResource(R.string.plugins_recovery_retry),
                            onClick = {
                                menuOpen = false
                                onRetryActivation()
                            },
                            icon = DdIcons.Play,
                            testTag = "plugin_menu_retry_${snapshot.id}",
                        )
                        snapshot.previousVersion?.let { previous ->
                            DdMenuItem(
                                text = stringResource(R.string.plugins_recovery_rollback, previous),
                                onClick = {
                                    menuOpen = false
                                    onRollback()
                                },
                                icon = DdIcons.Refresh,
                                testTag = "plugin_menu_rollback_${snapshot.id}",
                            )
                        }
                    }
                    DdMenuItem(
                        text = stringResource(R.string.plugins_menu_uninstall),
                        onClick = {
                            menuOpen = false
                            onUninstall()
                        },
                        destructive = true,
                        icon = DdIcons.Trash,
                        testTag = "plugin_menu_uninstall_${snapshot.id}",
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginDetailSheet(
    snapshot: PluginSnapshot,
    pluginsRoot: File?,
    applyingUpdate: Boolean,
    onApplyUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val publisher = snapshot.publisher
    val retryable = snapshot.phase == PluginPhaseUi.FAILED ||
        snapshot.phase == PluginPhaseUi.DEGRADED ||
        snapshot.phase == PluginPhaseUi.DISABLED
    val failure = snapshot.lastError?.takeIf { retryable }
    DdSubPageHost(
        onDismiss = onDismiss,
        modifier = Modifier.testTag("plugin_detail"),
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onDismiss,
                contentDescription = stringResource(R.string.plugins_back),
                tint = colors.ink,
                iconSize = 21.dp,
            )
            Spacer(Modifier.width(DdSpacing.Xs))
            PluginIcon(
                icon = snapshot.icon,
                assetsDir = pluginAssetsDir(pluginsRoot, snapshot),
                tint = colors.ink,
                size = 24.dp,
            )
            Spacer(Modifier.width(DdSpacing.Sm))
            Text(
                text = snapshot.name,
                modifier = Modifier.weight(1f),
                style = DdType.heading,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = DdSpacing.Xxl)
                .verticalScroll(rememberScrollState()),
        ) {
            if (snapshot.summary.isNotBlank()) {
                Text(
                    text = snapshot.summary,
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
                Spacer(Modifier.height(DdSpacing.Lg))
            }
            failure?.let { error ->
                Text(
                    text = error,
                    style = DdType.bodySmall,
                    color = colors.danger,
                )
                Spacer(Modifier.height(DdSpacing.Md))
            }
            DdGroupCard {
                DdListRow(
                    title = stringResource(R.string.plugins_info_status),
                    value = stringResource(pluginPhaseLabelRes(snapshot.phase)),
                    subtitle = if (snapshot.phase == PluginPhaseUi.PENDING_RESTART) {
                        stringResource(R.string.plugins_pending_update_notice)
                    } else {
                        null
                    },
                )
                DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                DdListRow(
                    title = stringResource(R.string.plugins_info_version),
                    value = snapshot.version,
                )
                if (snapshot.installedVersion != null && snapshot.installedVersion != snapshot.version) {
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_info_installed_version),
                        value = snapshot.installedVersion,
                    )
                }
                if (publisher != null) {
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_info_publisher),
                        value = publisher.name.ifBlank {
                            stringResource(R.string.plugins_info_source_external)
                        },
                    )
                }
                DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                DdListRow(
                    title = stringResource(R.string.plugins_info_source),
                    value = stringResource(
                        if (publisher != null) {
                            R.string.plugins_info_source_external
                        } else {
                            R.string.plugins_info_source_builtin
                        },
                    ),
                )
                if (snapshot.installedSizeBytes != null) {
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_info_size),
                        value = formatPluginSize(context, snapshot.installedSizeBytes),
                    )
                }
                if (snapshot.skills.isNotEmpty()) {
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_info_skills),
                        subtitle = snapshot.skills.joinToString(stringResource(R.string.list_separator)),
                        subtitleMaxLines = 3,
                    )
                }
                if (snapshot.capabilities.isNotEmpty()) {
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_info_capabilities),
                        subtitle = capabilitySummary(snapshot.capabilities),
                        subtitleMaxLines = 3,
                    )
                }
            }
            val pendingVersion = snapshot.pendingVersion
            if (pendingVersion != null) {
                Spacer(Modifier.height(DdSpacing.Lg))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surface)
                        .border(1.dp, colors.hairline.copy(alpha = DdAlpha.Secondary), RoundedCornerShape(14.dp))
                        .padding(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.plugins_pending_update_title, pendingVersion),
                        style = DdType.bodySmall,
                        color = colors.ink,
                    )
                    Spacer(Modifier.height(14.dp))
                    DdPrimaryButton(
                        text = stringResource(
                            if (applyingUpdate) R.string.plugins_updating_update else R.string.plugins_apply_update,
                        ),
                        enabled = !applyingUpdate,
                        onClick = onApplyUpdate,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(DdSpacing.Xxl))
        }
    }
}

private fun copyToCache(context: Context, uri: Uri): File? = runCatching {
    val directory = File(context.cacheDir, "plugin-import").apply { mkdirs() }
    val target = File(directory, "plugin-${System.currentTimeMillis()}.ddp")
    val input = when (uri.scheme) {
        "file" -> uri.path?.let { path -> File(path).takeIf { it.isFile }?.inputStream() }
        else -> runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            ?: runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                    java.io.FileInputStream(descriptor.fileDescriptor)
                }
            }.getOrNull()
    } ?: return@runCatching null
    input.use { source ->
        target.outputStream().use { output -> source.copyTo(output) }
    }
    target
}.getOrNull()
