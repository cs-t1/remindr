package io.github.cst1.remindr.ui.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.db.NoteEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun NotesScreen() {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val navigator = rememberListDetailPaneScaffoldNavigator<Long>()
    val query = remember { MutableStateFlow("") }
    val q by query.collectAsStateWithLifecycle()
    val notes by remember { query.flatMapLatest { if (it.isBlank()) c.db.notes().all() else c.db.notes().search(it) } }
        .collectAsStateWithLifecycle(emptyList())

    fun open(id: Long) = scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, id) }

    NavigableListDetailPaneScaffold(
        navigator = navigator,
        listPane = {
            AnimatedPane {
                Scaffold(
                    floatingActionButton = {
                        ExtendedFloatingActionButton(
                            onClick = {
                                scope.launch {
                                    val now = System.currentTimeMillis()
                                    open(c.db.notes().insert(NoteEntity(title = "", createdAt = now, updatedAt = now)))
                                }
                            },
                            icon = { Icon(Icons.Rounded.Add, null) },
                            text = { Text("Note") },
                        )
                    },
                ) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        Text("Notes", Modifier.padding(start = 20.dp, top = 16.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        TextField(
                            value = q,
                            onValueChange = { query.value = it },
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            placeholder = { Text("Search notes") },
                            leadingIcon = { Icon(Icons.Rounded.Search, null) },
                            singleLine = true,
                            shape = CircleShape,
                            colors = TextFieldDefaults.colors(
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        )
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(notes, key = { it.id }) { n -> NoteCard(n, selected = navigator.currentDestination?.contentKey == n.id) { open(n.id) } }
                        }
                    }
                }
            }
        },
        detailPane = {
            AnimatedPane {
                val id = navigator.currentDestination?.contentKey
                if (id == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Pick a note or start a new one", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    NoteEditor(id, onDeleted = { scope.launch { navigator.navigateBack() } })
                }
            }
        },
    )
}

@Composable
private fun NoteCard(n: NoteEntity, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(n.title.ifBlank { "Untitled" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (n.pinned) Icon(Icons.Rounded.PushPin, null, Modifier.padding(start = 4.dp), tint = MaterialTheme.colorScheme.primary)
            }
            if (n.body.isNotBlank()) Text(n.body, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val tag = when {
                n.eventId != null -> "Event note · "
                n.reminderId != null -> "Reminder note · "
                else -> ""
            }
            Text(tag + Instant.ofEpochMilli(n.updatedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM HH:mm")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NoteEditor(id: Long, onDeleted: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var note by remember(id) { mutableStateOf<NoteEntity?>(null) }
    var title by remember(id) { mutableStateOf("") }
    var body by remember(id) { mutableStateOf("") }
    LaunchedEffect(id) {
        note = c.db.notes().get(id)
        title = note?.title.orEmpty()
        body = note?.body.orEmpty()
    }
    LaunchedEffect(title, body) {
        val n = note ?: return@LaunchedEffect
        if (n.title == title && n.body == body) return@LaunchedEffect
        delay(400)
        val updated = n.copy(title = title, body = body, updatedAt = System.currentTimeMillis())
        c.db.notes().update(updated)
        note = updated
    }
    val clear = TextFieldDefaults.colors(
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
    )
    Column(Modifier.fillMaxSize().imePadding().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(title, { title = it }, Modifier.weight(1f), placeholder = { Text("Title") }, textStyle = MaterialTheme.typography.headlineSmall, colors = clear, singleLine = true)
            IconToggleButton(checked = note?.pinned == true, onCheckedChange = { p ->
                scope.launch { note?.copy(pinned = p)?.let { c.db.notes().update(it); note = it } }
            }) { Icon(Icons.Rounded.PushPin, "Pin") }
            IconButton(onClick = { scope.launch { c.db.notes().delete(id); onDeleted() } }) { Icon(Icons.Rounded.Delete, "Delete") }
        }
        TextField(body, { body = it }, Modifier.fillMaxSize(), placeholder = { Text("Write anything…") }, colors = clear)
    }
}
