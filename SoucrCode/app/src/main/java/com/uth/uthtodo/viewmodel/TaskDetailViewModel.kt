package com.uth.uthtodo.viewmodel

import com.uth.uthtodo.data.ApiResult
import com.uth.uthtodo.data.TaskApiClient
import com.uth.uthtodo.data.TaskLocalStore
import com.uth.uthtodo.model.SubTask
import com.uth.uthtodo.model.TaskItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Trạng thái giao diện cho màn hình Chi tiết công việc (UI + API + Lưu trữ cục bộ DataStore)
data class TaskDetailUiState(
    val isLoading: Boolean = false,
    val isMutating: Boolean = false,
    val task: TaskItem? = null,
    val newSubtaskTitle: String = "",
    val errorMessage: String? = null,
    val actionMessage: String? = null,
    val isActionError: Boolean = false,
    val isDeleted: Boolean = false
)

// Bộ xử lý OOP thuần cho danh sách việc nhỏ để dễ kiểm thử đơn vị
object SubtaskListHelper {

    // Đảo trạng thái hoàn thành của việc nhỏ tại vị trí index
    fun toggleAt(subtasks: List<SubTask>, index: Int): List<SubTask> =
        subtasks.mapIndexed { i, item ->
            if (i == index) item.copy(done = !item.done) else item
        }

    // Xóa việc nhỏ tại vị trí index
    fun removeAt(subtasks: List<SubTask>, index: Int): List<SubTask> =
        subtasks.filterIndexed { i, _ -> i != index }

    // Thêm việc nhỏ mới vào cuối danh sách nếu nội dung không trống
    fun append(subtasks: List<SubTask>, title: String): List<SubTask> {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return subtasks
        return subtasks + SubTask(title = trimmed, done = false)
    }

    // Tính tỷ lệ tiến độ việc nhỏ trong khoảng 0f..1f
    fun progressFraction(subtasks: List<SubTask>): Float {
        if (subtasks.isEmpty()) return 0f
        return subtasks.count { it.done }.toFloat() / subtasks.size.toFloat()
    }
}

// ViewModel MVVM điều phối GET, PATCH, DELETE và lưu đệm DataStore cho màn hình Chi tiết công việc
class TaskDetailViewModel(
    private val apiClient: TaskApiClient = TaskApiClient(),
    private val localStore: TaskLocalStore? = null
) {
    private val _uiState = MutableStateFlow(TaskDetailUiState(isLoading = true))
    val uiState: StateFlow<TaskDetailUiState> = _uiState.asStateFlow()

    // Tải chi tiết công việc ưu tiên từ DataStore, sau đó đồng bộ từ server khi có mạng
    fun loadTask(taskId: Long, scope: CoroutineScope) {
        val alreadyHasTask = _uiState.value.task?.id == taskId
        if (!alreadyHasTask) {
            _uiState.update {
                it.copy(isLoading = true, errorMessage = null, actionMessage = null)
            }
        } else {
            _uiState.update {
                it.copy(errorMessage = null, actionMessage = null)
            }
        }

        scope.launch {
            val cachedTask = localStore?.getTaskById(taskId)
            if (cachedTask != null) {
                _uiState.update {
                    it.copy(isLoading = false, task = cachedTask, errorMessage = null)
                }
            }

            when (val result = apiClient.getTaskById(taskId)) {
                is ApiResult.Success -> {
                    localStore?.upsertTask(result.data)
                    _uiState.update {
                        it.copy(isLoading = false, task = result.data, errorMessage = null)
                    }
                }

                is ApiResult.Error -> {
                    if (_uiState.value.task != null) {
                        // Giữ nguyên chi tiết công việc đã lưu khi rớt mạng, không báo lỗi kết nối
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = null)
                        }
                    } else {
                        _uiState.update {
                            it.copy(isLoading = false, errorMessage = result.message)
                        }
                    }
                }
            }
        }
    }

    // Cập nhật nội dung ô nhập việc nhỏ mới
    fun onNewSubtaskTitleChange(value: String) {
        _uiState.update { it.copy(newSubtaskTitle = value) }
    }

    // Đánh dấu hoàn thành hoặc bỏ hoàn thành công việc (PATCH /tasks/{id})
    fun toggleTaskDone(scope: CoroutineScope) {
        val currentTask = _uiState.value.task ?: return
        if (_uiState.value.isMutating) return
        _uiState.update { it.copy(isMutating = true, actionMessage = null) }
        scope.launch {
            val targetDone = !currentTask.done
            val updatedTask = currentTask.copy(done = targetDone)
            when (val result = apiClient.patchTaskDone(currentTask.id, targetDone)) {
                is ApiResult.Success -> {
                    localStore?.upsertTask(updatedTask)
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            task = updatedTask,
                            actionMessage = if (targetDone) {
                                "Đã đánh dấu hoàn thành công việc."
                            } else {
                                "Đã chuyển công việc về trạng thái chưa xong."
                            },
                            isActionError = false
                        )
                    }
                }

                is ApiResult.Error -> {
                    if (localStore != null) {
                        localStore.upsertTask(updatedTask)
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                task = updatedTask,
                                actionMessage = if (targetDone) {
                                    "Đã đánh dấu hoàn thành công việc."
                                } else {
                                    "Đã chuyển công việc về trạng thái chưa xong."
                                },
                                isActionError = false
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                actionMessage = result.message,
                                isActionError = true
                            )
                        }
                    }
                }
            }
        }
    }

    // Tick hoàn thành một việc nhỏ và gửi mảng subtasks lên server (PATCH /tasks/{id})
    fun toggleSubtask(index: Int, scope: CoroutineScope) {
        val currentTask = _uiState.value.task ?: return
        val updatedSubtasks = SubtaskListHelper.toggleAt(currentTask.subtasks, index)
        submitSubtasks(currentTask, updatedSubtasks, clearInput = false, scope = scope)
    }

    // Xóa một việc nhỏ và đồng bộ mảng subtasks lên server (PATCH /tasks/{id})
    fun deleteSubtask(index: Int, scope: CoroutineScope) {
        val currentTask = _uiState.value.task ?: return
        val updatedSubtasks = SubtaskListHelper.removeAt(currentTask.subtasks, index)
        submitSubtasks(currentTask, updatedSubtasks, clearInput = false, scope = scope)
    }

    // Thêm việc nhỏ mới từ ô nhập và đồng bộ lên server (PATCH /tasks/{id})
    fun addSubtask(scope: CoroutineScope) {
        val currentTask = _uiState.value.task ?: return
        val trimmed = _uiState.value.newSubtaskTitle.trim()
        if (trimmed.isEmpty()) return
        val updatedSubtasks = SubtaskListHelper.append(currentTask.subtasks, trimmed)
        submitSubtasks(currentTask, updatedSubtasks, clearInput = true, scope = scope)
    }

    // Xóa công việc hiện tại (DELETE /tasks/{id})
    fun deleteTask(scope: CoroutineScope) {
        val currentTask = _uiState.value.task ?: return
        if (_uiState.value.isMutating) return
        _uiState.update { it.copy(isMutating = true, actionMessage = null) }
        scope.launch {
            when (val result = apiClient.deleteTask(currentTask.id)) {
                is ApiResult.Success -> {
                    localStore?.deleteTask(currentTask.id)
                    _uiState.update {
                        it.copy(isMutating = false, isDeleted = true)
                    }
                }

                is ApiResult.Error -> {
                    if (localStore != null) {
                        localStore.deleteTask(currentTask.id)
                        _uiState.update {
                            it.copy(isMutating = false, isDeleted = true)
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                actionMessage = result.message,
                                isActionError = true
                            )
                        }
                    }
                }
            }
        }
    }

    private fun submitSubtasks(
        currentTask: TaskItem,
        updatedSubtasks: List<SubTask>,
        clearInput: Boolean,
        scope: CoroutineScope
    ) {
        if (_uiState.value.isMutating) return
        _uiState.update { it.copy(isMutating = true, actionMessage = null) }
        scope.launch {
            val updatedTask = currentTask.copy(subtasks = updatedSubtasks)
            when (val result = apiClient.patchSubtasks(currentTask.id, updatedSubtasks)) {
                is ApiResult.Success -> {
                    localStore?.upsertTask(updatedTask)
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            task = updatedTask,
                            newSubtaskTitle = if (clearInput) "" else it.newSubtaskTitle,
                            actionMessage = null,
                            isActionError = false
                        )
                    }
                }

                is ApiResult.Error -> {
                    if (localStore != null) {
                        localStore.upsertTask(updatedTask)
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                task = updatedTask,
                                newSubtaskTitle = if (clearInput) "" else it.newSubtaskTitle,
                                actionMessage = null,
                                isActionError = false
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isMutating = false,
                                actionMessage = result.message,
                                isActionError = true
                            )
                        }
                    }
                }
            }
        }
    }
}
