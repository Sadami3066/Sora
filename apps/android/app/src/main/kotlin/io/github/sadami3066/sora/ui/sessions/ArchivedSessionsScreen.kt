package io.github.sadami3066.sora.ui.sessions

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdEmptyState
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSearchField
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdSpinner
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.ArchivedSessionSummary
import io.github.sadami3066.sora.ui.common.rememberRelativeTime

@Composable
fun ArchivedSessionsScreen(
    botName: String,
    archives: List<ArchivedSessionSummary>,
    loading: Boolean = false,
    error: String? = null,
    onBack: () -> Unit,
    onOpenArchive: (ArchivedSessionSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    var query by rememberSaveable { mutableStateOf("") }
    val ordered = remember(archives) { archives.sortedByDescending { it.archivedAt } }
    val filtered = remember(ordered, query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) ordered else ordered.filter {
            it.preview.contains(trimmed, ignoreCase = true)
        }
    }
    BackHandler(onBack = onBack)
    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onBack,
                contentDescription = stringResource(R.string.drawer_back),
                modifier = Modifier.testTag("archived_back"),
                tint = colors.ink,
            )
            Spacer(Modifier.width(DdSpacing.Xs))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.drawer_archived_title),
                    style = DdType.heading,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (botName.isNotBlank()) {
                    Text(
                        text = botName,
                        style = DdType.bodySmall,
                        color = colors.inkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (ordered.isNotEmpty()) {
                Spacer(Modifier.width(DdSpacing.Sm))
                Text(
                    text = "${ordered.size}",
                    modifier = Modifier.padding(end = DdSpacing.Lg),
                    style = DdType.numeric,
                    color = colors.inkTertiary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        },
        modifier = modifier.testTag("archived_sessions"),
    ) {
        when {
            loading && ordered.isEmpty() -> {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    DdSpinner()
                }
            }

            error != null && ordered.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = DdSpacing.Xxl),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = error, style = DdType.body, color = colors.danger)
                }
            }

            ordered.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = DdSpacing.Xxl),
                    contentAlignment = Alignment.Center,
                ) {
                    DdEmptyState(
                        text = stringResource(R.string.drawer_archived_empty),
                        icon = DdIcons.Archive,
                    )
                }
            }

            else -> {
                DdSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = stringResource(R.string.drawer_search_archived_placeholder),
                    modifier = Modifier
                        .padding(horizontal = DdSpacing.Lg, vertical = DdSpacing.Xs)
                        .testTag("archived_search"),
                    clearContentDescription = stringResource(R.string.drawer_search_clear),
                    fieldTestTag = "archived_search_field",
                    clearTestTag = "archived_search_clear",
                )
                if (filtered.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = DdSpacing.Xxl),
                        contentAlignment = Alignment.Center,
                    ) {
                        DdEmptyState(
                            text = stringResource(R.string.drawer_search_empty),
                            icon = DdIcons.Search,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = DdSpacing.Lg, vertical = DdSpacing.Sm),
                    ) {
                        item(key = "archives_card") {
                            DdGroupCard {
                                filtered.forEachIndexed { index, archive ->
                                    val timeLabel = rememberRelativeTime(archive.archivedAt)
                                    val previewTitle = archive.preview.trim().ifEmpty {
                                        stringResource(R.string.drawer_archived_title)
                                    }
                                    val subtitle = buildString {
                                        if (timeLabel.isNotEmpty()) append(timeLabel)
                                        if (archive.messageCount > 0) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${archive.messageCount}")
                                        }
                                    }.ifEmpty { null }
                                    DdListRow(
                                        icon = DdIcons.Archive,
                                        title = previewTitle,
                                        subtitle = subtitle,
                                        onClick = { onOpenArchive(archive) },
                                        showChevron = true,
                                        modifier = Modifier.testTag("archived_${archive.archiveId}"),
                                    )
                                    if (index < filtered.lastIndex) DdRowDivider(leadingInset = 50.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
