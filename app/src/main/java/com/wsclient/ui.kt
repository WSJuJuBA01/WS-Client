package com.wsclient

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class Glyph {
    POWER, DOWNLOAD, LAYERS, CHEVRON, GAUGE, REFRESH, MORE, SERVER, GLOBE, HOME, LIST, CHART, GEAR, PLUS,
    COPY, CHECK, TRASH, EDIT, PIN, LINK, CLOSE, CODE
}

enum class AppButtonStyle(
    val key: String,
    val title: String,
    val description: String
) {
    CLASSIC(
        "classic",
        "Обычные",
        "Мягкие карточки и стандартные кнопки"
    ),
    SOL_RNG(
        "solsrng",
        "Sol's RNG",
        "Чёрные кнопки с белой рамкой-скобкой"
    ),
    NEON(
        "neon",
        "Неон",
        "Тёмные кнопки с ярким светящимся контуром"
    ),
    GLASS(
        "glass",
        "Стекло",
        "Полупрозрачные кнопки со светлым бликом"
    );

    companion object {
        fun fromKey(key: String?): AppButtonStyle =
            values().firstOrNull { it.key == key } ?: CLASSIC
    }
}

object Ui {
    private val sansRegular: Typeface =
        Typeface.create("sans-serif", Typeface.NORMAL)

    private val sansMedium: Typeface =
        Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val monoRegular: Typeface =
        Typeface.create("monospace", Typeface.NORMAL)

    private val monoBold: Typeface =
        Typeface.create("monospace", Typeface.BOLD)

    /** Applies [percent] (0..100) opacity to [color]. */
    fun withAlpha(color: Int, percent: Int): Int {
        val a = (percent.coerceIn(0, 100) * 255 / 100)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
        return Color.rgb(
            ch(Color.red(a), Color.red(b)),
            ch(Color.green(a), Color.green(b)),
            ch(Color.blue(a), Color.blue(b))
        )
    }

    @Suppress("DEPRECATION")
    fun prepareWindow(a: Activity, p: Customization.Palette) {
        val w = a.window
        WindowCompat.setDecorFitsSystemWindows(w, false)
        w.setBackgroundDrawable(ColorDrawable(p.background))
        w.statusBarColor = Color.TRANSPARENT
        w.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        val ctl = WindowCompat.getInsetsController(w, w.decorView)
        ctl.isAppearanceLightStatusBars = p.isLight
        ctl.isAppearanceLightNavigationBars = p.isLight
    }

    fun onInsets(view: View, block: (Insets) -> Unit) {
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            block(
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
            )
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    fun padWithInsets(view: View) {
        val l = view.paddingLeft
        val t = view.paddingTop
        val r = view.paddingRight
        val b = view.paddingBottom
        onInsets(view) { i -> view.setPadding(l + i.left, t + i.top, r + i.right, b + i.bottom) }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.alpha =
                        if (AppSettings.animationsEnabled(view.context)) 0.72f else 1f
                    if (AppSettings.hapticFeedback(view.context)) {
                        view.performHapticFeedback(
                            android.view.HapticFeedbackConstants.KEYBOARD_TAP
                        )
                    }
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> view.alpha = 1f
            }
            false
        }
    }

    fun contrastColor(color: Int): Int {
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

    /** Фон экрана: у Sol's RNG — ровный чёрный/серый без узоров. */
    fun applyThemeBackground(
        view: View,
        palette: Customization.Palette
    ) {
        view.setBackgroundColor(palette.background)
    }

    fun buttonBackground(
        context: Context,
        style: AppButtonStyle,
        palette: Customization.Palette,
        accent: Int,
        radiusDp: Float,
        emphasized: Boolean = false,
        baseColor: Int = palette.surface,
        fillColor: Int = accent
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radius = radiusDp * density

        return when (style) {
            AppButtonStyle.CLASSIC ->
                GradientDrawable().apply {
                    setColor(if (emphasized) fillColor else baseColor)
                    cornerRadius = radius
                }

            AppButtonStyle.SOL_RNG ->
                SolPanelDrawable(
                    density,
                    if (emphasized) {
                        Color.argb(240, 12, 12, 12)
                    } else {
                        Color.argb(224, 38, 38, 38)
                    },
                    if (emphasized) {
                        Color.WHITE
                    } else {
                        Color.rgb(232, 232, 232)
                    },
                    emphasized,
                    border = true,
                    brackets = true
                )

            AppButtonStyle.NEON ->
                GradientDrawable().apply {
                    cornerRadius = radius

                    if (emphasized) {
                        orientation =
                            GradientDrawable.Orientation.LEFT_RIGHT
                        colors = intArrayOf(
                            mix(
                                fillColor,
                                Color.rgb(255, 78, 176),
                                0.35f
                            ),
                            fillColor,
                            mix(
                                fillColor,
                                Color.rgb(70, 196, 255),
                                0.35f
                            )
                        )
                    } else {
                        setColor(
                            withAlpha(
                                mix(
                                    palette.background,
                                    Color.BLACK,
                                    0.45f
                                ),
                                94
                            )
                        )
                    }

                    setStroke(
                        (
                            density * (
                                if (emphasized) {
                                    1.8f
                                } else {
                                    1.4f
                                }
                                )
                            ).toInt().coerceAtLeast(1),
                        if (emphasized) {
                            mix(accent, Color.WHITE, 0.55f)
                        } else {
                            withAlpha(
                                mix(
                                    accent,
                                    Color.WHITE,
                                    0.22f
                                ),
                                90
                            )
                        }
                    )
                }

            AppButtonStyle.GLASS ->
                GradientDrawable().apply {
                    cornerRadius = radius
                    orientation =
                        GradientDrawable.Orientation.TOP_BOTTOM

                    if (emphasized) {
                        colors = intArrayOf(
                            withAlpha(
                                mix(
                                    fillColor,
                                    Color.WHITE,
                                    0.35f
                                ),
                                88
                            ),
                            withAlpha(
                                mix(
                                    fillColor,
                                    Color.BLACK,
                                    0.12f
                                ),
                                64
                            )
                        )
                        setStroke(
                            (density * 1.3f).toInt()
                                .coerceAtLeast(1),
                            withAlpha(Color.WHITE, 125)
                        )
                    } else {
                        colors = intArrayOf(
                            withAlpha(
                                mix(
                                    palette.surface,
                                    Color.WHITE,
                                    0.16f
                                ),
                                72
                            ),
                            withAlpha(palette.surface, 42)
                        )
                        setStroke(
                            (density * 1.2f).toInt()
                                .coerceAtLeast(1),
                            withAlpha(palette.foreground, 36)
                        )
                    }
                }
        }
    }

    /** Цвет фона/рамки для карточек, строк, плашек в выбранном стиле кнопок. */
    fun themeShape(
        context: Context,
        style: AppButtonStyle,
        palette: Customization.Palette,
        accent: Int,
        radiusDp: Float,
        color: Int,
        border: Boolean = false,
        selected: Boolean = false
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radius = radiusDp * density

        return when (style) {
            AppButtonStyle.SOL_RNG ->
                SolPanelDrawable(
                    density,
                    if (selected) {
                        mixAlpha(color, accent, 0.16f)
                    } else {
                        color
                    },
                    palette.foreground,
                    selected,
                    border = true,
                    brackets = true
                )

            AppButtonStyle.NEON ->
                GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(
                        if (selected) {
                            mixAlpha(color, accent, 0.20f)
                        } else {
                            mixAlpha(color, Color.BLACK, 0.30f)
                        }
                    )
                    setStroke(
                        (density * 1.4f).toInt().coerceAtLeast(1),
                        if (selected) {
                            accent
                        } else {
                            withAlpha(mix(accent, Color.WHITE, 0.18f), 85)
                        }
                    )
                }

            AppButtonStyle.GLASS ->
                GradientDrawable().apply {
                    cornerRadius = radius
                    orientation = GradientDrawable.Orientation.TOP_BOTTOM

                    if (selected) {
                        colors = intArrayOf(
                            scaleAlpha(mixAlpha(color, accent, 0.18f), 0.96f),
                            scaleAlpha(mixAlpha(color, accent, 0.08f), 0.78f)
                        )
                    } else {
                        colors = intArrayOf(
                            scaleAlpha(mixAlpha(color, Color.WHITE, 0.18f), 0.92f),
                            scaleAlpha(mixAlpha(color, Color.BLACK, 0.06f), 0.74f)
                        )
                    }

                    setStroke(
                        (density * 1.2f).toInt().coerceAtLeast(1),
                        if (selected) {
                            withAlpha(accent, 95)
                        } else {
                            withAlpha(palette.foreground, 46)
                        }
                    )
                }

            AppButtonStyle.CLASSIC ->
                GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(color)
                    if (border || selected) {
                        setStroke(
                            density.toInt().coerceAtLeast(1),
                            if (selected) {
                                withAlpha(accent, 90)
                            } else {
                                withAlpha(palette.foreground, 14)
                            }
                        )
                    }
                }
        }
    }

    /** Фон поля ввода в выбранном стиле кнопок. */
    fun fieldBackground(
        context: Context,
        style: AppButtonStyle,
        palette: Customization.Palette,
        accent: Int,
        radiusDp: Float,
        color: Int
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radius = radiusDp * density

        return when (style) {
            AppButtonStyle.SOL_RNG ->
                SolPanelDrawable(
                    density,
                    scaleAlpha(mixAlpha(color, palette.background, 0.25f), 0.94f),
                    palette.foreground,
                    false,
                    border = true,
                    brackets = true
                )

            AppButtonStyle.NEON ->
                GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(
                        scaleAlpha(
                            mixAlpha(
                                color,
                                Color.BLACK,
                                if (palette.isLight) 0.05f else 0.30f
                            ),
                            0.94f
                        )
                    )
                    setStroke(
                        (density * 1.4f).toInt().coerceAtLeast(1),
                        withAlpha(accent, 88)
                    )
                }

            AppButtonStyle.GLASS ->
                GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(scaleAlpha(color, 0.50f))
                    setStroke(
                        (density * 1.2f).toInt().coerceAtLeast(1),
                        withAlpha(palette.foreground, 44)
                    )
                }

            AppButtonStyle.CLASSIC ->
                GradientDrawable().apply {
                    cornerRadius = radius
                    setColor(color)
                }
        }
    }

    /** Умножает альфа-канал цвета на [factor] (0..1). */
    fun scaleAlpha(color: Int, factor: Float): Int =
        Color.argb(
            (Color.alpha(color) * factor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255),
            Color.red(color),
            Color.green(color),
            Color.blue(color)
        )

    /** Смешивает цвета, сохраняя альфу первого цвета. */
    fun mixAlpha(a: Int, b: Int, t: Float): Int {
        val mixed = mix(a, b, t)
        return Color.argb(
            Color.alpha(a),
            Color.red(mixed),
            Color.green(mixed),
            Color.blue(mixed)
        )
    }

    fun buttonContentColor(
        style: AppButtonStyle,
        palette: Customization.Palette,
        accent: Int,
        emphasized: Boolean,
        baseTextColor: Int
    ): Int =
        when (style) {
            AppButtonStyle.CLASSIC ->
                if (emphasized) {
                    contrastColor(accent)
                } else {
                    baseTextColor
                }

            AppButtonStyle.SOL_RNG ->
                if (emphasized) {
                    Color.WHITE
                } else {
                    Color.rgb(238, 238, 238)
                }

            AppButtonStyle.NEON ->
                if (emphasized) {
                    Color.WHITE
                } else {
                    mix(accent, Color.WHITE, 0.55f)
                }

            AppButtonStyle.GLASS ->
                palette.foreground
        }

    /** Шрифт интерфейса: у Sol's RNG — моноширинный, как в игре. */
    fun typefaceFor(style: AppButtonStyle, bold: Boolean): Typeface =
        when (style) {
            AppButtonStyle.SOL_RNG ->
                if (bold) monoBold else monoRegular
            else ->
                if (bold) sansMedium else sansRegular
        }

    /** Шрифт кнопок: у Sol's RNG — ретро-моноширинный, как в игре. */
    fun buttonTypeface(style: AppButtonStyle): Typeface =
        typefaceFor(style, true)
}

/**
 * Панель в стиле UI Sol's RNG со скриншота: чёрная/тёмно-серая
 * полупрозрачная прямоугольная панель, тонкая рамка и короткие
 * уголки-скобки ровно по углам (фиксированного размера, без растягивания).
 */
private class SolPanelDrawable(
    private val density: Float,
    private val fillColor: Int,
    private val frameColor: Int,
    private val emphasized: Boolean,
    private val border: Boolean,
    private val brackets: Boolean
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.MITER
    }
    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.MITER
    }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val bracketPath = Path()
    private var alphaScale = 255

    // Неизменяемые параметры панели считаем один раз при создании,
    // а не на каждом кадре/прокрутке.
    private val fillAlpha = Color.alpha(fillColor)
    private val frameRed = Color.red(frameColor)
    private val frameGreen = Color.green(frameColor)
    private val frameBlue = Color.blue(frameColor)
    private val frameLum =
        0.299f * frameRed + 0.587f * frameGreen + 0.114f * frameBlue
    private val lightSurface = frameLum < 130f
    private val topColor: Int
    private val bottomColor: Int

    private var shaderLeft = Float.NaN
    private var shaderTop = Float.NaN
    private var shaderBottom = Float.NaN

    private var bracketLeft = Float.NaN
    private var bracketTop = Float.NaN
    private var bracketRight = Float.NaN
    private var bracketBottom = Float.NaN
    private var bracketArm = Float.NaN

    init {
        val base = Color.rgb(
            Color.red(fillColor),
            Color.green(fillColor),
            Color.blue(fillColor)
        )
        topColor = Ui.mix(
            base,
            Color.WHITE,
            if (emphasized) 0.03f else 0.05f
        )
        bottomColor = Ui.mix(
            base,
            Color.BLACK,
            if (lightSurface) 0.10f else 0.32f
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return

        val a = alphaScale / 255f
        val thin = density * (if (emphasized) 1.6f else 1.2f)
        val thick = density * (if (emphasized) 2.4f else 1.8f)
        val inset = maxOf(thin, if (brackets) thick else thin) / 2f +
            density * 1f

        rect.set(
            b.left + inset,
            b.top + inset,
            b.right - inset,
            b.bottom - inset
        )
        if (rect.width() <= 0f || rect.height() <= 0f) return

        if (fillAlpha > 0) {
            if (
                fill.shader == null ||
                rect.left != shaderLeft ||
                rect.top != shaderTop ||
                rect.bottom != shaderBottom
            ) {
                fill.shader = LinearGradient(
                    rect.left,
                    rect.top,
                    rect.left,
                    rect.bottom,
                    intArrayOf(topColor, bottomColor),
                    null,
                    Shader.TileMode.CLAMP
                )
                shaderLeft = rect.left
                shaderTop = rect.top
                shaderBottom = rect.bottom
            }
            fill.alpha = (fillAlpha * a).toInt().coerceIn(0, 255)

            // Панель прямоугольная, поэтому обрезать clipPath не нужно.
            canvas.drawRect(rect, fill)

            shine.color = Color.argb(
                ((if (lightSurface) 8 else 12) * a).toInt(),
                255,
                255,
                255
            )
            canvas.drawRect(
                rect.left,
                rect.top,
                rect.right,
                rect.top + rect.height() * 0.42f,
                shine
            )

            shine.color = Color.argb(
                ((if (lightSurface) 10 else 36) * a).toInt(),
                0,
                0,
                0
            )
            canvas.drawRect(
                rect.left,
                rect.bottom - rect.height() * 0.18f,
                rect.right,
                rect.bottom,
                shine
            )
        }

        if (border) {
            borderPaint.strokeWidth = thin
            val borderAlpha = if (emphasized) {
                235
            } else if (lightSurface) {
                160
            } else {
                190
            }
            borderPaint.color = Color.argb(
                (borderAlpha * a).toInt().coerceIn(0, 255),
                frameRed,
                frameGreen,
                frameBlue
            )
            canvas.drawRect(rect, borderPaint)
        }

        if (brackets) {
            // Фиксированная длина уголка (в dp): не зависит от ширины
            // и высоты панели. Ограничение только для очень маленьких
            // элементов, чтобы уголки не налезали друг на друга.
            val arm = minOf(
                density * (if (emphasized) 12f else 10f),
                rect.width() * 0.28f,
                rect.height() * 0.30f
            )

            if (arm > density) {
                if (
                    rect.left != bracketLeft ||
                    rect.top != bracketTop ||
                    rect.right != bracketRight ||
                    rect.bottom != bracketBottom ||
                    arm != bracketArm
                ) {
                    bracketPath.reset()

                    // Верхний левый угол.
                    bracketPath.moveTo(rect.left, rect.top + arm)
                    bracketPath.lineTo(rect.left, rect.top)
                    bracketPath.lineTo(rect.left + arm, rect.top)

                    // Верхний правый угол.
                    bracketPath.moveTo(rect.right - arm, rect.top)
                    bracketPath.lineTo(rect.right, rect.top)
                    bracketPath.lineTo(rect.right, rect.top + arm)

                    // Нижний левый угол.
                    bracketPath.moveTo(rect.left, rect.bottom - arm)
                    bracketPath.lineTo(rect.left, rect.bottom)
                    bracketPath.lineTo(rect.left + arm, rect.bottom)

                    // Нижний правый угол.
                    bracketPath.moveTo(rect.right - arm, rect.bottom)
                    bracketPath.lineTo(rect.right, rect.bottom)
                    bracketPath.lineTo(rect.right, rect.bottom - arm)

                    bracketLeft = rect.left
                    bracketTop = rect.top
                    bracketRight = rect.right
                    bracketBottom = rect.bottom
                    bracketArm = arm
                }

                bracketPaint.strokeWidth = thick
                bracketPaint.color = Color.argb(
                    (255 * a).toInt().coerceIn(0, 255),
                    frameRed,
                    frameGreen,
                    frameBlue
                )
                canvas.drawPath(bracketPath, bracketPaint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        alphaScale = alpha.coerceIn(0, 255)
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        borderPaint.colorFilter = colorFilter
        bracketPaint.colorFilter = colorFilter
        shine.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Линейные иконки в сетке 24x24, ресурсы не нужны. */
object Glyphs {
    private val path = Path()

    fun draw(c: Canvas, g: Glyph, size: Float, color: Int, p: Paint) {
        val u = size / 24f
        c.save()
        c.scale(u, u)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        p.color = color

        when (g) {
            Glyph.POWER -> {
                c.drawArc(RectF(3f, 4f, 21f, 22f), -45f, 270f, false, p)
                c.drawLine(12f, 2f, 12f, 12f, p)
            }
            Glyph.DOWNLOAD -> {
                path.reset()
                path.moveTo(3f, 15f); path.lineTo(3f, 19f); path.quadTo(3f, 21f, 5f, 21f)
                path.lineTo(19f, 21f); path.quadTo(21f, 21f, 21f, 19f); path.lineTo(21f, 15f)
                c.drawPath(path, p)
                c.drawLine(12f, 3f, 12f, 15f, p)
                poly(c, p, false, 7f, 10f, 12f, 15f, 17f, 10f)
            }
            Glyph.LAYERS -> {
                poly(c, p, true, 12f, 2f, 2f, 7f, 12f, 12f, 22f, 7f)
                poly(c, p, false, 2f, 12f, 12f, 17f, 22f, 12f)
                poly(c, p, false, 2f, 17f, 12f, 22f, 22f, 17f)
            }
            Glyph.CHEVRON -> poly(c, p, false, 9f, 6f, 15f, 12f, 9f, 18f)
            Glyph.GAUGE -> {
                c.drawArc(RectF(3f, 3f, 21f, 21f), 150f, 240f, false, p)
                c.drawLine(12f, 13f, 16.5f, 8.5f, p)
                dot(c, p, 12f, 13f, 1.4f)
            }
            Glyph.REFRESH -> {
                c.drawArc(RectF(3.5f, 3.5f, 20.5f, 20.5f), 30f, 280f, false, p)
                val a = Math.toRadians(310.0)
                val tx = (12 + 8.5 * cos(a)).toFloat()
                val ty = (12 + 8.5 * sin(a)).toFloat()
                val dx = (-sin(a)).toFloat()
                val dy = cos(a).toFloat()
                val nx = -dy
                val ny = dx
                poly(
                    c, p, false,
                    tx - 4.5f * dx + 3.2f * nx, ty - 4.5f * dy + 3.2f * ny,
                    tx, ty,
                    tx - 4.5f * dx - 3.2f * nx, ty - 4.5f * dy - 3.2f * ny
                )
            }
            Glyph.MORE -> {
                dot(c, p, 12f, 5f, 1.8f); dot(c, p, 12f, 12f, 1.8f); dot(c, p, 12f, 19f, 1.8f)
            }
            Glyph.SERVER -> {
                c.drawRoundRect(RectF(2f, 3f, 22f, 10.5f), 2.5f, 2.5f, p)
                c.drawRoundRect(RectF(2f, 13.5f, 22f, 21f), 2.5f, 2.5f, p)
                dot(c, p, 6.5f, 6.75f, 1.1f)
                dot(c, p, 6.5f, 17.25f, 1.1f)
            }
            Glyph.GLOBE -> {
                c.drawCircle(12f, 12f, 10f, p)
                c.drawLine(2f, 12f, 22f, 12f, p)
                c.drawOval(RectF(7.5f, 2f, 16.5f, 22f), p)
            }
            Glyph.HOME -> {
                path.reset()
                path.moveTo(3f, 10.5f); path.lineTo(12f, 3f); path.lineTo(21f, 10.5f)
                path.lineTo(21f, 19f); path.quadTo(21f, 21f, 19f, 21f)
                path.lineTo(5f, 21f); path.quadTo(3f, 21f, 3f, 19f); path.close()
                c.drawPath(path, p)
                poly(c, p, false, 9f, 21f, 9f, 13f, 15f, 13f, 15f, 21f)
            }
            Glyph.LIST -> {
                c.drawLine(9f, 6f, 21f, 6f, p)
                c.drawLine(9f, 12f, 21f, 12f, p)
                c.drawLine(9f, 18f, 21f, 18f, p)
                dot(c, p, 4.5f, 6f, 1.3f); dot(c, p, 4.5f, 12f, 1.3f); dot(c, p, 4.5f, 18f, 1.3f)
            }
            Glyph.CHART -> {
                c.drawLine(6f, 20f, 6f, 13f, p)
                c.drawLine(12f, 20f, 12f, 5f, p)
                c.drawLine(18f, 20f, 18f, 10f, p)
            }
            Glyph.GEAR -> {
                c.drawCircle(12f, 12f, 3.2f, p)
                c.drawCircle(12f, 12f, 6.8f, p)
                for (k in 0 until 8) {
                    val a = Math.toRadians(k * 45.0)
                    c.drawLine(
                        (12 + 6.8 * cos(a)).toFloat(), (12 + 6.8 * sin(a)).toFloat(),
                        (12 + 9.8 * cos(a)).toFloat(), (12 + 9.8 * sin(a)).toFloat(), p
                    )
                }
            }
            Glyph.PLUS -> {
                c.drawLine(12f, 5f, 12f, 19f, p)
                c.drawLine(5f, 12f, 19f, 12f, p)
            }
            Glyph.COPY -> {
                c.drawRoundRect(RectF(9f, 9f, 22f, 22f), 2.5f, 2.5f, p)
                path.reset()
                path.moveTo(5f, 15f); path.lineTo(4f, 15f); path.quadTo(2f, 15f, 2f, 13f)
                path.lineTo(2f, 4f); path.quadTo(2f, 2f, 4f, 2f)
                path.lineTo(13f, 2f); path.quadTo(15f, 2f, 15f, 4f); path.lineTo(15f, 5f)
                c.drawPath(path, p)
            }
            Glyph.CHECK -> poly(c, p, false, 4f, 12.5f, 9.5f, 18f, 20f, 6.5f)
            Glyph.TRASH -> {
                c.drawLine(3f, 6f, 21f, 6f, p)
                path.reset()
                path.moveTo(19f, 6f); path.lineTo(18f, 20f); path.quadTo(18f, 22f, 16f, 22f)
                path.lineTo(8f, 22f); path.quadTo(6f, 22f, 6f, 20f); path.lineTo(5f, 6f)
                c.drawPath(path, p)
                path.reset()
                path.moveTo(8f, 6f); path.lineTo(8f, 4f); path.quadTo(8f, 2f, 10f, 2f)
                path.lineTo(14f, 2f); path.quadTo(16f, 2f, 16f, 4f); path.lineTo(16f, 6f)
                c.drawPath(path, p)
                c.drawLine(10f, 11f, 10f, 17f, p)
                c.drawLine(14f, 11f, 14f, 17f, p)
            }
            Glyph.EDIT -> {
                poly(c, p, true, 15.5f, 4.5f, 19.5f, 8.5f, 8f, 20f, 3.5f, 20.5f, 4f, 16f)
                c.drawLine(13f, 7f, 17f, 11f, p)
            }
            Glyph.PIN -> {
                poly(c, p, true, 9f, 3f, 15f, 3f, 14f, 10f, 18f, 14f, 6f, 14f, 10f, 10f)
                c.drawLine(12f, 14f, 12f, 21f, p)
            }
            Glyph.LINK -> {
                c.save()
                c.rotate(-45f, 12f, 12f)
                c.drawRoundRect(RectF(1.5f, 8.5f, 13f, 15.5f), 3.5f, 3.5f, p)
                c.drawRoundRect(RectF(11f, 8.5f, 22.5f, 15.5f), 3.5f, 3.5f, p)
                c.restore()
            }
            Glyph.CLOSE -> {
                c.drawLine(5f, 5f, 19f, 19f, p)
                c.drawLine(19f, 5f, 5f, 19f, p)
            }
            Glyph.CODE -> {
                poly(c, p, false, 8f, 6f, 2f, 12f, 8f, 18f)
                poly(c, p, false, 16f, 6f, 22f, 12f, 16f, 18f)
                c.drawLine(14f, 4f, 10f, 20f, p)
            }
        }
        c.restore()
    }

    private fun poly(c: Canvas, p: Paint, close: Boolean, vararg pts: Float) {
        path.reset()
        path.moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) { path.lineTo(pts[i], pts[i + 1]); i += 2 }
        if (close) path.close()
        c.drawPath(path, p)
    }

    private fun dot(c: Canvas, p: Paint, x: Float, y: Float, r: Float) {
        p.style = Paint.Style.FILL
        c.drawCircle(x, y, r, p)
        p.style = Paint.Style.STROKE
    }
}

class GlyphView(context: Context, private val glyph: Glyph, private var color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun tint(c: Int) { color = c; invalidate() }

    override fun onDraw(canvas: Canvas) {
        val s = min(width, height).toFloat()
        canvas.save()
        canvas.translate((width - s) / 2f, (height - s) / 2f)
        Glyphs.draw(canvas, glyph, s, color, paint)
        canvas.restore()
    }
}

/** Круглая кнопка питания; при подключении вокруг вращается светящаяся дуга. */
class PowerButtonView(context: Context) : View(context) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG)
    private val style = Customization.buttonStyle(context)
    private val densityValue = context.resources.displayMetrics.density
    private val solPanel = SolPanelDrawable(
        densityValue,
        Color.argb(240, 10, 10, 10),
        Color.WHITE,
        true,
        border = true,
        brackets = true
    )
    private var ringColor = Color.WHITE
    private var fillColor = Color.TRANSPARENT
    private var spinning = false
    private var requestedSpinning = false
    private var phase = 0f
    private var anim: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
        Ui.pressable(this)
    }

    fun update(ring: Int, fill: Int, spinning: Boolean) {
        ringColor = ring
        fillColor = fill
        requestedSpinning = spinning
        this.spinning = spinning && AppSettings.animationsEnabled(context)
        if (this.spinning) startSpin() else stopSpin()
        invalidate()
    }

    private fun startSpin() {
        if (anim != null) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1150
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopSpin() {
        anim?.cancel()
        anim = null
        phase = 0f
    }

    override fun onDetachedFromWindow() {
        stopSpin()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (requestedSpinning && AppSettings.animationsEnabled(context)) {
            spinning = true
            startSpin()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val stroke = 3f * d

        if (style == AppButtonStyle.SOL_RNG) {
            solPanel.setBounds(0, 0, width, height)
            solPanel.draw(canvas)

            val r = min(cx, cy) - 25f * d
            if (r <= 0f) return

            fill.color = fillColor
            canvas.drawCircle(cx, cy, r, fill)

            ring.style = Paint.Style.STROKE
            ring.strokeWidth = stroke
            ring.strokeCap = Paint.Cap.BUTT
            ring.color = ringColor
            ring.alpha = 255

            if (spinning) {
                val pulse = 0.5f + 0.5f * sin(phase * Math.PI * 2.0).toFloat()
                ring.alpha = (55 + 95 * pulse).toInt().coerceIn(0, 255)
                ring.strokeWidth = stroke * (0.85f + 0.25f * pulse)
                canvas.drawCircle(cx, cy, r, ring)

                ring.alpha = 255
                ring.strokeWidth = stroke
                val start = phase * 360f - 90f
                val sweep = 230f
                val square = RectF(cx - r, cy - r, cx + r, cy + r)
                canvas.drawArc(square, start, sweep, false, ring)

                val head = Math.toRadians((start + sweep).toDouble())
                fill.color = ringColor
                canvas.drawRect(
                    cx + r * cos(head).toFloat() - stroke,
                    cy + r * sin(head).toFloat() - stroke,
                    cx + r * cos(head).toFloat() + stroke,
                    cy + r * sin(head).toFloat() + stroke,
                    fill
                )
            } else {
                canvas.drawCircle(cx, cy, r, ring)
            }

            val g = 40f * d
            canvas.save()
            canvas.translate(cx - g / 2f, cy - g / 2f)
            Glyphs.draw(canvas, Glyph.POWER, g, ringColor, glyph)
            canvas.restore()
            return
        }

        if (style == AppButtonStyle.NEON) {
            val r = min(cx, cy) - 9f * d
            if (r <= 0f) return

            fill.color = Color.argb(150, 8, 8, 14)
            canvas.drawCircle(cx, cy, r, fill)

            ring.style = Paint.Style.STROKE
            ring.strokeCap = Paint.Cap.ROUND
            ring.color = ringColor

            if (spinning) {
                val pulse = 0.5f + 0.5f * sin(phase * Math.PI * 2.0).toFloat()
                ring.alpha = (50 + 70 * pulse).toInt().coerceIn(0, 255)
                ring.strokeWidth = stroke * 3.4f
                canvas.drawCircle(cx, cy, r, ring)

                ring.alpha = 255
                ring.strokeWidth = stroke
                val start = phase * 360f - 90f
                val sweep = 230f
                canvas.drawArc(
                    RectF(cx - r, cy - r, cx + r, cy + r),
                    start,
                    sweep,
                    false,
                    ring
                )

                ring.alpha = 130
                ring.strokeWidth = stroke * 2.4f
                canvas.drawArc(
                    RectF(cx - r, cy - r, cx + r, cy + r),
                    start,
                    sweep,
                    false,
                    ring
                )

                ring.alpha = 255
                ring.strokeWidth = stroke
                val head = Math.toRadians((start + sweep).toDouble())
                fill.color = ringColor
                canvas.drawCircle(
                    cx + r * cos(head).toFloat(),
                    cy + r * sin(head).toFloat(),
                    stroke * 0.9f,
                    fill
                )
            } else {
                ring.alpha = 65
                ring.strokeWidth = stroke * 3.2f
                canvas.drawCircle(cx, cy, r, ring)

                ring.alpha = 255
                ring.strokeWidth = stroke
                canvas.drawCircle(cx, cy, r, ring)
            }

            val g = 40f * d
            canvas.save()
            canvas.translate(cx - g / 2f, cy - g / 2f)
            Glyphs.draw(canvas, Glyph.POWER, g, ringColor, glyph)
            canvas.restore()
            return
        }

        if (style == AppButtonStyle.GLASS) {
            val r = min(cx, cy) - stroke * 1.3f
            if (r <= 0f) return

            fill.color = Color.argb(26, 255, 255, 255)
            canvas.drawCircle(cx, cy, r, fill)

            fill.color = fillColor
            canvas.drawCircle(cx, cy, r - 2f * d, fill)

            ring.style = Paint.Style.STROKE
            ring.strokeCap = Paint.Cap.ROUND
            ring.strokeWidth = stroke * 0.62f
            ring.color = Color.argb(135, 255, 255, 255)
            ring.alpha = 135
            canvas.drawCircle(cx, cy, r, ring)

            ring.strokeWidth = stroke
            ring.color = ringColor
            ring.alpha = 255
            if (spinning) {
                val start = phase * 360f - 90f
                val sweep = 230f
                canvas.drawArc(
                    RectF(cx - r, cy - r, cx + r, cy + r),
                    start,
                    sweep,
                    false,
                    ring
                )
                val head = Math.toRadians((start + sweep).toDouble())
                fill.color = ringColor
                canvas.drawCircle(
                    cx + r * cos(head).toFloat(),
                    cy + r * sin(head).toFloat(),
                    stroke * 0.62f,
                    fill
                )
            } else {
                ring.color = Ui.mix(ringColor, Color.WHITE, 0.25f)
                canvas.drawCircle(cx, cy, r, ring)
            }

            // Светлый блик сверху слева, как на стеклянной кнопке.
            ring.strokeWidth = stroke * 1.2f
            ring.color = Color.argb(90, 255, 255, 255)
            ring.alpha = 90
            val shineR = r - 5f * d
            canvas.drawArc(
                RectF(cx - shineR, cy - shineR, cx + shineR, cy + shineR),
                205f,
                85f,
                false,
                ring
            )

            val g = 40f * d
            canvas.save()
            canvas.translate(cx - g / 2f, cy - g / 2f)
            Glyphs.draw(canvas, Glyph.POWER, g, ringColor, glyph)
            canvas.restore()
            return
        }

        val r = min(cx, cy) - stroke

        fill.color = fillColor
        canvas.drawCircle(cx, cy, r, fill)

        ring.style = Paint.Style.STROKE
        ring.strokeWidth = stroke
        ring.strokeCap = Paint.Cap.ROUND
        ring.color = ringColor
        ring.alpha = 255

        if (spinning) {
            // Мягкое пульсирующее кольцо + яркая вращающаяся дуга.
            val pulse = 0.5f + 0.5f * sin(phase * Math.PI * 2.0).toFloat()
            ring.alpha = (55 + 95 * pulse).toInt().coerceIn(0, 255)
            ring.strokeWidth = stroke * (0.85f + 0.25f * pulse)
            canvas.drawCircle(cx, cy, r, ring)

            ring.alpha = 255
            ring.strokeWidth = stroke
            val start = phase * 360f - 90f
            val sweep = 230f
            canvas.drawArc(
                RectF(cx - r, cy - r, cx + r, cy + r),
                start,
                sweep,
                false,
                ring
            )

            val head = Math.toRadians((start + sweep).toDouble())
            fill.color = ringColor
            canvas.drawCircle(
                cx + r * cos(head).toFloat(),
                cy + r * sin(head).toFloat(),
                stroke * 0.62f,
                fill
            )
        } else {
            canvas.drawCircle(cx, cy, r, ring)
        }

        val g = 40f * d
        canvas.save()
        canvas.translate(cx - g / 2f, cy - g / 2f)
        Glyphs.draw(canvas, Glyph.POWER, g, ringColor, glyph)
        canvas.restore()
    }
}
