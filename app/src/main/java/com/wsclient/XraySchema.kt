package com.wsclient

import org.json.JSONArray
import org.json.JSONObject

/**
 * Приведение outbound-конфигов к схеме Xray v26.12+.
 *
 * В новых версиях Xray:
 *  • удалены вложенные VLESS/VMess `settings.vnext` и `settings.servers`
 *    у Trojan/Shadowsocks/SOCKS/HTTP — параметры сервера теперь лежат прямо
 *    в `settings` (address, port, id/password/...);
 *  • top-level `mux` игнорируется, мультиплексирование задаётся в
 *    `settings.multiplex` (VLESS/VMess) с полями maxInnerConns и т.д.;
 *  • `proxySettings` удалён — используется `streamSettings.sockopt.dialerProxy`;
 *  • `tlsSettings.allowInsecure` удалён, `pinnedPeerCertSha256` стал строкой.
 *
 * Старые сохранённые профили нормализуются на лету перед передачей в Xray.
 */
object XraySchema {

    data class Endpoint(
        val address: String,
        val port: Int,
        val settings: JSONObject
    )

    private val flatProtocols = setOf(
        "vless",
        "vmess",
        "trojan",
        "shadowsocks",
        "socks",
        "http"
    )

    private val multiplexProtocols = setOf("vless", "vmess")

    private val serverArrayNames = mapOf(
        "vless" to "vnext",
        "vmess" to "vnext",
        "trojan" to "servers",
        "shadowsocks" to "servers",
        "socks" to "servers",
        "http" to "servers"
    )

    private val validVlessFlows = setOf(
        "xtls-rprx-vision",
        "xtls-rprx-vision-udp443"
    )

    /**
     * Нормализует как отдельный outbound, так и полный Xray-конфиг
     * с массивом `outbounds`. Возвращает новый JSONObject.
     */
    fun normalizeConfig(config: JSONObject): JSONObject {
        val result = JSONObject(config.toString())
        val outbounds = result.optJSONArray("outbounds")

        if (outbounds != null) {
            val normalized = JSONArray()

            for (index in 0 until outbounds.length()) {
                val outbound = outbounds.optJSONObject(index)

                normalized.put(
                    if (outbound != null) {
                        normalizeOutbound(outbound)
                    } else {
                        outbounds.opt(index)
                    }
                )
            }

            result.put("outbounds", normalized)
            return result
        }

        if (stringValue(result, "protocol").isNotBlank()) {
            return normalizeOutbound(result)
        }

        return result
    }

    fun normalizeOutbound(outbound: JSONObject): JSONObject {
        val result = JSONObject(outbound.toString())
        val protocol = stringValue(result, "protocol").lowercase()

        if (protocol in flatProtocols) {
            result.optJSONObject("settings")?.let { settings ->
                result.put("settings", flattenSettings(protocol, settings))
            }
        }

        migrateProxySettings(result)
        normalizeMultiplex(result, protocol)
        sanitizeOutboundStream(result)

        return result
    }

    /**
     * Возвращает все серверные endpoint'ы outbound'а. Для старого формата
     * с несколькими vnext/servers вернёт несколько элементов; у каждого
     * `settings` уже в плоском формате.
     */
    fun endpoints(protocol: String, settings: JSONObject): List<Endpoint> {
        val proto = protocol.trim().lowercase()

        val flatAddress = stringValue(settings, "address")
        if (flatAddress.isNotBlank()) {
            val flat = normalizeSettings(proto, settings)
            return listOf(
                Endpoint(
                    flatAddress,
                    portValue(flat, "port"),
                    flat
                )
            )
        }

        val arrayName = serverArrayNames[proto]
        val array = if (arrayName != null) {
            settings.optJSONArray(arrayName)
        } else {
            null
        }

        if (array != null) {
            val result = mutableListOf<Endpoint>()

            for (index in 0 until array.length()) {
                val entry = array.optJSONObject(index) ?: continue
                val flat = flattenLegacyEntry(proto, settings, entry)

                result += Endpoint(
                    stringValue(flat, "address"),
                    portValue(flat, "port"),
                    flat
                )
            }

            return result
        }

        if (settings.has("address") || settings.has("port")) {
            val flat = normalizeSettings(proto, settings)
            return listOf(
                Endpoint(
                    stringValue(flat, "address"),
                    portValue(flat, "port"),
                    flat
                )
            )
        }

        return emptyList()
    }

    fun firstEndpoint(protocol: String, settings: JSONObject): Endpoint? =
        endpoints(protocol, settings).firstOrNull {
            it.address.isNotBlank() && it.port in 1..65535
        }

    private fun normalizeSettings(protocol: String, settings: JSONObject): JSONObject {
        if (protocol !in flatProtocols) return JSONObject(settings.toString())
        return flattenSettings(protocol, settings)
    }

    private fun flattenSettings(protocol: String, settings: JSONObject): JSONObject {
        val result = JSONObject(settings.toString())
        val arrayName = serverArrayNames[protocol]
        val entries = if (arrayName != null) {
            result.optJSONArray(arrayName)
        } else {
            null
        }

        val hasFlatAddress = stringValue(result, "address").isNotBlank()
        val firstEntry = entries?.optJSONObject(0)

        result.remove("vnext")
        result.remove("servers")

        // Гибридные конфиги могли содержать flat-поля и устаревший
        // vnext/servers одновременно: недостающие поля берём из первого
        // элемента массива, не перетирая уже заданные flat-значения.
        if (firstEntry != null) {
            val user = firstUser(firstEntry)
                ?: firstEntry.takeIf {
                    it.has("id") || it.has("user") || it.has("pass")
                }

            applyEndpoint(
                protocol = protocol,
                target = result,
                entry = firstEntry,
                user = user,
                overrideEndpoint = !hasFlatAddress
            )
        }

        applyDefaults(protocol, result)
        return result
    }

    private fun flattenLegacyEntry(
        protocol: String,
        settings: JSONObject,
        entry: JSONObject
    ): JSONObject {
        val result = JSONObject(settings.toString())
        result.remove("vnext")
        result.remove("servers")

        val user = firstUser(entry)
            ?: entry.takeIf {
                it.has("id") || it.has("user") || it.has("pass")
            }

        applyEndpoint(
            protocol = protocol,
            target = result,
            entry = entry,
            user = user,
            overrideEndpoint = true
        )
        applyDefaults(protocol, result)

        return result
    }

    private fun firstUser(entry: JSONObject): JSONObject? {
        val users = entry.optJSONArray("users") ?: return null
        if (users.length() == 0) return null
        return users.optJSONObject(0)
    }

    private fun applyEndpoint(
        protocol: String,
        target: JSONObject,
        entry: JSONObject,
        user: JSONObject?,
        overrideEndpoint: Boolean
    ) {
        if (entry.has("address")) {
            val address = stringValue(entry, "address").trim()

            if (overrideEndpoint || stringValue(target, "address").isBlank()) {
                target.put("address", address)
            }
        }

        if (entry.has("port")) {
            if (
                overrideEndpoint ||
                !target.has("port") ||
                portValue(target, "port") <= 0
            ) {
                target.put("port", portValue(entry, "port"))
            }
        }

        val account = user ?: entry

        when (protocol) {
            "vless" -> {
                putStringIfBlank(target, "id", stringValue(account, "id"))
                putStringIfBlank(target, "id", stringValue(entry, "id"))

                putStringIfBlank(target, "flow", stringValue(account, "flow"))
                putStringIfBlank(target, "flow", stringValue(entry, "flow"))

                putStringIfBlank(
                    target,
                    "encryption",
                    stringValue(account, "encryption")
                )
                putStringIfBlank(
                    target,
                    "encryption",
                    stringValue(entry, "encryption")
                )

                putStringIfBlank(target, "seed", stringValue(account, "seed"))
                putStringIfBlank(target, "seed", stringValue(entry, "seed"))

                copyMeta(target, user, entry)
                copyIfPresent(target, account, "testpre")
                copyIfPresent(target, entry, "testpre")
                copyIfPresent(target, account, "testseed")
                copyIfPresent(target, entry, "testseed")
                copyIfPresent(target, account, "reverse")
                copyIfPresent(target, entry, "reverse")
            }

            "vmess" -> {
                putStringIfBlank(target, "id", stringValue(account, "id"))
                putStringIfBlank(target, "id", stringValue(entry, "id"))

                putStringIfBlank(
                    target,
                    "security",
                    stringValue(account, "security")
                )
                putStringIfBlank(
                    target,
                    "security",
                    stringValue(entry, "security")
                )

                putStringIfBlank(
                    target,
                    "experiments",
                    stringValue(account, "experiments")
                )
                putStringIfBlank(
                    target,
                    "experiments",
                    stringValue(entry, "experiments")
                )

                copyMeta(target, user, entry)
            }

            "trojan" -> {
                putStringIfBlank(
                    target,
                    "password",
                    stringValue(account, "password")
                )
                putStringIfBlank(
                    target,
                    "password",
                    stringValue(entry, "password")
                )

                copyMeta(target, user, entry)
            }

            "shadowsocks" -> {
                val method = stringValue(account, "method")
                    .ifBlank { stringValue(account, "cipher") }
                    .ifBlank { stringValue(entry, "method") }
                    .ifBlank { stringValue(entry, "cipher") }

                putStringIfBlank(target, "method", method)
                putStringIfBlank(
                    target,
                    "password",
                    stringValue(account, "password")
                )
                putStringIfBlank(
                    target,
                    "password",
                    stringValue(entry, "password")
                )

                copyMeta(target, user, entry)
            }

            "socks", "http" -> {
                val username = stringValue(account, "user")
                    .ifBlank { stringValue(account, "username") }
                    .ifBlank { stringValue(entry, "user") }
                    .ifBlank { stringValue(entry, "username") }

                val password = stringValue(account, "pass")
                    .ifBlank { stringValue(account, "password") }
                    .ifBlank { stringValue(entry, "pass") }
                    .ifBlank { stringValue(entry, "password") }

                putStringIfBlank(target, "user", username)
                putStringIfBlank(target, "pass", password)

                copyMeta(target, user, entry)
            }
        }
    }

    private fun applyDefaults(protocol: String, target: JSONObject) {
        when (protocol) {
            "vless" -> {
                if (stringValue(target, "encryption").isBlank()) {
                    target.put("encryption", "none")
                }

                val flow = stringValue(target, "flow")

                if (flow.isNotBlank() && flow !in validVlessFlows) {
                    target.remove("flow")
                }
            }

            "vmess" -> {
                if (stringValue(target, "security").isBlank()) {
                    target.put("security", "auto")
                }

                target.remove("alterId")
            }

            "trojan" -> target.remove("flow")
        }

        if (target.has("port")) {
            val raw = target.opt("port")

            if (raw !is Number) {
                target.put("port", portValue(target, "port"))
            }
        }
    }

    private fun migrateProxySettings(outbound: JSONObject) {
        if (!outbound.has("proxySettings")) return

        val raw = outbound.opt("proxySettings")
        outbound.remove("proxySettings")

        val tag = when (raw) {
            is JSONObject -> stringValue(raw, "tag")
            is String -> raw.trim()
            else -> ""
        }

        if (tag.isBlank()) return

        val stream = outbound.optJSONObject("streamSettings")
            ?: JSONObject().also {
                outbound.put("streamSettings", it)
            }

        val sockopt = stream.optJSONObject("sockopt")
            ?: JSONObject().also {
                stream.put("sockopt", it)
            }

        if (stringValue(sockopt, "dialerProxy").isBlank()) {
            sockopt.put("dialerProxy", tag)
        }
    }

    private fun normalizeMultiplex(outbound: JSONObject, protocol: String) {
        val legacyMux = outbound.optJSONObject("mux")
        outbound.remove("mux")

        val settings = outbound.optJSONObject("settings") ?: return

        if (protocol !in multiplexProtocols) {
            settings.remove("multiplex")
            return
        }

        val hasNative = settings.has("multiplex")
        val native = if (hasNative && !settings.isNull("multiplex")) {
            settings.optJSONObject("multiplex")
        } else {
            null
        }

        val converted = when {
            hasNative -> if (native != null) {
                convertMultiplex(native, fromLegacyMux = false)
            } else {
                null
            }

            legacyMux != null -> convertMultiplex(
                legacyMux,
                fromLegacyMux = true
            )

            else -> null
        }

        if (converted == null) {
            settings.remove("multiplex")
        } else {
            settings.put("multiplex", converted)
        }
    }

    private fun convertMultiplex(
        source: JSONObject,
        fromLegacyMux: Boolean
    ): JSONObject? {
        if (fromLegacyMux && !source.optBoolean("enabled", false)) {
            return null
        }

        var maxInner = when {
            source.has("maxInnerConns") -> intValue(source, "maxInnerConns")
            source.has("concurrency") -> intValue(source, "concurrency")
            else -> 0
        }

        var xudpMaxInner = when {
            source.has("xudpMaxInnerConns") ->
                intValue(source, "xudpMaxInnerConns")

            source.has("xudpConcurrency") ->
                intValue(source, "xudpConcurrency")

            else -> 0
        }

        if (fromLegacyMux) {
            maxInner = when {
                maxInner < 0 -> 0
                maxInner == 0 -> 8
                else -> maxInner
            }
            xudpMaxInner = xudpMaxInner.coerceAtLeast(0)
        } else {
            maxInner = maxInner.coerceAtLeast(0)
            xudpMaxInner = xudpMaxInner.coerceAtLeast(0)
        }

        if (maxInner == 0 && xudpMaxInner == 0) return null

        val result = JSONObject()
        result.put(
            "maxInnerConns",
            maxInner.coerceAtMost(Short.MAX_VALUE.toInt())
        )
        result.put(
            "xudpMaxInnerConns",
            xudpMaxInner.coerceAtMost(Short.MAX_VALUE.toInt())
        )

        val udp443 = stringValue(source, "xudpProxyUDP443").lowercase()
        result.put(
            "xudpProxyUDP443",
            if (udp443 in setOf("reject", "allow", "skip")) {
                udp443
            } else {
                "reject"
            }
        )

        copyPositiveInt(source, result, "maxReuseTimes")
        copyPositiveInt(source, result, "xudpMaxReuseTimes")

        return result
    }

    private fun sanitizeOutboundStream(outbound: JSONObject) {
        val stream = outbound.optJSONObject("streamSettings") ?: return

        if (stringValue(stream, "security").lowercase() == "xtls") {
            stream.put("security", "tls")
        }

        // Старый XTLS хранил TLS-параметры в xtlsSettings.
        val legacyXtls = stream.optJSONObject("xtlsSettings")

        if (legacyXtls != null) {
            if (!stream.has("tlsSettings")) {
                stream.put("tlsSettings", JSONObject(legacyXtls.toString()))
            }
            stream.remove("xtlsSettings")
        }

        sanitizeTlsSettings(stream.optJSONObject("tlsSettings"))
        stream.optJSONObject("realitySettings")?.remove("allowInsecure")
    }

    private fun sanitizeTlsSettings(tls: JSONObject?) {
        if (tls == null) return

        // Xray v26 удалил allowInsecure; в новом API это ошибка конфигурации.
        tls.remove("allowInsecure")

        normalizeCertField(tls, "pinnedPeerCertSha256", isPin = true)
        normalizeCertField(tls, "verifyPeerCertByName", isPin = false)

        if (
            tls.has("fingerprint") &&
            stringValue(tls, "fingerprint").isBlank()
        ) {
            tls.remove("fingerprint")
        }
    }

    private fun normalizeCertField(
        tls: JSONObject,
        field: String,
        isPin: Boolean
    ) {
        if (!tls.has(field) || tls.isNull(field)) {
            tls.remove(field)
            return
        }

        val rawParts = when (val value = tls.opt(field)) {
            is JSONArray -> (0 until value.length())
                .mapNotNull { index ->
                    value.opt(index)?.toString()
                }

            is String -> listOf(value)

            else -> emptyList()
        }

        val parts = rawParts
            .flatMap { it.split(',') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { part ->
                if (!isPin) {
                    part
                } else {
                    val hex = part.replace(":", "").trim().lowercase()

                    if (
                        hex.length == 64 &&
                        hex.all { it in '0'..'9' || it in 'a'..'f' }
                    ) {
                        hex
                    } else {
                        null
                    }
                }
            }
            .distinct()

        if (parts.isEmpty()) {
            tls.remove(field)
        } else {
            tls.put(field, parts.joinToString(","))
        }
    }

    private fun copyMeta(target: JSONObject, vararg sources: JSONObject?) {
        for (source in sources) {
            if (source == null) continue

            if (
                source.has("level") &&
                !source.isNull("level") &&
                !target.has("level")
            ) {
                target.put("level", intValue(source, "level"))
            }

            if (
                stringValue(target, "email").isBlank() &&
                source.has("email") &&
                !source.isNull("email")
            ) {
                val email = stringValue(source, "email")

                if (email.isNotBlank()) target.put("email", email)
            }
        }
    }

    private fun copyIfPresent(
        target: JSONObject,
        source: JSONObject,
        key: String
    ) {
        if (!source.has(key) || source.isNull(key)) return
        if (target.has(key) && !target.isNull(key)) return
        target.put(key, source.opt(key))
    }

    private fun copyPositiveInt(
        source: JSONObject,
        target: JSONObject,
        key: String
    ) {
        val value = intValue(source, key)

        if (value > 0) target.put(key, value)
    }

    private fun putStringIfBlank(
        target: JSONObject,
        key: String,
        value: String?
    ) {
        if (value.isNullOrBlank()) return
        if (stringValue(target, key).isBlank()) {
            target.put(key, value)
        }
    }

    private fun stringValue(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        return obj.opt(key)?.toString()?.trim().orEmpty()
    }

    private fun intValue(obj: JSONObject, key: String): Int {
        if (!obj.has(key) || obj.isNull(key)) return 0

        return when (val value = obj.opt(key)) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull() ?: 0
            is Boolean -> if (value) 1 else 0
            else -> 0
        }
    }

    private fun portValue(obj: JSONObject, key: String): Int {
        if (!obj.has(key) || obj.isNull(key)) return -1

        return when (val value = obj.opt(key)) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull() ?: -1
            else -> -1
        }
    }
}
