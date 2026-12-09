package com.uth.uthtodo.viewmodel

import com.uth.uthtodo.data.ApiResult
import com.uth.uthtodo.data.TaskApiClient
import com.uth.uthtodo.data.TaskLocalStore
import com.uth.uthtodo.model.TaskCategory
import com.uth.uthtodo.model.TaskItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Thống kê tiến độ hôm nay và số việc còn lại theo nhóm
data class HomeStats(
    val doneToday: Int = 0,
    val totalToday: Int = 0,
    val progressPercent: Int = 0,
    val studyRemaining: Int = 0,
    val lifeRemaining: Int = 0,
    val encouragementText: String = "Bắt đầu từng việc nhỏ nhé!"
)

// Trạng thái giao diện cho màn hình Trang chủ (UI + API + Lưu trữ cục bộ DataStore)
data class HomeFlowUiState(
    val isLoading: Boolean = false,
    val updatingTaskId: Long? = null,
    val allTasks: List<TaskItem> = emptyList(),
    val todayTasks: List<TaskItem> = emptyList(),
    val stats: HomeStats = HomeStats(),
    val errorMessage: String? = null,
    val actionMessage: String? = null
)

// Bộ tính toán thống kê OOP tách biệt để dễ kiểm thử đơn vị
object HomeStatsCalculator {

    const val DEFAULT_TODAY_DATE = "2026-10-20"

    // Lọc công việc của ngày hôm nay và tính phần trăm tiến độ
    fun buildStats(allTasks: List<TaskItem>, todayDate: String = DEFAULT_TODAY_DATE): Pair<List<TaskItem>, HomeStats> {
        val todayTasks = allTasks.filter { it.date == todayDate }
            .ifEmpty { allTasks.take(4) }

        val doneToday = todayTasks.count { it.done }
        val totalToday = todayTasks.size
        val percent = if (totalToday == 0) 0 else (doneToday * 100) / totalToday
        val studyRemaining = allTasks.count { it.category == TaskCategory.STUDY && !it.done }
        val lifeRemaining = allTasks.count { it.category == TaskCategory.LIFE && !it.done }

        val encouragement = when {
            totalToday == 0 -> "Hôm nay chưa có công việc nào."
            doneToday == totalToday -> "Tuyệt vời! Bạn đã xong hết việc hôm nay."
            percent >= 50 -> "Đã hơn nửa chặng, cố lên!"
            else -> "Bắt đầu từng việc nhỏ nhé!"
        }

        return todayTasks to HomeStats(
            doneToday = doneToday,
            totalToday = totalToday,
            progressPercent = percent,
            studyRemaining = studyRemaining,
            lifeRemaining = lifeRemaining,
            encouragementText = encouragement
        )
    }
}

// ViewModel MVVM điều phối gọi API GET /tasks, PATCH /tasks/{id} và lưu đệm DataStore cho Trang chủ
class HomeFlowViewModel(
    private val apiClient: TaskApiClient = TaskApiClient(),
    private val localStore: TaskLocalStore? = null
) {
    private val _uiState = MutableStateFlow(HomeFlowUiState(isLoading = true))
    val uiState: StateFlow<HomeFlowUiState> = _uiState.asStateFlow()

    // Tải dữ liệu ưu tiên hiển thị bản lưu cục bộ (DataStore), đồng thời làm mới từ mạng khi có kết nối
    fun loadTasks(scope: CoroutineScope) {
        val alreadyHasData = _uiState.value.allTasks.isNotEmpty()
        if (!alreadyHasData) {
            _uiState.update { it.copy(isLoading = true, errorMessage = null, actionMessage = null) }
        } else {
            _uiState.update { it.copy(errorMessage = null, actionMessage = null) }
        }

        scope.launch {
            // Bước 1: Đọc nhanh dữ liệu Trang chủ đã lưu trong DataStore để hiện ngay kể cả khi mất mạng
            val cachedTasks = localStore?.loadTasks().orEmpty()
            if (cachedTasks.isNotEmpty()) {
                val (todayTasks, stats) = HomeStatsCalculator.buildStats(cachedTasks)
                _uiState.value = HomeFlowUiState(
                    isLoading = false,
                    allTasks = cachedTasks,
                    todayTasks = todayTasks,
                    stats = stats,
                    errorMessage = null
                )
            }

            // Bước 2: Gọi API lấy dữ liệu mới nhất khi có mạng; nếu rớt mạng thì giữ nguyên giao diện trước đó
            when (val result = apiClient.getTasks()) {
                is ApiResult.Success -> {
                    localStore?.saveTasks(result.data)
                    val (todayTasks, stats) = HomeStatsCalculator.buildStats(result.data)
                    _uiState.value = HomeFlowUiState(
                        isLoading = false,
                        allTasks = result.data,
                        todayTasks = todayTasks,
                        stats = stats,
                        errorMessage = null
                    )
                }

                is ApiResult.Error -> {
                    val hasDisplayedData = _uiState.value.allTasks.isNotEmpty()
                    if (hasDisplayedData) {
                        // Đang rớt mạng nhưng đã có dữ liệu lưu trước đó: giữ nguyên trang bình thường, không báo lỗi kết nối
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = null
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = result.message
                            )
                        }
                    }
                }
            }
        }
    }

    // Đánh dấu hoàn thành/chưa xong qua PATCH /tasks/{id}; nếu mất mạng vẫn lưu cục bộ không báo lỗi
    fun toggleTaskDone(task: TaskItem, scope: CoroutineScope) {
        if (_uiState.value.updatingTaskId != null) return
        _uiState.update { it.copy(updatingTaskId = task.id, actionMessage = null) }
        scope.launch {
            val targetDone = !task.done
            val result = apiClient.patchTaskDone(task.id, targetDone)
            val updatedList = _uiState.value.allTasks.map { item ->
                if (item.id == task.id) item.copy(done = targetDone) else item
            }
            val (todayTasks, stats) = HomeStatsCalculator.buildStats(updatedList)

            when (result) {
                is ApiResult.Success -> {
                    localStore?.saveTasks(updatedList)
                    _uiState.update {
                        it.copy(
                            updatingTaskId = null,
                            allTasks = updatedList,
                            todayTasks = todayTasks,
                            stats = stats,
                            actionMessage = null
                        )
                    }
                }

                is ApiResult.Error -> {
                    if (localStore != null) {
                        // Ngoại tuyến: cập nhật ngay vào bộ nhớ cục bộ DataStore để trải nghiệm không bị gián đoạn
                        localStore.saveTasks(updatedList)
                        _uiState.update {
                            it.copy(
                                updatingTaskId = null,
                                allTasks = updatedList,
                                todayTasks = todayTasks,
                                stats = stats,
                                actionMessage = null
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                updatingTaskId = null,
                                actionMessage = result.message
                            )
                        }
                    }
                }
            }
        }
    }
}
