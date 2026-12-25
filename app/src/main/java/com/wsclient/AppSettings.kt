package com.wsclient

import android.content.Context
import java.net.InetAddress

/**
 * Общие настройки подключения, списка серверов и интерфейса.
 * Оформление (темы, акцент, обои) хранится отдельно в [Customization].
 */
object AppSettings {
    private const val PREFS = "ws_settings"

    private const val KEY_BOOT_CONNECT = "settings_boot_connect"
    private const val KEY_DNS = "settings_dns"
    private const val KEY_MTU = "settings_mtu"
    private const val KEY_BYPASS_LAN = "settings_bypass_lan"
    private const val KEY_DOMAIN_STRATEGY = "settings_domain_strategy"
    private const val KEY_MUX_ENABLED = "settings_mux_enabled"
    private const val KEY_MUX_CONCURRENCY = "settings_mux_concurrency"

    private const val KEY_SHOW_HOME_SERVERS = "settings_show_home_servers"
    private const val KEY_HOME_SERVER_LIMIT = "settings_home_server_limit"
    private const val KEY_SHOW_PING = "settings_show_ping"
    private const val KEY_COMPACT_LIST = "settings_compact_list"
    private const val KEY_SORT_MODE = "settings_sort_mode"

    private const val KEY_HAPTIC = "settings_haptic"
    private const val KEY_ANIMATIONS = "settings_animations"

    const val SORT_DEFAULT = "default"
    const val SORT_NAME = "name"
    const val SORT_PING = "ping"

    const val STRATEGY_AUTO = "auto"
    const val STRATEGY_AS_IS = "AsIs"
    const val STRATEGY_IP_IF_NON_MATCH = "IPIfNonMatch"
    const val STRATEGY_IP_ON_DEMAND = "IPOnDemand"

    const val DEFAULT_DNS = "1.1.1.1"

    val DNS_PRESETS = listOf(
        DEFAULT_DNS,
        "1.0.0.1",
        "8.8.8.8",
        "8.8.4.4",
        "9.9.9.9",
        "208.67.222.222"
    )

    val MTU_PRESETS = listOf(1280, 1360, 1400, 1440, 1500)

    val HOME_LIMIT_PRESETS = listOf(3, 5, 8, 12, 0) // 0 = показывать все

    val MUX_CONCURRENCY_PRESETS = listOf(2, 4, 8, 16, 32)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ───────────── Подключение ─────────────

    fun bootConnect(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BOOT_CONNECT, false)

    fun setBootConnect(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_BOOT_CONNECT, value).apply()
    }

    fun dnsServer(context: Context): String {
        val value = prefs(context)
            .getString(KEY_DNS, DEFAULT_DNS)
            ?.trim()
            .orEmpty()

        return if (isValidIp(value)) value else DEFAULT_DNS
    }

    fun setDnsServer(context: Context, value: String) {
        val clean = value.trim()

        prefs(context).edit()
            .putString(
                KEY_DNS,
                if (isValidIp(clean)) clean else DEFAULT_DNS
            )
            .apply()
    }

    /** Проверяет IPv4/IPv6-литерал без сетевого DNS-запроса. */
    fun isValidIp(value: String): Boolean {
        val clean = value.trim()

        if (clean.isEmpty() || clean.any { it.isWhitespace() }) {
            return false
        }

        if (clean.contains(':')) {
            val allowed = clean.all { ch ->
                ch.isDigit() ||
                    ch.lowercaseChar() in 'a'..'f' ||
                    ch == ':' ||
                    ch == '.'
            }

            if (!allowed) return false

            return runCatching {
                InetAddress.getByName(clean)
            }.isSuccess
        }

        val parts = clean.split('.')

        if (parts.size != 4) return false

        return parts.all { part ->
            if (
                part.isEmpty() ||
                part.length > 3 ||
                !part.all { it.isDigit() }
            ) {
                return@all false
            }

            val number = part.toIntOrNull()

            number != null &&
                number in 0..255 &&
                (part.length == 1 || !part.startsWith("0"))
        }
    }

    fun mtu(context: Context): Int =
        prefs(context).getInt(KEY_MTU, 1500).coerceIn(1200, 1500)

    fun setMtu(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_MTU, value.coerceIn(1200, 1500)).apply()
    }

    fun bypassLan(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BYPASS_LAN, false)

    fun setBypassLan(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_BYPASS_LAN, value).apply()
    }

    fun domainStrategy(context: Context): String =
        prefs(context).getString(KEY_DOMAIN_STRATEGY, STRATEGY_AUTO)
            ?.takeIf { it in setOf(STRATEGY_AUTO, STRATEGY_AS_IS, STRATEGY_IP_IF_NON_MATCH, STRATEGY_IP_ON_DEMAND) }
            ?: STRATEGY_AUTO

    fun setDomainStrategy(context: Context, value: String) {
        prefs(context).edit().putString(KEY_DOMAIN_STRATEGY, value).apply()
    }

    fun muxEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_MUX_ENABLED, false)

    fun setMuxEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_MUX_ENABLED, value).apply()
    }

    fun muxConcurrency(context: Context): Int =
        prefs(context).getInt(KEY_MUX_CONCURRENCY, 8).coerceIn(1, 64)

    fun setMuxConcurrency(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_MUX_CONCURRENCY, value.coerceIn(1, 64)).apply()
    }

    // ───────────── Список серверов ─────────────

    fun showHomeServers(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_HOME_SERVERS, true)

    fun setShowHomeServers(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_HOME_SERVERS, value).apply()
    }

    fun homeServerLimit(context: Context): Int =
        prefs(context).getInt(KEY_HOME_SERVER_LIMIT, 5).coerceAtLeast(0)

    fun setHomeServerLimit(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_HOME_SERVER_LIMIT, value.coerceAtLeast(0)).apply()
    }

    fun showPingInList(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_PING, true)

    fun setShowPingInList(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SHOW_PING, value).apply()
    }

    fun compactServerList(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COMPACT_LIST, false)

    fun setCompactServerList(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_COMPACT_LIST, value).apply()
    }

    fun sortMode(context: Context): String {
        val value = prefs(context).getString(KEY_SORT_MODE, SORT_DEFAULT)
        return when (value) {
            SORT_NAME, SORT_PING -> value
            else -> SORT_DEFAULT
        }
    }

    fun setSortMode(context: Context, value: String) {
        prefs(context).edit().putString(KEY_SORT_MODE, value).apply()
    }

    // ───────────── Интерфейс ─────────────

    fun hapticFeedback(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HAPTIC, true)

    fun setHapticFeedback(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC, value).apply()
    }

    fun animationsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ANIMATIONS, true)

    fun setAnimationsEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_ANIMATIONS, value).apply()
    }

    fun resetAll(context: Context) {
        prefs(context).edit()
            .remove(KEY_BOOT_CONNECT)
            .remove(KEY_DNS)
            .remove(KEY_MTU)
            .remove(KEY_BYPASS_LAN)
            .remove(KEY_DOMAIN_STRATEGY)
            .remove(KEY_MUX_ENABLED)
            .remove(KEY_MUX_CONCURRENCY)
            .remove(KEY_SHOW_HOME_SERVERS)
            .remove(KEY_HOME_SERVER_LIMIT)
            .remove(KEY_SHOW_PING)
            .remove(KEY_COMPACT_LIST)
            .remove(KEY_SORT_MODE)
            .remove(KEY_HAPTIC)
            .remove(KEY_ANIMATIONS)
            .apply()
    }
}
