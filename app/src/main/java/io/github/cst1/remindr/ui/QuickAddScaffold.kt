package io.github.cst1.remindr.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.QuickAddBar

@Composable
fun QuickAddScaffold(qa: QuickAdd, snackbar: SnackbarHostState, content: @Composable (PaddingValues) -> Unit) {
    val dense = LocalDense.current
    val text by qa.text.collectAsStateWithLifecycle()
    val preview by qa.preview.collectAsStateWithLifecycle()
    val busy by qa.busy.collectAsStateWithLifecycle()
    val ai by qa.aiAvailable.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!dense.dense) {
                QuickAddBar(
                    text = text, onText = qa::onText, preview = preview, aiAvailable = ai, busy = busy,
                    onSubmit = { qa.submit() }, onAi = qa::ai,
                    modifier = Modifier.imePadding().padding(horizontal = dense.gutter, vertical = dense.gap),
                )
            }
        },
        floatingActionButton = {
            if (dense.dense) {
                SmallFloatingActionButton(onClick = { sheet = true }) { Icon(Icons.Rounded.Add, "Add") }
            }
        },
        content = content,
    )

    if (sheet) {
        ModalBottomSheet(onDismissRequest = { sheet = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            QuickAddBar(
                text = text, onText = qa::onText, preview = preview, aiAvailable = ai, busy = busy,
                onSubmit = { qa.submit(); sheet = false }, onAi = qa::ai,
                modifier = Modifier.imePadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
