@file:OptIn(ExperimentalMaterial3Api::class)

package org.signbridge.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import org.signbridge.app.R
import org.signbridge.app.memo.Memo
import org.signbridge.app.ui.theme.TranscriptTextStyle

@Composable
fun MemosScreen(
    vm: MemosViewModel,
    onBack: () -> Unit,
    onSendToTranslator: (String) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val draft = state.draft

    BackHandler { if (draft != null) vm.closeEditor() else onBack() }

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(
                    when {
                        draft == null -> R.string.memos_title
                        draft.id == null -> R.string.memo_new
                        else -> R.string.memo_edit
                    },
                ),
                navigationIcon = {
                    if (draft != null) {
                        IconButton(onClick = { vm.closeEditor() }) {
                            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back_to_memos))
                        }
                    }
                },
            )
        },
        bottomBar = bottomBar,
        floatingActionButton = {
            if (draft == null && state.memos.isNotEmpty()) {
                val label = stringResource(R.string.memo_new)
                ExtendedFloatingActionButton(
                    onClick = { vm.startNew() },
                    // The animated label isn't exposed to accessibility services on its own.
                    modifier = Modifier.semantics { contentDescription = label },
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text(stringResource(R.string.memo_new)) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (draft == null) {
            MemoList(
                memos = state.memos,
                loaded = state.loaded,
                onOpen = { vm.open(it.id) },
                onDelete = vm::requestDelete,
                onUse = { onSendToTranslator(it.body) },
                onNew = { vm.startNew() },
                modifier = Modifier.padding(padding),
            )
        } else {
            MemoEditor(
                draft = draft,
                onTitleChange = vm::onTitleChange,
                onBodyChange = vm::onBodyChange,
                onSave = vm::save,
                onSend = { onSendToTranslator(draft.body) },
                onDelete = vm::requestDeleteDraft,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            )
        }
    }

    state.confirmDelete?.let { memo ->
        AlertDialog(
            onDismissRequest = vm::cancelDelete,
            icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
            title = { Text(stringResource(R.string.memo_delete_title)) },
            text = { Text(stringResource(R.string.memo_delete_body, memo.title)) },
            confirmButton = {
                Button(
                    onClick = vm::confirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(stringResource(R.string.memo_delete)) }
            },
            dismissButton = { TextButton(onClick = vm::cancelDelete) { Text(stringResource(R.string.cancel_listening)) } },
        )
    }
    if (state.confirmDiscard) {
        AlertDialog(
            onDismissRequest = vm::dismissDiscard,
            title = { Text(stringResource(R.string.memo_discard_title)) },
            text = { Text(stringResource(R.string.memo_discard_body)) },
            confirmButton = {
                TextButton(onClick = { vm.closeEditor(discard = true) }) { Text(stringResource(R.string.memo_discard)) }
            },
            dismissButton = { Button(onClick = vm::dismissDiscard) { Text(stringResource(R.string.memo_keep_editing)) } },
        )
    }
}

@Composable
private fun MemosNotice() {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_info),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp),
        )
        Text(
            stringResource(R.string.memos_notice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun MemoList(
    memos: List<Memo>,
    loaded: Boolean,
    onOpen: (Memo) -> Unit,
    onDelete: (Memo) -> Unit,
    onUse: (Memo) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
    ) {
        item { MemosNotice() }
        if (loaded && memos.isEmpty()) {
            item { EmptyMemos(onNew) }
        }
        items(memos, key = { it.id }) { memo -> MemoCard(memo, onOpen, onDelete, onUse) }
    }
}

@Composable
private fun EmptyMemos(onNew: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_notes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(40.dp),
            )
        }
        Text(stringResource(R.string.memos_empty), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.memos_empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onNew, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.memo_new))
        }
    }
}

@Composable
private fun MemoCard(memo: Memo, onOpen: (Memo) -> Unit, onDelete: (Memo) -> Unit, onUse: (Memo) -> Unit) {
    val openLabel = stringResource(R.string.memo_open_cd, memo.title)
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button) { onOpen(memo) }
                .semantics { onClick(label = openLabel) { onOpen(memo); true } }
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(memo.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                memo.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.memo_updated, formatTime(memo.updatedAtMillis)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onUse(memo) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ic_send), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.memo_use))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onDelete(memo) }) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.memo_delete_cd, memo.title),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun MemoEditor(
    draft: MemoDraft,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onSave: () -> Unit,
    onSend: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MemosNotice()
        SectionCard {
            OutlinedTextField(
                value = draft.title,
                onValueChange = onTitleChange,
                label = { Text(stringResource(R.string.memo_title_label)) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
            // Body, timestamps, status and Save stay together above the keyboard.
            Column(Modifier.keepAboveKeyboard(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = draft.body,
                    onValueChange = onBodyChange,
                    label = { Text(stringResource(R.string.memo_body_label)) },
                    minLines = 5,
                    textStyle = TranscriptTextStyle,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    draft.createdAtMillis?.let {
                        Text(
                            stringResource(R.string.memo_created, formatTime(it)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    draft.updatedAtMillis?.let {
                        Text(
                            stringResource(R.string.memo_updated, formatTime(it)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val status = when {
                    draft.justSaved -> stringResource(R.string.memo_saved)
                    draft.dirty -> stringResource(R.string.memo_unsaved)
                    else -> null
                }
                status?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (draft.justSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                Button(
                    onClick = onSave,
                    enabled = draft.canSave,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Icon(painterResource(R.drawable.ic_save), contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.memo_save), style = MaterialTheme.typography.titleMedium)
                }
            }
            OutlinedButton(
                onClick = onSend,
                enabled = draft.body.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(painterResource(R.drawable.ic_send), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.memo_use))
            }
            Text(
                stringResource(R.string.memo_send_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (draft.id != null) {
            TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.memo_delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun formatTime(millis: Long): String {
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.forLanguageTag("ar")) }
    return format.format(Date(millis))
}
