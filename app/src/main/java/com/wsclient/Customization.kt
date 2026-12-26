package com.wsclient

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.net.Uri

/** Persistent appearance preferences. Wallpaper URIs are persisted by the activity. */
object Customization {
    private const val PREFS = "ws_settings"
    private const val KEY_PRESET = "appearance_preset"
    private const val KEY_PASTEL = "pastel_theme"
    private const val KEY_DARK = "appearance_dark"
    private const val KEY_ACCENT = "appearance_accent"
    private const val KEY_WALLPAPER = "appearance_wallpaper"
    private const val KEY_DIM = "appearance_wallpaper_dim"
    private const val KEY_CARD_ALPHA = "appearance_card_alpha"
    private const val KEY_CORNER = "appearance_corner_radius"
    private const val KEY_BUTTON_STYLE = "appearance_button_style"

    // Одно подготовленное уменьшенное изображение обоев: переключение
    // темы/акцента/кнопок не должно заново декодировать файл с диска.
    private var wallpaperCacheKey: String? = null
    private var wallpaperCacheBitmap: Bitmap? = null

    data class Palette(
        /** Например "midnight:dark" или "midnight:light". */
        val id: String,
        val title: String,
        val background: Int,
        val surface: Int,
        val foreground: Int,
        val muted: Int,
        val accent: Int,
        val isLight: Boolean
    ) {
        /** Название темы без варианта: midnight, ocean, forest, pastel, paper. */
        val family: String get() = id.substringBefore(':')
    }

    /** Тема с двумя вариантами оформления: тёмным и светлым. */
    private data class Theme(
        val id: String,
        val dark: Palette,
        val light: Palette,
        /** Какой вариант был у темы изначально (для старых настроек). */
        val defaultDark: Boolean
    )

    private val themes = listOf(
        Theme(
            "midnight",
            dark = Palette(
                "midnight:dark", "Midnight",
                Color.rgb(15, 20, 32),
                Color.rgb(29, 39, 57),
                Color.rgb(242, 245, 250),
                Color.rgb(138, 152, 178),
                Color.rgb(58, 123, 200),
                false
            ),
            light = Palette(
                "midnight:light", "Midnight",
                Color.rgb(233, 238, 247),
                Color.WHITE,
                Color.rgb(21, 28, 43),
                Color.rgb(98, 111, 136),
                Color.rgb(47, 109, 196),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "solsrng",
            dark = Palette(
                "solsrng:dark", "Sol's RNG",
                Color.rgb(14, 14, 14),
                Color.rgb(34, 34, 34),
                Color.rgb(245, 245, 245),
                Color.rgb(170, 170, 170),
                Color.rgb(255, 210, 74),
                false
            ),
            light = Palette(
                "solsrng:light", "Sol's RNG",
                Color.rgb(196, 196, 196),
                Color.rgb(226, 226, 226),
                Color.rgb(18, 18, 18),
                Color.rgb(82, 82, 82),
                Color.rgb(166, 108, 0),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "ocean",
            dark = Palette(
                "ocean:dark", "Ocean",
                Color.rgb(8, 25, 39),
                Color.rgb(17, 43, 61),
                Color.rgb(235, 247, 255),
                Color.rgb(145, 181, 199),
                Color.rgb(44, 166, 200),
                false
            ),
            light = Palette(
                "ocean:light", "Ocean",
                Color.rgb(228, 243, 250),
                Color.WHITE,
                Color.rgb(10, 38, 56),
                Color.rgb(87, 117, 133),
                Color.rgb(14, 140, 178),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "forest",
            dark = Palette(
                "forest:dark", "Forest",
                Color.rgb(13, 27, 22),
                Color.rgb(25, 45, 36),
                Color.rgb(238, 248, 240),
                Color.rgb(151, 179, 159),
                Color.rgb(75, 173, 119),
                false
            ),
            light = Palette(
                "forest:light", "Forest",
                Color.rgb(231, 244, 235),
                Color.WHITE,
                Color.rgb(17, 42, 30),
                Color.rgb(92, 120, 102),
                Color.rgb(40, 142, 90),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "pastel",
            dark = Palette(
                "pastel:dark", "Pastel",
                Color.rgb(30, 22, 38),
                Color.rgb(48, 37, 60),
                Color.rgb(247, 238, 250),
                Color.rgb(176, 157, 189),
                Color.rgb(190, 150, 222),
                false
            ),
            light = Palette(
                "pastel:light", "Pastel",
                Color.rgb(248, 238, 249),
                Color.WHITE,
                Color.rgb(55, 39, 67),
                Color.rgb(133, 113, 145),
                Color.rgb(151, 104, 181),
                true
            ),
            defaultDark = false
        ),
        Theme(
            "paper",
            dark = Palette(
                "paper:dark", "Paper",
                Color.rgb(18, 20, 26),
                Color.rgb(31, 35, 44),
                Color.rgb(236, 239, 245),
                Color.rgb(140, 148, 163),
                Color.rgb(104, 148, 235),
                false
            ),
            light = Palette(
                "paper:light", "Paper",
                Color.rgb(245, 246, 249),
                Color.WHITE,
                Color.rgb(31, 38, 50),
                Color.rgb(111, 122, 139),
                Color.rgb(63, 105, 190),
                true
            ),
            defaultDark = false
        ),
        Theme(
            "amoled",
            dark = Palette(
                "amoled:dark", "AMOLED",
                Color.BLACK,
                Color.rgb(17, 18, 21),
                Color.rgb(245, 245, 247),
                Color.rgb(142, 145, 156),
                Color.rgb(138, 180, 248),
                false
            ),
            light = Palette(
                "amoled:light", "AMOLED",
                Color.rgb(247, 248, 250),
                Color.WHITE,
                Color.rgb(20, 22, 26),
                Color.rgb(107, 114, 128),
                Color.rgb(37, 99, 235),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "sunset",
            dark = Palette(
                "sunset:dark", "Sunset",
                Color.rgb(30, 16, 20),
                Color.rgb(51, 32, 42),
                Color.rgb(255, 241, 238),
                Color.rgb(192, 162, 168),
                Color.rgb(251, 113, 133),
                false
            ),
            light = Palette(
                "sunset:light", "Sunset",
                Color.rgb(255, 244, 240),
                Color.WHITE,
                Color.rgb(58, 29, 37),
                Color.rgb(162, 123, 132),
                Color.rgb(225, 29, 72),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "nord",
            dark = Palette(
                "nord:dark", "Nord",
                Color.rgb(46, 52, 64),
                Color.rgb(59, 66, 82),
                Color.rgb(236, 239, 244),
                Color.rgb(160, 174, 192),
                Color.rgb(136, 192, 208),
                false
            ),
            light = Palette(
                "nord:light", "Nord",
                Color.rgb(236, 239, 244),
                Color.WHITE,
                Color.rgb(46, 52, 64),
                Color.rgb(110, 122, 143),
                Color.rgb(94, 129, 172),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "dracula",
            dark = Palette(
                "dracula:dark", "Dracula",
                Color.rgb(40, 42, 54),
                Color.rgb(56, 58, 74),
                Color.rgb(248, 248, 242),
                Color.rgb(176, 176, 196),
                Color.rgb(189, 147, 249),
                false
            ),
            light = Palette(
                "dracula:light", "Dracula",
                Color.rgb(247, 245, 255),
                Color.WHITE,
                Color.rgb(43, 42, 58),
                Color.rgb(126, 122, 152),
                Color.rgb(139, 92, 246),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "sakura",
            dark = Palette(
                "sakura:dark", "Sakura",
                Color.rgb(36, 26, 34),
                Color.rgb(58, 42, 54),
                Color.rgb(255, 240, 246),
                Color.rgb(199, 168, 186),
                Color.rgb(244, 114, 182),
                false
            ),
            light = Palette(
                "sakura:light", "Sakura",
                Color.rgb(255, 240, 246),
                Color.WHITE,
                Color.rgb(58, 30, 45),
                Color.rgb(166, 122, 145),
                Color.rgb(219, 39, 119),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "matrix",
            dark = Palette(
                "matrix:dark", "Matrix",
                Color.rgb(7, 17, 10),
                Color.rgb(15, 32, 20),
                Color.rgb(232, 255, 233),
                Color.rgb(138, 181, 150),
                Color.rgb(34, 197, 94),
                false
            ),
            light = Palette(
                "matrix:light", "Matrix",
                Color.rgb(240, 251, 242),
                Color.WHITE,
                Color.rgb(14, 36, 21),
                Color.rgb(95, 132, 108),
                Color.rgb(21, 128, 61),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "sand",
            dark = Palette(
                "sand:dark", "Sand",
                Color.rgb(29, 26, 21),
                Color.rgb(45, 40, 32),
                Color.rgb(245, 239, 227),
                Color.rgb(181, 169, 147),
                Color.rgb(212, 163, 115),
                false
            ),
            light = Palette(
                "sand:light", "Sand",
                Color.rgb(250, 245, 234),
                Color.WHITE,
                Color.rgb(45, 38, 26),
                Color.rgb(138, 125, 102),
                Color.rgb(180, 83, 9),
                true
            ),
            defaultDark = false
        ),
        Theme(
            "violet",
            dark = Palette(
                "violet:dark", "Violet",
                Color.rgb(23, 18, 38),
                Color.rgb(38, 30, 63),
                Color.rgb(243, 238, 255),
                Color.rgb(168, 155, 199),
                Color.rgb(139, 92, 246),
                false
            ),
            light = Palette(
                "violet:light", "Violet",
                Color.rgb(245, 240, 255),
                Color.WHITE,
                Color.rgb(36, 26, 64),
                Color.rgb(125, 111, 158),
                Color.rgb(124, 58, 237),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "crimson",
            dark = Palette(
                "crimson:dark", "Crimson",
                Color.rgb(26, 14, 16),
                Color.rgb(46, 24, 28),
                Color.rgb(255, 238, 240),
                Color.rgb(192, 154, 159),
                Color.rgb(239, 68, 68),
                false
            ),
            light = Palette(
                "crimson:light", "Crimson",
                Color.rgb(255, 242, 242),
                Color.WHITE,
                Color.rgb(52, 22, 26),
                Color.rgb(155, 115, 121),
                Color.rgb(220, 38, 38),
                true
            ),
            defaultDark = true
        ),
        Theme(
            "mint",
            dark = Palette(
                "mint:dark", "Mint",
                Color.rgb(12, 27, 27),
                Color.rgb(23, 48, 48),
                Color.rgb(235, 255, 252),
                Color.rgb(147, 189, 184),
                Color.rgb(45, 212, 191),
                false
            ),
            light = Palette(
                "mint:light", "Mint",
                Color.rgb(238, 251, 249),
                Color.WHITE,
                Color.rgb(17, 48, 46),
                Color.rgb(106, 153, 148),
                Color.rgb(13, 148, 136),
                true
            ),
            defaultDark = true
        )
    )

    /** Готовая палитра акцентных цветов для экрана кастомизации. */
    data class AccentColor(
        val name: String,
        val color: Int
    )

    val ACCENT_PALETTE: List<AccentColor> = listOf(
        AccentColor("Небесный", Color.rgb(96, 165, 250)),
        AccentColor("Синий", Color.rgb(59, 130, 246)),
        AccentColor("Индиго", Color.rgb(99, 102, 241)),
        AccentColor("Фиолетовый", Color.rgb(139, 92, 246)),
        AccentColor("Пурпурный", Color.rgb(168, 85, 247)),
        AccentColor("Фуксия", Color.rgb(217, 70, 239)),
        AccentColor("Розовый", Color.rgb(236, 72, 153)),
        AccentColor("Малина", Color.rgb(244, 63, 94)),
        AccentColor("Красный", Color.rgb(239, 68, 68)),
        AccentColor("Оранжевый", Color.rgb(249, 115, 22)),
        AccentColor("Янтарь", Color.rgb(245, 158, 11)),
        AccentColor("Жёлтый", Color.rgb(234, 179, 8)),
        AccentColor("Лайм", Color.rgb(163, 230, 53)),
        AccentColor("Зелёный", Color.rgb(34, 197, 94)),
        AccentColor("Изумруд", Color.rgb(16, 185, 129)),
        AccentColor("Бирюза", Color.rgb(20, 184, 166)),
        AccentColor("Циан", Color.rgb(6, 182, 212)),
        AccentColor("Голубой", Color.rgb(14, 165, 233)),
        AccentColor("Коралл", Color.rgb(251, 146, 60)),
        AccentColor("Роза", Color.rgb(251, 113, 133)),
        AccentColor("Лаванда", Color.rgb(167, 139, 250)),
        AccentColor("Сланец", Color.rgb(100, 116, 139)),
        AccentColor("Серый", Color.rgb(148, 163, 184)),
        AccentColor("Графит", Color.rgb(71, 85, 105))
    )

    /** Список тем для выбора, показанных в текущем (тёмном или светлом) варианте. */
    fun presets(context: Context): List<Palette> =
        presets(isDark(context))

    /** Список тем для выбора в заданном варианте (для живого предпросмотра). */
    fun presets(dark: Boolean): List<Palette> =
        themes.map { if (dark) it.dark else it.light }

    fun palette(context: Context): Palette {
        val theme = currentTheme(context)

        return if (isDark(context)) theme.dark else theme.light
    }

    /** Палитра темы без сохранения в настройки — для предпросмотра. */
    fun palette(family: String, dark: Boolean): Palette {
        val theme = themes.firstOrNull { it.id == family } ?: themes.first()
        return if (dark) theme.dark else theme.light
    }

    private fun currentTheme(context: Context): Theme {
        val p = prefs(context)
        val saved = p.getString(KEY_PRESET, null)
        val id = saved ?: if (
            p.getBoolean(KEY_PASTEL, false)
        ) "pastel" else "midnight"

        return themes.firstOrNull { it.id == id }
            ?: themes.first()
    }

    /** true — выбран тёмный вариант оформления. */
    fun isDark(context: Context): Boolean {
        val p = prefs(context)
        val theme = currentTheme(context)

        return if (p.contains(KEY_DARK)) {
            p.getBoolean(KEY_DARK, theme.defaultDark)
        } else {
            theme.defaultDark
        }
    }

    fun setDark(context: Context, dark: Boolean) {
        prefs(context).edit()
            .putBoolean(KEY_DARK, dark)
            .putBoolean(KEY_PASTEL, !dark)
            .apply()
    }

    fun toggleDark(context: Context) {
        setDark(context, !isDark(context))
    }

    /** Выбирает тему (midnight, ocean…), сохраняя текущий тёмный/светлый вариант. */
    fun setPreset(context: Context, id: String) {
        require(themes.any { it.id == id }) {
            "Unknown appearance preset"
        }

        // Вариант считаем до записи, чтобы он не сбросился
        // на вариант по умолчанию у новой темы.
        val dark = isDark(context)

        prefs(context).edit()
            .putString(KEY_PRESET, id)
            .putBoolean(KEY_DARK, dark)
            .putBoolean(KEY_PASTEL, !dark)
            .apply()
    }

    fun isPastel(context: Context): Boolean =
        palette(context).isLight

    /** Переключает светлый/тёмный вариант текущей темы. */
    fun togglePastel(context: Context) {
        toggleDark(context)
    }

    fun accent(context: Context): Int =
        customAccent(context) ?: palette(context).accent

    /** Сохранённый пользовательский акцент или null, если используется цвет темы. */
    fun customAccent(context: Context): Int? {
        val raw = prefs(context)
            .getString(KEY_ACCENT, null)
            ?: return null

        return runCatching {
            Color.parseColor(raw)
        }.getOrNull()
    }

    fun setAccent(context: Context, color: Int) {
        prefs(context).edit()
            .putString(
                KEY_ACCENT,
                String.format("#%06X", 0xFFFFFF and color)
            )
            .apply()
    }

    fun clearAccent(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACCENT)
            .apply()
    }

    fun wallpaper(context: Context): Uri? =
        prefs(context).getString(KEY_WALLPAPER, null)?.let {
            runCatching { Uri.parse(it) }.getOrNull()
        }

    fun setWallpaper(context: Context, uri: Uri?) {
        prefs(context).edit().apply {
            if (uri == null) {
                remove(KEY_WALLPAPER)
            } else {
                putString(KEY_WALLPAPER, uri.toString())
            }
        }.apply()
    }

    fun dim(context: Context): Int =
        prefs(context).getInt(KEY_DIM, 48).coerceIn(0, 90)

    fun setDim(context: Context, value: Int) {
        prefs(context).edit()
            .putInt(KEY_DIM, value.coerceIn(0, 90))
            .apply()
    }

    fun cardAlpha(context: Context): Int =
        prefs(context)
            .getInt(KEY_CARD_ALPHA, 94)
            .coerceIn(45, 100)

    fun setCardAlpha(context: Context, value: Int) {
        prefs(context).edit()
            .putInt(KEY_CARD_ALPHA, value.coerceIn(45, 100))
            .apply()
    }

    /** Базовое скругление карточек: 12..34 dp. */
    fun cornerRadius(context: Context): Int =
        prefs(context)
            .getInt(KEY_CORNER, 22)
            .coerceIn(12, 34)

    fun setCornerRadius(context: Context, value: Int) {
        prefs(context).edit()
            .putInt(KEY_CORNER, value.coerceIn(12, 34))
            .apply()
    }

    fun buttonStyle(context: Context): AppButtonStyle =
        AppButtonStyle.fromKey(
            prefs(context).getString(KEY_BUTTON_STYLE, null)
        )

    fun setButtonStyle(context: Context, style: AppButtonStyle) {
        prefs(context).edit()
            .putString(KEY_BUTTON_STYLE, style.key)
            .apply()
    }

    fun resetAppearance(context: Context) {
        prefs(context).edit()
            .remove(KEY_PRESET)
            .remove(KEY_PASTEL)
            .remove(KEY_DARK)
            .remove(KEY_ACCENT)
            .remove(KEY_WALLPAPER)
            .remove(KEY_DIM)
            .remove(KEY_CARD_ALPHA)
            .remove(KEY_CORNER)
            .remove(KEY_BUTTON_STYLE)
            .apply()

        synchronized(this) {
            wallpaperCacheKey = null
            wallpaperCacheBitmap = null
        }
    }

    /** Название ближайшего готового акцента или HEX для произвольного цвета. */
    fun accentName(context: Context, color: Int): String {
        val cleaned = 0xFFFFFF and color
        for (item in ACCENT_PALETTE) {
            if ((0xFFFFFF and item.color) == cleaned) {
                return item.name
            }
        }
        return String.format("#%06X", cleaned)
    }

    /** Applies a downsampled wallpaper to avoid decoding multi-megapixel images at full size. */
    fun applyWallpaper(context: Context, target: View) {
        applyWallpaper(
            context,
            target,
            wallpaper(context),
            dim(context)
        )
    }

    /** Предпросмотр обоев с явными URI и затемнением без чтения настроек. */
    fun applyWallpaper(
        context: Context,
        target: View,
        uri: Uri?,
        dimPercent: Int
    ) {
        if (uri == null) return

        val width = context.resources.displayMetrics.widthPixels
            .coerceAtLeast(1)
        val height = context.resources.displayMetrics.heightPixels
            .coerceAtLeast(1)

        // Ключ включает URI и размеры экрана: при смене темы, акцента,
        // кнопок или затемнения повторно декодировать файл не нужно.
        val cacheKey = "$uri|$width|$height"

        val cached = synchronized(this) {
            if (wallpaperCacheKey == cacheKey) {
                wallpaperCacheBitmap
            } else {
                null
            }
        }

        val bitmap = cached ?: runCatching {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }

            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }

            var sample = 1

            while (
                bounds.outWidth / (sample * 2) >= width &&
                bounds.outHeight / (sample * 2) >= height
            ) {
                sample *= 2
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sample.coerceAtLeast(1)
            }

            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            }
        }.getOrNull()?.also { decoded ->
            synchronized(this) {
                if (wallpaperCacheBitmap !== decoded) {
                    wallpaperCacheBitmap = decoded
                }
                wallpaperCacheKey = cacheKey
            }
        } ?: return

        val image = BitmapDrawable(
            context.resources,
            bitmap
        ).apply {
            gravity = android.view.Gravity.FILL
        }

        val overlay = ColorDrawable(
            Color.argb(
                dimPercent.coerceIn(0, 90) * 255 / 100,
                0,
                0,
                0
            )
        )

        target.background = LayerDrawable(
            arrayOf(image, overlay)
        )
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )
}
