package io.github.sadami3066.sora.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.COMPACTION_TRIGGER_DEFAULT
import io.github.sadami3066.sora.data.COMPACTION_TRIGGER_MAX
import io.github.sadami3066.sora.data.COMPACTION_TRIGGER_MIN
import io.github.sadami3066.sora.data.normalizeCompactionTriggerPercent
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdSectionLabel
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors

@Composable
fun AgentSettingsScreen(
    onOpenWebSearch: () -> Unit,
    compactionTriggerPercent: Int = COMPACTION_TRIGGER_DEFAULT,
    onCompactionTriggerPercentChange: (Int) -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    DdPageScaffold(
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = onBack,
                contentDescription = stringResource(R.string.settings_back),
                tint = colors.ink,
                iconSize = 21.dp,
            )
        },
        modifier = modifier.testTag("agent_settings"),
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DdSpacing.ScreenHorizontal),
        ) {
            Text(
                text = stringResource(R.string.agent_settings_title),
                style = DdType.pageTitle,
                color = colors.ink,
            )
            Spacer(Modifier.height(DdSpacing.Xl))
            DdSectionLabel(
                stringResource(R.string.agent_section_capabilities),
                Modifier.padding(start = DdSpacing.Xs),
            )
            Spacer(Modifier.height(DdSpacing.Sm))
            DdGroupCard {
                DdListRow(
                    title = stringResource(R.string.agent_web_search),
                    value = stringResource(R.string.agent_web_search_value),
                    onClick = onOpenWebSearch,
                    showChevron = true,
                    modifier = Modifier.testTag("agent_web_search"),
                )
            }
            Spacer(Modifier.height(24.dp))
            DdSectionLabel(
                stringResource(R.string.agent_section_context),
                Modifier.padding(start = DdSpacing.Xs),
            )
            Spacer(Modifier.height(DdSpacing.Sm))
            DdGroupCard {
                SteppedIntSliderRow(
                    title = stringResource(R.string.agent_compaction_threshold_title),
                    subtitle = stringResource(R.string.agent_compaction_threshold_summary),
                    valueText = { p -> stringResource(R.string.agent_compaction_threshold_value, p) },
                    value = compactionTriggerPercent,
                    min = COMPACTION_TRIGGER_MIN,
                    max = COMPACTION_TRIGGER_MAX,
                    stepSize = 5,
                    normalize = ::normalizeCompactionTriggerPercent,
                    onChange = onCompactionTriggerPercentChange,
                    sliderTag = "agent_compaction_threshold_slider",
                )
            }
            Spacer(Modifier.height(DdSpacing.Huge))
        }
    }
}
