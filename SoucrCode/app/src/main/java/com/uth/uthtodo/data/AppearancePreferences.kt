package com.uth.uthtodo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.uth.uthtodo.model.AppAppearanceState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import java.io.IOException

private const val LEGACY_PREFS_NAME = "uth_todo_appearance_prefs"
private const val DATASTORE_NAME = "uth_todo_appearance_datastore"

// Khởi tạo Jetpack Preferences DataStore và tự động chuyển dữ liệu cũ từ SharedPreferences
private val Context.appearanceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DATASTORE_NAME,
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, LEGACY_PREFS_NAME))
    }
)

// Lưu và khôi phục tùy chọn giao diện, màu chủ đạo và cỡ chữ bằng Jetpack DataStore
class AppearancePreferences(context: Context) {

    private val dataStore = context.applicationContext.appearanceDataStore

    // Luồng dữ liệu theo dõi cấu hình màu sắc & giao diện lưu trong DataStore
    val appearanceFlow: Flow<AppAppearanceState> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> mapToAppearanceState(prefs) }

    // Đọc cấu hình giao diện đã lưu từ DataStore (dùng khi khởi tạo Activity để tránh nháy màu)
    fun load(): AppAppearanceState = runBlocking {
        appearanceFlow.first()
    }

    // Lưu cấu hình màu sắc, giao diện và cài đặt xuống DataStore bất đồng bộ
    suspend fun save(state: AppAppearanceState) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = state.themeMode.name
            prefs[KEY_ACCENT_COLOR] = state.accentColor.name
            prefs[KEY_FONT_SCALE] = state.fontScale
            prefs[KEY_REMIND_ENABLED] = state.remindEnabled
            prefs[KEY_SOUND_ENABLED] = state.soundEnabled
            prefs[KEY_DAILY_SUMMARY] = state.dailySummaryEnabled
            prefs[KEY_LANGUAGE] = state.languageLabel
        }
    }

    private fun mapToAppearanceState(prefs: Preferences): AppAppearanceState {
        val defaultState = AppAppearanceState()
        return AppAppearanceState.fromRawValues(
            themeModeName = prefs[KEY_THEME_MODE],
            accentColorName = prefs[KEY_ACCENT_COLOR],
            fontScale = prefs[KEY_FONT_SCALE] ?: defaultState.fontScale,
            remindEnabled = prefs[KEY_REMIND_ENABLED] ?: defaultState.remindEnabled,
            soundEnabled = prefs[KEY_SOUND_ENABLED] ?: defaultState.soundEnabled,
            dailySummaryEnabled = prefs[KEY_DAILY_SUMMARY] ?: defaultState.dailySummaryEnabled,
            languageLabel = prefs[KEY_LANGUAGE] ?: defaultState.languageLabel
        )
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_ACCENT_COLOR = stringPreferencesKey("accent_color")
        private val KEY_FONT_SCALE = floatPreferencesKey("font_scale")
        private val KEY_REMIND_ENABLED = booleanPreferencesKey("remind_enabled")
        private val KEY_SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        private val KEY_DAILY_SUMMARY = booleanPreferencesKey("daily_summary_enabled")
        private val KEY_LANGUAGE = stringPreferencesKey("language_label")
    }
}
