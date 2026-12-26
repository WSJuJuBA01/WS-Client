package com.wsclient

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.ConcurrentHashMap

private const val MP = -1
private const val WC = -2

private val GREEN = Color.rgb(64, 190, 132)
private val RED = Color.rgb(235, 91, 91)
private val AMBER = Color.rgb(240, 180, 60)

class MainActivity : Activity() {

    private val palette by lazy { Customization.palette(this) }
    private val accent by lazy { Customization.accent(this) }
    private val buttonStyle by lazy { Customization.buttonStyle(this) }

    private val inner
        get() = Ui.mix(
            palette.surface,
            palette.foreground,
            0.08f
        )

    private val activeColor
        get() = if (palette.isLight) {
            accent
        } else {
            Ui.mix(accent, Color.WHITE, 0.3f)
        }

    private lateinit var pages: List<ScrollView>
    private lateinit var navGlyphs: List<GlyphView>
    private lateinit var navLabels: List<TextView>
    private lateinit var navItems: List<LinearLayout>

    private lateinit var statusText: TextView
    private lateinit var statusDescription: TextView
    private lateinit var connectButton: TextView
    private lateinit var powerButton: PowerButtonView
    private lateinit var homeServerName: TextView
    private lateinit var homeServerInfo: TextView
    private lateinit var homeSubscriptionName: TextView
    private lateinit var homeServersTitle: TextView
    private lateinit var homeSubscriptionActions: LinearLayout
    private lateinit var homeServersList: LinearLayout
    private lateinit var homeServersSection: LinearLayout
    private lateinit var serversList: LinearLayout
    private lateinit var settingsRoot: LinearLayout
    private lateinit var statUp: TextView
    private lateinit var statUpSpeed: TextView
    private lateinit var statDown: TextView
    private lateinit var statDownSpeed: TextView
    private lateinit var statTime: TextView

    // Пульсирующее многоточие у статуса «Подключение…».
    private var connectingDots = 0
    private val connectingAnimator = object : Runnable {
        override fun run() {
            if (connectionState != VPNService.STATE_CONNECTING) return
            if (!AppSettings.animationsEnabled(this@MainActivity)) return

            connectingDots = (connectingDots + 1) % 4
            statusText.text = "Подключение" + ".".repeat(connectingDots)
            trafficHandler.postDelayed(this, 300L)
        }
    }

    // -1 = ошибка проверки.
    private val pingResults =
        ConcurrentHashMap<String, Long>()

    // ID серверов, для которых проверка уже выполняется.
    private val pingingIds =
        ConcurrentHashMap.newKeySet<String>()

    private data class PingBinding(
        val view: TextView,
        val fallback: String
    )

    // Ссылки только на текстовые метки пинга, чтобы обновлять их без
    // пересоздания карточек и строк списка.
    private val homePingViews =
        HashMap<String, MutableList<PingBinding>>()
    private val serverPingViews =
        HashMap<String, MutableList<PingBinding>>()

    // Скрытые вкладки не пересобираем на каждом обновлении — помечаем
    // «грязными» и строим один раз при открытии.
    private var homeServersDirty = true
    private var serversDirty = true

    // Подписки, которые обновляются в данный момент.
    private val refreshingSubscriptionIds =
        ConcurrentHashMap.newKeySet<String>()

    private var selectedId: String? = null
    private var titleClicks = 0
    private var receiverRegistered = false
    private var connectionState = VPNService.STATE_DISCONNECTED
    private var appearanceFingerprint = ""

    private val trafficHandler = Handler(Looper.getMainLooper())

    private val trafficUpdater = object : Runnable {
        override fun run() {
            if (connectionState == VPNService.STATE_CONNECTED) {
                refreshTraffic()
            }

            trafficHandler.postDelayed(this, 1000L)
        }
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(
            context: Context?,
            intent: Intent?
        ) {
            if (intent?.action != VPNService.ACTION_STATE) return

            connectionState =
                intent.getStringExtra(VPNService.EXTRA_STATE) ?: return

            updateConnectionUi(
                intent.getStringExtra(VPNService.EXTRA_MESSAGE)
            )
        }
    }

    // ---------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        selectedId = prefs().getString("active_profile", null)

        connectionState =
            if (XrayManager.running) {
                VPNService.STATE_CONNECTED
            } else {
                VPNService.STATE_DISCONNECTED
            }

        buildInterface()
        refreshProfiles()
        updateConnectionUi()
        showTab(lastTab)

        appearanceFingerprint = currentAppearanceFingerprint()

        requestNotificationPermission()

        if (
            savedInstanceState == null &&
            AutoConnect.enabled(this) &&
            VpnService.prepare(this) == null &&
            ProfileStore.getAll(this).isNotEmpty() &&
            !XrayManager.running
        ) {
            connectVPN()
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return
        }

        if (
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_NOTIFICATION_PERMISSION
            )
        }
    }

    override fun onStart() {
        super.onStart()

        registerStateReceiver()

        trafficHandler.removeCallbacks(trafficUpdater)
        trafficHandler.post(trafficUpdater)
    }

    override fun onStop() {
        trafficHandler.removeCallbacks(trafficUpdater)
        trafficHandler.removeCallbacks(connectingAnimator)
        unregisterStateReceiver()

        super.onStop()
    }

    override fun onResume() {
        super.onResume()

        if (
            appearanceFingerprint.isNotEmpty() &&
            appearanceFingerprint != currentAppearanceFingerprint()
        ) {
            recreate()
            return
        }

        // Показываем сообщение, отложенное другим экраном перед finish().
        AppToast.showPending(this)

        if (XrayManager.running) {
            connectionState = VPNService.STATE_CONNECTED
        }

        refreshProfiles()
        updateConnectionUi()
    }

    override fun onDestroy() {
        trafficHandler.removeCallbacks(trafficUpdater)
        trafficHandler.removeCallbacks(connectingAnimator)
        unregisterStateReceiver()
        super.onDestroy()
    }

    // Берём свежие значения, а не закэшированные,
    // иначе смена темы не заметится.
    private fun currentAppearanceFingerprint(): String =
        listOf(
            Customization.palette(this).id,
            Customization.accent(this),
            Customization.wallpaper(this)?.toString().orEmpty(),
            Customization.dim(this),
            Customization.cardAlpha(this),
            Customization.cornerRadius(this),
            Customization.buttonStyle(this).key
        ).joinToString("|")

    private fun registerStateReceiver() {
        if (receiverRegistered) return

        val filter = IntentFilter(VPNService.ACTION_STATE)

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                stateReceiver,
                filter,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(stateReceiver, filter)
        }

        receiverRegistered = true
    }

    private fun unregisterStateReceiver() {
        if (!receiverRegistered) return

        runCatching {
            unregisterReceiver(stateReceiver)
        }

        receiverRegistered = false
    }

    // ---------------------------------------------------------
    // Shell: страницы + нижняя навигация
    // ---------------------------------------------------------

    private fun buildInterface() {
        val frame = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }

        Ui.applyThemeBackground(frame, palette)
        Customization.applyWallpaper(this, frame)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        val host = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }

        pages = listOf(
            buildHomePage(),
            buildServersPage(),
            buildStatsPage(),
            buildSettingsPage()
        )

        pages.forEach { page ->
            host.addView(
                page,
                FrameLayout.LayoutParams(MP, MP)
            )
        }

        val nav = buildNav()

        // Плавающая пилюля снизу: отделяем её от краёв
        // и системной полосы жестов.
        val navWrapper = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            setPadding(
                dp(14),
                dp(4),
                dp(14),
                dp(10)
            )
        }

        navWrapper.addView(
            nav,
            FrameLayout.LayoutParams(
                MP,
                dp(68)
            )
        )

        column.addView(
            host,
            lp(MP, 0, 1f)
        )

        column.addView(
            navWrapper,
            lp(MP, WC)
        )

        frame.addView(
            column,
            FrameLayout.LayoutParams(MP, MP)
        )

        setContentView(frame)

        Ui.prepareWindow(this, palette)

        Ui.onInsets(frame) { insets ->

            // Верхний системный отступ.
            column.setPadding(
                insets.left,
                insets.top,
                insets.right,
                0
            )

            // Нижняя пилюля приподнята над областью жестов Android.
            navWrapper.setPadding(
                dp(14),
                dp(4),
                dp(14),
                dp(10) + insets.bottom
            )
        }
    }

    private fun buildNav(): LinearLayout {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(6), dp(6), dp(6), dp(6))
            elevation = dp(3).toFloat()

            val base = Ui.mix(
                palette.surface,
                palette.background,
                0.05f
            )

            background = if (buttonStyle == AppButtonStyle.CLASSIC) {
                GradientDrawable().apply {
                    setColor(base)

                    // Полностью скруглённая капсула, а не «чëлка» снизу.
                    cornerRadius = dp(48).toFloat()
                    setStroke(
                        dp(1),
                        Ui.withAlpha(palette.foreground, 14)
                    )
                }
            } else {
                Ui.buttonBackground(
                    this@MainActivity,
                    buttonStyle,
                    palette,
                    accent,
                    34f,
                    false,
                    base
                )
            }
        }

        val definitions = listOf(
            Glyph.HOME to "Главная",
            Glyph.LIST to "Серверы",
            Glyph.CHART to "Статистика",
            Glyph.GEAR to "Настройки"
        )

        val glyphs = ArrayList<GlyphView>()
        val labels = ArrayList<TextView>()
        val items = ArrayList<LinearLayout>()

        definitions.forEachIndexed { index, (glyph, title) ->

            val icon = GlyphView(
                this,
                glyph,
                palette.muted
            )

            val label = text(
                title,
                10.5f,
                palette.muted
            ).apply {
                gravity = Gravity.CENTER
                includeFontPadding = false

                minHeight = dp(18)

                setPadding(
                    dp(1),
                    dp(3),
                    dp(1),
                    0
                )

                maxLines = 1
                isSingleLine = true
            }

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER

                clipChildren = false
                clipToPadding = false

                setPadding(
                    dp(4),
                    dp(4),
                    dp(4),
                    dp(4)
                )

                addView(
                    icon,
                    lp(dp(23), dp(23))
                )

                addView(
                    label,
                    lp(MP, WC)
                )
            }.onTap {
                showTab(index)
            }

            glyphs.add(icon)
            labels.add(label)
            items.add(item)

            nav.addView(
                item,
                LinearLayout.LayoutParams(
                    0,
                    MP,
                    1f
                ).apply {
                    leftMargin = dp(2)
                    rightMargin = dp(2)
                }
            )
        }

        navGlyphs = glyphs
        navLabels = labels
        navItems = items

        return nav
    }

    private fun showTab(index: Int) {
        if (index !in pages.indices) return

        lastTab = index

        pages.forEachIndexed { i, page ->
            page.visibility =
                if (i == index) View.VISIBLE else View.GONE
        }

        navGlyphs.forEachIndexed { i, glyph ->
            glyph.tint(
                if (i == index) activeColor else palette.muted
            )
        }

        navLabels.forEachIndexed { i, label ->
            label.setTextColor(
                if (i == index) activeColor else palette.muted
            )

            label.typeface = Ui.typefaceFor(
                buttonStyle,
                i == index
            )
        }

        navItems.forEachIndexed { i, item ->
            item.background =
                if (i == index) {
                    Ui.themeShape(
                        this,
                        buttonStyle,
                        palette,
                        accent,
                        30f,
                        Ui.mix(
                            palette.surface,
                            accent,
                            0.18f
                        ),
                        border = true,
                        selected = true
                    )
                } else {
                    null
                }
        }

        if (index == 0) {
            if (homeServersDirty) refreshVisibleTab()
            updateConnectionUi()
        } else if (index == 1 && serversDirty) {
            refreshVisibleTab()
        }
    }

    private fun page(
        content: LinearLayout.() -> Unit
    ): ScrollView {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL

            setPadding(
                dp(18),
                dp(14),
                dp(18),
                dp(20)
            )

            content()
        }

        return ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(column)
        }
    }

    // ---------------------------------------------------------
    // Главная
    // ---------------------------------------------------------

    private fun buildHomePage() = page {

        val head = row()

        head.addView(
            logoTile(),
            lp(dp(46), dp(46))
        )

        val titles = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }

        titles.addView(
            text(
                "WS Client",
                22f,
                palette.foreground,
                true
            ).apply {
                setOnClickListener {
                    if (++titleClicks >= 5) {
                        titleClicks = 0

                        Customization.togglePastel(
                            this@MainActivity
                        )

                        recreate()
                    }
                }
            }
        )

        titles.addView(
            text(
                "Your connection. Your rules.",
                12f,
                palette.muted
            )
        )

        head.addView(
            titles,
            lp(0, WC, 1f)
        )

        addView(head)
        space(18)

        // Карточка состояния.
        val connectionCard = card(26, 20)

        connectionCard.addView(
            label("СОСТОЯНИЕ ПОДКЛЮЧЕНИЯ")
        )

        statusText = text(
            "Отключено",
            30f,
            palette.foreground,
            true
        ).apply {
            setPadding(
                0,
                dp(10),
                0,
                dp(4)
            )
        }

        statusDescription = text(
            "Выбери сервер и нажми кнопку подключения",
            13f,
            palette.muted
        )

        connectionCard.addView(statusText)
        connectionCard.addView(statusDescription)

        powerButton = PowerButtonView(this@MainActivity).apply {
            setOnClickListener {
                toggleConnection()
            }
        }

        connectionCard.addView(
            powerButton,
            lp(dp(132), dp(132)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(22)
                bottomMargin = dp(22)
            }
        )

        // Надпись-подсказка под кнопкой питания, а не отдельная кнопка.
        connectButton = text(
            "Подключиться",
            13f,
            palette.muted,
            true
        ).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.02f
            setPadding(0, dp(2), 0, dp(2))
        }

        connectionCard.addView(
            connectButton,
            lp(MP, WC)
        )

        addView(connectionCard)
        space(12)

        // Выбранный сервер.
        val serverCard = card(
            20,
            16,
            horizontal = true
        ).onTap {
            showTab(1)
        }

        val serverText = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
        }

        serverText.addView(
            text(
                "Выбранный сервер",
                12f,
                palette.muted
            )
        )

        homeServerName = text(
            "—",
            18f,
            palette.foreground,
            true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, dp(2))
        }

        homeServerInfo = text(
            "",
            12f,
            palette.muted
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        homeSubscriptionName = text(
            "",
            12.5f,
            activeColor,
            true
        ).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(5), 0, 0)
        }

        serverText.addView(homeServerName)
        serverText.addView(homeServerInfo)
        serverText.addView(homeSubscriptionName)

        serverCard.addView(
            serverText,
            lp(0, WC, 1f)
        )

        serverCard.addView(
            GlyphView(
                this@MainActivity,
                Glyph.CHEVRON,
                palette.muted
            ),
            lp(dp(22), dp(22))
        )

        addView(serverCard)
        space(12)

        // Серверы на главном экране.
        homeServersSection = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
        }

        val homeServersHead = row().apply {
            setPadding(0, 0, 0, dp(8))
        }

        homeServersTitle = label("СЕРВЕРЫ")

        homeServersHead.addView(
            homeServersTitle,
            lp(0, WC, 1f)
        )

        val allServers = text(
            "Все →",
            12f,
            activeColor,
            true
        ).onTap {
            showTab(1)
        }

        homeServersHead.addView(allServers)

        homeSubscriptionActions = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, 0, 0, dp(8))
        }

        homeServersList = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
        }

        homeServersSection.addView(homeServersHead)
        homeServersSection.addView(homeSubscriptionActions)
        homeServersSection.addView(homeServersList)

        addView(homeServersSection)
        space(12)

        // Импорт / Подписки.
        val duo = row()

        duo.addView(
            tileCard(
                Glyph.DOWNLOAD,
                "Импорт",
                "Добавить профиль"
            ) {
                showAddMenu()
            },
            lp(0, WC, 1f).apply {
                rightMargin = dp(6)
            }
        )

        duo.addView(
            tileCard(
                Glyph.LAYERS,
                "Подписки",
                "Управление"
            ) {
                showTab(1)
            },
            lp(0, WC, 1f).apply {
                leftMargin = dp(6)
            }
        )

        addView(duo)
    }

    private fun logoTile() = FrameLayout(this).apply {
        background = rounded(
            Ui.withAlpha(accent, 24),
            14
        )

        val color =
            if (palette.isLight) {
                accent
            } else {
                Ui.mix(accent, Color.WHITE, 0.35f)
            }

        addView(
            text(
                "WS",
                16f,
                color,
                true
            ).apply {
                gravity = Gravity.CENTER
            },
            FrameLayout.LayoutParams(MP, MP)
        )
    }

    private fun tileCard(
        glyph: Glyph,
        title: String,
        sub: String,
        action: () -> Unit
    ): LinearLayout {
        val card = card(20, 16).onTap(action)

        card.addView(
            GlyphView(this, glyph, activeColor),
            lp(dp(24), dp(24))
        )

        card.addView(
            text(
                title,
                17f,
                palette.foreground,
                true
            ).apply {
                setPadding(0, dp(14), 0, dp(2))
            }
        )

        card.addView(
            text(
                sub,
                12f,
                palette.muted
            )
        )

        return card
    }

    // ---------------------------------------------------------
    // Серверы
    // ---------------------------------------------------------

    private fun buildServersPage() = page {

        val head = row()

        head.addView(
            text(
                "Серверы",
                24f,
                palette.foreground,
                true
            ),
            lp(0, WC, 1f)
        )

        val plusGlyphColor = Ui.buttonContentColor(
            buttonStyle,
            palette,
            accent,
            true,
            Color.WHITE
        )

        val plus = FrameLayout(this@MainActivity).apply {
            background = Ui.buttonBackground(
                this@MainActivity,
                buttonStyle,
                palette,
                accent,
                14f,
                true
            )

            addView(
                GlyphView(
                    this@MainActivity,
                    Glyph.PLUS,
                    plusGlyphColor
                ),
                FrameLayout.LayoutParams(
                    dp(22),
                    dp(22),
                    Gravity.CENTER
                )
            )
        }.onTap {
            showAddMenu()
        }

        head.addView(
            plus,
            lp(dp(44), dp(44))
        )

        addView(head)
        space(14)

        serversList = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
        }

        addView(serversList)
    }

    private fun resolveSelectedId(
        profiles: List<ServerProfile>
    ) {
        if (
            selectedId == null ||
            profiles.none { it.id == selectedId }
        ) {
            val saved = prefs().getString(
                "active_profile",
                null
            )

            selectedId =
                profiles.firstOrNull { it.id == saved }?.id
                    ?: profiles.firstOrNull()?.id
        }
    }

    private fun refreshProfiles() {
        if (!::serversList.isInitialized) return

        val profiles = ProfileStore.getAll(this)
        val groups = SubscriptionStore.all(this)
        resolveSelectedId(profiles)

        refreshHomeServer(profiles, groups)

        if (lastTab == 0 && ::homeServersList.isInitialized) {
            refreshHomeServers(profiles, groups)
            homeServersDirty = false
        } else {
            homeServersDirty = true
        }

        if (lastTab == 1) {
            refreshServersList(profiles, groups)
            serversDirty = false
        } else {
            serversDirty = true
        }
    }

    /**
     * Обновление при переключении на вкладку, которая была скрыта.
     * Не помечает вторую вкладку грязной, чтобы не пересобирать списки
     * туда-обратно при каждом переключении.
     */
    private fun refreshVisibleTab() {
        if (!::serversList.isInitialized) return

        val profiles = ProfileStore.getAll(this)
        val groups = SubscriptionStore.all(this)
        resolveSelectedId(profiles)

        refreshHomeServer(profiles, groups)

        if (lastTab == 0 && ::homeServersList.isInitialized) {
            refreshHomeServers(profiles, groups)
            homeServersDirty = false
        } else if (lastTab == 1) {
            refreshServersList(profiles, groups)
            serversDirty = false
        }
    }

    private fun refreshServersList(
        profiles: List<ServerProfile>,
        groups: List<SubscriptionGroup>
    ) {
        if (!::serversList.isInitialized) return

        serverPingViews.clear()
        serversList.removeAllViews()

        if (profiles.isEmpty()) {
            val empty = card(22, 20)

            empty.addView(
                text(
                    "Пока нет серверов",
                    16f,
                    palette.foreground,
                    true
                ).apply {
                    gravity = Gravity.CENTER
                },
                lp(MP, WC)
            )

            empty.addView(
                text(
                    "Нажмите +, чтобы добавить сервер или подписку",
                    12f,
                    palette.muted
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                },
                lp(MP, WC)
            )

            serversList.addView(empty)
            return
        }

        val groupedIds = groups
            .flatMap { it.profileIds }
            .toSet()

        val profilesById = profiles.associateBy { it.id }

        groups
            .sortedByDescending {
                SubscriptionStore.isPinned(this, it.id)
            }
            .forEach { group ->
                // Порядок берём из группы (он равен порядку в подписке),
                // а не из общего хранилища профилей.
                val members = group.profileIds.mapNotNull {
                    profilesById[it]
                }

                if (members.isNotEmpty()) {
                    addServerCard(
                        group,
                        group.title,
                        orderedProfiles(members)
                    )
                }
            }

        val loose = profiles.filterNot {
            it.id in groupedIds
        }

        if (loose.isNotEmpty()) {
            addServerCard(
                null,
                "Отдельные серверы",
                orderedProfiles(loose)
            )
        }
    }

    private fun orderedProfiles(
        source: List<ServerProfile>
    ): List<ServerProfile> =
        when (AppSettings.sortMode(this)) {
            AppSettings.SORT_NAME ->
                source.sortedBy {
                    it.name.lowercase()
                }

            AppSettings.SORT_PING ->
                source.sortedBy { profile ->
                    val ping = pingResults[profile.id]

                    ping?.let {
                        if (it < 0L) Long.MAX_VALUE else it
                    } ?: (Long.MAX_VALUE - 1)
                }

            else -> source
        }

    private fun refreshHomeServers(
        profiles: List<ServerProfile>,
        groups: List<SubscriptionGroup>
    ) {
        if (!::homeServersList.isInitialized) return

        val show = AppSettings.showHomeServers(this)
        homeServersSection.visibility =
            if (show) View.VISIBLE else View.GONE

        homeServersList.removeAllViews()
        homePingViews.clear()

        if (::homeSubscriptionActions.isInitialized) {
            homeSubscriptionActions.removeAllViews()
            homeSubscriptionActions.visibility = View.GONE
        }

        if (!show) return

        val profilesById = profiles.associateBy { it.id }

        val orderedGroups = groups.sortedByDescending {
            SubscriptionStore.isPinned(this, it.id)
        }

        val selectedGroup = selectedId?.let { id ->
            orderedGroups.firstOrNull { it.profileIds.contains(id) }
        }

        val subscriptionMembers =
            selectedGroup?.profileIds
                ?.mapNotNull { profilesById[it] }
                .orEmpty()

        if (selectedGroup != null) {
            homeServersTitle.text =
                "${selectedGroup.title} · СЕРВЕРЫ · ${subscriptionMembers.size}"

            homeSubscriptionActions.visibility = View.VISIBLE

            homeSubscriptionActions.addView(
                groupButton(
                    Glyph.GAUGE,
                    "Пинг"
                ) {
                    pingServers(subscriptionMembers)
                },
                lp(0, dp(64), 1f).apply {
                    rightMargin = dp(4)
                }
            )

            val busy = selectedGroup.id in refreshingSubscriptionIds

            homeSubscriptionActions.addView(
                groupButton(
                    Glyph.REFRESH,
                    if (busy) "Обновляю…" else "Обновить"
                ) {
                    refreshSubscription(selectedGroup)
                },
                lp(0, dp(64), 1f).apply {
                    leftMargin = dp(4)
                }
            )
        } else {
            homeServersTitle.text = "СЕРВЕРЫ · ${profiles.size}"
        }

        val source =
            if (selectedGroup != null) {
                subscriptionMembers
            } else {
                profiles
            }

        if (source.isEmpty()) {
            val empty = card(20, 16)

            empty.addView(
                text(
                    if (selectedGroup != null) {
                        "В подписке пока нет серверов"
                    } else {
                        "Нет серверов"
                    },
                    14f,
                    palette.foreground,
                    true
                ).apply {
                    gravity = Gravity.CENTER
                },
                lp(MP, WC)
            )

            empty.addView(
                text(
                    if (selectedGroup != null) {
                        "Нажми «Обновить», чтобы загрузить серверы подписки"
                    } else {
                        "Нажми «+» на вкладке «Серверы» или «Импорт»"
                    },
                    11f,
                    palette.muted
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(5), 0, 0)
                },
                lp(MP, WC)
            )

            homeServersList.addView(empty)
            return
        }

        val sorted = orderedProfiles(source)

        val shown =
            if (selectedGroup != null) {
                // У выбранной подписки показываем все серверы,
                // без ограничения «серверов на главной».
                sorted
            } else {
                val limit = AppSettings.homeServerLimit(this)

                if (limit <= 0 || sorted.size <= limit) {
                    sorted
                } else {
                    sorted.take(limit)
                }
            }

        val card = card(22, 8)

        shown.forEachIndexed { index, profile ->
            addHomeServerRow(
                profile,
                card,
                showPingAlways = selectedGroup != null
            )

            if (index != shown.lastIndex) {
                card.addView(
                    View(this).apply {
                        setBackgroundColor(
                            Ui.withAlpha(palette.foreground, 9)
                        )
                    },
                    lp(MP, 1)
                )
            }
        }

        if (shown.size < sorted.size) {
            card.addView(
                View(this).apply {
                    setBackgroundColor(
                        Ui.withAlpha(palette.foreground, 9)
                    )
                },
                lp(MP, 1)
            )

            card.addView(
                text(
                    "Ещё ${sorted.size - shown.size} серверов →",
                    12f,
                    activeColor,
                    true
                ).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(10))
                }.onTap {
                    showTab(1)
                },
                lp(MP, WC)
            )
        }

        homeServersList.addView(card)
    }

    private fun addHomeServerRow(
        profile: ServerProfile,
        parent: LinearLayout,
        showPingAlways: Boolean = false
    ) {
        val selected = profile.id == selectedId

        val row = row().apply {
            setPadding(
                dp(8),
                dp(10),
                dp(8),
                dp(10)
            )
        }.onTap {
            selectProfile(profile.id)
        }

        row.setOnLongClickListener {
            showProfileMenu(profile)
            true
        }

        row.addView(
            GlyphView(
                this,
                Glyph.SERVER,
                if (selected) activeColor else palette.muted
            ),
            lp(dp(20), dp(20))
        )

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }

        column.addView(
            text(
                profile.name,
                14.5f,
                palette.foreground,
                selected
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )

        val subtitle =
            if (AppSettings.compactServerList(this)) {
                ""
            } else {
                "${profile.protocol} · ${profile.address}:${profile.port}"
            }

        if (subtitle.isNotEmpty()) {
            column.addView(
                text(
                    subtitle,
                    11f,
                    palette.muted
                ).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
            )
        }

        row.addView(
            column,
            lp(0, WC, 1f)
        )

        if (selected) {
            row.addView(
                badge("Выбран", activeColor)
            )
        }

        val showPing =
            showPingAlways || AppSettings.showPingInList(this)
        val fallback = if (showPingAlways) "—" else ""
        val display = pingDisplay(profile.id, fallback)

        if (showPing && display != null) {
            val (label, color) = display
            val pingView = text(
                label,
                11f,
                color,
                true
            ).apply {
                setPadding(dp(6), 0, 0, 0)
            }

            row.addView(pingView)
            homePingViews.getOrPut(profile.id) {
                ArrayList(1)
            }.add(PingBinding(pingView, fallback))
        }

        parent.addView(
            row,
            lp(MP, WC)
        )
    }

    private fun refreshHomeServer(
        profiles: List<ServerProfile>,
        groups: List<SubscriptionGroup>
    ) {
        if (!::homeServerName.isInitialized) return

        val server = profiles.firstOrNull {
            it.id == selectedId
        }

        homeServerName.text =
            server?.name ?: "Сервер не выбран"

        homeServerInfo.text =
            if (server != null) {
                "${server.protocol} · ${server.address}:${server.port}"
            } else {
                "Добавьте сервер или подписку"
            }

        val selectedGroup = server?.let { selected ->
            groups
                .sortedByDescending {
                    SubscriptionStore.isPinned(this, it.id)
                }
                .firstOrNull {
                    selected.id in it.profileIds
                }
        }

        homeSubscriptionName.text = when {
            selectedGroup != null -> "Подписка: ${selectedGroup.title}"
            server != null -> "Отдельный сервер"
            else -> ""
        }

        homeSubscriptionName.visibility =
            if (homeSubscriptionName.text.isNullOrEmpty()) {
                View.GONE
            } else {
                View.VISIBLE
            }
    }

    private fun addServerCard(
        group: SubscriptionGroup?,
        title: String,
        members: List<ServerProfile>
    ) {
        val preferences = prefs()

        val collapseKey =
            "subscription_collapsed_${group?.id}"

        val collapsed =
            group != null &&
                preferences.getBoolean(collapseKey, false)

        val pinned =
            group != null &&
                SubscriptionStore.isPinned(this, group.id)

        val card = card(22, 16)

        val head = row().onTap {
            if (group != null) {
                preferences.edit()
                    .putBoolean(collapseKey, !collapsed)
                    .apply()

                refreshProfiles()
            }
        }

        head.addView(
            GlyphView(
                this,
                Glyph.GLOBE,
                activeColor
            ),
            lp(dp(24), dp(24))
        )

        head.addView(
            text(
                title,
                17f,
                palette.foreground,
                true
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(10), 0, dp(8), 0)
            },
            lp(0, WC, 1f)
        )

        head.addView(
            text(
                "${members.size} серверов" +
                    if (pinned) " · ★" else "",
                12f,
                palette.muted
            )
        )

        card.addView(head)

        if (group != null) {
            card.space(14)

            val actions = row()

            actions.addView(
                groupButton(
                    Glyph.GAUGE,
                    "Пинг"
                ) {
                    pingServers(members)
                },
                lp(0, dp(68), 1f).apply {
                    rightMargin = dp(3)
                }
            )

            actions.addView(
                groupButton(
                    Glyph.REFRESH,
                    "Обновить"
                ) {
                    refreshSubscription(group)
                },
                lp(0, dp(68), 1f).apply {
                    leftMargin = dp(3)
                    rightMargin = dp(3)
                }
            )

            actions.addView(
                groupButton(
                    Glyph.COPY,
                    "Копировать"
                ) {
                    copyProfiles(
                        members,
                        "Конфигурации подписки"
                    )
                },
                lp(0, dp(68), 1f).apply {
                    leftMargin = dp(3)
                    rightMargin = dp(3)
                }
            )

            actions.addView(
                groupButton(
                    Glyph.MORE,
                    "Настройки"
                ) {
                    showGroupMenu(group)
                },
                lp(0, dp(68), 1f).apply {
                    leftMargin = dp(3)
                }
            )

            card.addView(actions)
        } else {
            // Для отдельных серверов: массовый пинг,
            // копирование всех конфигураций и очистка списка.
            card.space(14)

            val actions = row()

            actions.addView(
                groupButton(
                    Glyph.GAUGE,
                    "Пинг"
                ) {
                    pingServers(members)
                },
                lp(0, dp(68), 1f).apply {
                    rightMargin = dp(3)
                }
            )

            actions.addView(
                groupButton(
                    Glyph.COPY,
                    "Копировать"
                ) {
                    copyProfiles(
                        members,
                        "Отдельные серверы"
                    )
                },
                lp(0, dp(68), 1f).apply {
                    leftMargin = dp(3)
                    rightMargin = dp(3)
                }
            )

            actions.addView(
                groupButton(
                    Glyph.MORE,
                    "Очистить"
                ) {
                    confirmClearLooseServers(members)
                },
                lp(0, dp(68), 1f).apply {
                    leftMargin = dp(3)
                }
            )

            card.addView(actions)
        }

        if (!collapsed) {
            card.space(12)

            card.addView(
                View(this).apply {
                    setBackgroundColor(
                        Ui.withAlpha(palette.foreground, 10)
                    )
                },
                lp(MP, 1)
            )

            members.forEach {
                addServerRow(it, card)
            }
        }

        serversList.addView(
            card,
            lp(MP, WC).apply {
                bottomMargin = dp(12)
            }
        )
    }

    private fun groupButton(
        glyph: Glyph,
        label: String,
        action: () -> Unit
    ): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.buttonBackground(
                this@MainActivity,
                buttonStyle,
                palette,
                accent,
                14f,
                false,
                inner
            )

            val contentColor = Ui.buttonContentColor(
                buttonStyle,
                palette,
                accent,
                false,
                palette.muted
            )

            addView(
                GlyphView(
                    this@MainActivity,
                    glyph,
                    contentColor
                ),
                lp(dp(22), dp(22))
            )

            addView(
                text(
                    label,
                    11f,
                    contentColor
                ).apply {
                    typeface = Ui.buttonTypeface(buttonStyle)
                    gravity = Gravity.CENTER
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(2), dp(5), dp(2), 0)
                },
                lp(MP, WC)
            )
        }.onTap(action)

    // ---------------------------------------------------------
    // Копирование конфигураций
    // ---------------------------------------------------------

    /**
     * Возвращает ссылку для импорта, если она есть.
     * Если rawLink пустой или не является поддерживаемой ссылкой,
     * возвращает сохранённый JSON-outbound.
     */
    private fun profileExport(profile: ServerProfile): String {
        val raw = profile.rawLink.trim()

        val supportedSchemes = listOf(
            "vless://",
            "vmess://",
            "trojan://",
            "ss://",
            "hy2://",
            "hysteria2://"
        )

        val hasLink = supportedSchemes.any {
            raw.startsWith(it, ignoreCase = true)
        }

        return if (hasLink) {
            raw
        } else {
            profile.config.toString()
        }
    }

    /**
     * Копирует все профили в буфер обмена.
     * Каждый профиль располагается на отдельной строке.
     */
    private fun copyProfiles(
        profiles: List<ServerProfile>,
        label: String
    ) {
        val configs = profiles
            .distinctBy { it.id }
            .map { profileExport(it) }
            .filter { it.isNotBlank() }

        if (configs.isEmpty()) {
            AppToast.show(
                this,
                "Нет конфигураций для копирования"
            )
            return
        }

        AppClipboard.copy(
            this,
            label,
            configs.joinToString("\n")
        )

        AppToast.show(
            this,
            "Скопировано конфигураций: ${configs.size}"
        )
    }

    /**
     * Копирует ссылку сервера или JSON, если ссылки нет.
     */
    private fun copyProfileLink(profile: ServerProfile) {
        val value = profileExport(profile)

        AppClipboard.copy(
            this,
            profile.name,
            value
        )

        AppToast.show(
            this,
            if (value.startsWith("{")) {
                "JSON-конфигурация скопирована"
            } else {
                "Ссылка сервера скопирована"
            }
        )
    }

    /**
     * Копирует сохранённый JSON-outbound с отступами.
     */
    private fun copyProfileJson(profile: ServerProfile) {
        AppClipboard.copy(
            this,
            "${profile.name} JSON",
            profile.config.toString(2)
        )

        AppToast.show(
            this,
            "JSON-конфигурация скопирована"
        )
    }

    /**
     * Меню долгого нажатия на сервер.
     */
    private fun showProfileMenu(profile: ServerProfile) {
        val items = listOf(
            AppDialog.Item(
                if (
                    profile.rawLink.trim().let { raw ->
                        listOf(
                            "vless://",
                            "vmess://",
                            "trojan://",
                            "ss://",
                            "hy2://",
                            "hysteria2://"
                        ).any {
                            raw.startsWith(it, true)
                        }
                    }
                ) {
                    "Скопировать ссылку"
                } else {
                    "Скопировать конфигурацию"
                },
                Glyph.COPY
            ),
            AppDialog.Item(
                "Скопировать JSON",
                Glyph.CODE
            ),
            AppDialog.Item(
                "Удалить сервер",
                Glyph.TRASH,
                true
            )
        )

        AppDialog.Builder(this)
            .setTitle(profile.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> copyProfileLink(profile)
                    1 -> copyProfileJson(profile)
                    2 -> confirmDeleteProfile(profile)
                }
            }
            .show()
    }

    // ---------------------------------------------------------
    // Массовые действия и отдельные серверы
    // ---------------------------------------------------------

    private fun confirmClearLooseServers(
        members: List<ServerProfile>
    ) {
        AppDialog.Builder(this)
            .setTitle("Очистить отдельные серверы?")
            .setMessage(
                "Будут удалены все серверы из этого списка " +
                    "(${members.size}). Серверы внутри подписок " +
                    "не затрагиваются."
            )
            .setPositiveButton("Удалить") { _, _ ->
                val ids = members.map { it.id }.toSet()

                ProfileStore.removeAll(this, ids)

                ids.forEach {
                    pingResults.remove(it)
                    pingingIds.remove(it)
                }

                if (selectedId?.let { it in ids } == true) {
                    selectedId = null

                    prefs().edit()
                        .remove("active_profile")
                        .apply()
                }

                refreshProfiles()
            }
            .setNegativeButton("Отмена", null)
            .danger()
            .show()
    }

    private fun addServerRow(
        profile: ServerProfile,
        parent: LinearLayout
    ) {
        val selected = profile.id == selectedId
        val compact = AppSettings.compactServerList(this)
        val padV = if (compact) dp(7) else dp(11)

        val row = row()
            .apply {
                setPadding(
                    dp(2),
                    padV,
                    dp(2),
                    padV
                )
            }
            .onTap {
                selectProfile(profile.id)
            }

        // Долгое нажатие теперь открывает меню действий,
        // а не удаляет сервер сразу.
        row.setOnLongClickListener {
            showProfileMenu(profile)
            true
        }

        row.addView(
            GlyphView(
                this,
                Glyph.SERVER,
                if (selected) activeColor else palette.foreground
            ),
            lp(dp(22), dp(22))
        )

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        column.addView(
            text(
                profile.name,
                15f,
                palette.foreground,
                selected
            ).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        )

        if (!compact) {
            column.addView(
                text(
                    "${profile.protocol} · ${profile.address}:${profile.port}",
                    11f,
                    palette.muted
                ).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }
            )
        }

        row.addView(
            column,
            lp(0, WC, 1f).apply {
                leftMargin = dp(12)
                rightMargin = dp(8)
            }
        )

        // Статус выбранного сервера не скрывает результат пинга.
        if (selected) {
            row.addView(
                badge("Выбран", activeColor)
            )
        }

        if (AppSettings.showPingInList(this)) {
            val display = pingDisplay(profile.id, "")

            if (display != null) {
                val (pingLabel, pingColor) = display
                val pingView = text(
                    pingLabel,
                    12f,
                    pingColor,
                    true
                ).apply {
                    setPadding(
                        dp(6),
                        0,
                        dp(4),
                        0
                    )
                }

                row.addView(pingView)
                serverPingViews.getOrPut(profile.id) {
                    ArrayList(1)
                }.add(PingBinding(pingView, ""))
            }
        }

        // Отдельная кнопка проверки конкретного сервера.
        val smallContent = Ui.buttonContentColor(
            buttonStyle,
            palette,
            accent,
            false,
            palette.muted
        )

        val pingButton = FrameLayout(this).apply {
            contentDescription =
                "Проверить пинг сервера ${profile.name}"
            background = Ui.buttonBackground(
                this@MainActivity,
                buttonStyle,
                palette,
                accent,
                9f,
                false,
                inner,
                accent
            )

            addView(
                GlyphView(
                    this@MainActivity,
                    Glyph.GAUGE,
                    if (profile.id in pingingIds) activeColor else smallContent
                ),
                FrameLayout.LayoutParams(
                    dp(19),
                    dp(19),
                    Gravity.CENTER
                )
            )
        }.onTap {
            pingServers(listOf(profile))
        }

        row.addView(
            pingButton,
            lp(dp(34), dp(34)).apply {
                leftMargin = dp(3)
            }
        )

        // Копирование одного сервера без открытия меню.
        val copyButton = FrameLayout(this).apply {
            contentDescription =
                "Копировать конфигурацию сервера ${profile.name}"
            background = Ui.buttonBackground(
                this@MainActivity,
                buttonStyle,
                palette,
                accent,
                9f,
                false,
                inner,
                accent
            )

            addView(
                GlyphView(
                    this@MainActivity,
                    Glyph.COPY,
                    smallContent
                ),
                FrameLayout.LayoutParams(
                    dp(18),
                    dp(18),
                    Gravity.CENTER
                )
            )
        }.onTap {
            copyProfileLink(profile)
        }

        row.addView(
            copyButton,
            lp(dp(34), dp(34)).apply {
                leftMargin = dp(3)
            }
        )

        parent.addView(
            row,
            lp(MP, WC)
        )
    }

    private fun badge(
        label: String,
        color: Int
    ) =
        text(
            label,
            12f,
            color,
            true
        ).apply {
            setPadding(
                dp(11),
                dp(5),
                dp(11),
                dp(5)
            )

            background = rounded(
                Ui.withAlpha(color, 16),
                20
            )
        }

    private fun pingDisplay(
        profileId: String,
        fallback: String
    ): Pair<String, Int>? {
        val isPinging = profileId in pingingIds
        val ping = pingResults[profileId]

        val label = when {
            isPinging -> "…"
            ping != null -> if (ping < 0L) "ошибка" else "$ping мс"
            else -> fallback
        }

        if (label.isEmpty()) return null

        val color = if (isPinging) {
            palette.muted
        } else {
            ping?.let { value ->
                when {
                    value < 0L -> RED
                    value < 250L -> GREEN
                    value < 600L -> AMBER
                    else -> RED
                }
            } ?: palette.muted
        }

        return label to color
    }

    /** Обновляет только подписи пинга у уже построенных строк. */
    private fun refreshPingLabels() {
        updatePingBindings(homePingViews)
        updatePingBindings(serverPingViews)
    }

    private fun updatePingBindings(
        source: Map<String, List<PingBinding>>
    ) {
        source.forEach { (profileId, bindings) ->
            bindings.forEach { binding ->
                val display = pingDisplay(
                    profileId,
                    binding.fallback
                )

                if (display == null) {
                    binding.view.visibility = View.GONE
                } else {
                    binding.view.visibility = View.VISIBLE
                    binding.view.text = display.first
                    binding.view.setTextColor(display.second)
                }
            }
        }
    }

    private fun pingServers(
        members: List<ServerProfile>
    ) {
        // Не запускаем повторные проверки одного сервера.
        val targets = members
            .distinctBy { it.id }
            .filter { profile ->
                pingingIds.add(profile.id)
            }

        if (targets.isEmpty()) {
            showMessage(
                "Проверка этих серверов уже выполняется"
            )
            return
        }

        refreshProfiles()

        showMessage(
            "Проверяю ${targets.size} серверов…"
        )

        // Ограничиваем число одновременных проверок, чтобы не
        // перегружать слабый телефон и не создавать лишние потоки.
        val parallelism = PING_PARALLELISM

        Thread {
            val successful =
                java.util.concurrent.atomic.AtomicInteger(0)

            val failed =
                java.util.concurrent.atomic.AtomicInteger(0)

            // Во время проверки обновляем только текстовые метки пинга
            // (не чаще раза в 250 мс), а полный список пересобираем
            // один раз в конце.
            val refreshQueued =
                java.util.concurrent.atomic.AtomicBoolean(false)

            val pool = java.util.concurrent.Executors
                .newFixedThreadPool(
                    minOf(parallelism, targets.size)
                )

            try {
                val tasks = targets.map { profile ->
                    pool.submit(
                        Runnable {
                            val result = runCatching {
                                ServerLatency.check(profile)
                            }.getOrDefault(-1L)

                            pingResults[profile.id] = result
                            pingingIds.remove(profile.id)

                            if (result >= 0L) {
                                successful.incrementAndGet()
                            } else {
                                failed.incrementAndGet()
                            }

                            if (refreshQueued.compareAndSet(false, true)) {
                                trafficHandler.postDelayed({
                                    refreshQueued.set(false)

                                    if (!isFinishing && !isDestroyed) {
                                        refreshPingLabels()
                                    }
                                }, 250L)
                            }
                        }
                    )
                }

                tasks.forEach {
                    runCatching { it.get() }
                }
            } finally {
                pool.shutdown()

                // Страховка: ни один сервер не должен навсегда
                // остаться в состоянии «проверяется».
                targets.forEach { pingingIds.remove(it.id) }
            }

            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    showMessage(
                        "Проверка завершена: " +
                            "${successful.get()} успешно, " +
                            "${failed.get()} с ошибкой"
                    )

                    refreshProfiles()
                }
            }
        }.start()
    }

    // ---------------------------------------------------------
    // Статистика
    // ---------------------------------------------------------

    private fun buildStatsPage() = page {

        addView(
            text(
                "Статистика",
                24f,
                palette.foreground,
                true
            )
        )

        space(14)

        val duo = row()

        duo.addView(
            metricCard(
                "↑ ОТПРАВЛЕНО",
                GREEN
            ) { value, speed ->
                statUp = value
                statUpSpeed = speed
            },
            lp(0, WC, 1f).apply {
                rightMargin = dp(6)
            }
        )

        duo.addView(
            metricCard(
                "↓ ПОЛУЧЕНО",
                activeColor
            ) { value, speed ->
                statDown = value
                statDownSpeed = speed
            },
            lp(0, WC, 1f).apply {
                leftMargin = dp(6)
            }
        )

        addView(duo)
        space(12)

        val timeCard = card(20, 16)

        timeCard.addView(
            label("ВРЕМЯ СЕАНСА")
        )

        statTime = text(
            "—",
            24f,
            palette.foreground,
            true
        ).apply {
            setPadding(0, dp(8), 0, 0)
        }

        timeCard.addView(statTime)

        addView(timeCard)
    }

    private fun metricCard(
        title: String,
        color: Int,
        bind: (TextView, TextView) -> Unit
    ): LinearLayout {
        val card = card(20, 16)

        card.addView(label(title))

        val value = text(
            "0.00 B",
            20f,
            palette.foreground,
            true
        ).apply {
            setPadding(0, dp(10), 0, dp(3))
        }

        val speed = text(
            "0.00 B/s",
            12f,
            color
        )

        card.addView(value)
        card.addView(speed)

        bind(value, speed)

        return card
    }

    // ---------------------------------------------------------
    // Настройки
    // ---------------------------------------------------------

    private fun buildSettingsPage(): ScrollView {
        settingsRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(18),
                dp(14),
                dp(18),
                dp(20)
            )
        }

        fillSettingsPage()

        return ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(settingsRoot)
        }
    }

    private fun rebuildSettingsPage() {
        if (!::settingsRoot.isInitialized) return
        fillSettingsPage()
    }

    private fun fillSettingsPage() {
        val root = settingsRoot

        root.removeAllViews()

        root.addView(
            text(
                "Настройки",
                24f,
                palette.foreground,
                true
            )
        )

        // ───────────── Оформление ─────────────

        root.addView(settingsSection("ОФОРМЛЕНИЕ"))

        val appearanceSub =
            "${palette.title} · " +
                (if (palette.isLight) "светлая" else "тёмная") +
                " · " +
                Customization.accentName(
                    this,
                    accent
                ) +
                " · " +
                Customization.buttonStyle(this).title

        root.addView(
            settingRow(
                Glyph.GEAR,
                "Кастомизация",
                appearanceSub
            ) {
                startActivity(
                    Intent(
                        this@MainActivity,
                        AppearanceActivity::class.java
                    )
                )
            }
        )

        // ───────────── Подключение ─────────────

        root.addView(settingsSection("ПОДКЛЮЧЕНИЕ"))

        addSwitchSetting(
            root,
            Glyph.POWER,
            "Автоподключение",
            "Подключаться при запуске",
            AutoConnect.enabled(this)
        ) { value ->
            AutoConnect.setEnabled(this, value)
        }

        root.space(10)

        addSwitchSetting(
            root,
            Glyph.POWER,
            "Подключаться после перезагрузки",
            "Автозапуск VPN при включении телефона",
            AppSettings.bootConnect(this)
        ) { value ->
            AppSettings.setBootConnect(this, value)
        }

        root.space(10)

        val dns = AppSettings.dnsServer(this)
        val dnsOptions = AppSettings.DNS_PRESETS + "Свой адрес…"
        val dnsIndex = AppSettings.DNS_PRESETS.indexOf(dns)
            .let { if (it >= 0) it else AppSettings.DNS_PRESETS.size }

        root.addView(
            settingRow(
                Glyph.GLOBE,
                "DNS-сервер",
                if (dnsIndex == AppSettings.DNS_PRESETS.size) {
                    "$dns (свой)"
                } else {
                    dns
                }
            ) {
                pickOption(
                    "DNS-сервер",
                    dnsOptions,
                    dnsIndex
                ) { which ->
                    if (which < AppSettings.DNS_PRESETS.size) {
                        AppSettings.setDnsServer(
                            this,
                            AppSettings.DNS_PRESETS[which]
                        )
                    } else {
                        showCustomDnsDialog()
                        return@pickOption
                    }
                }
            }
        )

        root.space(10)

        val mtu = AppSettings.mtu(this)
        root.addView(
            settingRow(
                Glyph.CHART,
                "MTU туннеля",
                "$mtu байт"
            ) {
                val options = AppSettings.MTU_PRESETS.map { it.toString() }
                val selected = AppSettings.MTU_PRESETS
                    .indexOf(mtu)
                    .coerceAtLeast(0)

                pickOption(
                    "MTU туннеля",
                    options,
                    selected
                ) { which ->
                    AppSettings.setMtu(
                        this,
                        AppSettings.MTU_PRESETS[which]
                    )
                }
            }
        )

        root.space(10)

        addSwitchSetting(
            root,
            Glyph.GLOBE,
            "Обход локальных сетей",
            "Локальные IP идут напрямую, мимо прокси",
            AppSettings.bypassLan(this)
        ) { value ->
            AppSettings.setBypassLan(this, value)
        }

        root.space(10)

        val strategy = AppSettings.domainStrategy(this)
        val strategyValues = listOf(
            AppSettings.STRATEGY_AUTO,
            AppSettings.STRATEGY_AS_IS,
            AppSettings.STRATEGY_IP_IF_NON_MATCH,
            AppSettings.STRATEGY_IP_ON_DEMAND
        )
        val strategyLabels = listOf(
            "Авто (как в профиле)",
            "AsIs — без DNS-резолва",
            "IPIfNonMatch — резолв при несовпадении",
            "IPOnDemand — резолвить по требованию"
        )
        val strategyShort = when (strategy) {
            AppSettings.STRATEGY_AS_IS -> "AsIs"
            AppSettings.STRATEGY_IP_IF_NON_MATCH -> "IPIfNonMatch"
            AppSettings.STRATEGY_IP_ON_DEMAND -> "IPOnDemand"
            else -> "Авто"
        }

        root.addView(
            settingRow(
                Glyph.LIST,
                "Стратегия доменов",
                strategyShort
            ) {
                pickOption(
                    "Стратегия доменов Xray",
                    strategyLabels,
                    strategyValues.indexOf(strategy).coerceAtLeast(0)
                ) { which ->
                    AppSettings.setDomainStrategy(
                        this,
                        strategyValues[which]
                    )
                }
            }
        )

        root.space(10)

        addSwitchSetting(
            root,
            Glyph.LAYERS,
            "Mux (мультиплексирование)",
            "Несколько соединений через один поток",
            AppSettings.muxEnabled(this)
        ) { value ->
            AppSettings.setMuxEnabled(this, value)
        }

        root.space(10)

        val muxConcurrency = AppSettings.muxConcurrency(this)
        root.addView(
            settingRow(
                Glyph.LAYERS,
                "Потоков Mux",
                "$muxConcurrency одновременно"
            ) {
                val presets = AppSettings.MUX_CONCURRENCY_PRESETS
                pickOption(
                    "Потоки Mux",
                    presets.map { it.toString() },
                    presets.indexOf(muxConcurrency).coerceAtLeast(0)
                ) { which ->
                    AppSettings.setMuxConcurrency(
                        this,
                        presets[which]
                    )
                }
            }
        )

        // ───────────── Серверы и списки ─────────────

        root.addView(settingsSection("СЕРВЕРЫ И СПИСКИ"))

        addSwitchSetting(
            root,
            Glyph.SERVER,
            "Серверы на главном экране",
            "Показывать быстрый список серверов",
            AppSettings.showHomeServers(this)
        ) { value ->
            AppSettings.setShowHomeServers(this, value)
            refreshProfiles()
        }

        root.space(10)

        val homeLimit = AppSettings.homeServerLimit(this)
        root.addView(
            settingRow(
                Glyph.LIST,
                "Сколько серверов на главной",
                if (homeLimit == 0) {
                    "Все серверы"
                } else {
                    "$homeLimit серверов"
                }
            ) {
                val presets = AppSettings.HOME_LIMIT_PRESETS
                pickOption(
                    "Серверов на главной",
                    presets.map {
                        if (it == 0) "Все" else it.toString()
                    },
                    presets.indexOf(homeLimit).coerceAtLeast(0)
                ) { which ->
                    AppSettings.setHomeServerLimit(
                        this,
                        presets[which]
                    )
                    refreshProfiles()
                }
            }
        )

        root.space(10)

        addSwitchSetting(
            root,
            Glyph.GAUGE,
            "Показывать задержку",
            "Результаты пинга в списках серверов",
            AppSettings.showPingInList(this)
        ) { value ->
            AppSettings.setShowPingInList(this, value)
            refreshProfiles()
        }

        root.space(10)

        addSwitchSetting(
            root,
            Glyph.LIST,
            "Компактный список",
            "Меньше отступов, без адреса под именем",
            AppSettings.compactServerList(this)
        ) { value ->
            AppSettings.setCompactServerList(this, value)
            refreshProfiles()
        }

        root.space(10)

        val sortMode = AppSettings.sortMode(this)
        val sortLabels = listOf(
            "По умолчанию (как в подписке)",
            "По имени",
            "По пингу"
        )
        val sortValues = listOf(
            AppSettings.SORT_DEFAULT,
            AppSettings.SORT_NAME,
            AppSettings.SORT_PING
        )
        val sortShort = when (sortMode) {
            AppSettings.SORT_NAME -> "По имени"
            AppSettings.SORT_PING -> "По пингу"
            else -> "По умолчанию"
        }

        root.addView(
            settingRow(
                Glyph.REFRESH,
                "Сортировка серверов",
                sortShort
            ) {
                pickOption(
                    "Сортировка серверов",
                    sortLabels,
                    sortValues.indexOf(sortMode).coerceAtLeast(0)
                ) { which ->
                    AppSettings.setSortMode(
                        this,
                        sortValues[which]
                    )
                    refreshProfiles()
                }
            }
        )

        // ───────────── Интерфейс ─────────────

        root.addView(settingsSection("ИНТЕРФЕЙС"))

        addSwitchSetting(
            root,
            Glyph.GEAR,
            "Вибрация при нажатии",
            "Короткий отклик при касании",
            AppSettings.hapticFeedback(this)
        ) { value ->
            AppSettings.setHapticFeedback(this, value)
        }

        root.space(10)

        addSwitchSetting(
            root,
            Glyph.POWER,
            "Анимации интерфейса",
            "Вращение кнопки подключения и переходы",
            AppSettings.animationsEnabled(this)
        ) { value ->
            AppSettings.setAnimationsEnabled(this, value)
            updateConnectionUi()
        }

        // ───────────── Сеть и эмуляция ─────────────

        root.addView(settingsSection("СЕТЬ И ЭМУЛЯЦИЯ"))

        root.addView(
            settingRow(
                Glyph.LAYERS,
                "Раздельное туннелирование",
                "Выбор приложений для VPN"
            ) {
                startActivity(
                    Intent(
                        this,
                        SplitTunnelingActivity::class.java
                    )
                )
            }
        )

        root.space(10)

        root.addView(
            settingRow(
                Glyph.GLOBE,
                "Эмуляция клиента",
                "User-Agent, HWID, заголовки подписки"
            ) {
                startActivity(
                    Intent(
                        this,
                        NetworkToolsActivity::class.java
                    )
                )
            }
        )

        root.space(10)

        root.addView(
            settingRow(
                Glyph.TRASH,
                "Сбросить настройки",
                "Оформление и параметры по умолчанию; серверы не удаляются"
            ) {
                confirmResetSettings()
            }
        )

        root.space(22)

        val version = runCatching {
            packageManager
                .getPackageInfo(packageName, 0)
                .versionName
        }.getOrNull()

        root.addView(
            text(
                "WS Client · Xray core" +
                    if (version != null) " · v$version" else "",
                11f,
                palette.muted
            ).apply {
                gravity = Gravity.CENTER
            },
            lp(MP, WC)
        )
    }

    private fun settingsSection(title: String) =
        text(
            title,
            11f,
            palette.muted,
            true
        ).apply {
            letterSpacing = 0.08f
            setPadding(0, dp(16), 0, dp(8))
        }

    private fun addSwitchSetting(
        root: LinearLayout,
        glyph: Glyph,
        title: String,
        sub: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit
    ) {
        val switch = AppSwitch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, value ->
                onChange(value)
            }
        }

        root.addView(
            settingRow(
                glyph,
                title,
                sub,
                switch
            ) {
                switch.toggle()
            }
        )
    }

    private fun pickOption(
        title: String,
        options: List<String>,
        selectedIndex: Int,
        onPick: (Int) -> Unit
    ) {
        AppDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(
                options.toTypedArray(),
                selectedIndex.coerceIn(-1, options.lastIndex)
            ) { dialog, which ->
                onPick(which)
                dialog.dismiss()
                rebuildSettingsPage()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showCustomDnsDialog() {
        val input = AppInput.create(
            this,
            "Например: 1.1.1.1 или 2606:4700:4700::1111",
            AppSettings.dnsServer(this)
        )

        AppDialog.Builder(this)
            .setTitle("Свой DNS-сервер")
            .setMessage("IP-адрес DNS, который будет выдан TUN-интерфейсу.")
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ ->
                val value = input.text.toString().trim()

                if (!AppSettings.isValidIp(value)) {
                    AppToast.show(
                        this,
                        "Укажи корректный IP-адрес DNS, например 1.1.1.1",
                        true
                    )
                    return@setPositiveButton
                }

                AppSettings.setDnsServer(this, value)
                rebuildSettingsPage()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmResetSettings() {
        AppDialog.Builder(this)
            .setTitle("Сбросить настройки?")
            .setMessage(
                "Оформление, параметры подключения и переключатели " +
                    "вернутся к значениям по умолчанию. Серверы, " +
                    "подписки и эмуляция клиента не удаляются."
            )
            .setPositiveButton("Сбросить") { _, _ ->
                AppSettings.resetAll(this)
                AutoConnect.setEnabled(this, false)
                Customization.resetAppearance(this)
                AppToast.later("Настройки сброшены")
                recreate()
            }
            .setNegativeButton("Отмена", null)
            .danger()
            .show()
    }

    private fun settingRow(
        glyph: Glyph,
        title: String,
        sub: String,
        trailing: View? = null,
        action: () -> Unit
    ): LinearLayout {
        val row = card(
            18,
            14,
            horizontal = true
        ).onTap(action)

        val tile = FrameLayout(this).apply {
            background = rounded(
                Ui.withAlpha(accent, 18),
                12
            )

            addView(
                GlyphView(
                    this@MainActivity,
                    glyph,
                    activeColor
                ),
                FrameLayout.LayoutParams(
                    dp(22),
                    dp(22),
                    Gravity.CENTER
                )
            )
        }

        row.addView(
            tile,
            lp(dp(42), dp(42))
        )

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(8), 0)

            addView(
                text(
                    title,
                    15f,
                    palette.foreground,
                    true
                )
            )

            addView(
                text(
                    sub,
                    12f,
                    palette.muted
                )
            )
        }

        row.addView(
            column,
            lp(0, WC, 1f)
        )

        if (trailing != null) {
            row.addView(
                trailing,
                lp(WC, WC)
            )
        } else {
            row.addView(
                GlyphView(
                    this,
                    Glyph.CHEVRON,
                    palette.muted
                ),
                lp(dp(20), dp(20))
            )
        }

        return row
    }

    // ---------------------------------------------------------
    // Добавление серверов
    // ---------------------------------------------------------

    private fun showAddMenu() {
        val options = arrayOf(
            "Вставить из буфера обмена",
            "Добавить вручную",
            "Добавить подписку"
        )

        AppDialog.Builder(this)
            .setTitle("Добавить")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> pasteFromClipboard()
                    1 -> importProfile()
                    2 -> showSubscriptionDialog()
                }
            }
            .show()
    }

    private fun pasteFromClipboard() {
        val clipboard =
            getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        val value = clipboard.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(this)
            ?.toString()
            ?.trim()

        if (value.isNullOrBlank()) {
            showMessage("Буфер обмена пуст")
            return
        }

        importProfileValue(value)
    }

    private fun importProfile() {
        val input = AppInput.create(
            context = this,
            hint = "vless://, vmess://, trojan://, ss://, hy2://",
            multiline = true
        )

        AppDialog.Builder(this)
            .setTitle("Добавить сервер")
            .setMessage(
                "Вставьте ссылку, несколько ссылок " +
                    "или ссылку на подписку"
            )
            .setView(input)
            .setPositiveButton("Добавить") { _, _ ->
                importProfileValue(
                    input.text.toString().trim()
                )
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun importProfileValue(value: String) {
        val text = value.trim()

        // Вставили адрес подписки — загружаем как подписку.
        if (
            !text.contains('\n') &&
            (
                text.startsWith("https://", true) ||
                    text.startsWith("http://", true)
                )
        ) {
            updateSubscription(text)
            return
        }

        try {
            val parsed = if (
                text.startsWith("{") ||
                text.startsWith("[")
            ) {
                LinkImportResult(
                    XrayJsonSubscriptionParser.parse(text),
                    emptyList()
                )
            } else {
                LinkListParser.parse(text)
            }

            if (parsed.profiles.isEmpty()) {
                error(
                    parsed.errors.firstOrNull()
                        ?: "Не найдено поддерживаемых серверов"
                )
            }

            ProfileStore.addAll(this, parsed.profiles)

            val storedByConnection = ProfileStore.getAll(this).associateBy {
                ProfileStore.storedConnectionKey(it)
            }
            val first = storedByConnection[
                ProfileStore.connectionKey(parsed.profiles.first())
            ]

            if (first != null) {
                selectedId = first.id

                prefs().edit()
                    .putString("active_profile", first.id)
                    .apply()
            }

            refreshProfiles()

            showMessage(
                if (parsed.profiles.size == 1) {
                    "Сервер добавлен"
                } else {
                    "Добавлено серверов: ${parsed.profiles.size}" +
                        if (parsed.errors.isNotEmpty()) {
                            ", пропущено: ${parsed.errors.size}"
                        } else {
                            ""
                        }
                }
            )
        } catch (e: Exception) {
            showMessage(
                "Ошибка импорта: ${e.message}"
            )
        }
    }

    // ---------------------------------------------------------
    // Подписки
    // ---------------------------------------------------------

    private fun showSubscriptionDialog(
        existing: SubscriptionGroup? = null
    ) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                dp(4),
                dp(8),
                dp(4),
                0
            )
        }

        val urlInput = AppInput.create(
            context = this,
            hint = "https://example.com/subscription",
            text = existing?.url.orEmpty(),
            uri = true
        )

        val titleInput = AppInput.create(
            context = this,
            hint = "Название подписки (необязательно)",
            text = existing?.title.orEmpty()
        )

        panel.addView(
            urlInput,
            lp(MP, WC)
        )

        panel.addView(
            View(this).apply {
                layoutParams = lp(1, dp(10))
            }
        )

        panel.addView(
            titleInput,
            lp(MP, WC)
        )

        panel.addView(
            TextView(this).apply {
                text =
                    "Можно указать обычную подписку: JSON, " +
                        "список ссылок vless://, vmess://, trojan://, " +
                        "ss://, hy2:// или base64 с ними."
                textSize = 12f
                typeface = Ui.typefaceFor(buttonStyle, false)
                setTextColor(palette.muted)
                setPadding(0, dp(10), 0, 0)
            }
        )

        panel.addView(
            TextView(this).apply {
                text = "Настроить эмуляцию клиента →"
                textSize = 13f
                setTextColor(accent)
                typeface = Ui.typefaceFor(buttonStyle, true)

                setPadding(
                    0,
                    dp(15),
                    0,
                    dp(8)
                )

                isClickable = true
                isFocusable = true
                Ui.pressable(this)

                setOnClickListener {
                    startActivity(
                        Intent(
                            this@MainActivity,
                            NetworkToolsActivity::class.java
                        )
                    )
                }
            }
        )

        AppDialog.Builder(this)
            .setTitle(
                if (existing == null) {
                    "Новая подписка"
                } else {
                    "Изменить подписку"
                }
            )
            .setView(panel)
            .setPositiveButton(
                if (existing == null) "Добавить" else "Сохранить"
            ) { _, _ ->

                val url = urlInput.text.toString().trim()
                val title = titleInput.text.toString().trim()

                if (
                    !url.startsWith("https://", true) &&
                    !url.startsWith("http://", true)
                ) {
                    showMessage("Укажите корректный URL подписки")
                    return@setPositiveButton
                }

                if (existing == null) {
                    updateSubscription(url, title)
                } else {
                    changeSubscriptionUrl(
                        existing,
                        url,
                        title
                    )
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun updateSubscription(
        url: String,
        customTitle: String = "",
        onFinished: (() -> Unit)? = null
    ) {
        showMessage("Загружаю подписку…")

        // После обновления старая запись выбранного сервера может
        // исчезнуть (например, у AUTO меняются адреса). Запоминаем имя,
        // чтобы выбрать одноимённый сервер из свежего списка.
        val previousName = ProfileStore.getAll(this)
            .firstOrNull { it.id == selectedId }
            ?.name

        Thread {
            try {
                val result = kotlinx.coroutines.runBlocking {
                    SubscriptionManager.updateDetailed(
                        this@MainActivity,
                        url
                    )
                }

                if (customTitle.isNotBlank()) {
                    SubscriptionStore.rename(
                        this@MainActivity,
                        SubscriptionStore.idFor(url),
                        customTitle
                    )
                }

                runOnUiThread {
                    val selectedStillExists =
                        ProfileStore.getAll(this@MainActivity)
                            .any { it.id == selectedId }

                    if (!selectedStillExists && previousName != null) {
                        result.profiles
                            .firstOrNull { it.name == previousName }
                            ?.let { match ->
                                selectedId = match.id

                                prefs().edit()
                                    .putString(
                                        "active_profile",
                                        match.id
                                    )
                                    .apply()
                            }
                    }

                    onFinished?.invoke()
                    refreshProfiles()

                    showMessage(
                        "Импортировано серверов: ${result.imported}" +
                            if (result.removed > 0) {
                                ", удалено устаревших: ${result.removed}"
                            } else {
                                ""
                            }
                    )
                }
            } catch (e: Exception) {
                runOnUiThread {
                    onFinished?.invoke()
                    refreshProfiles()

                    showMessage(
                        "Ошибка подписки: ${e.message}"
                    )
                }
            }
        }.start()
    }

    private fun changeSubscriptionUrl(
        group: SubscriptionGroup,
        newUrl: String,
        newTitle: String
    ) {
        try {
            SubscriptionStore.changeUrl(
                this,
                group.id,
                newUrl
            )

            val newId = SubscriptionStore.idFor(newUrl)

            if (newTitle.isNotBlank()) {
                SubscriptionStore.rename(
                    this,
                    newId,
                    newTitle
                )
            }

            refreshProfiles()
            updateSubscription(newUrl, newTitle)
        } catch (e: Exception) {
            showMessage(
                "Не удалось изменить подписку: ${e.message}"
            )
        }
    }

    private fun refreshSubscription(
        group: SubscriptionGroup
    ) {
        if (!refreshingSubscriptionIds.add(group.id)) {
            showMessage(
                "Обновление ${group.title} уже выполняется"
            )
            return
        }

        refreshProfiles()
        showMessage("Обновляю ${group.title}…")

        updateSubscription(group.url, group.title) {
            refreshingSubscriptionIds.remove(group.id)
        }
    }

    private fun showGroupMenu(
        group: SubscriptionGroup
    ) {
        val pinned =
            SubscriptionStore.isPinned(this, group.id)

        val options = arrayOf(
            "Изменить URL",
            "Изменить название",
            if (pinned) {
                "Открепить сверху"
            } else {
                "Закрепить сверху"
            },
            "Настройки эмуляции клиента",
            "Скопировать все конфиги",
            "Скопировать ссылку подписки",
            "Удалить группу"
        )

        AppDialog.Builder(this)
            .setTitle(group.title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showSubscriptionDialog(group)

                    1 -> renameSubscription(group)

                    2 -> {
                        SubscriptionStore.setPinned(
                            this,
                            group.id,
                            !pinned
                        )

                        refreshProfiles()
                    }

                    3 -> {
                        startActivity(
                            Intent(
                                this,
                                NetworkToolsActivity::class.java
                            )
                        )
                    }

                    4 -> {
                        val profiles = ProfileStore.getAll(this)
                            .filter { it.id in group.profileIds }

                        copyProfiles(
                            profiles,
                            "Конфигурации подписки"
                        )
                    }

                    5 -> {
                        AppClipboard.copy(
                            this,
                            "Ссылка подписки",
                            group.url
                        )

                        AppToast.show(
                            this,
                            "Ссылка подписки скопирована"
                        )
                    }

                    6 -> confirmRemoveGroup(group)
                }
            }
            .show()
    }

    private fun renameSubscription(
        group: SubscriptionGroup
    ) {
        val input = AppInput.create(
            context = this,
            hint = "Название подписки",
            text = group.title
        )

        AppDialog.Builder(this)
            .setTitle("Название подписки")
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ ->
                SubscriptionStore.rename(
                    this,
                    group.id,
                    input.text.toString()
                )

                refreshProfiles()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun confirmRemoveGroup(
        group: SubscriptionGroup
    ) {
        AppDialog.Builder(this)
            .setTitle("Удалить подписку?")
            .setMessage(
                "Группа «${group.title}» будет удалена. " +
                    "Импортированные серверы останутся в списке."
            )
            .setPositiveButton("Удалить") { _, _ ->
                SubscriptionStore.remove(
                    this,
                    group.id
                )

                refreshProfiles()
            }
            .setNegativeButton("Отмена", null)
            .danger()
            .show()
    }

    private fun selectProfile(id: String) {
        selectedId = id

        prefs().edit()
            .putString("active_profile", id)
            .apply()

        refreshProfiles()
    }

    private fun confirmDeleteProfile(
        profile: ServerProfile
    ) {
        AppDialog.Builder(this)
            .setTitle("Удалить сервер?")
            .setMessage(
                "Профиль «${profile.name}» будет удалён."
            )
            .setPositiveButton("Удалить") { _, _ ->
                ProfileStore.remove(
                    this,
                    profile.id
                )

                pingResults.remove(profile.id)
                pingingIds.remove(profile.id)

                if (selectedId == profile.id) {
                    selectedId = null

                    prefs().edit()
                        .remove("active_profile")
                        .apply()
                }

                refreshProfiles()
            }
            .setNegativeButton("Отмена", null)
            .danger()
            .show()
    }

    // ---------------------------------------------------------
    // VPN
    // ---------------------------------------------------------

    private fun toggleConnection() {
        when (connectionState) {
            VPNService.STATE_CONNECTED,
            VPNService.STATE_CONNECTING -> disconnectVPN()

            else -> connectVPN()
        }
    }

    private fun connectVPN() {
        val profiles = ProfileStore.getAll(this)

        if (profiles.isEmpty()) {
            showMessage("Сначала добавьте сервер")
            showTab(1)
            return
        }

        val selected =
            profiles.firstOrNull { it.id == selectedId }
                ?: profiles.first()

        selectedId = selected.id

        prefs().edit()
            .putString("active_profile", selected.id)
            .apply()

        val permission = VpnService.prepare(this)

        if (permission != null) {
            startActivityForResult(
                permission,
                REQUEST_VPN
            )
        } else {
            startVPNService()
        }
    }

    private fun startVPNService() {
        connectionState = VPNService.STATE_CONNECTING
        updateConnectionUi()

        try {
            val intent = Intent(
                this,
                VPNService::class.java
            ).apply {
                action = VPNService.ACTION_START
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (e: Exception) {
            connectionState = VPNService.STATE_ERROR

            updateConnectionUi(
                "Не удалось запустить службу: ${e.message}"
            )
        }
    }

    private fun disconnectVPN() {
        try {
            startService(
                Intent(
                    this,
                    VPNService::class.java
                ).apply {
                    action = VPNService.ACTION_STOP
                }
            )
        } catch (e: Exception) {
            showMessage(
                "Ошибка отключения: ${e.message}"
            )
        }

        connectionState = VPNService.STATE_DISCONNECTED
        updateConnectionUi()
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        super.onActivityResult(
            requestCode,
            resultCode,
            data
        )

        if (requestCode == REQUEST_VPN) {
            if (resultCode == RESULT_OK) {
                startVPNService()
            } else {
                connectionState = VPNService.STATE_DISCONNECTED

                updateConnectionUi(
                    "Разрешение VPN не выдано"
                )
            }
        }
    }

    private fun updateConnectionUi(
        message: String? = null
    ) {
        if (!::statusText.isInitialized) return

        val title: String
        val description: String
        val caption: String

        when (connectionState) {
            VPNService.STATE_CONNECTING -> {
                title = "Подключение…"
                description =
                    message ?: "Подготавливаем VPN-туннель"
                caption = "Отменить"
            }

            VPNService.STATE_CONNECTED -> {
                title = "Подключено"
                description =
                    message ?: "Защищённое соединение активно"
                caption = "Отключиться"
            }

            VPNService.STATE_ERROR -> {
                title = "Ошибка"
                description =
                    message ?: "Не удалось запустить VPN"
                caption = "Попробовать снова"
            }

            else -> {
                title = "Отключено"
                description =
                    message ?: "Выбери сервер и нажми на кнопку питания"
                caption = "Подключиться"
            }
        }

        trafficHandler.removeCallbacks(connectingAnimator)

        if (
            connectionState == VPNService.STATE_CONNECTING &&
            AppSettings.animationsEnabled(this)
        ) {
            connectingDots = 0
            statusText.text = "Подключение"
            trafficHandler.postDelayed(
                connectingAnimator,
                300L
            )
        } else {
            statusText.text = title
        }

        statusDescription.text = description

        statusDescription.setTextColor(
            if (connectionState == VPNService.STATE_ERROR) {
                Ui.mix(RED, palette.foreground, 0.25f)
            } else {
                palette.muted
            }
        )

        // Это просто подпись-подсказка под кнопкой питания,
        // а не кликабельная кнопка.
        connectButton.text = caption
        connectButton.setTextColor(
            when (connectionState) {
                VPNService.STATE_CONNECTED -> RED
                VPNService.STATE_CONNECTING -> accent
                else -> palette.muted
            }
        )

        statusText.setTextColor(
            when (connectionState) {
                VPNService.STATE_CONNECTED -> GREEN
                VPNService.STATE_ERROR -> RED
                VPNService.STATE_CONNECTING -> activeColor
                else -> palette.foreground
            }
        )

        val ring = when (connectionState) {
            VPNService.STATE_CONNECTED -> GREEN
            VPNService.STATE_ERROR -> RED
            VPNService.STATE_CONNECTING -> accent
            else -> activeColor
        }

        powerButton.update(
            ring,
            Ui.withAlpha(ring, 14),
            connectionState == VPNService.STATE_CONNECTING
        )

        refreshTraffic()
    }

    private fun refreshTraffic() {
        if (!::statUp.isInitialized) return

        val stats = TrafficMonitor.read()

        statUp.text =
            TrafficMonitor.format(stats.uploaded)

        statUpSpeed.text =
            "${TrafficMonitor.format(stats.uploadBytesPerSecond)}/s"

        statDown.text =
            TrafficMonitor.format(stats.downloaded)

        statDownSpeed.text =
            "${TrafficMonitor.format(stats.downloadBytesPerSecond)}/s"

        statTime.text =
            if (XrayManager.startedAtElapsedRealtime > 0L) {
                TrafficMonitor.formatDuration(
                    SystemClock.elapsedRealtime() -
                        XrayManager.startedAtElapsedRealtime
                )
            } else {
                "—"
            }
    }

    // ---------------------------------------------------------
    // UI helpers
    // ---------------------------------------------------------

    private fun prefs() =
        getSharedPreferences(
            "ws_settings",
            MODE_PRIVATE
        )

    private fun lp(
        width: Int,
        height: Int,
        weight: Float = 0f
    ) =
        LinearLayout.LayoutParams(
            width,
            height,
            weight
        )

    private fun <T : View> T.onTap(
        action: () -> Unit
    ): T {
        isClickable = true
        isFocusable = true

        Ui.pressable(this)

        setOnClickListener {
            action()
        }

        return this
    }

    private fun LinearLayout.space(height: Int) {
        addView(
            View(this@MainActivity),
            LinearLayout.LayoutParams(
                1,
                dp(height)
            )
        )
    }

    private fun card(
        radius: Int = 22,
        pad: Int = 18,
        horizontal: Boolean = false
    ): LinearLayout =
        LinearLayout(this).apply {
            orientation =
                if (horizontal) {
                    LinearLayout.HORIZONTAL
                } else {
                    LinearLayout.VERTICAL
                }

            if (horizontal) {
                gravity = Gravity.CENTER_VERTICAL
            }

            setPadding(
                dp(pad),
                dp(pad),
                dp(pad),
                dp(pad)
            )

            background = rounded(
                Ui.withAlpha(
                    palette.surface,
                    Customization.cardAlpha(this@MainActivity)
                ),
                (
                    Customization.cornerRadius(this@MainActivity) +
                        radius - 22
                    ).coerceIn(8, 42)
            )

            layoutParams = LinearLayout.LayoutParams(
                MP,
                WC
            )
        }

    private fun row(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun label(value: String) =
        text(
            value,
            11f,
            palette.muted,
            true
        ).apply {
            letterSpacing = 0.08f
        }

    private fun text(
        value: String,
        size: Float,
        color: Int,
        bold: Boolean = false
    ): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)

            typeface = Ui.typefaceFor(buttonStyle, bold)

            includeFontPadding = true
        }

    private fun rounded(
        color: Int,
        radius: Int
    ) = Ui.themeShape(
        this,
        buttonStyle,
        palette,
        accent,
        radius.toFloat(),
        color
    )

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun showMessage(message: String) {
        AppToast.show(this, message)
    }

    companion object {
        private const val REQUEST_VPN = 100
        private const val REQUEST_NOTIFICATION_PERMISSION = 300
        private const val PING_PARALLELISM = 8
        private var lastTab = 0
    }
}
