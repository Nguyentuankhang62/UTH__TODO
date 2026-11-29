package com.uth.uthtodo.model

import kotlin.math.roundToInt

// Chế độ giao diện người dùng có thể chọn trong Cài đặt
enum class AppThemeMode(val label: String) {
    LIGHT("Sáng"),
    DARK("Tối"),
    SYSTEM("Tự động");

    companion object {
        // Phục hồi chế độ giao diện đã lưu, mặc định về Sáng nếu không hợp lệ
        fun fromName(name: String?): AppThemeMode =
            entries.firstOrNull { it.name == name } ?: LIGHT
    }
}

// Màu chủ đạo hiển thị cho nút chính, thẻ tiến độ và mục đang chọn
enum class AppAccentColor(val label: String, val hex: Long) {
    BLUE("Xanh dương", 0xFF2563EB),
    GREEN("Xanh lá", 0xFF0F766E),
    ORANGE("Cam đất", 0xFFC2410C),
    PURPLE("Tím", 0xFF7C3AED);

    companion object {
        // Phục hồi màu chủ đạo đã lưu, mặc định về Xanh dương nếu không hợp lệ
        fun fromName(name: String?): AppAccentColor =
            entries.firstOrNull { it.name == name } ?: BLUE
    }
}

// Trạng thái giao diện và thông báo dùng chung toàn ứng dụng
data class AppAppearanceState(
    val themeMode: AppThemeMode = AppThemeMode.LIGHT,
    val accentColor: AppAccentColor = AppAccentColor.BLUE,
    val fontScale: Float = 1.0f,
    val remindEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val dailySummaryEnabled: Boolean = false,
    val languageLabel: String = "Tiếng Việt"
) {
    // Kiểm tra xem có đang bật giao diện tối theo tùy chọn và hệ thống hay không
    fun resolveDarkTheme(isSystemDark: Boolean): Boolean = when (themeMode) {
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
        AppThemeMode.SYSTEM -> isSystemDark
    }

    // Giới hạn tỉ lệ cỡ chữ trong khoảng an toàn để không vỡ bố cục
    fun withClampedFontScale(scale: Float): AppAppearanceState =
        copy(fontScale = scale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE))

    // Tăng hoặc giảm cỡ chữ theo từng nấc cố định
    fun stepFontScale(delta: Float): AppAppearanceState {
        val rounded = ((fontScale + delta) * 100f).roundToInt() / 100f
        return withClampedFontScale(rounded)
    }

    // Giảm cỡ chữ một nấc khi bấm nút chữ A nhỏ
    fun stepDownFontScale(): AppAppearanceState = stepFontScale(-FONT_SCALE_STEP)

    // Tăng cỡ chữ một nấc khi bấm nút chữ A lớn
    fun stepUpFontScale(): AppAppearanceState = stepFontScale(FONT_SCALE_STEP)

    companion object {
        const val MIN_FONT_SCALE = 0.85f
        const val MAX_FONT_SCALE = 1.20f
        const val FONT_SCALE_STEP = 0.05f

        // Khôi phục AppAppearanceState từ dữ liệu thô đã lưu với giá trị mặc định an toàn
        fun fromRawValues(
            themeModeName: String?,
            accentColorName: String?,
            fontScale: Float,
            remindEnabled: Boolean,
            soundEnabled: Boolean,
            dailySummaryEnabled: Boolean,
            languageLabel: String?
        ): AppAppearanceState = AppAppearanceState(
            themeMode = AppThemeMode.fromName(themeModeName),
            accentColor = AppAccentColor.fromName(accentColorName),
            fontScale = fontScale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE),
            remindEnabled = remindEnabled,
            soundEnabled = soundEnabled,
            dailySummaryEnabled = dailySummaryEnabled,
            languageLabel = languageLabel?.takeIf { it.isNotBlank() } ?: "Tiếng Việt"
        )
    }
}
