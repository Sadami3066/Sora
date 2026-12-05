package io.github.sadami3066.sora.ui.groups

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.design.DdIcon
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.RuntimeWorkspace
import io.github.sadami3066.sora.ui.common.BotAvatar

@Composable
internal fun GroupAvatar(
    members: List<RuntimeWorkspace>,
    size: Dp = 32.dp,
    modifier: Modifier = Modifier,
) {
    val colors = soraColors()
    val shape = RoundedCornerShape(size * 0.26f)
    val preview = members.take(4)

    if (preview.size == 1) {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .border(0.5.dp, colors.hairline.copy(alpha = 0.7f), shape),
            contentAlignment = Alignment.Center,
        ) {
            BotAvatar(
                workspace = preview[0],
                size = size,
            )
        }
        return
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(colors.raised)
            .border(0.5.dp, colors.hairline.copy(alpha = 0.7f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (preview.isEmpty()) {
            DdIcon(
                icon = DdIcons.Workspace,
                tint = colors.inkTertiary,
                size = size * 0.52f,
            )
        } else {
            val cellSize = size * 0.42f
            val tileShape = RoundedCornerShape(cellSize * 0.22f)
            Column(
                modifier = Modifier.fillMaxSize().padding(size * 0.05f),
                verticalArrangement = Arrangement.spacedBy(size * 0.04f, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(size * 0.04f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(cellSize).clip(tileShape)) {
                        BotAvatar(workspace = preview[0], size = cellSize)
                    }
                    Box(Modifier.size(cellSize).clip(tileShape)) {
                        BotAvatar(workspace = preview[1], size = cellSize)
                    }
                }
                if (preview.size >= 3) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(size * 0.04f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(cellSize).clip(tileShape)) {
                            BotAvatar(workspace = preview[2], size = cellSize)
                        }
                        if (preview.size >= 4) {
                            Box(Modifier.size(cellSize).clip(tileShape)) {
                                BotAvatar(workspace = preview[3], size = cellSize)
                            }
                        }
                    }
                }
            }
        }
    }
}
