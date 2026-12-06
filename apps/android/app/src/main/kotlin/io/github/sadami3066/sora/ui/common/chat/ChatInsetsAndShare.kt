package io.github.sadami3066.sora.ui.common.chat

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.data.AttachmentExport
import io.github.sadami3066.sora.data.AttachmentRef
import io.github.sadami3066.sora.data.AttachmentStore
import io.github.sadami3066.sora.data.exportShareIntent
import io.github.sadami3066.sora.ui.common.shareChooser
import java.io.File

internal data class SuperWindowInsetsState(
    val statusTopPx: Int,
    val bottomInset: Modifier,
)

@Composable
internal fun rememberSuperWindowInsets(): SuperWindowInsetsState {
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val navigationBottomPx = with(density) { WindowInsets.navigationBars.getBottom(density) }
    val statusTopPx = with(density) { WindowInsets.statusBars.getTop(density) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var stableStatusTopPx by remember { mutableIntStateOf(statusTopPx) }
    var stableNavigationBottomPx by remember { mutableIntStateOf(navigationBottomPx) }
    SideEffect {
        if (windowFocused) {
            stableStatusTopPx = statusTopPx
            stableNavigationBottomPx = navigationBottomPx
        }
    }
    val bottomInset = Modifier.layout { measurable, constraints ->
        val inset = maxOf(imeInsets.getBottom(this), stableNavigationBottomPx).coerceAtLeast(0)
        val available = constraints.maxHeight
        if (available == androidx.compose.ui.unit.Constraints.Infinity) {
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        } else {
            val contentHeight = (available - inset).coerceAtLeast(0)
            val placeable = measurable.measure(
                constraints.copy(minHeight = 0, maxHeight = contentHeight),
            )
            layout(placeable.width, placeable.height + inset) { placeable.place(0, 0) }
        }
    }
    return SuperWindowInsetsState(statusTopPx = stableStatusTopPx, bottomInset = bottomInset)
}

internal suspend fun shareResolvedAttachment(
    context: Context,
    attachmentStore: AttachmentStore,
    ref: AttachmentRef,
    root: File,
    shareTitle: String,
    shareFailedMessage: String,
    exportDone: String,
    exportDonePathFormat: String,
) {
    val intent = attachmentStore.shareIntent(ref, root)
    if (intent != null) {
        context.startActivity(shareChooser(context, intent, shareTitle))
        return
    }
    val export = attachmentStore.export(ref, root)
    val exportIntent = export?.let { exportShareIntent(context, it, ref.name, ref.mime) }
    if (export != null && exportIntent != null) {
        val message = if (export is AttachmentExport.SharedStorage) {
            String.format(exportDonePathFormat, export.file.absolutePath)
        } else {
            exportDone
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        context.startActivity(shareChooser(context, exportIntent, shareTitle))
    } else {
        Toast.makeText(context, shareFailedMessage, Toast.LENGTH_SHORT).show()
    }
}

internal suspend fun exportResolvedAttachment(
    context: Context,
    attachmentStore: AttachmentStore,
    ref: AttachmentRef,
    root: File,
    shareTitle: String,
    exportDonePathFormat: String,
) {
    when (val export = attachmentStore.export(ref, root)) {
        null -> Toast.makeText(context, R.string.files_export_failed, Toast.LENGTH_SHORT).show()
        is AttachmentExport.SharedStorage -> {
            Toast.makeText(
                context,
                String.format(exportDonePathFormat, export.file.absolutePath),
                Toast.LENGTH_LONG,
            ).show()
            exportShareIntent(context, export, ref.name, ref.mime)
                ?.let { context.startActivity(shareChooser(context, it, shareTitle)) }
        }
        is AttachmentExport.Download -> Toast.makeText(context, R.string.files_export_done, Toast.LENGTH_SHORT).show()
    }
}
