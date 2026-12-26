package com.wsclient

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream

data class SubscriptionUpdateResult(
    val imported: Int,
    val profiles: List<ServerProfile>,
    val removed: Int = 0
)

object SubscriptionManager {

    private const val CONNECT_TIMEOUT = 20_000
    private const val READ_TIMEOUT = 30_000
    private const val MAX_RESPONSE_SIZE = 10 * 1024 * 1024

    suspend fun update(
        context: Context,
        url: String
    ): Int = updateDetailed(context, url).imported

    suspend fun updateDetailed(
        context: Context,
        url: String
    ): SubscriptionUpdateResult =
        withContext(Dispatchers.IO) {

            require(
                url.startsWith("https://", true) ||
                    url.startsWith("http://", true)
            ) {
                "Некорректный URL подписки"
            }

            val connection = URL(url)
                .openConnection() as? HttpURLConnection
                ?: error("Не удалось создать HTTP-подключение")

            try {
                connection.apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT
                    readTimeout = READ_TIMEOUT
                    instanceFollowRedirects = true
                    useCaches = false

                    setRequestProperty(
                        "Accept",
                        "application/json, text/plain, */*"
                    )

                    setRequestProperty(
                        "Accept-Encoding",
                        "gzip"
                    )

                    SubscriptionIdentity.applyHeaders(
                        context,
                        this
                    )
                }

                val responseCode = connection.responseCode

                if (responseCode !in 200..299) {
                    val errorBody = runCatching {
                        connection.errorStream?.use {
                            readLimited(it)
                        }.orEmpty()
                    }.getOrDefault("")

                    error(
                        buildString {
                            append("Ошибка загрузки подписки: HTTP ")
                            append(responseCode)

                            if (errorBody.isNotBlank()) {
                                append("\n")
                                append(errorBody.take(500))
                            }
                        }
                    )
                }

                val input = connection.inputStream
                    ?: error("Сервер вернул пустой ответ")

                val decodedStream: InputStream =
                    if (
                        connection.contentEncoding
                            ?.contains("gzip", true) == true
                    ) {
                        GZIPInputStream(input)
                    } else {
                        input
                    }

                val body = decodedStream.use {
                    readLimited(it)
                }.trimStart('\uFEFF').trim()

                if (body.isBlank()) {
                    error("Сервер вернул пустой ответ")
                }

                val parsedProfiles = parseBody(body)

                if (parsedProfiles.isEmpty()) {
                    error("В подписке нет поддерживаемых серверов")
                }

                // Серверы, которые эта подписка отдавала в прошлый раз.
                val groupId = SubscriptionStore.idFor(url)

                val previousIds = SubscriptionStore.all(context)
                    .firstOrNull { it.id == groupId }
                    ?.profileIds
                    .orEmpty()

                // Сохраняем профили через существующее хранилище.
                ProfileStore.addAll(
                    context,
                    parsedProfiles
                )

                // Получаем уже сохранённые версии с постоянными ID.
                val storedProfiles = ProfileStore.getAll(context)
                val storedByConnection = storedProfiles.associateBy {
                    ProfileStore.storedConnectionKey(it)
                }

                val actualProfiles = parsedProfiles.mapNotNull { incoming ->
                    storedByConnection[
                        ProfileStore.connectionKey(incoming)
                    ]
                }.distinctBy { it.id }

                if (actualProfiles.isEmpty()) {
                    error("Профили разобраны, но не удалось сохранить их")
                }

                // Группа подписки связывается с импортированными профилями.
                SubscriptionStore.upsert(
                    context,
                    url,
                    actualProfiles
                )

                // Подписка могла сменить часть серверов (например, AUTO).
                // Старые, которых в ответе больше нет, удаляем, иначе они
                // остаются без группы и попадают в «Отдельные серверы».
                val currentIds = actualProfiles
                    .map { it.id }
                    .toSet()

                val staleIds = previousIds - currentIds

                val usedByOtherGroups = SubscriptionStore.all(context)
                    .filter { it.id != groupId }
                    .flatMap { it.profileIds }
                    .toSet()

                val toRemove = staleIds - usedByOtherGroups

                ProfileStore.removeAll(context, toRemove)

                SubscriptionUpdateResult(
                    imported = actualProfiles.size,
                    profiles = actualProfiles,
                    removed = toRemove.size
                )
            } finally {
                connection.disconnect()
            }
        }

    /**
     * Подписка может быть:
     *  • JSON-конфигом Xray (объект, массив объектов или массив ссылок);
     *  • plaintext-списком ссылок vless://, vmess://, trojan://, ss://,
     *    hy2://, hysteria2:// (построчно);
     *  • base64-текстом со ссылками или JSON.
     */
    private fun parseBody(rawBody: String): List<ServerProfile> {
        val body = rawBody
            .trim()
            .trimStart('\uFEFF')
            .trim()

        if (body.isEmpty()) {
            error("Сервер вернул пустой ответ")
        }

        fun tryJson(text: String): Result<List<ServerProfile>> =
            runCatching {
                XrayJsonSubscriptionParser.parse(text)
            }

        fun tryLinks(text: String): Result<List<ServerProfile>> =
            runCatching {
                val parsed = LinkListParser.parse(text)

                if (parsed.profiles.isEmpty()) {
                    error(
                        parsed.errors.firstOrNull()
                            ?: "В подписке нет поддерживаемых серверов"
                    )
                }

                parsed.profiles
            }

        if (body.startsWith("{") || body.startsWith("[")) {
            val json = tryJson(body)
            if (json.isSuccess) return json.getOrThrow()

            val links = tryLinks(body)
            if (links.isSuccess) return links.getOrThrow()

            throw IllegalStateException(
                json.exceptionOrNull()?.message
                    ?: "Не удалось разобрать JSON подписки"
            )
        }

        val directLinks = tryLinks(body)
        if (directLinks.isSuccess) return directLinks.getOrThrow()

        // Base64 может содержать как список ссылок, так и JSON.
        val decoded = LinkListParser.decodeBase64OrNull(body)
            ?.trim()
            ?.trimStart('\uFEFF')

        if (!decoded.isNullOrBlank()) {
            if (decoded.startsWith("{") || decoded.startsWith("[")) {
                val json = tryJson(decoded)
                if (json.isSuccess) return json.getOrThrow()
            }

            val decodedLinks = tryLinks(decoded)
            if (decodedLinks.isSuccess) return decodedLinks.getOrThrow()
        }

        val directError = directLinks.exceptionOrNull()?.message

        throw IllegalStateException(
            buildString {
                append("Не удалось распознать подписку")

                if (!directError.isNullOrBlank()) {
                    append(": ")
                    append(directError)
                }

                append("\nНачало ответа: ")
                append(body.take(180))
            }
        )
    }

    private fun readLimited(input: InputStream): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0

        while (true) {
            val count = input.read(buffer)

            if (count < 0) break

            total += count

            require(total <= MAX_RESPONSE_SIZE) {
                "Ответ подписки превышает 10 МБ"
            }

            output.write(buffer, 0, count)
        }

        return output.toString(
            StandardCharsets.UTF_8.name()
        )
    }
}
