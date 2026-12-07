package io.github.sadami3066.sora.ui.common.market

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdChip
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdEmptyState
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdLoadingBlock
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdPrimaryButton
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSectionLabel
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdTextField
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.market.MarketEntry
import io.github.sadami3066.sora.market.MarketEntryType
import io.github.sadami3066.sora.ui.common.DdSubPageHost
import io.github.sadami3066.sora.market.MarketInstallState
import io.github.sadami3066.sora.market.MarketMcpAuthType
import io.github.sadami3066.sora.market.MarketPluginCompatibility
import io.github.sadami3066.sora.market.MarketPluginMeta
import io.github.sadami3066.sora.market.MarketRepository
import io.github.sadami3066.sora.market.MarketRequiredAccess
import io.github.sadami3066.sora.market.MarketSource
import io.github.sadami3066.sora.market.MarketState
import io.github.sadami3066.sora.runtime.host.HostAccess
import io.github.sadami3066.sora.ui.common.DelayedLoadingBlock
import io.github.sadami3066.sora.ui.common.rememberHapticFeedback
import kotlinx.coroutines.launch

internal const val MARKET_TAB_MARKET = 0

internal const val MARKET_TAB_MINE = 1

@Composable
internal fun MarketTab(
    repository: MarketRepository,
    type: MarketEntryType,
    query: String,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
    onInstalled: suspend () -> Unit = {},
    onAuthorizeMcp: (String) -> Unit = {},
    showIcons: Boolean = true,
    hostAccess: HostAccess = HostAccess.LOCAL,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val language = LocalConfiguration.current.locales[0].language
    val state by repository.state.collectAsStateWithLifecycle()
    val installStates by repository.installStates.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val iconLoader = rememberMarketIconLoader()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmId by rememberSaveable { mutableStateOf<String?>(null) }
    var tokenId by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var retrying by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable(type) { mutableIntStateOf(0) }
    val haptic = rememberHapticFeedback()

    val current = state
    val entries = if (current is MarketState.Ready) repository.entries(type) else emptyList()
    val categories = marketCategoriesIn(entries)
    val activeCategory = category?.takeIf { it in categories }
    val visible = filterMarketEntries(
        filterMarketEntriesByCategory(entries, activeCategory),
        query,
        language,
    )
    val slice = remember(visible, page) { paginateMarketEntries(visible, page) }
    val selected = entries.firstOrNull { it.id == selectedId }
    val confirm = entries.firstOrNull { it.id == confirmId }
    val tokenEntry = entries.firstOrNull { it.id == tokenId }

    LaunchedEffect(categories, category) {
        if (category != null && category !in categories) category = null
    }

    var previousFilter by remember(type) { mutableStateOf(activeCategory to query) }
    LaunchedEffect(activeCategory, query) {
        val nextFilter = activeCategory to query
        if (nextFilter != previousFilter) {
            previousFilter = nextFilter
            if (page != 0) page = 0
        }
    }

    LaunchedEffect(slice.page) {
        if (page != slice.page) page = slice.page
    }

    fun install(entry: MarketEntry, apiKey: String? = null) {
        scope.launch {
            repository.install(entry, apiKey).onSuccess {
                haptic(HapticFeedbackType.Confirm)
                onInstalled()
                when {
                    apiKey != null -> tokenId = null
                    entry.type == MarketEntryType.Plugin -> {
                        selectedId = null
                        confirmId = null
                        Toast.makeText(
                            context,
                            R.string.plugins_market_installed_hint,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    entry.mcp?.auth?.type == MarketMcpAuthType.OAuth -> {
                        selectedId = null
                        confirmId = null
                        Toast.makeText(context, R.string.market_oauth_hint, Toast.LENGTH_SHORT).show()
                        onAuthorizeMcp(entry.id)
                    }
                }
            }.onFailure {
                haptic(HapticFeedbackType.Reject)
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().testTag("${testTagPrefix}_market"),
    ) {
        when (current) {
            MarketState.Loading -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                DelayedLoadingBlock(
                    loading = true,
                    modifier = Modifier.padding(top = DdSpacing.Huge + DdSpacing.Sm),
                    text = stringResource(R.string.market_loading),
                )
            }

            is MarketState.Failed -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = DdSpacing.Huge + DdSpacing.Lg),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (retrying) {
                        DdLoadingBlock(text = stringResource(R.string.market_loading))
                    } else {
                        Text(
                            text = current.message,
                            style = DdType.bodySmall,
                            color = colors.inkSecondary,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(DdSpacing.Sm))
                        DdTextAction(
                            text = stringResource(R.string.market_retry),
                            onClick = {
                                if (retrying) return@DdTextAction
                                retrying = true
                                scope.launch {
                                    try {
                                        repository.refresh(force = true)
                                    } finally {
                                        retrying = false
                                    }
                                }
                            },
                            modifier = Modifier.testTag("${testTagPrefix}_market_retry"),
                        )
                    }
                }
            }

            is MarketState.Ready -> {
                if (current.source != MarketSource.Network) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = DdSpacing.Lg, vertical = DdSpacing.Xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.market_offline_notice),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("${testTagPrefix}_market_offline"),
                            style = DdType.bodySmall,
                            color = colors.inkTertiary,
                        )
                        DdTextAction(
                            text = stringResource(R.string.market_refresh),
                            onClick = { scope.launch { repository.refresh(force = true) } },
                            color = colors.accent,
                            modifier = Modifier.testTag("${testTagPrefix}_market_refresh"),
                        )
                    }
                }
                if (categories.isNotEmpty()) {
                    MarketCategoryBar(
                        categories = categories,
                        selected = activeCategory,
                        onSelect = { category = it },
                        testTagPrefix = testTagPrefix,
                        modifier = Modifier.background(colors.paper),
                    )
                }
                when {
                    entries.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f)) {
                        DdEmptyState(
                            text = stringResource(R.string.market_empty),
                            icon = marketPlaceholderIcon(type),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = DdSpacing.Lg),
                            action = {
                                DdTextAction(
                                    text = stringResource(R.string.market_retry),
                                    onClick = {
                                        if (!retrying) {
                                            retrying = true
                                            scope.launch {
                                                try {
                                                    repository.refresh(force = true)
                                                } finally {
                                                    retrying = false
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("${testTagPrefix}_market_empty_retry"),
                                )
                            },
                        )
                    }

                    visible.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f)) {
                        DdEmptyState(
                            text = stringResource(R.string.search_no_match),
                            icon = DdIcons.Search,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = DdSpacing.Lg),
                        )
                    }

                    else -> AnimatedContent(
                        targetState = activeCategory to slice.page,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clipToBounds(),
                        transitionSpec = {
                            val spec = when {
                                targetState.first == initialState.first && targetState.second > initialState.second ->
                                    (fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                                        slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { (it * 0.06f).toInt() }) togetherWith
                                        (fadeOut(tween(140, easing = FastOutSlowInEasing)) +
                                            slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -(it * 0.06f).toInt() })

                                targetState.first == initialState.first && targetState.second < initialState.second ->
                                    (fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                                        slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -(it * 0.06f).toInt() }) togetherWith
                                        (fadeOut(tween(140, easing = FastOutSlowInEasing)) +
                                            slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { (it * 0.06f).toInt() })

                                else ->
                                    fadeIn(tween(180, easing = FastOutSlowInEasing)) togetherWith
                                        fadeOut(tween(120, easing = FastOutSlowInEasing))
                            }
                            spec.using(SizeTransform(clip = true))
                        },
                        label = "market_page",
                    ) { (targetCategory, targetPage) ->
                        val pageVisible = remember(entries, targetCategory, query, language) {
                            filterMarketEntries(
                                filterMarketEntriesByCategory(entries, targetCategory),
                                query,
                                language,
                            )
                        }
                        val pageSlice = remember(pageVisible, targetPage) {
                            paginateMarketEntries(pageVisible, targetPage)
                        }
                        val pageListState = rememberLazyListState()
                        var previousQuery by remember(targetCategory, targetPage) { mutableStateOf(query) }
                        LaunchedEffect(query) {
                            if (query != previousQuery) {
                                previousQuery = query
                                if (pageListState.firstVisibleItemIndex > 0 || pageListState.firstVisibleItemScrollOffset > 0) {
                                    pageListState.scrollToItem(0)
                                }
                            }
                        }
                        val isCurrentPage = targetCategory == activeCategory && targetPage == slice.page
                        LazyColumn(
                            state = pageListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = DdSpacing.Xxl),
                        ) {
                            itemsIndexed(pageSlice.items, key = { _, entry -> entry.id }) { index, entry ->
                                Column(Modifier.padding(horizontal = DdSpacing.Lg)) {
                                    if (index > 0) DdRowDivider(leadingInset = DdSpacing.Xl)
                                    val installState = installStates[entry.id]
                                    MarketRow(
                                        entry = entry,
                                        language = language,
                                        status = marketEntryStatus(entry, installState, repository.installedVersion(entry)),
                                        progress = (installState as? MarketInstallState.Installing)?.progress,
                                        iconLoader = iconLoader,
                                        showIcons = showIcons,
                                        onClick = { selectedId = entry.id },
                                        modifier = Modifier.testTag("${testTagPrefix}_market_row_${entry.id}"),
                                    )
                                }
                            }
                            if (pageSlice.totalPages > 1) {
                                item(key = "${testTagPrefix}_market_pagination") {
                                    MarketPaginationBar(
                                        page = pageSlice.page,
                                        totalPages = pageSlice.totalPages,
                                        testTagPrefix = testTagPrefix,
                                        onPrev = {
                                            if (isCurrentPage) {
                                                page = (slice.page - 1).coerceAtLeast(0)
                                            }
                                        },
                                        onNext = {
                                            if (isCurrentPage) {
                                                page = (slice.page + 1).coerceAtMost(slice.totalPages - 1)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (selected != null) {
        MarketDetailSheet(
            entry = selected,
            language = language,
            installState = installStates[selected.id],
            installedVersion = repository.installedVersion(selected),
            hostAccess = hostAccess,
            pluginCompatibility = repository.pluginCompatibility(selected),
            iconLoader = iconLoader,
            onDismiss = { selectedId = null },
            onInstall = {
                when {
                    selected.type != MarketEntryType.Mcp -> install(selected)
                    selected.mcp?.auth?.type == MarketMcpAuthType.ApiKey -> {
                        confirmId = null
                        tokenId = selected.id
                    }
                    else -> confirmId = selected.id
                }
            },
            onAuthorize = {
                selectedId = null
                onAuthorizeMcp(selected.id)
            },
            testTagPrefix = testTagPrefix,
        )
    }

    if (confirm != null) {
        DdDialog(
            onDismissRequest = { confirmId = null },
            title = stringResource(R.string.market_mcp_confirm_title),
            content = {
                Text(
                    text = stringResource(R.string.market_mcp_confirm_message, confirm.name(language)),
                    style = DdType.body,
                    color = colors.inkSecondary,
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.market_cancel),
                    onClick = { confirmId = null },
                    color = colors.inkSecondary,
                )
                DdTextAction(
                    text = stringResource(R.string.market_confirm),
                    onClick = {
                        confirmId = null
                        install(confirm)
                    },
                )
            },
        )
    }

    if (tokenEntry != null) {
        val auth = tokenEntry.mcp?.auth
        val hint = tokenEntry.mcp?.authHint?.resolve(language)
        val failed = installStates[tokenEntry.id] as? MarketInstallState.Failed
        var token by rememberSaveable(tokenEntry.id) { mutableStateOf("") }
        DdDialog(
            onDismissRequest = { tokenId = null },
            title = stringResource(R.string.market_auth_token_title),
            content = {
                Text(
                    text = stringResource(R.string.market_mcp_confirm_message, tokenEntry.name(language)),
                    style = DdType.bodySmall,
                    color = colors.inkTertiary,
                )
                Spacer(Modifier.height(12.dp))
                DdTextField(
                    value = token,
                    onValueChange = { token = it },
                    placeholder = auth?.placeholder?.resolve(language)?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.market_auth_token_placeholder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_market_token_field"),
                )
                if (!hint.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(text = hint, style = DdType.bodySmall, color = colors.inkTertiary)
                }
                val helpUrl = auth?.helpUrl
                if (!helpUrl.isNullOrBlank()) {
                    MarketLinkAction(
                        text = stringResource(R.string.market_auth_help),
                        onClick = { openMarketUrl(context, helpUrl) },
                        modifier = Modifier.testTag("${testTagPrefix}_market_token_help"),
                    )
                }
                if (failed != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = failed.message,
                        style = DdType.bodySmall,
                        color = colors.danger,
                    )
                }
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.market_cancel),
                    onClick = { tokenId = null },
                    color = colors.inkSecondary,
                )
                DdTextAction(
                    text = stringResource(R.string.market_install),
                    onClick = { install(tokenEntry, token) },
                    enabled = token.isNotBlank(),
                )
            },
        )
    }
}

private val marketCategoryLabels = mapOf(
    "office" to R.string.market_category_office,
    "content" to R.string.market_category_content,
    "dev" to R.string.market_category_dev,
    "study" to R.string.market_category_study,
    "research" to R.string.market_category_research,
    "business" to R.string.market_category_business,
    "design" to R.string.market_category_design,
    "life" to R.string.market_category_life,
)

@Composable
private fun MarketCategoryBar(
    categories: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = DdSpacing.Lg, vertical = DdSpacing.Sm),
        horizontalArrangement = Arrangement.spacedBy(DdSpacing.Sm),
    ) {
        DdChip(
            text = stringResource(R.string.market_category_all),
            onClick = { onSelect(null) },
            selected = selected == null,
            modifier = Modifier
                .height(44.dp)
                .testTag("${testTagPrefix}_market_category_all"),
        )
        categories.forEach { category ->
            DdChip(
                text = stringResource(marketCategoryLabels.getValue(category)),
                onClick = { onSelect(category) },
                selected = selected == category,
                modifier = Modifier
                    .height(44.dp)
                    .testTag("${testTagPrefix}_market_category_$category"),
            )
        }
    }
}

@Composable
private fun MarketRow(
    entry: MarketEntry,
    language: String,
    status: MarketEntryStatus,
    progress: Int?,
    iconLoader: MarketIconLoader,
    showIcons: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val name = entry.name(language)
    val publisher = if (entry.type == MarketEntryType.Plugin) marketPublisherDisplay(entry.plugin) else null
    DdPressable(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        contentDescription = name,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcons) {
                MarketEntryIcon(entry = entry, loader = iconLoader)
                Spacer(Modifier.width(DdSpacing.Md))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = name,
                        modifier = Modifier.weight(1f, fill = false),
                        style = DdType.body.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val requiredAccess = entry.plugin?.requiredAccess
                    if (requiredAccess != null && requiredAccess != MarketRequiredAccess.Normal) {
                        Spacer(Modifier.width(DdSpacing.Xs))
                        MarketAccessTag(requiredAccess)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = listOfNotNull(entry.summary(language).takeIf { it.isNotBlank() }, publisher).joinToString(" · "),
                    style = DdType.bodySmall,
                    color = colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = statusLabel(status, progress),
                modifier = Modifier.widthIn(max = 120.dp),
                style = DdType.chip,
                color = when (status) {
                    MarketEntryStatus.Install, MarketEntryStatus.Update -> colors.accent
                    MarketEntryStatus.Failed -> colors.danger
                    MarketEntryStatus.Installed, MarketEntryStatus.Installing -> colors.inkTertiary
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun marketPublisherDisplay(plugin: MarketPluginMeta?): String? {
    plugin ?: return null
    return plugin.publisherName?.takeIf { it.isNotBlank() }
        ?: plugin.publisherKeyId?.takeIf { it.isNotBlank() }?.take(12)
}

@Composable
private fun statusLabel(status: MarketEntryStatus, progress: Int?): String = when (status) {
    MarketEntryStatus.Install -> stringResource(R.string.market_install)
    MarketEntryStatus.Installed -> stringResource(R.string.market_status_installed)
    MarketEntryStatus.Update -> stringResource(R.string.market_status_update)
    MarketEntryStatus.Installing -> if (progress != null) {
        stringResource(R.string.market_status_installing_progress, progress)
    } else {
        stringResource(R.string.market_status_installing)
    }

    MarketEntryStatus.Failed -> stringResource(R.string.market_status_failed)
}

@Composable
private fun MarketDetailSheet(
    entry: MarketEntry,
    language: String,
    installState: MarketInstallState?,
    installedVersion: String?,
    hostAccess: HostAccess,
    pluginCompatibility: MarketPluginCompatibility,
    iconLoader: MarketIconLoader,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onAuthorize: () -> Unit,
    testTagPrefix: String,
) {
    val colors = soraColors()
    val context = LocalContext.current
    val status = marketEntryStatus(entry, installState, installedVersion)
    val progress = (installState as? MarketInstallState.Installing)?.progress
    val sizeText = entry.artifact?.let { formatMarketSize(it.size) }
    val mcp = entry.mcp
    val metaRows = mutableListOf<Pair<String, String>>()
    if (entry.type != MarketEntryType.Mcp) {
        if (entry.version.isNotBlank()) {
            metaRows += stringResource(R.string.market_detail_version) to entry.version
        }
        if (sizeText != null) {
            metaRows += stringResource(R.string.market_detail_size) to sizeText
        }
        val plugin = entry.plugin
        if (entry.type == MarketEntryType.Plugin && plugin != null) {
            val publisher = marketPublisherDisplay(plugin)
            if (publisher != null) {
                metaRows += stringResource(R.string.market_detail_publisher) to publisher
            }
        }
        val skill = entry.skill
        if (entry.type == MarketEntryType.Skill && skill != null) {
            val license = skill.license
            if (!license.isNullOrBlank()) {
                metaRows += stringResource(R.string.market_detail_license) to license
            }
            val source = skill.source
            if (!source.isNullOrBlank()) {
                metaRows += stringResource(R.string.market_detail_source) to source
            }
        }
    } else if (mcp != null) {
        metaRows += stringResource(R.string.market_detail_endpoint) to mcp.url
        if (mcp.headers.isNotEmpty()) {
            metaRows += stringResource(R.string.market_detail_headers) to
                mcp.headers.entries.joinToString("\n") { header -> "${header.key}: ${header.value}" }
        }
    }

    DdSubPageHost(
        onDismiss = onDismiss,
        modifier = Modifier.testTag("${testTagPrefix}_market_detail"),
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onDismiss,
                contentDescription = stringResource(R.string.market_cancel),
                tint = colors.ink,
                iconSize = 21.dp,
            )
            Spacer(Modifier.width(DdSpacing.Xs))
            MarketEntryIcon(entry = entry, loader = iconLoader, size = 34.dp)
            Spacer(Modifier.width(DdSpacing.Sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.name(language),
                    style = DdType.heading,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = if (entry.type == MarketEntryType.Mcp) {
                    stringResource(R.string.market_type_mcp)
                } else {
                    listOfNotNull(entry.version.takeIf { it.isNotBlank() }, sizeText).joinToString(" · ")
                }
                val requiredAccess = entry.plugin?.requiredAccess?.takeIf {
                    it != MarketRequiredAccess.Normal
                }
                if (subtitle.isNotEmpty() || requiredAccess != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                modifier = Modifier.weight(1f, fill = false),
                                style = DdType.micro,
                                color = colors.inkTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (requiredAccess != null) {
                            if (subtitle.isNotEmpty()) {
                                Spacer(Modifier.width(DdSpacing.Sm))
                            }
                            MarketAccessTag(requiredAccess)
                        }
                    }
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                val failed = installState as? MarketInstallState.Failed
                if (failed != null) {
                    Text(
                        text = failed.message,
                        modifier = Modifier.padding(bottom = 8.dp),
                        style = DdType.bodySmall,
                        color = colors.danger,
                    )
                }
                DdPrimaryButton(
                    text = statusLabel(status, progress),
                    onClick = onInstall,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = pluginCompatibility == MarketPluginCompatibility.Compatible &&
                        (status == MarketEntryStatus.Install ||
                            status == MarketEntryStatus.Update ||
                            status == MarketEntryStatus.Failed),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            var previewViewerIndex by rememberSaveable { mutableStateOf<Int?>(null) }
            DdSectionLabel(stringResource(R.string.market_detail_about))
            val summary = entry.summary(language)
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    style = DdType.body,
                    color = colors.inkSecondary,
                )
            }
            val description = entry.description(language)
            if (description.isNotBlank() && description != summary) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = description,
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            if (metaRows.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                DdSectionLabel(stringResource(R.string.market_detail_info))
                metaRows.forEach { (label, value) ->
                    MarketMetaRow(label = label, value = value)
                }
            }
            val requiredAccess = entry.plugin?.requiredAccess
            if (requiredAccess != null && !requiredAccess.satisfiedBy(hostAccess)) {
                Spacer(Modifier.height(DdSpacing.Md))
                Text(
                    text = stringResource(R.string.market_access_insufficient),
                    style = DdType.bodySmall,
                    color = colors.warning,
                )
            }
            val compatibilityNotice = when (pluginCompatibility) {
                MarketPluginCompatibility.ApiLevelTooOld -> stringResource(
                    R.string.market_plugin_api_retired,
                    entry.plugin?.apiLevel ?: 0,
                )

                MarketPluginCompatibility.ApiLevelTooNew -> stringResource(R.string.market_plugin_requires_newer_app)
                MarketPluginCompatibility.HostTooOld -> stringResource(
                    R.string.market_plugin_requires_host_version,
                    entry.plugin?.minHostVersion.orEmpty(),
                )

                MarketPluginCompatibility.Compatible -> null
            }
            if (compatibilityNotice != null) {
                Spacer(Modifier.height(DdSpacing.Md))
                Text(
                    text = compatibilityNotice,
                    style = DdType.bodySmall,
                    color = colors.danger,
                )
            }
            val previews = entry.plugin?.previewUrls.orEmpty()
            if (previews.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                DdSectionLabel(stringResource(R.string.market_detail_previews))
                Spacer(Modifier.height(DdSpacing.Sm))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(DdSpacing.Sm),
                ) {
                    previews.forEachIndexed { index, url ->
                        MarketPreviewCard(
                            url = url,
                            contentDescription = stringResource(
                                R.string.market_preview_content_description,
                                entry.name(language),
                                index + 1,
                            ),
                            modifier = Modifier
                                .width(144.dp)
                                .height(320.dp)
                                .clip(DdShapes.Medium),
                            onClick = { previewViewerIndex = index },
                        )
                    }
                }
            }
            previewViewerIndex?.let { index ->
                MarketPreviewViewer(
                    urls = previews,
                    initialPage = index,
                    title = entry.name(language),
                    onDismiss = { previewViewerIndex = null },
                )
            }
            if (entry.type == MarketEntryType.Mcp && mcp != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.market_mcp_notice),
                    style = DdType.bodySmall,
                    color = colors.inkTertiary,
                )
                val auth = mcp.auth
                val authHint = mcp.authHint?.resolve(language)
                if ((auth != null && auth.type != MarketMcpAuthType.None) || !authHint.isNullOrBlank()) {
                    Spacer(Modifier.height(16.dp))
                    DdSectionLabel(stringResource(R.string.market_detail_auth))
                    when (auth?.type) {
                        MarketMcpAuthType.ApiKey -> Text(
                            text = stringResource(R.string.market_auth_type_apikey),
                            style = DdType.bodySmall,
                            color = colors.inkSecondary,
                        )

                        MarketMcpAuthType.OAuth -> Text(
                            text = stringResource(R.string.market_auth_type_oauth),
                            style = DdType.bodySmall,
                            color = colors.inkSecondary,
                        )

                        MarketMcpAuthType.None, null -> Unit
                    }
                    if (!authHint.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = authHint,
                            style = DdType.bodySmall,
                            color = colors.inkTertiary,
                        )
                    }
                    val helpUrl = auth?.helpUrl
                    if (!helpUrl.isNullOrBlank()) {
                        MarketLinkAction(
                            text = stringResource(R.string.market_auth_help),
                            onClick = { openMarketUrl(context, helpUrl) },
                        )
                    }
                    if (auth?.type == MarketMcpAuthType.OAuth && status == MarketEntryStatus.Installed) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.market_oauth_hint),
                            style = DdType.bodySmall,
                            color = colors.inkTertiary,
                        )
                        MarketLinkAction(
                            text = stringResource(R.string.market_oauth_action),
                            onClick = onAuthorize,
                            modifier = Modifier.testTag("${testTagPrefix}_market_authorize"),
                        )
                    }
                }
            }
            val tags = entry.tags(language)
            if (tags.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                DdSectionLabel(stringResource(R.string.market_detail_tags))
                Text(
                    text = tags.joinToString(" · "),
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MarketMetaRow(label: String, value: String) {
    val colors = soraColors()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.width(72.dp),
            style = DdType.bodySmall,
            color = colors.inkTertiary,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = DdType.bodySmall,
            color = colors.inkSecondary,
        )
    }
}

@Composable
private fun MarketLinkAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    DdPressable(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            modifier = Modifier.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = text, style = DdType.label, color = colors.accent)
            Spacer(Modifier.width(4.dp))
            DdIcon(icon = DdIcons.External, tint = colors.accent, size = 14.dp)
        }
    }
}

private fun openMarketUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

@Composable
private fun MarketPaginationBar(
    page: Int,
    totalPages: Int,
    testTagPrefix: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val colors = soraColors()
    val hasPrev = page > 0
    val hasNext = page + 1 < totalPages
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = DdSpacing.Lg, vertical = DdSpacing.Lg)
            .testTag("${testTagPrefix}_market_pagination"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        DdPressable(
            onClick = onPrev,
            enabled = hasPrev,
            modifier = Modifier
                .heightIn(min = 44.dp)
                .testTag("${testTagPrefix}_market_page_prev"),
            shape = DdShapes.Pill,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = DdSpacing.Md, vertical = DdSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DdSpacing.Xs),
            ) {
                DdIcon(
                    icon = DdIcons.ChevronRight,
                    modifier = Modifier.graphicsLayer { rotationZ = 180f },
                    tint = if (hasPrev) colors.ink else colors.inkTertiary.copy(alpha = 0.38f),
                    size = 14.dp,
                )
                Text(
                    text = stringResource(R.string.market_page_prev),
                    style = DdType.label,
                    color = if (hasPrev) colors.ink else colors.inkTertiary.copy(alpha = 0.38f),
                )
            }
        }
        Text(
            text = stringResource(R.string.market_page_indicator, page + 1, totalPages),
            modifier = Modifier.testTag("${testTagPrefix}_market_page_indicator"),
            style = DdType.numeric,
            color = colors.inkSecondary,
            maxLines = 1,
            softWrap = false,
        )
        DdPressable(
            onClick = onNext,
            enabled = hasNext,
            modifier = Modifier
                .heightIn(min = 44.dp)
                .testTag("${testTagPrefix}_market_page_next"),
            shape = DdShapes.Pill,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = DdSpacing.Md, vertical = DdSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DdSpacing.Xs),
            ) {
                Text(
                    text = stringResource(R.string.market_page_next),
                    style = DdType.label,
                    color = if (hasNext) colors.ink else colors.inkTertiary.copy(alpha = 0.38f),
                )
                DdIcon(
                    icon = DdIcons.ChevronRight,
                    tint = if (hasNext) colors.ink else colors.inkTertiary.copy(alpha = 0.38f),
                    size = 14.dp,
                )
            }
        }
    }
}

@Composable
internal fun MarketRefreshButton(
    repository: MarketRepository,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    if (refreshing) {
        Box(modifier.size(44.dp), contentAlignment = Alignment.Center) {
            DdSpinner()
        }
    } else {
        DdIconButton(
            icon = DdIcons.Refresh,
            onClick = {
                scope.launch {
                    refreshing = true
                    try {
                        repository.refresh(force = true)
                    } finally {
                        refreshing = false
                    }
                }
            },
            contentDescription = stringResource(R.string.market_refresh),
            modifier = modifier.testTag("market_refresh"),
            iconSize = 21.dp,
        )
    }
}
