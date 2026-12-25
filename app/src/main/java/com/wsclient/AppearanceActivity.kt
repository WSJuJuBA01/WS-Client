package com.wsclient

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class AppearanceActivity : Activity() {
    private data class Draft(
        var family: String,
        var dark: Boolean,
        var accentOverride: Int?,
        var wallpaper: Uri?,
        var dim: Int,
        var cardAlpha: Int,
        var cornerRadius: Int,
        var buttonStyle: AppButtonStyle
    )

    private lateinit var root: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var previewCard: LinearLayout
    private lateinit var previewMeta: TextView
    private lateinit var draft: Draft
    private var scrollPosition = 0

    private val palette: Customization.Palette
        get() = Customization.palette(draft.family, draft.dark)

    private val accent: Int
        get() = draft.accentOverride ?: palette.accent

    private val activeAccent: Int
        get() = if (palette.isLight) {
            accent
        } else {
            Ui.mix(accent, Color.WHITE, 0.3f)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        draft = if (
            savedInstanceState != null &&
            savedInstanceState.containsKey("draft_family")
        ) {
            Draft(
                family = savedInstanceState.getString("draft_family")
                    ?: Customization.palette(this).family,
                dark = savedInstanceState.getBoolean("draft_dark"),
                accentOverride = savedInstanceState
                    .getString("draft_accent")
                    ?.let {
                        runCatching {
                            Color.parseColor(it)
                        }.getOrNull()
                    },
                wallpaper = savedInstanceState
                    .getString("draft_wallpaper")
                    ?.let {
                        runCatching {
                            Uri.parse(it)
                        }.getOrNull()
                    },
                dim = savedInstanceState.getInt("draft_dim"),
                cardAlpha = savedInstanceState.getInt("draft_card_alpha"),
                cornerRadius = savedInstanceState.getInt("draft_corner"),
                buttonStyle = AppButtonStyle.fromKey(
                    savedInstanceState.getString("draft_button_style")
                )
            )
        } else {
            val savedPalette = Customization.palette(this)

            Draft(
                family = savedPalette.family,
                dark = Customization.isDark(this),
                accentOverride = Customization.customAccent(this),
                wallpaper = Customization.wallpaper(this),
                dim = Customization.dim(this),
                cardAlpha = Customization.cardAlpha(this),
                cornerRadius = Customization.cornerRadius(this),
                buttonStyle = Customization.buttonStyle(this)
            )
        }

        if (savedInstanceState != null) {
            scrollPosition = savedInstanceState.getInt(
                "draft_scroll",
                0
            )
        }

        buildUi()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        if (::draft.isInitialized) {
            outState.putString("draft_family", draft.family)
            outState.putBoolean("draft_dark", draft.dark)
            outState.putString(
                "draft_accent",
                draft.accentOverride?.let {
                    String.format("#%06X", 0xFFFFFF and it)
                }
            )
            outState.putString(
                "draft_wallpaper",
                draft.wallpaper?.toString()
            )
            outState.putInt("draft_dim", draft.dim)
            outState.putInt("draft_card_alpha", draft.cardAlpha)
            outState.putInt("draft_corner", draft.cornerRadius)
            outState.putString("draft_button_style", draft.buttonStyle.key)
            outState.putInt(
                "draft_scroll",
                if (::scroll.isInitialized) {
                    scroll.scrollY
                } else {
                    scrollPosition
                }
            )

            // Черновик не должен потеряться при повороте экрана.
        }
    }

    private fun buildUi() {
        val p = palette

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
        }

        scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(p.background)
            addView(root)
        }

        root.addView(
            label("Кастомизация", 26, true)
        )

        root.addView(
            label(
                "Темы, кнопки, акцент, обои и форма карточек — " +
                    "с живым предпросмотром до сохранения",
                13,
                false
            ).also {
                it.setTextColor(p.muted)
                it.setPadding(0, dp(5), 0, dp(16))
            }
        )

        root.addView(
            action(
                if (p.isLight) {
                    "Переключить на тёмную тему"
                } else {
                    "Переключить на светлую тему"
                },
                accent,
                contrastColor(accent),
                emphasized = true
            ) {
                draft.dark = !draft.dark
                rebuildUi()
            }
        )

        // ───────────── Темы ─────────────

        root.addView(space(16))
        root.addView(sectionLabel("ТЕМА"))

        Customization.presets(draft.dark).forEach { preset ->
            root.addView(themeRow(preset))
            root.addView(space(7))
        }

        // ───────────── Кнопки ─────────────

        root.addView(space(14))
        root.addView(sectionLabel("КНОПКИ"))

        AppButtonStyle.values().forEach { style ->
            root.addView(buttonStyleRow(style))
            root.addView(space(7))
        }

        // ───────────── Акцент ─────────────

        root.addView(space(14))
        root.addView(sectionLabel("АКЦЕНТНЫЙ ЦВЕТ"))

        val preview = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = Ui.themeShape(
                this@AppearanceActivity,
                draft.buttonStyle,
                p,
                accent,
                draft.cornerRadius.toFloat(),
                Ui.withAlpha(p.surface, draft.cardAlpha),
                border = true
            )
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
            ).also { it.setTextColor(p.muted) }
        )

        preview.addView(previewText)

        root.addView(preview)
        root.addView(space(12))

        root.addView(buildAccentPalette(accent))
        root.addView(space(10))

        root.addView(
            action(
                "Выбрать цвет по HEX",
                p.surface,
                p.foreground
            ) {
                editAccent()
            }
        )
        root.addView(space(7))
        root.addView(
            action(
                "Сбросить акцент темы",
                p.surface,
                p.foreground
            ) {
                draft.accentOverride = null
                rebuildUi()
            }
        )

        // ───────────── Обои ─────────────

        root.addView(space(16))
        root.addView(sectionLabel("ОБОИ"))

        root.addView(
            action(
                "Выбрать изображение из галереи",
                p.surface,
                p.foreground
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
                p.surface,
                p.foreground
            ) {
                draft.wallpaper = null
                rebuildUi()
            }
        )

        // ───────────── Предпросмотр и форма ─────────────

        root.addView(space(16))
        root.addView(sectionLabel("ПРЕДПРОСМОТР"))

        previewCard = buildPreviewCard()
        root.addView(previewCard)
        root.addView(space(14))

        root.addView(
            sliderBlock(
                "Затемнение обоев",
                0,
                90,
                draft.dim
            ) {
                draft.dim = it
                updateLivePreview()
            }
        )

        root.addView(space(8))

        root.addView(
            sliderBlock(
                "Прозрачность карточек",
                45,
                100,
                draft.cardAlpha
            ) {
                draft.cardAlpha = it
                updateLivePreview()
            }
        )

        root.addView(space(8))

        root.addView(
            sliderBlock(
                "Скругление карточек",
                12,
                34,
                draft.cornerRadius,
                suffix = " dp"
            ) {
                draft.cornerRadius = it
                updateLivePreview()
            }
        )

        root.addView(space(18))

        root.addView(
            action(
                "Сохранить",
                accent,
                contrastColor(accent),
                emphasized = true
            ) {
                saveDraft()
            }
        )

        root.addView(space(8))

        root.addView(
            action(
                "Отмена",
                p.surface,
                p.foreground
            ) {
                finish()
            }
        )

        setContentView(scroll)
        Ui.prepareWindow(this, p)
        Ui.padWithInsets(root)
        applyPreviewBackground()
        updatePreviewCardStyle()

        if (scrollPosition > 0) {
            scroll.post {
                scroll.scrollTo(0, scrollPosition)
            }
        }
    }

    private fun buildPreviewCard(): LinearLayout {
        val p = palette
        val a = accent

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        head.addView(
            dot(a, 26),
            LinearLayout.LayoutParams(dp(26), dp(26))
        )

        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }

        titles.addView(
            label("Пример карточки", 15, true)
        )

        previewMeta = label("", 11, false).also {
            it.setTextColor(p.muted)
        }

        titles.addView(previewMeta)
        head.addView(
            titles,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )
        card.addView(head)
        card.addView(space(12))

        val sample = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        sample.addView(
            GlyphView(this, Glyph.SERVER, activeAccent),
            LinearLayout.LayoutParams(dp(18), dp(18))
        )

        sample.addView(
            label("Сервер подписки", 13, true).also {
                it.setPadding(dp(9), 0, dp(8), 0)
            },
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        sample.addView(
            label("Подключиться", 12, true).also {
                it.gravity = Gravity.CENTER
                it.typeface = Ui.buttonTypeface(draft.buttonStyle)
                it.setTextColor(
                    Ui.buttonContentColor(
                        draft.buttonStyle,
                        p,
                        a,
                        true,
                        contrastColor(a)
                    )
                )
                it.setPadding(dp(11), dp(7), dp(11), dp(7))
                it.background = Ui.buttonBackground(
                    this@AppearanceActivity,
                    draft.buttonStyle,
                    p,
                    a,
                    14f,
                    true
                )
            }
        )

        card.addView(sample)

        return card
    }

    private fun updatePreviewCardStyle() {
        if (!::previewCard.isInitialized) return

        val p = palette

        previewCard.background = Ui.themeShape(
            this,
            draft.buttonStyle,
            p,
            accent,
            draft.cornerRadius.toFloat(),
            Ui.withAlpha(p.surface, draft.cardAlpha),
            border = true
        )

        if (::previewMeta.isInitialized) {
            previewMeta.text =
                "Прозрачность ${draft.cardAlpha}% · " +
                    "скругление ${draft.cornerRadius} dp · " +
                    "затемнение ${draft.dim}% · " +
                    "кнопки ${draft.buttonStyle.title}"
        }

        previewCard.invalidate()
    }

    private fun updateLivePreview() {
        updatePreviewCardStyle()
        updateDimOverlay()
    }

    private fun updateDimOverlay() {
        if (!::scroll.isInitialized) return

        val background = scroll.background
        if (background !is LayerDrawable) return

        val overlay = runCatching {
            background.getDrawable(1) as? ColorDrawable
        }.getOrNull() ?: return

        overlay.color = Color.argb(
            draft.dim.coerceIn(0, 90) * 255 / 100,
            0,
            0,
            0
        )
        background.invalidateSelf()
        scroll.invalidate()
    }

    private fun rebuildUi() {
        if (::scroll.isInitialized) {
            scrollPosition = scroll.scrollY
        }

        buildUi()
    }

    private fun saveDraft() {
        Customization.setPreset(this, draft.family)
        Customization.setDark(this, draft.dark)

        val customAccent = draft.accentOverride
        if (customAccent != null) {
            Customization.setAccent(this, customAccent)
        } else {
            Customization.clearAccent(this)
        }

        Customization.setWallpaper(this, draft.wallpaper)
        Customization.setDim(this, draft.dim)
        Customization.setCardAlpha(this, draft.cardAlpha)
        Customization.setCornerRadius(this, draft.cornerRadius)
        Customization.setButtonStyle(this, draft.buttonStyle)

        scrollPosition = 0
        finish()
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
                        draft.accentOverride = item.color
                        rebuildUi()
                    }
                }

                val circle = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = if (draft.buttonStyle == AppButtonStyle.SOL_RNG) {
                            GradientDrawable.RECTANGLE
                        } else {
                            GradientDrawable.OVAL
                        }
                        setColor(item.color)

                        if (draft.buttonStyle == AppButtonStyle.SOL_RNG) {
                            cornerRadius = dp(2).toFloat()
                        }

                        if (selected || draft.buttonStyle == AppButtonStyle.SOL_RNG) {
                            setStroke(
                                dp(if (selected) 2 else 1),
                                when {
                                    selected && palette.isLight -> palette.foreground
                                    selected -> Color.WHITE
                                    else -> Ui.withAlpha(palette.foreground, 50)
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
                    val check = GlyphView(
                        this,
                        Glyph.CHECK,
                        contrastColor(item.color)
                    )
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
        val a = accent
        val rowAccent = activeAccent

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))

            background = Ui.themeShape(
                this@AppearanceActivity,
                draft.buttonStyle,
                palette,
                a,
                15f,
                if (selected) {
                    Ui.mix(palette.surface, a, 0.10f)
                } else {
                    palette.surface
                },
                border = true,
                selected = selected
            )

            isClickable = true
            isFocusable = true
            Ui.pressable(this)

            setOnClickListener {
                draft.family = preset.family

                // Тема Sol's RNG сразу включает фирменные кнопки со скриншота.
                if (preset.family == "solsrng") {
                    draft.buttonStyle = AppButtonStyle.SOL_RNG
                }

                rebuildUi()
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
                    it.setTextColor(rowAccent)
                }
            )
        }

        return row
    }

    private fun buttonStyleRow(style: AppButtonStyle): LinearLayout {
        val p = palette
        val a = accent
        val selected = draft.buttonStyle == style

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))

            background = Ui.themeShape(
                this@AppearanceActivity,
                draft.buttonStyle,
                p,
                a,
                15f,
                if (selected) {
                    Ui.mix(p.surface, a, 0.10f)
                } else {
                    p.surface
                },
                border = true,
                selected = selected
            )

            isClickable = true
            isFocusable = true
            Ui.pressable(this)

            setOnClickListener {
                draft.buttonStyle = style
                rebuildUi()
            }
        }

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(10), 0)
        }

        texts.addView(
            label(
                if (selected) {
                    "${style.title}  ✓"
                } else {
                    style.title
                },
                14,
                selected
            )
        )

        texts.addView(
            label(style.description, 11, false).also {
                it.setTextColor(p.muted)
                it.setPadding(0, dp(3), 0, 0)
            }
        )

        row.addView(
            texts,
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        val sample = TextView(this).apply {
            text = if (style == AppButtonStyle.SOL_RNG) {
                "Roll"
            } else {
                "Кнопка"
            }
            textSize = 12f
            gravity = Gravity.CENTER
            typeface = Ui.buttonTypeface(style)
            setPadding(dp(13), dp(9), dp(13), dp(9))
            setTextColor(
                Ui.buttonContentColor(
                    style,
                    p,
                    a,
                    true,
                    contrastColor(a)
                )
            )
            background = Ui.buttonBackground(
                this@AppearanceActivity,
                style,
                p,
                a,
                12f,
                true
            )
        }

        row.addView(sample)
        return row
    }

    private fun editAccent() {
        val input = AppInput.create(
            this,
            "#RRGGBB",
            String.format(
                "#%06X",
                0xFFFFFF and accent
            ),
            style = draft.buttonStyle,
            paletteOverride = palette,
            accentOverride = accent
        )

        AppDialog.Builder(
            this,
            paletteOverride = palette,
            accentOverride = accent,
            styleOverride = draft.buttonStyle
        )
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
                        true,
                        paletteOverride = palette,
                        accentOverride = accent,
                        styleOverride = draft.buttonStyle
                    )
                } else {
                    draft.accentOverride = color
                    rebuildUi()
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
            AppSlider(
                this,
                min,
                max,
                value,
                draft.buttonStyle,
                paletteOverride = palette,
                accentOverride = accent
            ) { v ->
                caption.text = "$title: $v$suffix"
                onChanged(v)
            }
        )

        return block
    }

    private fun applyPreviewBackground() {
        Ui.applyThemeBackground(scroll, palette)
        Customization.applyWallpaper(
            this,
            scroll,
            draft.wallpaper,
            draft.dim
        )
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
            draft.wallpaper = uri
            rebuildUi()
        } catch (e: Exception) {
            AppToast.show(
                this,
                "Не удалось сохранить доступ к изображению: ${e.message}",
                true,
                paletteOverride = palette,
                accentOverride = accent,
                styleOverride = draft.buttonStyle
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
            typeface = Ui.typefaceFor(draft.buttonStyle, bold)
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
        emphasized: Boolean = false,
        click: () -> Unit
    ): TextView =
        label(textValue, 14, true).apply {
            gravity = Gravity.CENTER
            typeface = Ui.buttonTypeface(draft.buttonStyle)
            setTextColor(
                Ui.buttonContentColor(
                    draft.buttonStyle,
                    palette,
                    accent,
                    emphasized,
                    fg
                )
            )
            setPadding(
                dp(15),
                dp(14),
                dp(15),
                dp(14)
            )
            background = Ui.buttonBackground(
                this@AppearanceActivity,
                draft.buttonStyle,
                palette,
                accent,
                14f,
                emphasized,
                bg
            )
            isClickable = true
            isFocusable = true
            Ui.pressable(this)
            setOnClickListener { click() }
        }

    private fun dot(color: Int, size: Int): View =
        View(this).apply {
            val style = draft.buttonStyle
            background = GradientDrawable().apply {
                shape = if (style == AppButtonStyle.SOL_RNG) {
                    GradientDrawable.RECTANGLE
                } else {
                    GradientDrawable.OVAL
                }
                setColor(color)

                if (style == AppButtonStyle.SOL_RNG) {
                    cornerRadius = dp(2).toFloat()
                    setStroke(
                        dp(1),
                        Ui.withAlpha(palette.foreground, 75)
                    )
                } else if (style == AppButtonStyle.GLASS) {
                    setStroke(
                        dp(1),
                        Ui.withAlpha(palette.foreground, 55)
                    )
                }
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
