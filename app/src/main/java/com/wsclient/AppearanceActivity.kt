package com.wsclient

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class AppearanceActivity : Activity() {
    private lateinit var root: LinearLayout

    private val palette: Customization.Palette
        get() = Customization.palette(this)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(palette.background)
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(root)
        }

        root.addView(
            label("Кастомизация", 26, true)
        )

        root.addView(
            label(
                "Темы, палитра акцентов, обои и форма карточек",
                13,
                false
            ).also {
                it.setTextColor(palette.muted)
                it.setPadding(0, dp(5), 0, dp(16))
            }
        )

        root.addView(
            action(
                if (palette.isLight) {
                    "Переключить на тёмную тему"
                } else {
                    "Переключить на светлую тему"
                },
                Customization.accent(this),
                contrastColor(Customization.accent(this))
            ) {
                Customization.toggleDark(this)
                buildUi()
            }
        )

        // ───────────── Темы ─────────────

        root.addView(space(16))
        root.addView(sectionLabel("ТЕМА"))

        Customization.presets(this).forEach { preset ->
            root.addView(themeRow(preset))
            root.addView(space(7))
        }

        // ───────────── Акцент ─────────────

        root.addView(space(14))
        root.addView(sectionLabel("АКЦЕНТНЫЙ ЦВЕТ"))

        val accent = Customization.accent(this)

        val preview = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(palette.surface, 16)
        }

        preview.addView(
            dot(accent, 30),
            LinearLayout.LayoutParams(dp(30), dp(30))
        )

        val previewText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }

        previewText.addView(
            label("Текущий акцент", 14, true)
        )

        previewText.addView(
            label(
                "${Customization.accentName(this, accent)} · " +
                    String.format("#%06X", 0xFFFFFF and accent),
                12,
                false
            ).also { it.setTextColor(palette.muted) }
        )

        preview.addView(previewText)

        root.addView(preview)
        root.addView(space(12))

        root.addView(buildAccentPalette(accent))
        root.addView(space(10))

        root.addView(
            action(
                "Выбрать цвет по HEX",
                palette.surface,
                palette.foreground
            ) {
                editAccent()
            }
        )
        root.addView(space(7))
        root.addView(
            action(
                "Сбросить акцент темы",
                palette.surface,
                palette.foreground
            ) {
                Customization.clearAccent(this)
                buildUi()
            }
        )

        // ───────────── Обои ─────────────

        root.addView(space(16))
        root.addView(sectionLabel("ОБОИ"))

        root.addView(
            action(
                "Выбрать изображение из галереи",
                palette.surface,
                palette.foreground
            ) {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
                }
                startActivityForResult(intent, REQUEST_WALLPAPER)
            }
        )
        root.addView(space(7))
        root.addView(
            action(
                "Убрать обои",
                palette.surface,
                palette.foreground
            ) {
                Customization.setWallpaper(this, null)
                buildUi()
            }
        )
        root.addView(space(8))

        root.addView(
            sliderBlock(
                "Затемнение обоев",
                0,
                90,
                Customization.dim(this)
            ) {
                Customization.setDim(this, it)
            }
        )

        // ───────────── Карточки и форма ─────────────

        root.addView(space(16))
        root.addView(sectionLabel("КАРТОЧКИ И ФОРМА"))

        root.addView(
            sliderBlock(
                "Прозрачность карточек",
                45,
                100,
                Customization.cardAlpha(this)
            ) {
                Customization.setCardAlpha(this, it)
            }
        )

        root.addView(space(8))

        root.addView(
            sliderBlock(
                "Скругление карточек",
                12,
                34,
                Customization.cornerRadius(this),
                suffix = " dp"
            ) {
                Customization.setCornerRadius(this, it)
            }
        )

        root.addView(space(18))

        root.addView(
            action(
                "ГОТОВО",
                Customization.accent(this),
                contrastColor(Customization.accent(this))
            ) {
                finish()
            }
        )

        setContentView(scroll)
        Ui.prepareWindow(this, palette)
        Ui.padWithInsets(root)
        applyWallpaperPreview()
    }

    private fun buildAccentPalette(
        currentAccent: Int
    ): LinearLayout {
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val colors = Customization.ACCENT_PALETTE
        val columns = 6

        for (start in colors.indices step columns) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            for (index in start until minOf(start + columns, colors.size)) {
                val item = colors[index]
                val selected =
                    (currentAccent and 0xFFFFFF) ==
                        (item.color and 0xFFFFFF)

                val cell = android.widget.FrameLayout(this).apply {
                    isClickable = true
                    isFocusable = true
                    contentDescription = item.name
                    Ui.pressable(this)
                    setOnClickListener {
                        Customization.setAccent(
                            this@AppearanceActivity,
                            item.color
                        )
                        buildUi()
                    }
                }

                val circle = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(item.color)

                        if (selected) {
                            setStroke(
                                dp(2),
                                if (palette.isLight) {
                                    palette.foreground
                                } else {
                                    Color.WHITE
                                }
                            )
                        }
                    }
                }

                cell.addView(
                    circle,
                    android.widget.FrameLayout.LayoutParams(
                        dp(38),
                        dp(38),
                        Gravity.CENTER
                    )
                )

                if (selected) {
                    val check = GlyphView(this, Glyph.CHECK, contrastColor(item.color))
                    cell.addView(
                        check,
                        android.widget.FrameLayout.LayoutParams(
                            dp(18),
                            dp(18),
                            Gravity.CENTER
                        )
                    )
                }

                row.addView(
                    cell,
                    LinearLayout.LayoutParams(
                        0,
                        dp(48),
                        1f
                    )
                )
            }

            grid.addView(row)
        }

        return grid
    }

    private fun themeRow(
        preset: Customization.Palette
    ): LinearLayout {
        val selected = palette.family == preset.family
        val accent = Customization.accent(this)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))

            background = GradientDrawable().apply {
                setColor(
                    if (selected) {
                        Ui.mix(palette.surface, accent, 0.10f)
                    } else {
                        palette.surface
                    }
                )
                cornerRadius = dp(15).toFloat()

                if (selected) {
                    setStroke(dp(1), Ui.withAlpha(accent, 70))
                }
            }

            isClickable = true
            isFocusable = true
            Ui.pressable(this)

            setOnClickListener {
                Customization.setPreset(
                    this@AppearanceActivity,
                    preset.family
                )
                buildUi()
            }
        }

        val preview = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        listOf(
            preset.background,
            preset.surface,
            preset.accent
        ).forEachIndexed { index, color ->
            preview.addView(
                dot(color, 15),
                LinearLayout.LayoutParams(dp(15), dp(15)).apply {
                    if (index > 0) marginStart = dp(4)
                }
            )
        }

        row.addView(preview)

        row.addView(
            label(preset.title, 15, selected).also {
                it.setPadding(dp(14), 0, dp(8), 0)
            },
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        if (selected) {
            row.addView(
                label("✓", 16, true).also {
                    it.setTextColor(accent)
                }
            )
        }

        return row
    }

    private fun editAccent() {
        val input = AppInput.create(
            this,
            "#RRGGBB",
            String.format(
                "#%06X",
                0xFFFFFF and Customization.accent(this)
            )
        )

        AppDialog.Builder(this)
            .setTitle("Акцентный цвет")
            .setMessage("Введи цвет в формате HEX, например #6688FF.")
            .setView(input)
            .setPositiveButton("Применить") { _, _ ->
                val color = runCatching {
                    Color.parseColor(input.text.toString().trim())
                }.getOrNull()

                if (color == null) {
                    AppToast.show(
                        this,
                        "Нужен HEX-цвет, например #6688FF",
                        true
                    )
                } else {
                    Customization.setAccent(this, color)
                    buildUi()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun sliderBlock(
        title: String,
        min: Int,
        max: Int,
        value: Int,
        suffix: String = "%",
        onChanged: (Int) -> Unit
    ): LinearLayout {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val caption = label(
            "$title: $value$suffix",
            13,
            false
        )

        block.addView(caption)
        block.addView(
            AppSlider(this, min, max, value) { v ->
                caption.text = "$title: $v$suffix"
                onChanged(v)
            }
        )

        return block
    }

    private fun applyWallpaperPreview() {
        Customization.applyWallpaper(this, root)
    }

    @Deprecated("Deprecated Android callback retained for minSdk 24")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode != REQUEST_WALLPAPER || resultCode != RESULT_OK) {
            return
        }

        val uri: Uri = data?.data ?: return

        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            Customization.setWallpaper(this, uri)
            buildUi()
        } catch (e: Exception) {
            AppToast.show(
                this,
                "Не удалось сохранить доступ к изображению: ${e.message}",
                true
            )
        }
    }

    private fun label(
        textValue: String,
        size: Int,
        bold: Boolean
    ): TextView =
        TextView(this).apply {
            text = textValue
            textSize = size.toFloat()
            setTextColor(palette.foreground)
            typeface = if (bold) {
                Typeface.create("sans-serif-medium", Typeface.NORMAL)
            } else {
                Typeface.DEFAULT
            }
            includeFontPadding = true
        }

    private fun sectionLabel(textValue: String): TextView =
        label(textValue, 11, true).apply {
            setTextColor(palette.muted)
            letterSpacing = 0.08f
            setPadding(0, 0, 0, dp(10))
        }

    private fun action(
        textValue: String,
        bg: Int,
        fg: Int,
        click: () -> Unit
    ): TextView =
        label(textValue, 14, true).apply {
            gravity = Gravity.CENTER
            setTextColor(fg)
            setPadding(
                dp(15),
                dp(14),
                dp(15),
                dp(14)
            )
            background = rounded(bg, 14)
            isClickable = true
            isFocusable = true
            Ui.pressable(this)
            setOnClickListener { click() }
        }

    private fun dot(color: Int, size: Int): View =
        View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        }

    private fun contrastColor(color: Int): Int {
        val luminance =
            0.299 * Color.red(color) +
                0.587 * Color.green(color) +
                0.114 * Color.blue(color)

        return if (luminance > 155) {
            Color.rgb(20, 20, 20)
        } else {
            Color.WHITE
        }
    }

    private fun rounded(
        color: Int,
        radius: Int
    ): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun space(height: Int): View =
        View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, dp(height))
        }

    private fun dp(v: Int): Int =
        (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQUEST_WALLPAPER = 812
    }
}
