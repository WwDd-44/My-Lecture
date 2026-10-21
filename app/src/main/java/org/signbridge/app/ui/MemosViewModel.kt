package org.signbridge.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.signbridge.app.memo.Memo
import org.signbridge.app.memo.MemoRepository

/** The memo being written or edited. [id] is null until the memo is first saved. */
data class MemoDraft(
    val id: Long? = null,
    val title: String = "",
    val body: String = "",
    val createdAtMillis: Long? = null,
    val updatedAtMillis: Long? = null,
    /** True when title or body differ from what is stored. */
    val dirty: Boolean = false,
    val justSaved: Boolean = false,
) {
    val canSave: Boolean get() = body.isNotBlank() && dirty
}

data class MemosUiState(
    val memos: List<Memo> = emptyList(),
    val loaded: Boolean = false,
    val draft: MemoDraft? = null,
    /** Memo waiting for the user to confirm deletion. */
    val confirmDelete: Memo? = null,
    /** The user tried to leave a draft with unsaved changes. */
    val confirmDiscard: Boolean = false,
)

class MemosViewModel(private val repository: MemoRepository) : ViewModel() {

    private val local = MutableStateFlow(MemosUiState())

    val state: StateFlow<MemosUiState> = combine(repository.memos, local) { memos, ui ->
        ui.copy(memos = memos, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), MemosUiState())

    /** Starts a new, unsaved memo, optionally pre-filled with typed or recognized text. */
    fun startNew(body: String = "") {
        local.update { it.copy(draft = MemoDraft(body = body, dirty = body.isNotBlank()), confirmDiscard = false) }
    }

    fun open(id: Long) {
        viewModelScope.launch {
            val memo = repository.get(id) ?: return@launch
            local.update { it.copy(draft = memo.toDraft(), confirmDiscard = false) }
        }
    }

    fun onTitleChange(title: String) {
        local.update { s -> s.copy(draft = s.draft?.copy(title = title, dirty = true, justSaved = false)) }
    }

    fun onBodyChange(body: String) {
        local.update { s -> s.copy(draft = s.draft?.copy(body = body, dirty = true, justSaved = false)) }
    }

    fun save() {
        val draft = local.value.draft ?: return
        if (!draft.canSave) return
        val title = draft.title.trim().ifEmpty { titleFrom(draft.body) }
        val body = draft.body
        viewModelScope.launch {
            val id = draft.id?.also { repository.update(it, title, body) } ?: repository.create(title, body)
            val stored = repository.get(id) ?: return@launch
            local.update { s ->
                // Keep any typing that happened while saving.
                val current = s.draft
                val unchanged = current != null && current.title == draft.title && current.body == body
                s.copy(
                    draft = if (unchanged) stored.toDraft().copy(justSaved = true) else current?.copy(
                        id = stored.id,
                        createdAtMillis = stored.createdAtMillis,
                        updatedAtMillis = stored.updatedAtMillis,
                    ),
                )
            }
        }
    }

    /** Leaves the editor; asks first if there are unsaved changes, unless [discard]. */
    fun closeEditor(discard: Boolean = false) {
        local.update { s ->
            if (!discard && s.draft?.dirty == true) s.copy(confirmDiscard = true) else s.copy(draft = null, confirmDiscard = false)
        }
    }

    fun dismissDiscard() {
        local.update { it.copy(confirmDiscard = false) }
    }

    fun requestDelete(memo: Memo) {
        local.update { it.copy(confirmDelete = memo) }
    }

    /** Deletes the draft's stored memo, after confirmation. */
    fun requestDeleteDraft() {
        val id = local.value.draft?.id ?: return
        viewModelScope.launch { repository.get(id)?.let(::requestDelete) }
    }

    fun cancelDelete() {
        local.update { it.copy(confirmDelete = null) }
    }

    fun confirmDelete() {
        val memo = local.value.confirmDelete ?: return
        viewModelScope.launch {
            repository.delete(memo.id)
            local.update { s ->
                s.copy(confirmDelete = null, draft = s.draft?.takeIf { it.id != memo.id }, confirmDiscard = false)
            }
        }
    }

    companion object {
        const val TITLE_LENGTH = 40
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** First line of the body, shortened; used when the user leaves the title empty. */
        fun titleFrom(body: String): String {
            val line = body.trim().lineSequence().first().trim()
            return if (line.length <= TITLE_LENGTH) line else line.take(TITLE_LENGTH).trimEnd() + "…"
        }

        private fun Memo.toDraft() = MemoDraft(
            id = id,
            title = title,
            body = body,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis,
        )
    }
}
