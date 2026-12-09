package com.uth.uthtodo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.uth.uthtodo.model.SubTask
import com.uth.uthtodo.model.TaskCategory
import com.uth.uthtodo.model.TaskItem
import com.uth.uthtodo.model.TaskPriority
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private const val TASK_CACHE_DATASTORE_NAME = "uth_todo_tasks_cache_datastore"

// Khởi tạo Jetpack Preferences DataStore riêng để lưu trữ cục bộ danh sách công việc khi ngoại tuyến
private val Context.taskCacheDataStore: DataStore<Preferences> by preferencesDataStore(
    name = TASK_CACHE_DATASTORE_NAME
)

// Hợp đồng lưu trữ công việc cục bộ để hỗ trợ chế độ ngoại tuyến và kiểm thử đơn vị
interface TaskLocalStore {
    suspend fun loadTasks(): List<TaskItem>
    suspend fun saveTasks(tasks: List<TaskItem>)
    suspend fun getTaskById(id: Long): TaskItem?
    suspend fun upsertTask(task: TaskItem)
    suspend fun deleteTask(id: Long)
}

// Lưu trữ cục bộ danh sách công việc (Trang chủ, Danh sách, Chi tiết) bằng Jetpack DataStore
class TaskCacheDataStore(context: Context) : TaskLocalStore {

    private val dataStore = context.applicationContext.taskCacheDataStore

    override suspend fun loadTasks(): List<TaskItem> {
        val rawJson = dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs -> prefs[KEY_CACHED_TASKS_JSON].orEmpty() }
            .first()

        if (rawJson.isBlank()) return emptyList()
        return runCatching { TaskJsonSerializer.fromJson(rawJson) }.getOrDefault(emptyList())
    }

    override suspend fun saveTasks(tasks: List<TaskItem>) {
        val encoded = TaskJsonSerializer.toJson(tasks)
        dataStore.edit { prefs ->
            prefs[KEY_CACHED_TASKS_JSON] = encoded
        }
    }

    override suspend fun getTaskById(id: Long): TaskItem? {
        return loadTasks().firstOrNull { it.id == id }
    }

    override suspend fun upsertTask(task: TaskItem) {
        val current = loadTasks()
        val exists = current.any { it.id == task.id }
        val updated = if (exists) {
            current.map { if (it.id == task.id) task else it }
        } else {
            listOf(task) + current
        }
        saveTasks(updated)
    }

    override suspend fun deleteTask(id: Long) {
        val current = loadTasks()
        val updated = current.filterNot { it.id == id }
        saveTasks(updated)
    }

    companion object {
        private val KEY_CACHED_TASKS_JSON = stringPreferencesKey("cached_tasks_json")
    }
}

// Bộ chuyển đổi thuần Kotlin giữa danh sách TaskItem và JSON để lưu DataStore và chạy test JVM
object TaskJsonSerializer {

    fun toJson(tasks: List<TaskItem>): String {
        val sb = StringBuilder()
        sb.append('[')
        tasks.forEachIndexed { index, task ->
            if (index > 0) sb.append(',')
            appendTaskJson(sb, task)
        }
        sb.append(']')
        return sb.toString()
    }

    fun fromJson(jsonText: String): List<TaskItem> {
        val trimmed = jsonText.trim()
        if (trimmed.isEmpty() || trimmed == "[]") return emptyList()
        val reader = SimpleJsonReader(trimmed)
        val root = reader.readValue() as? List<*> ?: return emptyList()
        return root.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            mapToTask(map)
        }
    }

    private fun appendTaskJson(sb: StringBuilder, task: TaskItem) {
        sb.append('{')
        sb.append("\"id\":").append(task.id).append(',')
        sb.append("\"title\":").append(quote(task.title)).append(',')
        sb.append("\"note\":").append(quote(task.note)).append(',')
        sb.append("\"category\":").append(quote(task.category.key)).append(',')
        sb.append("\"date\":").append(quote(task.date)).append(',')
        sb.append("\"time\":").append(quote(task.time)).append(',')
        sb.append("\"priority\":").append(quote(task.priority.key)).append(',')
        sb.append("\"remind\":").append(task.remind).append(',')
        sb.append("\"done\":").append(task.done).append(',')
        sb.append("\"subtasks\":[")
        task.subtasks.forEachIndexed { idx, sub ->
            if (idx > 0) sb.append(',')
            sb.append('{')
            sb.append("\"title\":").append(quote(sub.title)).append(',')
            sb.append("\"done\":").append(sub.done)
            sb.append('}')
        }
        sb.append("]}")
    }

    private fun quote(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u%04x".format(ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun mapToTask(map: Map<*, *>): TaskItem {
        val rawSubtasks = map["subtasks"] as? List<*> ?: emptyList<Any>()
        val subtasks = rawSubtasks.mapNotNull { item ->
            val subMap = item as? Map<*, *> ?: return@mapNotNull null
            SubTask(
                title = subMap["title"] as? String ?: "",
                done = subMap["done"] as? Boolean ?: false
            )
        }
        return TaskItem(
            id = (map["id"] as? Number)?.toLong() ?: 0L,
            title = map["title"] as? String ?: "",
            note = map["note"] as? String ?: "",
            category = TaskCategory.fromKey(map["category"] as? String ?: "study"),
            date = map["date"] as? String ?: "",
            time = map["time"] as? String ?: "",
            priority = TaskPriority.fromKey(map["priority"] as? String ?: "medium"),
            remind = map["remind"] as? Boolean ?: false,
            done = map["done"] as? Boolean ?: false,
            subtasks = subtasks
        )
    }

    // Trình phân tích JSON nhẹ cho mảng/đối tượng/chuỗi/số/boolean
    private class SimpleJsonReader(private val input: String) {
        private var pos = 0

        fun readValue(): Any? {
            skipWhitespace()
            if (pos >= input.length) return null
            return when (input[pos]) {
                '[' -> readArray()
                '{' -> readObject()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> readNumber()
            }
        }

        private fun readArray(): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == ']') {
                pos++
                return list
            }
            while (pos < input.length) {
                list.add(readValue())
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                } else if (pos < input.length && input[pos] == ']') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return list
        }

        private fun readObject(): Map<String, Any?> {
            pos++ // '{'
            val map = linkedMapOf<String, Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == '}') {
                pos++
                return map
            }
            while (pos < input.length) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                if (pos < input.length && input[pos] == ':') pos++
                val value = readValue()
                map[key] = value
                skipWhitespace()
                if (pos < input.length && input[pos] == ',') {
                    pos++
                } else if (pos < input.length && input[pos] == '}') {
                    pos++
                    break
                } else {
                    break
                }
            }
            return map
        }

        private fun readString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                if (ch == '"') break
                if (ch == '\\' && pos < input.length) {
                    when (val esc = input[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 <= input.length) {
                                val hex = input.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            return sb.toString()
        }

        private fun readLiteral(expected: String, result: Any?): Any? {
            if (input.startsWith(expected, pos)) {
                pos += expected.length
            }
            return result
        }

        private fun readNumber(): Number {
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) {
                pos++
            }
            val token = input.substring(start, pos)
            return token.toLongOrNull() ?: token.toDoubleOrNull() ?: 0L
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) {
                pos++
            }
        }
    }
}
