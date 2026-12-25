package com.wsclient

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class NetworkToolsActivity : Activity() {

    private lateinit var root: LinearLayout

    private lateinit var clientSelector: TextView
    private lateinit var deviceSelector: TextView

    private lateinit var hwidToggle: AppCheckBox
    private lateinit var deviceToggle: AppCheckBox

    private lateinit var userAgentField: EditText
    private lateinit var customHwidField: EditText

    private lateinit var deviceModelField: EditText
    private lateinit var osVersionField: EditText
    private lateinit var deviceOsField: EditText
    private lateinit var deviceLocaleField: EditText

    private lateinit var appVersionField: EditText
    private lateinit var acceptField: EditText
    private lateinit var acceptLanguageField: EditText
    private lateinit var clientHeaderField: EditText
    private lateinit var extraHeadersField: EditText

    private lateinit var pingUrlField: EditText
    private lateinit var pingContainer: LinearLayout

    private var settings = ClientIdentitySettings()

    // Блоки полей, которые показываются только если их отправляет выбранный клиент
    private val fieldBlocks = HashMap<IdentityField, View>()

    private val palette: Customization.Palette
        get() = Customization.palette(this)

    private val buttonStyle: AppButtonStyle
        get() = Customization.buttonStyle(this)

    private val pastel: Boolean
        get() = palette.isLight

    private val primaryTextColor: Int
        get() = palette.foreground

    private val backgroundColor: Int
        get() = palette.background

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        settings = SubscriptionIdentity.load(this)
        buildInterface()
        loadSettingsIntoFields()
        refreshPingProfiles()
    }

    private fun buildInterface() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
        }
        Ui.applyThemeBackground(root, palette)
        Customization.applyWallpaper(this, root)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }

        val title = TextView(this).apply {
            text = "Инструменты"
            textSize = 26f
            typeface = Ui.typefaceFor(buttonStyle, true)
            setTextColor(primaryTextColor)
        }

        val description = TextView(this).apply {
            text = "Проверка серверов и идентификация HTTP-клиента"
            textSize = 12f
            typeface = Ui.typefaceFor(buttonStyle, false)
            setTextColor(mutedColor())
            setPadding(0, dp(5), 0, dp(20))
        }

        root.addView(title)
        root.addView(description)

        buildEmulationSection()
        root.addView(space(24))
        buildPingSection()

        setContentView(scroll)
        Ui.prepareWindow(this, palette); Ui.padWithInsets(root)
    }

    private fun buildEmulationSection() {
        root.addView(sectionTitle("ИМИТАЦИЯ VPN-КЛИЕНТА"))

        val panel = card()

        clientSelector = selector()
        clientSelector.setOnClickListener {
            chooseClientPreset()
        }

        panel.addView(fieldLabel("Профиль приложения"))
        panel.addView(clientSelector)

        hwidToggle = AppCheckBox(
            this,
            "Поддержка HWID (отправлять X-HWID)"
        )

        panel.addView(hwidToggle)

        customHwidField = addField(
            panel,
            "Подмена HWID",
            "Оставь пустым для локального сохранённого ID"
        )

        deviceToggle = AppCheckBox(
            this,
            "Подмена устройства в HTTP-заголовках"
        )

        panel.addView(space(4))
        panel.addView(deviceToggle)

        deviceSelector = selector()
        deviceSelector.setOnClickListener {
            chooseDeviceProfile()
        }

        panel.addView(fieldLabel("Профиль устройства"))
        panel.addView(deviceSelector)

        userAgentField = addField(
            panel,
            "User-Agent",
            "Например: v2raytun/android"
        )

        appVersionField = addField(
            panel,
            "X-App-Version",
            "Например: 3.9.9",
            key = IdentityField.APP_VERSION
        )

        clientHeaderField = addField(
            panel,
            "X-Client",
            "Например: INCY",
            key = IdentityField.CLIENT
        )

        acceptField = addField(
            panel,
            "Accept",
            "*/*",
            key = IdentityField.ACCEPT
        )

        acceptLanguageField = addField(
            panel,
            "Accept-Language",
            "ru-MM",
            key = IdentityField.ACCEPT_LANGUAGE
        )

        deviceModelField = addField(
            panel,
            "X-Device-Model",
            "Например: Samsung SM-S918B",
            key = IdentityField.DEVICE_MODEL
        )

        osVersionField = addField(
            panel,
            "X-Ver-Os",
            "Например: 14",
            key = IdentityField.OS_VERSION
        )

        deviceOsField = addField(
            panel,
            "X-Device-Os",
            "Android",
            key = IdentityField.DEVICE_OS
        )

        deviceLocaleField = addField(
            panel,
            "X-Device-Locale",
            "ru_MM",
            key = IdentityField.DEVICE_LOCALE
        )

        extraHeadersField = addField(
            panel,
            "Дополнительные заголовки",
            "X-Example: value\nX-Another: value",
            multiline = true
        )

        val hint = TextView(this).apply {
            text =
                "Дополнительные заголовки указываются по одному на строку: " +
                    "Название: значение.\n\n" +
                    "Эти параметры применяются к HTTP-запросам подписки. " +
                    "Они не меняют реальные параметры Android."
            textSize = 11f
            typeface = Ui.typefaceFor(buttonStyle, false)
            setTextColor(mutedColor())
            setPadding(0, dp(10), 0, dp(12))
        }

        panel.addView(hint)

        panel.addView(
            actionButton("СОХРАНИТЬ ЭМУЛЯЦИЮ") {
                saveSettings()
            }
        )

        root.addView(panel)
    }

    private fun buildPingSection() {
        root.addView(sectionTitle("HTTP GET • ЗАДЕРЖКА СЕРВЕРОВ"))

        val panel = card()

        val explanation = TextView(this).apply {
            text =
                "Проверка выполняется через Xray и выбранный сервер. " +
                    "Это HTTP GET, не ICMP и не простой TCP connect."
            textSize = 12f
            typeface = Ui.typefaceFor(buttonStyle, false)
            setTextColor(mutedColor())
            setPadding(0, 0, 0, dp(12))
        }

        panel.addView(explanation)

        pingUrlField = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_URI
            hint = ServerLatency.DEFAULT_TEST_URL
            setText(
                getSharedPreferences("ws_ping", 0)
                    .getString(
                        "test_url",
                        ServerLatency.DEFAULT_TEST_URL
                    )
            )
            typeface = Ui.typefaceFor(buttonStyle, false)
            setTextColor(primaryTextColor)
            setHintTextColor(mutedColor())
            background = Ui.fieldBackground(
                this@NetworkToolsActivity,
                buttonStyle,
                palette,
                accentColor(),
                12f,
                palette.surface
            )
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        panel.addView(fieldLabel("URL проверки"))
        panel.addView(pingUrlField)
        panel.addView(space(10))

        panel.addView(
            actionButton("СОХРАНИТЬ URL") {
                savePingUrl()
            }
        )

        panel.addView(space(16))

        pingContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        panel.addView(pingContainer)
        root.addView(panel)
    }

    private fun refreshPingProfiles() {
        if (!::pingContainer.isInitialized) return

        pingContainer.removeAllViews()

        val profiles = ProfileStore.getAll(this)

        if (profiles.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Нет импортированных серверов"
                textSize = 13f
                typeface = Ui.typefaceFor(buttonStyle, false)
                setTextColor(mutedColor())
                gravity = Gravity.CENTER
                setPadding(0, dp(20), 0, dp(20))
            }

            pingContainer.addView(empty)
            return
        }

        profiles.forEach { profile ->
            pingContainer.addView(
                createPingRow(profile)
            )
        }
    }

    private fun createPingRow(
        profile: ServerProfile
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = Ui.themeShape(
                this@NetworkToolsActivity,
                buttonStyle,
                palette,
                accentColor(),
                14f,
                palette.surface,
                border = true
            )
        }

        val name = TextView(this).apply {
            text = profile.name
            textSize = 14f
            typeface = Ui.typefaceFor(buttonStyle, true)
            setTextColor(primaryTextColor)
        }

        val address = TextView(this).apply {
            text = "${profile.protocol} • ${profile.address}:${profile.port}"
            textSize = 11f
            typeface = Ui.typefaceFor(buttonStyle, false)
            setTextColor(mutedColor())
            setPadding(0, dp(4), 0, dp(8))
        }

        val result = TextView(this).apply {
            text = "HTTP GET: не проверен"
            textSize = 12f
            typeface = Ui.typefaceFor(buttonStyle, false)
            setTextColor(mutedColor())
            setPadding(0, 0, 0, dp(8))
        }

        val checkButton = actionButton("ПРОВЕРИТЬ") {
            runPing(profile, result, it)
        }

        row.addView(name)
        row.addView(address)
        row.addView(result)
        row.addView(checkButton)

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(9))
            addView(row)
        }

        return wrapper
    }

    private fun runPing(
        profile: ServerProfile,
        resultView: TextView,
        button: TextView
    ) {
        val url = pingUrlField.text.toString().trim()

        if (
            !url.startsWith("https://", true) &&
            !url.startsWith("http://", true)
        ) {
            resultView.text = "Укажи корректный HTTP или HTTPS URL"
            return
        }

        button.isEnabled = false
        button.alpha = 0.55f
        resultView.text = "HTTP GET: проверка..."

        Thread {
            try {
                val delay = ServerLatency.check(
                    profile,
                    url
                )

                runOnUiThread {
                    resultView.text = "HTTP GET: ${delay} мс"
                    resultView.setTextColor(
                        Color.rgb(64, 190, 132)
                    )
                    button.isEnabled = true
                    button.alpha = 1f
                }
            } catch (e: Exception) {
                val error = e.message
                    ?.takeIf { it.isNotBlank() }
                    ?: e.javaClass.simpleName

                runOnUiThread {
                    resultView.text = "Ошибка: $error"
                    resultView.setTextColor(
                        Color.rgb(235, 91, 91)
                    )
                    button.isEnabled = true
                    button.alpha = 1f
                }
            }
        }.start()
    }

    private fun chooseClientPreset() {
        settings = collectSettings()

        val presets = SubscriptionIdentity.PRESETS

        val labels = presets
            .map { it.label }
            .toTypedArray()

        val selectedIndex = presets
            .indexOfFirst { it.id == settings.clientPreset }
            .coerceAtLeast(0)

        AppDialog.Builder(this)
            .setTitle("Имитация приложения")
            .setSingleChoiceItems(
                labels,
                selectedIndex
            ) { dialog, which ->
                val preset = presets[which]

                settings = SubscriptionIdentity.withClientPreset(
                    this,
                    settings,
                    preset.id
                )

                SubscriptionIdentity.save(this, settings)
                loadSettingsIntoFields()

                AppToast.show(this, "Профиль применён: ${preset.label}")

                dialog.dismiss()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun chooseDeviceProfile() {
        settings = collectSettings()

        val profiles = SubscriptionIdentity.DEVICE_PROFILES

        val labels = profiles
            .map { it.label }
            .toTypedArray()

        AppDialog.Builder(this)
            .setTitle("Профиль устройства")
            .setItems(labels) { _, which ->
                val profile = profiles[which]

                settings = settings.copy(
                    deviceProfile = profile.label,
                    deviceModel = profile.model,
                    osVersion = profile.osVersion,
                    deviceOs = profile.os
                )

                loadSettingsIntoFields()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun loadSettingsIntoFields() {
        if (!::clientSelector.isInitialized) return

        clientSelector.text =
            SubscriptionIdentity.preset(settings.clientPreset).label

        deviceSelector.text = settings.deviceProfile

        hwidToggle.isChecked = settings.sendHwid
        deviceToggle.isChecked = settings.emulateDevice

        userAgentField.setText(settings.userAgent)
        customHwidField.setText(settings.customHwid)

        deviceModelField.setText(settings.deviceModel)
        osVersionField.setText(settings.osVersion)
        deviceOsField.setText(settings.deviceOs)
        deviceLocaleField.setText(settings.deviceLocale)

        appVersionField.setText(settings.appVersion)
        acceptField.setText(settings.accept)
        acceptLanguageField.setText(settings.acceptLanguage)
        clientHeaderField.setText(settings.clientHeader)
        extraHeadersField.setText(settings.extraHeaders)

        updateFieldVisibility()
    }

    /** Показываем только те заголовки, которые отправляет выбранный клиент. */
    private fun updateFieldVisibility() {
        val visible = SubscriptionIdentity
            .preset(settings.clientPreset)
            .fields

        for ((key, block) in fieldBlocks) {
            block.visibility =
                if (key in visible) View.VISIBLE else View.GONE
        }
    }

    private fun collectSettings(): ClientIdentitySettings {
        return settings.copy(
            sendHwid = hwidToggle.isChecked,
            customHwid = customHwidField.text.toString().trim(),

            emulateDevice = deviceToggle.isChecked,

            userAgent = userAgentField.text.toString().trim(),

            deviceModel = deviceModelField.text.toString().trim(),
            osVersion = osVersionField.text.toString().trim(),
            deviceOs = deviceOsField.text.toString().trim(),
            deviceLocale = deviceLocaleField.text.toString().trim(),

            appVersion = appVersionField.text.toString().trim(),
            accept = acceptField.text.toString().trim(),
            acceptLanguage = acceptLanguageField.text.toString().trim(),
            clientHeader = clientHeaderField.text.toString().trim(),

            extraHeaders = extraHeadersField.text.toString()
        )
    }

    private fun saveSettings() {
        val newSettings = collectSettings()

        if (newSettings.userAgent.isBlank()) {
            AppToast.show(this, "User-Agent не должен быть пустым", true)
            return
        }

        SubscriptionIdentity.save(
            this,
            newSettings
        )

        settings = newSettings

        AppToast.show(this, "Настройки эмуляции сохранены")
    }

    private fun savePingUrl() {
        val url = pingUrlField.text.toString().trim()

        if (
            !url.startsWith("https://", true) &&
            !url.startsWith("http://", true)
        ) {
            AppToast.show(this, "Нужен адрес HTTP или HTTPS", true)
            return
        }

        getSharedPreferences("ws_ping", 0)
            .edit()
            .putString("test_url", url)
            .apply()

        AppToast.show(this, "URL проверки сохранён")
    }

    private fun addField(
        parent: LinearLayout,
        label: String,
        hint: String,
        multiline: Boolean = false,
        key: IdentityField? = null
    ): EditText {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        block.addView(fieldLabel(label))

        val field = EditText(this).apply {
            this.hint = hint

            inputType = if (multiline) {
                InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_MULTI_LINE
            } else {
                InputType.TYPE_CLASS_TEXT
            }

            if (multiline) {
                minLines = 3
                gravity = Gravity.TOP or Gravity.START
            } else {
                setSingleLine(true)
            }

            textSize = 13f
            typeface = Ui.typefaceFor(buttonStyle, false)
            setTextColor(primaryTextColor)
            setHintTextColor(mutedColor())
            background = Ui.fieldBackground(
                this@NetworkToolsActivity,
                buttonStyle,
                palette,
                accentColor(),
                12f,
                palette.surface
            )
            setPadding(dp(12), dp(11), dp(12), dp(11))
        }

        block.addView(field)
        block.addView(space(9))

        parent.addView(block)

        if (key != null) {
            fieldBlocks[key] = block
        }

        return field
    }

    private fun fieldLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 11f
            typeface = Ui.typefaceFor(buttonStyle, true)
            setTextColor(mutedColor())
            setPadding(0, dp(10), 0, dp(6))
        }
    }

    private fun sectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 11f
            letterSpacing = 1.2f
            typeface = Ui.typefaceFor(buttonStyle, true)
            setTextColor(mutedColor())
            setPadding(0, 0, 0, dp(10))
        }
    }

    private fun selector(): TextView {
        return TextView(this).apply {
            textSize = 14f
            typeface = Ui.typefaceFor(buttonStyle, true)
            setTextColor(primaryTextColor)
            background = Ui.fieldBackground(
                this@NetworkToolsActivity,
                buttonStyle,
                palette,
                accentColor(),
                12f,
                palette.surface
            )
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
    }

    private fun actionButton(
        text: String,
        action: (TextView) -> Unit
    ): TextView {
        val style = Customization.buttonStyle(this)
        val tint = accentColor()
        val p = palette

        return TextView(this).apply {
            this.text = text
            textSize = 12f
            typeface = Ui.buttonTypeface(style)
            gravity = Gravity.CENTER
            setTextColor(
                Ui.buttonContentColor(
                    style,
                    p,
                    tint,
                    true,
                    Color.WHITE
                )
            )
            background = Ui.buttonBackground(
                this@NetworkToolsActivity,
                style,
                p,
                tint,
                12f,
                true,
                tint
            )
            setPadding(dp(12), dp(14), dp(12), dp(14))
            isClickable = true
            isFocusable = true
            Ui.pressable(this)
            setOnClickListener {
                action(this)
            }
        }
    }

    private fun card(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(15), dp(15), dp(15))
            background = Ui.themeShape(
                this@NetworkToolsActivity,
                buttonStyle,
                palette,
                accentColor(),
                18f,
                Ui.withAlpha(palette.surface, Customization.cardAlpha(this@NetworkToolsActivity)),
                border = true
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun space(height: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                1,
                dp(height)
            )
        }
    }

    private fun accentColor(): Int = Customization.accent(this)

    private fun mutedColor(): Int = palette.muted

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
