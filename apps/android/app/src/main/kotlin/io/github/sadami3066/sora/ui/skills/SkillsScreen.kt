package io.github.sadami3066.sora.ui.skills

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.ui.common.rememberHapticFeedback
import io.github.sadami3066.sora.data.InstalledSkill
import io.github.sadami3066.sora.data.SkillArchiveResult
import io.github.sadami3066.sora.data.SkillRepository
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdEmptyState
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdRadius
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdPressable
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSearchField
import io.github.sadami3066.sora.design.DdSegmented
import io.github.sadami3066.sora.design.DdShapes
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdSwitch
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.ui.common.DdSubPageHost
import io.github.sadami3066.sora.market.MarketEntryType
import io.github.sadami3066.sora.market.MarketRepository
import io.github.sadami3066.sora.ui.common.market.MARKET_TAB_MARKET
import io.github.sadami3066.sora.ui.common.DelayedLoadingBlock
import io.github.sadami3066.sora.ui.common.market.MarketRefreshButton
import io.github.sadami3066.sora.ui.common.market.MarketTab
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_ARCHIVE_BYTES = 32 * 1024 * 1024

private sealed interface ArchiveRead {
    data class Success(val bytes: ByteArray, val fallbackName: String) : ArchiveRead
    data class Failure(@StringRes val messageRes: Int) : ArchiveRead
}

@Composable
fun SkillsScreen(
    repository: SkillRepository,
    marketRepository: MarketRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = rememberHapticFeedback()
    val installSuccessTemplate = stringResource(R.string.skills_install_success)
    val holder = remember(repository) { SkillsStateHolder(repository, scope) }
    val state by holder.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(MARKET_TAB_MARKET) }
    var marketQuery by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(holder) {
        holder.start()
    }
    LifecycleResumeEffect(holder) {
        holder.resume()
        onPauseOrDispose { }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                when (val read = readArchive(context, uri)) {
                    is ArchiveRead.Failure -> {
                        haptic(HapticFeedbackType.Reject)
                        holder.reportInstallError(
                            R.string.skills_install_failed_title,
                            read.messageRes,
                        )
                    }

                    is ArchiveRead.Success -> {
                        val result = holder.install(read.bytes, read.fallbackName)
                        if (result is SkillArchiveResult.Success) {
                            haptic(HapticFeedbackType.Confirm)
                            Toast.makeText(
                                context,
                                String.format(installSuccessTemplate, result.skill.name),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            }
        }
    }

    SkillsContent(
        state = state,
        onBack = onBack,
        tab = tab,
        onTabSelect = { tab = it },
        marketQuery = marketQuery,
        onMarketQueryChange = { marketQuery = it },
        onQueryChange = holder::setQuery,
        onRetry = holder::retry,
        onDelete = holder::remove,
        onInstall = { picker.launch(arrayOf("*/*")) },
        onDismissInstallError = holder::dismissInstallError,
        readContent = holder::readContent,
        marketRepository = marketRepository,
        onMarketInstalled = { holder.refresh() },
        modifier = modifier,
    )
}

@Composable
private fun SkillsContent(
    state: SkillsUiState,
    onBack: () -> Unit,
    tab: Int,
    onTabSelect: (Int) -> Unit,
    marketQuery: String,
    onMarketQueryChange: (String) -> Unit,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onDelete: (InstalledSkill) -> Unit,
    onInstall: () -> Unit,
    onDismissInstallError: () -> Unit,
    readContent: suspend (String) -> String?,
    marketRepository: MarketRepository,
    onMarketInstalled: suspend () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val haptic = rememberHapticFeedback()
    var selected by remember { mutableStateOf<InstalledSkill?>(null) }
    var deleteTarget by remember { mutableStateOf<InstalledSkill?>(null) }
    val showMarket = tab == MARKET_TAB_MARKET

    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onBack,
                contentDescription = stringResource(R.string.skills_back),
                tint = colors.ink,
                iconSize = 21.dp,
            )
            Spacer(Modifier.width(DdSpacing.Xs))
            Text(
                text = stringResource(R.string.skills_title),
                modifier = Modifier.weight(1f),
                style = DdType.heading,
                color = colors.ink,
            )
            if (!showMarket) {
                if (state.installing) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        DdSpinner(size = 20.dp)
                    }
                } else {
                    DdIconButton(
                        icon = DdIcons.Plus,
                        onClick = onInstall,
                        contentDescription = stringResource(R.string.skills_install),
                        modifier = Modifier.testTag("skills_install"),
                        tint = colors.ink,
                        iconSize = 21.dp,
                    )
                }
            } else {
                MarketRefreshButton(repository = marketRepository)
            }
        },
        modifier = modifier.testTag("skills_screen"),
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
            testTags = listOf("skills_tab_market", "skills_tab_mine"),
        )
        DdSearchField(
            query = if (showMarket) marketQuery else state.searchQuery,
            onQueryChange = if (showMarket) onMarketQueryChange else onQueryChange,
            placeholder = stringResource(R.string.skills_search_placeholder),
            modifier = Modifier.fillMaxWidth().padding(horizontal = DdSpacing.Lg, vertical = DdSpacing.Sm),
            clearContentDescription = stringResource(R.string.search_clear),
            fieldTestTag = "skills_search_field",
            clearTestTag = "skills_search_clear",
        )
        if (showMarket) {
            MarketTab(
                repository = marketRepository,
                type = MarketEntryType.Skill,
                query = marketQuery,
                testTagPrefix = "skills",
                modifier = Modifier.fillMaxWidth().weight(1f),
                onInstalled = onMarketInstalled,
                showIcons = false,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = DdSpacing.Lg, end = DdSpacing.Lg, bottom = DdSpacing.Xxxl),
            ) {
                when {
                    state.loading && state.items.isEmpty() -> item {
                        DelayedLoadingBlock(
                            loading = true,
                            modifier = Modifier.padding(top = 72.dp),
                        )
                    }

                    state.items.isEmpty() && state.error != null -> item {
                        Box(
                            Modifier.fillMaxWidth().padding(top = 72.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            SkillsErrorRow(error = state.error, onRetry = onRetry)
                        }
                    }

                    state.items.isEmpty() -> item { EmptySkills(onInstall = onInstall) }

                    state.visibleItems.isEmpty() -> item {
                        DdEmptyState(
                            text = stringResource(R.string.search_no_match),
                            icon = DdIcons.Search,
                            modifier = Modifier.fillMaxWidth().padding(top = 72.dp),
                        )
                    }

                    else -> {
                        if (state.error != null) {
                            item {
                                SkillsErrorRow(
                                    error = state.error,
                                    onRetry = onRetry,
                                    modifier = Modifier.padding(top = DdSpacing.Sm),
                                )
                            }
                        }
                        item { Spacer(Modifier.height(DdSpacing.Sm)) }
                        itemsIndexed(state.visibleItems, key = { _, skill -> skill.id }) { index, skill ->
                            SkillCardRow(
                                skill = skill,
                                first = index == 0,
                                last = index == state.visibleItems.lastIndex,
                                togglingIds = state.togglingIds,
                                onOpen = { selected = skill },
                                modifier = Modifier.animateItem(),
                            )
                        }
                        item { Spacer(Modifier.height(DdSpacing.Lg)) }
                    }
                }
            }
        }
    }

    selected?.let { skill ->
        SkillDetailSheet(
            skill = skill,
            readContent = readContent,
            deleteEnabled = skill.id !in state.togglingIds,
            onDismiss = { selected = null },
            onDelete = { deleteTarget = skill },
        )
    }

    deleteTarget?.let { skill ->
        DdDialog(
            onDismissRequest = { deleteTarget = null },
            modifier = Modifier.testTag("skill_delete_dialog"),
            title = stringResource(R.string.skills_delete_title),
            content = {
                Text(
                    text = stringResource(R.string.skills_delete_message, skill.name),
                    style = DdType.bodySmall,
                    color = soraColors().inkSecondary,
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.skills_cancel),
                    onClick = { deleteTarget = null },
                    color = soraColors().inkSecondary,
                )
                DdTextAction(
                    text = stringResource(R.string.skills_delete_confirm),
                    onClick = {
                        haptic(HapticFeedbackType.Reject)
                        deleteTarget = null
                        if (selected?.id == skill.id) selected = null
                        onDelete(skill)
                    },
                    modifier = Modifier.testTag("skill_delete_confirm"),
                    color = soraColors().danger,
                )
            },
        )
    }

    state.installError?.let { current ->
        DdDialog(
            onDismissRequest = onDismissInstallError,
            modifier = Modifier.testTag("skills_error_dialog"),
            title = stringResource(current.titleRes),
            content = {
                Text(
                    text = stringResource(current.messageRes),
                    style = DdType.bodySmall,
                    color = soraColors().inkSecondary,
                )
            },
            actions = {
                DdTextAction(
                    text = stringResource(R.string.skills_close),
                    onClick = onDismissInstallError,
                    modifier = Modifier.testTag("skills_error_close"),
                )
            },
        )
    }
}

@Composable
private fun SkillsErrorRow(
    error: SkillsError,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${stringResource(error.titleRes)} · ${stringResource(error.messageRes)}",
            modifier = Modifier.weight(1f),
            style = DdType.bodySmall,
            color = colors.danger,
        )
        if (error.retryable) {
            Spacer(Modifier.width(DdSpacing.Sm))
            DdTextAction(
                text = stringResource(R.string.skills_retry),
                onClick = onRetry,
                modifier = Modifier.testTag("skills_list_retry"),
            )
        }
    }
}

@Composable
private fun EmptySkills(onInstall: () -> Unit) {
    DdEmptyState(
        text = stringResource(R.string.skills_empty_title),
        icon = DdIcons.Sparkles,
        modifier = Modifier.fillMaxWidth().padding(top = 72.dp),
        action = {
            DdTextAction(
                text = stringResource(R.string.skills_install),
                onClick = onInstall,
                modifier = Modifier.testTag("skills_empty_install"),
            )
        },
    )
}

@Composable
private fun SkillCardRow(
    skill: InstalledSkill,
    first: Boolean,
    last: Boolean,
    togglingIds: Set<String>,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val shape = when {
        first && last -> DdShapes.Row
        first -> RoundedCornerShape(topStart = DdRadius.Row, topEnd = DdRadius.Row)
        last -> RoundedCornerShape(bottomStart = DdRadius.Row, bottomEnd = DdRadius.Row)
        else -> RectangleShape
    }
    Column(modifier) {
        if (!first) DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
        DdPressable(
            onClick = onOpen,
            modifier = Modifier.fillMaxWidth().testTag("skill_${skill.id}"),
            shape = shape,
            background = colors.surface,
            contentDescription = skill.name,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(horizontal = DdSpacing.RowHorizontal, vertical = DdSpacing.Md),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = skill.name,
                    style = DdType.body,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                skill.description.takeIf { it.isNotBlank() }?.let { subtitle ->
                    Spacer(Modifier.height(DdSpacing.Xxs))
                    Text(
                        text = subtitle,
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualTag() {
    val colors = soraColors()
    Text(
        text = stringResource(R.string.skills_manual),
        style = DdType.micro,
        color = colors.inkTertiary,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun SkillDetailSheet(
    skill: InstalledSkill,
    readContent: suspend (String) -> String?,
    deleteEnabled: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = soraColors()
    var content by remember(skill.id) { mutableStateOf<String?>(null) }
    var loading by remember(skill.id) { mutableStateOf(true) }
    LaunchedEffect(skill.id) {
        content = readContent(skill.id)
        loading = false
    }
    DdSubPageHost(
        title = skill.name,
        onDismiss = onDismiss,
        modifier = Modifier.testTag("skill_detail"),
        backContentDescription = stringResource(R.string.skills_back),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = DdSpacing.Xxl)
                .verticalScroll(rememberScrollState()),
        ) {
            if (skill.description.isNotBlank()) {
                Text(
                    text = skill.description,
                    style = DdType.bodySmall,
                    color = colors.inkSecondary,
                )
                Spacer(Modifier.height(DdSpacing.Lg))
            }
            Spacer(Modifier.height(DdSpacing.Xl))
            Text(
                text = stringResource(R.string.skills_detail_content),
                style = DdType.micro,
                color = colors.inkTertiary,
            )
            Spacer(Modifier.height(DdSpacing.Sm))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DdShapes.Medium)
                    .background(colors.wash)
                    .padding(DdSpacing.Md),
            ) {
                when {
                    loading -> DdSpinner(size = 18.dp)
                    content.isNullOrBlank() -> Text(
                        text = stringResource(R.string.skills_detail_empty),
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                    )

                    else -> Text(
                        text = content.orEmpty(),
                        style = DdType.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        ),
                        color = colors.inkSecondary,
                    )
                }
            }
            Spacer(Modifier.height(DdSpacing.Xl))
            DdTextAction(
                text = stringResource(R.string.skills_delete_confirm),
                onClick = onDelete,
                enabled = deleteEnabled,
                modifier = Modifier.testTag("skill_delete"),
                color = colors.danger,
            )
            Spacer(Modifier.height(DdSpacing.Xxl))
        }
    }
}

private suspend fun readArchive(context: Context, uri: Uri): ArchiveRead = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    var displayName: String? = null
    var size: Long? = null
    runCatching {
        resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    displayName = cursor.getString(nameIndex)
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
    }
    val declaredSize = size
    if (declaredSize != null && declaredSize > MAX_ARCHIVE_BYTES) {
        return@withContext ArchiveRead.Failure(R.string.skills_install_too_large)
    }
    val bytes = runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0
            while (total <= MAX_ARCHIVE_BYTES) {
                val read = stream.read(buffer, 0, minOf(buffer.size, MAX_ARCHIVE_BYTES + 1 - total))
                if (read < 0) break
                output.write(buffer, 0, read)
                total += read
            }
            output.toByteArray()
        }
    }.getOrNull() ?: return@withContext ArchiveRead.Failure(R.string.skills_install_unreadable)
    if (bytes.size > MAX_ARCHIVE_BYTES) {
        return@withContext ArchiveRead.Failure(R.string.skills_install_too_large)
    }
    val name = displayName
        ?.substringBeforeLast('.')
        ?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
        ?: "skill"
    ArchiveRead.Success(bytes, name)
}
