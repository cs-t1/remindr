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
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import io.github.cst1.remindr.MainActivity
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.QuickAddBar

@Composable
fun QuickAddScaffold(
    qa: QuickAdd,
    snackbar: SnackbarHostState,
    request: Pair<String, Long>?,
    expanded: MutableState<Boolean>? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val dense = LocalDense.current
    val text by qa.text.collectAsStateWithLifecycle()
    val preview by qa.preview.collectAsStateWithLifecycle()
    val busy by qa.busy.collectAsStateWithLifecycle()
    val ai by qa.aiAvailable.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val voice = rememberVoiceInput { qa.onText(it) }
    LaunchedEffect(request) {
        when (request?.first) {
            MainActivity.REQUEST_QUICK_ADD -> when {
                dense.dense -> sheet = true
                expanded != null -> expanded.value = true
                else -> runCatching { focus.requestFocus() }
            }
            MainActivity.REQUEST_VOICE -> voice()
        }
    }

    val open = expanded?.value ?: true
    if (expanded != null && !dense.dense) {
        LaunchedEffect(open) {
            if (open) {
                withFrameNanos { }
                runCatching { focus.requestFocus() }
            }
        }
        BackHandler(enabled = open) { expanded.value = false }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!dense.dense && open) {
                QuickAddBar(
                    text = text, onText = qa::onText, preview = preview, aiAvailable = ai, busy = busy,
                    onSubmit = { qa.submit(); expanded?.value = false }, onAi = qa::ai, onVoice = voice,
                    modifier = Modifier.imePadding().padding(horizontal = dense.gutter, vertical = dense.gap),
                    focusRequester = focus,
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
                onSubmit = { qa.submit(); sheet = false }, onAi = qa::ai, onVoice = voice,
                modifier = Modifier.imePadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun rememberVoiceInput(onResult: (String) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onResult)
    }
    return {
        runCatching {
            launcher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say an event, reminder or note"),
            )
        }
    }
}
