package org.signbridge.app.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.signbridge.app.memo.Memo
import org.signbridge.app.memo.MemoRepository

@OptIn(ExperimentalCoroutinesApi::class)
class MemosViewModelTest {

    private class FakeRepo : MemoRepository {
        var now = 1_000L
        private var nextId = 1L
        val store = MutableStateFlow<List<Memo>>(emptyList())
        override val memos: StateFlow<List<Memo>> = store

        override suspend fun get(id: Long) = store.value.firstOrNull { it.id == id }
        override suspend fun create(title: String, body: String): Long {
            val memo = Memo(nextId++, title, body, now, now)
            store.value = listOf(memo) + store.value
            return memo.id
        }
        override suspend fun update(id: Long, title: String, body: String) {
            store.value = store.value.map { if (it.id == id) it.copy(title = title, body = body, updatedAtMillis = now) else it }
        }
        override suspend fun delete(id: Long) {
            store.value = store.value.filterNot { it.id == id }
        }
    }

    private lateinit var repo: FakeRepo
    private lateinit var vm: MemosViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        repo = FakeRepo()
        vm = MemosViewModel(repo)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun kotlinx.coroutines.test.TestScope.collect() = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
        vm.state.collect {}
    }

    @Test
    fun `new memo from recognized text is unsaved until the user saves`() = runTest {
        collect()
        vm.startNew("السلام عليكم")
        assertTrue(vm.state.value.draft!!.dirty)
        assertTrue(repo.store.value.isEmpty())

        vm.save()
        val memo = repo.store.value.single()
        assertEquals("السلام عليكم", memo.body)
        assertEquals("السلام عليكم", memo.title) // empty title falls back to the first line
        assertEquals(1_000L, memo.createdAtMillis)
        val draft = vm.state.value.draft!!
        assertEquals(memo.id, draft.id)
        assertTrue(draft.justSaved)
        assertFalse(draft.dirty)
    }

    @Test
    fun `blank body cannot be saved`() = runTest {
        collect()
        vm.startNew()
        vm.onTitleChange("عنوان فقط")
        vm.save()
        assertTrue(repo.store.value.isEmpty())
    }

    @Test
    fun `editing keeps creation time and updates the last-update time`() = runTest {
        collect()
        vm.startNew("نص أول")
        vm.save()
        val id = repo.store.value.single().id
        vm.closeEditor()

        repo.now = 5_000L
        vm.open(id)
        vm.onBodyChange("نص معدل")
        vm.onTitleChange("عنوان")
        vm.save()

        val memo = repo.store.value.single()
        assertEquals("نص معدل", memo.body)
        assertEquals("عنوان", memo.title)
        assertEquals(1_000L, memo.createdAtMillis)
        assertEquals(5_000L, memo.updatedAtMillis)
    }

    @Test
    fun `delete needs confirmation`() = runTest {
        collect()
        vm.startNew("للحذف")
        vm.save()
        val memo = repo.store.value.single()
        vm.closeEditor()

        vm.requestDelete(memo)
        assertEquals(memo, vm.state.value.confirmDelete)
        assertEquals(1, repo.store.value.size)

        vm.cancelDelete()
        assertNull(vm.state.value.confirmDelete)
        assertEquals(1, repo.store.value.size)

        vm.requestDelete(memo)
        vm.confirmDelete()
        assertTrue(repo.store.value.isEmpty())
        assertNull(vm.state.value.confirmDelete)
    }

    @Test
    fun `leaving a dirty draft asks before discarding`() = runTest {
        collect()
        vm.startNew()
        vm.onBodyChange("غير محفوظ")
        vm.closeEditor()
        assertTrue(vm.state.value.confirmDiscard)
        assertNotNull(vm.state.value.draft)

        vm.closeEditor(discard = true)
        assertNull(vm.state.value.draft)
        assertTrue(repo.store.value.isEmpty())
    }

    @Test
    fun `list follows the repository`() = runTest {
        collect()
        repo.create("أ", "ب")
        assertEquals(1, vm.state.value.memos.size)
        assertTrue(vm.state.value.loaded)
    }

    @Test
    fun `long first line is shortened for the default title`() {
        val title = MemosViewModel.titleFrom("ك".repeat(100) + "\nسطر ثان")
        assertEquals(MemosViewModel.TITLE_LENGTH + 1, title.length)
        assertTrue(title.endsWith("…"))
    }
}
