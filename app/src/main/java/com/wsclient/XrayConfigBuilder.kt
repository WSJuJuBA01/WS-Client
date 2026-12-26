package com.wsclient

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object XrayConfigBuilder {

    private val supportedProtocols = setOf(
        "vless",
        "vmess",
        "trojan",
        "shadowsocks"
    )

    fun build(context: Context, profile: ServerProfile): String {
        // normalizeConfig всегда возвращает новый объект, поэтому
        // дополнительная сериализация/копия здесь не нужна.
        val stored = XraySchema.normalizeConfig(profile.config)

        return if (isCompleteXrayConfig(stored)) {
            buildCompleteConfig(context, stored)
        } else {
            buildSingleOutboundConfig(context, stored)
        }
    }

    /**
     * Builds a complete client config from a subscription JSON while preserving
     * all of its proxy outbounds, balancers, routing rules, TLS/WS settings,
     * mux, sockopt and observatory configuration. Only the local TUN inbound
     * and a final TUN fallback routing rule are injected.
     */
    private fun buildCompleteConfig(
        context: Context,
        source: JSONObject
    ): String {
        val config = JSONObject(source.toString())

        // These are subscription/client metadata, not Xray runtime fields.
        config.remove("uuid")
        config.remove("remarks")
        config.remove("meta")

        if (!config.has("log")) {
            config.put(
                "log",
                JSONObject().put("loglevel", "warning")
            )
        }

        val outbounds = config.optJSONArray("outbounds")
            ?: error("Полный Xray-конфиг не содержит outbounds")

        require(findFirstProxyOutbound(outbounds) != null) {
            "В полном Xray-конфиге нет поддерживаемого proxy outbound"
        }

        val directTag = ensureDirectOutbound(outbounds)

        // Preserve local SOCKS/HTTP inbounds from the original JSON.
        // Replace only an old tun inbound, if one is already present.
        val originalInbounds =
            config.optJSONArray("inbounds") ?: JSONArray()

        val inbounds = JSONArray()

        for (index in 0 until originalInbounds.length()) {
            val inbound = originalInbounds.optJSONObject(index)
                ?: continue

            val tag = inbound.optString("tag")
            val protocol = inbound.optString("protocol")

            if (tag == TUN_TAG || protocol == "tun") continue

            inbounds.put(JSONObject(inbound.toString()))
        }

        inbounds.put(createTunInbound(AppSettings.mtu(context)))
        config.put("inbounds", inbounds)

        val routing = config.optJSONObject("routing")
            ?: JSONObject().put("domainStrategy", "AsIs")

        val strategySetting = AppSettings.domainStrategy(context)
        if (strategySetting != AppSettings.STRATEGY_AUTO) {
            routing.put("domainStrategy", strategySetting)
        }

        val originalRules = routing.optJSONArray("rules") ?: JSONArray()
        val rules = JSONArray()

        if (AppSettings.bypassLan(context)) {
            rules.put(privateLanRule(directTag))
        }

        for (index in 0 until originalRules.length()) {
            rules.put(originalRules.opt(index))
        }

        val alreadyHasTunRule = (0 until rules.length()).any { index ->
            val rule = rules.optJSONObject(index)
                ?: return@any false

            val tags = rule.optJSONArray("inboundTag")
                ?: return@any false

            (0 until tags.length()).any {
                tags.optString(it) == TUN_TAG
            }
        }

        if (!alreadyHasTunRule) {
            val balancerTag = firstBalancerTag(routing)
            val outboundTag = firstProxyTag(outbounds)

            val fallbackRule = JSONObject().apply {
                put(
                    "type",
                    "field"
                )

                put(
                    "inboundTag",
                    JSONArray().put(TUN_TAG)
                )

                if (balancerTag != null) {
                    put("balancerTag", balancerTag)
                } else {
                    put("outboundTag", outboundTag)
                }
            }

            // Keep existing rules first (domain-specific DIRECT rules and
            // global balancer rules must preserve their original precedence).
            rules.put(fallbackRule)
        }

        routing.put("rules", rules)
        config.put("routing", routing)

        applyMux(context, config)

        ensureStatsAndPolicy(config)

        return config.toString()
    }

    /** Existing simple single-outbound profiles keep their original behavior. */
    private fun buildSingleOutboundConfig(
        context: Context,
        outboundSource: JSONObject
    ): String {
        val outbound = JSONObject(outboundSource.toString())
        outbound.put("tag", "proxy")

        val config = JSONObject()

        config.put(
            "log",
            JSONObject().put("loglevel", "warning")
        )

        config.put(
            "inbounds",
            JSONArray().put(createTunInbound(AppSettings.mtu(context)))
        )

        config.put(
            "outbounds",
            JSONArray()
                .put(outbound)
                .put(
                    JSONObject().apply {
                        put("tag", "direct")
                        put("protocol", "freedom")
                    }
                )
        )

        val rules = JSONArray()

        if (AppSettings.bypassLan(context)) {
            rules.put(privateLanRule("direct"))
        }

        rules.put(
            JSONObject().apply {
                put("type", "field")

                put(
                    "inboundTag",
                    JSONArray().put(TUN_TAG)
                )

                put("outboundTag", "proxy")
            }
        )

        config.put(
            "routing",
            JSONObject().apply {
                put(
                    "domainStrategy",
                    resolvedDomainStrategy(context, "AsIs")
                )

                put("rules", rules)
            }
        )

        applyMux(context, config)

        ensureStatsAndPolicy(config)

        return config.toString()
    }

    private fun resolvedDomainStrategy(
        context: Context,
        fallback: String
    ): String {
        val setting = AppSettings.domainStrategy(context)
        return if (setting == AppSettings.STRATEGY_AUTO) fallback else setting
    }

    private fun privateLanRule(directTag: String): JSONObject =
        JSONObject().apply {
            put("type", "field")
            put(
                "ip",
                JSONArray().apply {
                    put("10.0.0.0/8")
                    put("172.16.0.0/12")
                    put("192.168.0.0/16")
                    put("127.0.0.0/8")
                    put("169.254.0.0/16")
                    put("::1/128")
                    put("fc00::/7")
                    put("fe80::/10")
                }
            )
            put("outboundTag", directTag)
        }

    private fun applyMux(
        context: Context,
        config: JSONObject
    ) {
        if (!AppSettings.muxEnabled(context)) return

        val outbounds = config.optJSONArray("outbounds") ?: return
        val concurrency = AppSettings.muxConcurrency(context)

        for (index in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(index) ?: continue
            val protocol = outbound.optString("protocol")
                .lowercase()
                .trim()

            if (protocol !in MUX_PROTOCOLS) continue

            outbound.remove("mux")

            val settings = outbound.optJSONObject("settings")
                ?: JSONObject().also {
                    outbound.put("settings", it)
                }

            val target = settings.optJSONObject("multiplex")?.let {
                JSONObject(it.toString())
            } ?: JSONObject()

            target.put("maxInnerConns", concurrency)
            target.remove("enabled")
            target.remove("concurrency")
            target.remove("xudpConcurrency")

            if (!target.has("xudpMaxInnerConns")) {
                target.put("xudpMaxInnerConns", 0)
            }

            if (target.optString("xudpProxyUDP443").isBlank()) {
                target.put("xudpProxyUDP443", "reject")
            }

            settings.put("multiplex", target)
        }
    }

    /**
     * measureOutboundDelay needs a standalone outbound. For a logical country
     * config, test its first proxy endpoint instead of handing it the complete
     * inbound/routing/balancer config as if it were a single outbound.
     */
    fun buildForPing(profile: ServerProfile): String {
        val stored = XraySchema.normalizeConfig(profile.config)

        val outbounds = stored.optJSONArray("outbounds")

        val outbound = if (outbounds != null) {
            findFirstProxyOutbound(outbounds)
                ?: error(
                    "В JSON-профиле не найден proxy outbound для проверки"
                )
        } else {
            stored
        }

        val proxy = JSONObject(outbound.toString()).apply {
            put("tag", "proxy")
        }

        return JSONObject().apply {
            put(
                "log",
                JSONObject().put("loglevel", "warning")
            )

            put(
                "outbounds",
                JSONArray().put(proxy)
            )
        }.toString()
    }

    private fun isCompleteXrayConfig(
        config: JSONObject
    ): Boolean {
        val outbounds = config.optJSONArray("outbounds")
            ?: return false

        return config.has("inbounds") ||
            config.has("routing") ||
            config.has("policy") ||
            config.has("observatory") ||
            config.has("balancers") ||
            (
                config.optString("remarks").isNotBlank() &&
                    outbounds.length() > 1
                )
    }

    private fun findFirstProxyOutbound(
        outbounds: JSONArray
    ): JSONObject? {
        val candidates = (0 until outbounds.length()).mapNotNull {
            outbounds.optJSONObject(it)
        }.sortedBy {
            if (it.optString("tag") == "proxy") 0 else 1
        }

        return candidates.firstOrNull { outbound ->
            val protocol = outbound
                .optString("protocol")
                .lowercase()

            if (protocol !in supportedProtocols) {
                return@firstOrNull false
            }

            val settings = outbound.optJSONObject("settings")
                ?: return@firstOrNull false

            XraySchema.firstEndpoint(protocol, settings) != null
        }
    }

    private fun firstProxyTag(
        outbounds: JSONArray
    ): String {
        val proxy = findFirstProxyOutbound(outbounds)
            ?: error("Не найден proxy outbound")

        return proxy.optString("tag").ifBlank {
            "proxy"
        }
    }

    private fun firstBalancerTag(
        routing: JSONObject
    ): String? {
        val balancers = routing.optJSONArray("balancers")
            ?: return null

        for (index in 0 until balancers.length()) {
            val tag = balancers.optJSONObject(index)
                ?.optString("tag")
                ?.takeIf { it.isNotBlank() }

            if (tag != null) return tag
        }

        return null
    }

    private fun ensureDirectOutbound(
        outbounds: JSONArray
    ): String {
        for (index in 0 until outbounds.length()) {
            val outbound = outbounds.optJSONObject(index) ?: continue

            if (outbound.optString("protocol").equals("freedom", true)) {
                val existingTag = outbound.optString("tag").trim()

                if (existingTag.isNotEmpty()) return existingTag

                outbound.put("tag", "direct")
                return "direct"
            }
        }

        outbounds.put(
            JSONObject().apply {
                put("tag", "direct")
                put("protocol", "freedom")
            }
        )

        return "direct"
    }

    private fun createTunInbound(mtu: Int): JSONObject =
        JSONObject().apply {
            put("tag", TUN_TAG)
            put("protocol", "tun")

            put(
                "settings",
                JSONObject().apply {
                    put("name", "ws-tun")
                    put("MTU", mtu)
                    put("userLevel", 0)
                }
            )

            put(
                "sniffing",
                JSONObject().apply {
                    put("enabled", true)
                    put("routeOnly", true)

                    put(
                        "destOverride",
                        JSONArray()
                            .put("http")
                            .put("tls")
                            .put("quic")
                    )
                }
            )
        }

    private fun ensureStatsAndPolicy(
        config: JSONObject
    ) {
        val stats = config.optJSONObject("stats")
            ?: JSONObject()

        config.put("stats", stats)

        val policy = config.optJSONObject("policy")
            ?: JSONObject()

        val levels = policy.optJSONObject("levels")
            ?: JSONObject()

        val levelZero = levels.optJSONObject("0")
            ?: JSONObject()

        // WS Client's statistics screen reads Xray user traffic counters.
        levelZero.put("statsUserUplink", true)
        levelZero.put("statsUserDownlink", true)

        levels.put("0", levelZero)
        policy.put("levels", levels)

        config.put("policy", policy)
    }

    private const val TUN_TAG = "tun-in"

    private val MUX_PROTOCOLS = setOf(
        "vless",
        "vmess"
    )
}
