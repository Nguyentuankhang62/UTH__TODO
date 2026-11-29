package com.uth.uthtodo.data

import android.content.Context
import com.uth.uthtodo.model.AppAppearanceState

// Lưu và khôi phục tùy chọn giao diện, màu chủ đạo và cỡ chữ bằng SharedPreferences
class AppearancePreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    // Đọc cấu hình giao diện đã lưu từ bộ nhớ máy
    fun load(): AppAppearanceState {
        val defaultState = AppAppearanceState()
        return AppAppearanceState.fromRawValues(
            themeModeName = prefs.getString(KEY_THEME_MODE, null),
            accentColorName = prefs.getString(KEY_ACCENT_COLOR, null),
            fontScale = prefs.getFloat(KEY_FONT_SCALE, defaultState.fontScale),
            remindEnabled = prefs.getBoolean(KEY_REMIND_ENABLED, defaultState.remindEnabled),
            soundEnabled = prefs.getBoolean(KEY_SOUND_ENABLED, defaultState.soundEnabled),
            dailySummaryEnabled = prefs.getBoolean(KEY_DAILY_SUMMARY, defaultState.dailySummaryEnabled),
            languageLabel = prefs.getString(KEY_LANGUAGE, defaultState.languageLabel)
        )
    }

    // Lưu ngay cấu hình giao diện xuống bộ nhớ máy khi người dùng thay đổi
    fun save(state: AppAppearanceState) {
        prefs.edit()
            .putString(KEY_THEME_MODE, state.themeMode.name)
            .putString(KEY_ACCENT_COLOR, state.accentColor.name)
            .putFloat(KEY_FONT_SCALE, state.fontScale)
            .putBoolean(KEY_REMIND_ENABLED, state.remindEnabled)
            .putBoolean(KEY_SOUND_ENABLED, state.soundEnabled)
            .putBoolean(KEY_DAILY_SUMMARY, state.dailySummaryEnabled)
            .putString(KEY_LANGUAGE, state.languageLabel)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "uth_todo_appearance_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_ACCENT_COLOR = "accent_color"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_REMIND_ENABLED = "remind_enabled"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_DAILY_SUMMARY = "daily_summary_enabled"
        private const val KEY_LANGUAGE = "language_label"
    }
}
