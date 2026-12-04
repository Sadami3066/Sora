package io.github.sadami3066.sora.ui.plugins

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdDialog
import io.github.sadami3066.sora.design.DdGroupCard
import io.github.sadami3066.sora.design.DdListRow
import io.github.sadami3066.sora.design.DdPrimaryButton
import io.github.sadami3066.sora.design.DdRowDivider
import io.github.sadami3066.sora.design.DdSwitch
import io.github.sadami3066.sora.design.DdTextAction
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.plugin.manager.ExternalInspectionUi
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.ui.common.DdSubPageHost

@Composable
internal fun PluginImportDialog(
    inspection: ExternalInspectionUi,
    trustPublisher: Boolean,
    busy: Boolean,
    error: String?,
    onTrustChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    val context = LocalContext.current
    DdSubPageHost(
        title = stringResource(R.string.plugins_import_title),
        onDismiss = onDismiss,
        backContentDescription = stringResource(R.string.plugins_back),
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DdSpacing.Xxl, vertical = DdSpacing.Md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DdTextAction(
                    text = stringResource(R.string.plugins_cancel),
                    onClick = onDismiss,
                    color = colors.inkSecondary,
                )
                Spacer(Modifier.weight(1f))
                if (inspection.error == null) {
                    DdPrimaryButton(
                        text = stringResource(R.string.plugins_import_confirm),
                        onClick = onConfirm,
                        enabled = !busy && (inspection.trusted || trustPublisher),
                    )
                }
            }
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DdSpacing.Xxl, vertical = DdSpacing.Sm),
        ) {
            if (inspection.error != null) {
                Text(
                    text = inspection.error,
                    style = DdType.bodySmall,
                    color = colors.danger,
                    modifier = Modifier.padding(horizontal = DdSpacing.Xs, vertical = DdSpacing.Sm),
                )
            } else {
                DdGroupCard {
                    DdListRow(title = inspection.name)
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_import_version),
                        value = inspection.version,
                    )
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_import_size),
                        value = formatPluginSize(context, inspection.size),
                    )
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_import_sha256),
                        value = inspection.sha256.take(16),
                    )
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_import_publisher),
                        value = inspection.publisherName.ifBlank { inspection.publisherKeyId.take(12) },
                        subtitle = inspection.publisherKeyId,
                    )
                    DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                    DdListRow(
                        title = stringResource(R.string.plugins_import_provides),
                        value = providedSummary(inspection),
                    )
                    if (inspection.capabilities.isNotEmpty()) {
                        DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                        DdListRow(
                            title = stringResource(R.string.plugins_import_capabilities),
                            value = capabilitySummary(inspection.capabilities),
                        )
                    }
                    if (inspection.permissions.isNotEmpty()) {
                        DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                        DdListRow(
                            title = stringResource(R.string.plugins_import_permissions),
                            value = permissionSummary(inspection.permissions),
                        )
                    }
                    if (inspection.components.isNotEmpty()) {
                        DdRowDivider(leadingInset = DdSpacing.RowHorizontal)
                        DdListRow(
                            title = stringResource(R.string.plugins_import_components),
                            value = componentSummary(inspection.components),
                        )
                    }
                }
                if (!inspection.trusted) {
                    Spacer(Modifier.height(10.dp))
                    DdGroupCard {
                        DdListRow(
                            title = stringResource(R.string.plugins_import_trust_publisher),
                            onClick = { onTrustChange(!trustPublisher) },
                            trailing = {
                                DdSwitch(
                                    checked = trustPublisher,
                                    onCheckedChange = onTrustChange,
                                    modifier = Modifier.padding(start = DdSpacing.Sm),
                                )
                            },
                        )
                    }
                }
                error?.let { message ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = message,
                        style = DdType.bodySmall,
                        color = colors.danger,
                        modifier = Modifier.padding(horizontal = DdSpacing.Xs),
                    )
                }
            }
        }
    }
}

@Composable
internal fun PluginImportResultDialog(
    restartRequired: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = soraColors()
    DdDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.plugins_import_success),
        content = {
            Text(
                text = stringResource(
                    if (restartRequired) R.string.plugins_import_restart else R.string.plugins_import_done,
                ),
                style = DdType.bodySmall,
                color = colors.inkSecondary,
            )
        },
        actions = {
            DdTextAction(
                text = stringResource(R.string.plugins_close),
                onClick = onDismiss,
                color = colors.accent,
            )
        },
    )
}

private fun providedSummary(inspection: ExternalInspectionUi): String = buildString {
    val provides = inspection.provides
    if (provides.tools.isNotEmpty()) append(provides.tools.joinToString(", "))
    if (provides.skills.isNotEmpty()) {
        if (isNotEmpty()) append(" · ")
        append(provides.skills.joinToString(", "))
    }
    if (provides.pages.isNotEmpty()) {
        if (isNotEmpty()) append(" · ")
        append(provides.pages.joinToString(", "))
    }
    if (provides.themes.isNotEmpty()) {
        if (isNotEmpty()) append(" · ")
        append(provides.themes.joinToString(", "))
    }
    if (isEmpty()) append("-")
}
