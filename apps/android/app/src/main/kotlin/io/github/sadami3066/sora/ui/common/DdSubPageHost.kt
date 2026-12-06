package io.github.sadami3066.sora.ui.common

import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdIconButton
import io.github.sadami3066.sora.design.DdIcons
import io.github.sadami3066.sora.design.DdPageScaffold
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors

/**
 * Full-screen edge-to-edge sub-page container backed by an undecorated Dialog and DdPageScaffold.
 * Preserves nested sheets and confirm dialogs on top of the current back stack without mutating :design.
 */
@Composable
fun DdSubPageHost(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    backEnabled: Boolean = true,
    backContentDescription: String = stringResource(R.string.settings_back),
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = soraColors()
    DdSubPageHost(
        onDismiss = onDismiss,
        modifier = modifier,
        backEnabled = backEnabled,
        topBar = {
            DdIconButton(
                icon = DdIcons.ArrowLeft,
                onClick = { if (backEnabled) onDismiss() },
                contentDescription = backContentDescription,
                tint = colors.ink,
                iconSize = 21.dp,
            )
            Spacer(Modifier.width(DdSpacing.Xs))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = DdType.heading,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = DdType.micro,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            actions()
        },
        bottomBar = bottomBar,
        content = content,
    )
}

@Composable
fun DdSubPageHost(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    topBar: @Composable RowScope.() -> Unit,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = soraColors()
    Dialog(
        onDismissRequest = { if (backEnabled) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = backEnabled,
            dismissOnClickOutside = false,
        ),
    ) {
        val dialogView = LocalView.current
        @Suppress("DEPRECATION")
        val softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        LaunchedEffect(dialogView) {
            val window = (dialogView.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            window.setDimAmount(0f)
            window.setSoftInputMode(softInputMode)
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        BackHandler(enabled = backEnabled, onBack = onDismiss)
        CompositionLocalProvider(LocalContentColor provides colors.ink) {
            DdPageScaffold(
                topBar = topBar,
                modifier = modifier.fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    content = content,
                )
                bottomBar?.let { bar ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = DdSpacing.Xs),
                    ) {
                        bar()
                    }
                }
            }
        }
    }
}
