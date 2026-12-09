package com.uth.uthtodo

import com.uth.uthtodo.data.ApiResult
import com.uth.uthtodo.data.CreateTaskRequest
import com.uth.uthtodo.data.ListApiResult
import com.uth.uthtodo.data.TaskApiClient
import com.uth.uthtodo.data.TaskJsonSerializer
import com.uth.uthtodo.data.TaskListApiClient
import com.uth.uthtodo.data.TaskLocalStore
import com.uth.uthtodo.model.SubTask
import com.uth.uthtodo.model.TaskCategory
import com.uth.uthtodo.model.TaskItem
import com.uth.uthtodo.model.TaskPriority
import com.uth.uthtodo.viewmodel.AddTaskViewModel
import com.uth.uthtodo.viewmodel.HomeFlowViewModel
import com.uth.uthtodo.viewmodel.TaskDetailViewModel
import com.uth.uthtodo.viewmodel.TaskListViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Kiểm thử đơn vị cho lưu trữ cục bộ DataStore và giữ giao diện ổn định khi rớt mạng WiFi/4G
class OfflineStorageTest {

    private class FakeTaskLocalStore(initial: List<TaskItem> = emptyList()) : TaskLocalStore {
        private var items: List<TaskItem> = initial

        override suspend fun loadTasks(): List<TaskItem> = items

        override suspend fun saveTasks(tasks: List<TaskItem>) {
            items = tasks
        }

        override suspend fun getTaskById(id: Long): TaskItem? = items.firstOrNull { it.id == id }

        override suspend fun upsertTask(task: TaskItem) {
            val exists = items.any { it.id == task.id }
            items = if (exists) {
                items.map { if (it.id == task.id) task else it }
            } else {
                listOf(task) + items
            }
        }

        override suspend fun deleteTask(id: Long) {
            items = items.filterNot { it.id == id }
        }
    }

    private class FakeTaskApiClient(
        var online: Boolean = true,
        var serverTasks: List<TaskItem> = emptyList()
    ) : TaskApiClient() {

        override suspend fun getTasks(): ApiResult<List<TaskItem>> {
            return if (online) {
                ApiResult.Success(serverTasks)
            } else {
                ApiResult.Error("Không thể kết nối máy chủ. Vui lòng kiểm tra mạng và thử lại.")
            }
        }

        override suspend fun getTaskById(id: Long): ApiResult<TaskItem> {
            return if (online) {
                val found = serverTasks.firstOrNull { it.id == id }
                if (found != null) ApiResult.Success(found) else ApiResult.Error("Không tìm thấy")
            } else {
                ApiResult.Error("Không thể kết nối máy chủ. Vui lòng kiểm tra mạng và thử lại.")
            }
        }

        override suspend fun patchTaskDone(id: Long, done: Boolean): ApiResult<TaskItem> {
            return if (online) {
                val updated = serverTasks.first { it.id == id }.copy(done = done)
                ApiResult.Success(updated)
            } else {
                ApiResult.Error("Không thể kết nối máy chủ. Vui lòng kiểm tra mạng và thử lại.")
            }
        }

        override suspend fun patchSubtasks(id: Long, subtasks: List<SubTask>): ApiResult<TaskItem> {
            return if (online) {
                val updated = serverTasks.first { it.id == id }.copy(subtasks = subtasks)
                ApiResult.Success(updated)
            } else {
                ApiResult.Error("Không thể kết nối máy chủ. Vui lòng kiểm tra mạng và thử lại.")
            }
        }

        override suspend fun createTask(request: CreateTaskRequest): ApiResult<TaskItem> {
            return if (online) {
                ApiResult.Success(
                    TaskItem(
                        id = 99L,
                        title = request.title,
                        note = request.note,
                        category = request.category,
                        date = request.date,
                        time = request.time,
                        priority = request.priority,
                        remind = request.remind,
                        done = false
                    )
                )
            } else {
                ApiResult.Error("Không thể kết nối máy chủ. Vui lòng kiểm tra mạng và thử lại.")
            }
        }

        override suspend fun deleteTask(id: Long): ApiResult<Unit> {
            return if (online) ApiResult.Success(Unit) else ApiResult.Error("Mất mạng")
        }
    }

    private class FakeTaskListApiClient(
        var online: Boolean = true,
        var serverTasks: List<TaskItem> = emptyList()
    ) : TaskListApiClient() {
        override suspend fun getTasks(): ListApiResult<List<TaskItem>> {
            return if (online) {
                ListApiResult.Success(serverTasks)
            } else {
                ListApiResult.Error("Không thể kết nối máy chủ. Vui lòng kiểm tra mạng và thử lại.")
            }
        }

        override suspend fun patchTaskDone(id: Long, done: Boolean): ListApiResult<TaskItem> {
            return if (online) {
                ListApiResult.Success(serverTasks.first { it.id == id }.copy(done = done))
            } else {
                ListApiResult.Error("Không thể kết nối máy chủ. Vui lòng kiểm tra mạng và thử lại.")
            }
        }
    }

    private val sampleTasks = listOf(
        TaskItem(
            id = 1L,
            title = "Nộp bài tập giữa kì \"DataStore\"",
            note = "Lưu màu & trang chủ\nHỗ trợ ngoại tuyến",
            category = TaskCategory.STUDY,
            date = "2026-10-20",
            time = "09:00",
            priority = TaskPriority.HIGH,
            remind = true,
            done = false,
            subtasks = listOf(
                SubTask("Lưu màu bằng DataStore", true),
                SubTask("Lưu cache Trang chủ", false)
            )
        ),
        TaskItem(
            id = 2L,
            title = "Chạy bộ công viên",
            note = "30 phút buổi chiều",
            category = TaskCategory.LIFE,
            date = "2026-10-20",
            time = "17:30",
            priority = TaskPriority.LOW,
            remind = false,
            done = true,
            subtasks = emptyList()
        )
    )

    @Test
    fun taskJsonSerializer_roundTripPreservesAllFieldsAndVietnameseText() {
        val encoded = TaskJsonSerializer.toJson(sampleTasks)
        val decoded = TaskJsonSerializer.fromJson(encoded)

        assertEquals(sampleTasks, decoded)
    }

    @Test
    fun homeFlowViewModel_fetchesOnlineCachesAndDisplaysNormallyWhenOffline() = runBlocking {
        val store = FakeTaskLocalStore()
        val api = FakeTaskApiClient(online = true, serverTasks = sampleTasks)
        val vm = HomeFlowViewModel(apiClient = api, localStore = store)

        // Có mạng: tải dữ liệu từ server và lưu vào bộ nhớ cục bộ
        vm.loadTasks(this)
        yield()
        assertEquals(2, vm.uiState.value.allTasks.size)
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(2, store.loadTasks().size)

        // Ngắt WiFi/4G và mở lại Trang chủ: dữ liệu vẫn hiển thị bình thường, không báo lỗi kết nối
        api.online = false
        val offlineVm = HomeFlowViewModel(apiClient = api, localStore = store)
        offlineVm.loadTasks(this)
        yield()

        assertFalse(offlineVm.uiState.value.isLoading)
        assertNull(offlineVm.uiState.value.errorMessage)
        assertEquals(2, offlineVm.uiState.value.allTasks.size)
        assertEquals(2, offlineVm.uiState.value.todayTasks.size)
        assertEquals(50, offlineVm.uiState.value.stats.progressPercent)
    }

    @Test
    fun homeFlowViewModel_toggleTaskDoneOfflineUpdatesUiAndCacheWithoutError() = runBlocking {
        val store = FakeTaskLocalStore(sampleTasks)
        val api = FakeTaskApiClient(online = false, serverTasks = sampleTasks)
        val vm = HomeFlowViewModel(apiClient = api, localStore = store)

        vm.loadTasks(this)
        yield()
        val target = vm.uiState.value.allTasks.first { it.id == 1L }
        assertFalse(target.done)

        vm.toggleTaskDone(target, this)
        yield()

        assertNull(vm.uiState.value.actionMessage)
        assertTrue(vm.uiState.value.allTasks.first { it.id == 1L }.done)
        assertTrue(store.getTaskById(1L)?.done == true)
    }

    @Test
    fun taskListViewModel_keepsCachedTasksAndNoErrorWhenOffline() = runBlocking {
        val store = FakeTaskLocalStore(sampleTasks)
        val api = FakeTaskListApiClient(online = false, serverTasks = sampleTasks)
        val vm = TaskListViewModel(apiClient = api, localStore = store)

        vm.loadTasks(this)
        yield()

        assertFalse(vm.uiState.value.isLoading)
        assertNull(vm.uiState.value.errorMessage)
        assertEquals(2, vm.uiState.value.allTasks.size)
        assertEquals(1, vm.uiState.value.todoTasks.size)
        assertEquals(1, vm.uiState.value.doneTasks.size)
    }

    @Test
    fun taskDetailViewModel_loadsCachedTaskAndMutatesOfflineWithoutError() = runBlocking {
        val store = FakeTaskLocalStore(sampleTasks)
        val api = FakeTaskApiClient(online = false, serverTasks = sampleTasks)
        val vm = TaskDetailViewModel(apiClient = api, localStore = store)

        vm.loadTask(1L, this)
        yield()

        assertNull(vm.uiState.value.errorMessage)
        assertNotNull(vm.uiState.value.task)
        assertEquals(1L, vm.uiState.value.task?.id)

        vm.toggleSubtask(1, this)
        yield()
        assertFalse(vm.uiState.value.isActionError)
        assertTrue(vm.uiState.value.task?.subtasks?.get(1)?.done == true)
        assertTrue(store.getTaskById(1L)?.subtasks?.get(1)?.done == true)
    }

    @Test
    fun addTaskViewModel_savesLocallyWhenOffline() = runBlocking {
        val store = FakeTaskLocalStore(sampleTasks)
        val api = FakeTaskApiClient(online = false, serverTasks = sampleTasks)
        val vm = AddTaskViewModel(apiClient = api, localStore = store)

        vm.onTitleChange("Ôn thi cuối kì")
        vm.saveTask(this)
        yield()

        assertNull(vm.uiState.value.errorMessage)
        assertNotNull(vm.uiState.value.createdTask)
        assertEquals(3, store.loadTasks().size)
    }
}
