package io.github.sadami3066.sora.ui.mcp

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.sadami3066.sora.R
import io.github.sadami3066.sora.design.DdPrimaryButton
import io.github.sadami3066.sora.design.DdSpacing
import io.github.sadami3066.sora.design.DdTextArea
import io.github.sadami3066.sora.design.DdType
import io.github.sadami3066.sora.design.soraColors
import io.github.sadami3066.sora.runtime.McpConfigStore
import io.github.sadami3066.sora.ui.common.DdSubPageHost
import kotlinx.coroutines.launch

@Composable
internal fun McpImportSheet(
    store: McpConfigStore,
    onDismiss: () -> Unit,
    onReloadSessions: suspend () -> Unit,
    onCommitted: () -> Unit,
) {
    val colors = soraColors()
    val scope = rememberCoroutineScope()
    val template = stringResource(R.string.mcp_import_template)
    val fallbackError = stringResource(R.string.mcp_import_error)
    var text by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }

    fun submit() {
        if (importing) return
        error = null
        importing = true
        scope.launch {
            val result = runCatching {
                store.importServers(text)
                onReloadSessions()
            }
            importing = false
            result.fold(
                onSuccess = {
                    onCommitted()
                    onDismiss()
                },
                onFailure = { failure ->
                    error = failure.message?.takeIf { it.isNotBlank() } ?: fallbackError
                },
            )
        }
    }

    DdSubPageHost(
        title = stringResource(R.string.mcp_import_title),
        onDismiss = onDismiss,
        backContentDescription = stringResource(R.string.mcp_back),
        bottomBar = {
            Column(Modifier.fillMaxWidth().padding(horizontal = DdSpacing.Xxl, vertical = DdSpacing.Sm)) {
                DdPrimaryButton(
                    text = stringResource(R.string.mcp_import_save),
                    onClick = { submit() },
                    modifier = Modifier.fillMaxWidth().testTag("mcp_import_save"),
                    enabled = !importing && text.isNotBlank(),
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = DdSpacing.Xxl),
        ) {
            DdTextArea(
                value = text,
                onValueChange = {
                    text = it
                    error = null
                },
                placeholder = template,
                modifier = Modifier.padding(top = DdSpacing.Sm),
                minHeight = 260.dp,
                maxHeight = 560.dp,
                testTag = "mcp_import_json",
            )
            error?.let { message ->
                Text(
                    text = message,
                    modifier = Modifier.padding(top = DdSpacing.Md),
                    style = DdType.bodySmall,
                    color = colors.danger,
                )
            }
            Spacer(Modifier.height(DdSpacing.Xxl))
        }
    }
}
