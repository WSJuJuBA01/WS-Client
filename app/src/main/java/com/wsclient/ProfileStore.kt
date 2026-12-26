package com.wsclient

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object ProfileStore {
    private const val PREFS_NAME = "ws_profiles"
    private const val KEY_PROFILES = "profiles"

    /**
     * Ключ соединения не зависит от порядка ключей в JSON и от id/name.
     * Считается один раз при разборе/сравнении, чтобы не нормализовать
     * и не сортировать JSON повторно на каждую пару профилей.
     */
    internal data class ConnectionKey(
        val protocol: String,
        val address: String,
        val port: Int,
        val config: String
    )

    private var cachedRaw: String? = null
    private var cachedProfiles: List<ServerProfile> = emptyList()

    @Synchronized
    fun getAll(context: Context): List<ServerProfile> {
        val prefs = context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )
        val raw = prefs.getString(KEY_PROFILES, null)

        if (raw == null) {
            cachedRaw = null
            cachedProfiles = emptyList()
            return emptyList()
        }

        // Повторные чтения (обновление UI, пинг, импорт) не должны заново
        // разбирать и нормализовать весь JSON-массив.
        if (raw == cachedRaw) return cachedProfiles

        val array = runCatching {
            JSONArray(raw)
        }.getOrNull()

        if (array == null) {
            cachedRaw = raw
            cachedProfiles = emptyList()
            return emptyList()
        }

        val result = mutableListOf<ServerProfile>()
        val seen = HashSet<ConnectionKey>()

        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val profile = runCatching {
                decode(item)
            }.getOrNull() ?: continue

            if (seen.add(normalizedKey(profile))) {
                result += profile
            }
        }

        cachedRaw = raw
        cachedProfiles = result
        return result
    }

    @Synchronized
    fun add(
        context: Context,
        profile: ServerProfile
    ): ServerProfile {
        val profiles = getAll(context).toMutableList()
        val indexByKey = buildIndex(profiles)

        val key = connectionKey(profile)
        val index = indexByKey[key]

        val stored = if (index != null) {
            profile.copy(id = profiles[index].id)
        } else {
            profile
        }

        if (index != null) {
            profiles[index] = stored
        } else {
            indexByKey[key] = profiles.size
            profiles += stored
        }

        save(context, profiles)
        return stored
    }

    @Synchronized
    fun addAll(
        context: Context,
        incoming: List<ServerProfile>
    ) {
        if (incoming.isEmpty()) return

        val profiles = getAll(context).toMutableList()
        val indexByKey = buildIndex(profiles)

        incoming.forEach { candidate ->
            val key = connectionKey(candidate)
            val index = indexByKey[key]

            if (index != null) {
                profiles[index] = candidate.copy(
                    id = profiles[index].id
                )
            } else {
                indexByKey[key] = profiles.size
                profiles += candidate
            }
        }

        save(context, profiles)
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        save(
            context,
            getAll(context).filterNot { it.id == id }
        )
    }

    @Synchronized
    fun removeAll(context: Context, ids: Set<String>) {
        if (ids.isEmpty()) return

        save(
            context,
            getAll(context).filterNot { it.id in ids }
        )
    }

    fun sameConnection(
        a: ServerProfile,
        b: ServerProfile
    ): Boolean =
        a.protocol.equals(b.protocol, true) &&
            a.address.equals(b.address, true) &&
            a.port == b.port &&
            run {
                val rawA = a.config.toString()
                val rawB = b.config.toString()

                rawA == rawB ||
                    canonicalJson(
                        XraySchema.normalizeConfig(a.config)
                    ) == canonicalJson(
                        XraySchema.normalizeConfig(b.config)
                    )
            }

    /** Ключ соединения для произвольного профиля (конфиг нормализуется). */
    internal fun connectionKey(profile: ServerProfile): ConnectionKey =
        ConnectionKey(
            profile.protocol.lowercase(Locale.ROOT),
            profile.address.lowercase(Locale.ROOT),
            profile.port,
            canonicalJson(XraySchema.normalizeConfig(profile.config))
        )

    /**
     * Ключ для профиля из [getAll] или [save]: его конфиг уже нормализован.
     */
    internal fun storedConnectionKey(
        profile: ServerProfile
    ): ConnectionKey = normalizedKey(profile)

    private fun normalizedKey(profile: ServerProfile): ConnectionKey =
        ConnectionKey(
            profile.protocol.lowercase(Locale.ROOT),
            profile.address.lowercase(Locale.ROOT),
            profile.port,
            canonicalJson(profile.config)
        )

    private fun buildIndex(
        profiles: List<ServerProfile>
    ): HashMap<ConnectionKey, Int> {
        val indexByKey = HashMap<ConnectionKey, Int>(profiles.size * 2 + 1)
        profiles.forEachIndexed { index, profile ->
            indexByKey[normalizedKey(profile)] = index
        }
        return indexByKey
    }

    private fun canonicalJson(value: JSONObject): String =
        StringBuilder().also { appendCanonical(it, value) }.toString()

    private fun appendCanonical(
        out: StringBuilder,
        value: Any?
    ) {
        when (value) {
            is JSONObject -> {
                out.append('{')
                val keys = value.keys()
                    .asSequence()
                    .toList()
                    .sorted()
                keys.forEachIndexed { index, key ->
                    if (index > 0) out.append(',')
                    out.append(JSONObject.quote(key))
                    out.append(':')
                    appendCanonical(out, value.opt(key))
                }
                out.append('}')
            }

            is JSONArray -> {
                out.append('[')
                for (index in 0 until value.length()) {
                    if (index > 0) out.append(',')
                    appendCanonical(out, value.opt(index))
                }
                out.append(']')
            }

            null, JSONObject.NULL -> out.append("null")
            is String -> out.append(JSONObject.quote(value))
            else -> out.append(value.toString())
        }
    }

    private fun decode(item: JSONObject): ServerProfile {
        val id = item.optString("id").trim()
        val protocol = item.optString("protocol").trim()
        val address = item.optString("address").trim()
        val port = item.optInt("port", -1)

        require(
            id.isNotEmpty() &&
                protocol.isNotEmpty() &&
                address.isNotEmpty() &&
                port in 1..65535
        )

        val config = item.optJSONObject("config")
            ?: error("Missing profile config")

        val normalizedConfig = XraySchema.normalizeConfig(config)

        return ServerProfile(
            id,
            item.optString("name")
                .ifBlank { "$protocol · $address" },
            protocol,
            address,
            port,
            item.optString("rawLink", ""),
            normalizedConfig
        )
    }

    private fun save(
        context: Context,
        profiles: List<ServerProfile>
    ) {
        val storedProfiles = profiles.map { profile ->
            profile.copy(
                config = XraySchema.normalizeConfig(profile.config)
            )
        }

        val array = JSONArray()

        storedProfiles.forEach { p ->
            array.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("protocol", p.protocol)
                    put("address", p.address)
                    put("port", p.port)
                    put("rawLink", p.rawLink)
                    put("config", p.config)
                }
            )
        }

        val raw = array.toString()

        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        ).edit()
            .putString(KEY_PROFILES, raw)
            .apply()

        cachedRaw = raw
        cachedProfiles = storedProfiles
    }
}
