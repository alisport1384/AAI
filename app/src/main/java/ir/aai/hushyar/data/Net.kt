package ir.aai.hushyar.data

import ir.aai.hushyar.core.HttpRequest
import ir.aai.hushyar.core.HttpResponse
import ir.aai.hushyar.core.HttpTransport
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * The one and only network egress of the app: plain HTTPS GET via HttpURLConnection.
 * No SDK, no key, no telemetry, no cookies persisted, no UA spoofing, no proxy rotation.
 * Bounded body size and hard timeouts keep a slow or hostile server from stalling the app.
 */
class HttpUrlTransport(private val maxBytes: Int = 800_000) : HttpTransport {

    override fun get(request: HttpRequest): HttpResponse =
        exchange(request, null)

    override fun post(request: HttpRequest, body: String): HttpResponse =
        exchange(request, body)

    /** Shared request skeleton for GET/POST: bounded body, honest UA, hard timeouts. */
    private fun exchange(request: HttpRequest, body: String?): HttpResponse {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
                if (body == null) {
                    requestMethod = "GET"
                } else {
                    requestMethod = "POST"
                    doOutput = true
                    if (request.headers.entries.none { it.key.equals("Content-Type", ignoreCase = true) }) {
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                }
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                for ((name, value) in request.headers) setRequestProperty(name, value)
            }
            if (body != null) {
                runCatching { connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            }
            val status = connection.responseCode
            val contentType = connection.contentType
            val stream: InputStream? = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.let { readLimited(it) }
            HttpResponse(
                url = connection.url.toString(),
                status = status,
                body = bytes?.let { decode(it, charsetOf(contentType)) } ?: "",
                contentType = contentType
            )
        } catch (t: Throwable) {
            HttpResponse(request.url, 0, "", error = t.message ?: t::class.java.simpleName)
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun readLimited(stream: InputStream): ByteArray {
        stream.use { input ->
            val out = ByteArrayOutputStream(64 * 1024)
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                val allowed = minOf(read, maxBytes - total)
                if (allowed <= 0) break
                out.write(buffer, 0, allowed)
                total += allowed
                if (total >= maxBytes) break
            }
            return out.toByteArray()
        }
    }

    private fun charsetOf(contentType: String?): String? =
        contentType?.let { Regex("(?i)charset=([\\w-]+)").find(it)?.groupValues?.get(1) }

    /**
     * v0.12 — چرا بعضی صفحه‌های فارسی «توی‌هم‌ریخته» می‌آمدند: خیلی از سایت‌های ایرانی charset را
     * فقط در `<meta>` اعلام می‌کنند، نه در سربرگ `Content-Type`. با UTF-8 خواندنِ آن‌ها متن را
     * خراب می‌کرد («ØªÛØ´Ø±Øª») و بعد جستجو «بی‌نتیجه» به نظر می‌رسید. حالا ترتیب: سربرگ، بعد
     * `<meta charset>`/`<meta http-equiv ... charset=>` در ۲ کیلوبایت اول، بعد UTF-8.
     */
    private fun decode(bytes: ByteArray, charset: String?): String {
        val fromHeader = charset?.let { runCatching { charset(it) }.getOrNull() }
        val name = fromHeader?.name() ?: sniffCharset(bytes) ?: "UTF-8"
        return runCatching { String(bytes, charset(name)) }
            .recoverCatching { String(bytes, charset("windows-1256")) }
            .getOrElse { String(bytes, Charsets.UTF_8) }
    }

    /** Reads `<meta charset=…>` / `http-equiv` from the first two kilobytes. */
    internal fun sniffCharset(bytes: ByteArray): String? {
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
        val direct = Regex("(?i)<meta[^>]+charset\\s*=\\s*[\"']?([a-z0-9_\\-]+)").find(head)
        val value = direct?.groupValues?.get(1)?.lowercase()
        return when {
            value == null -> null
            value.contains("1256") -> "windows-1256"
            value.contains("utf") -> "UTF-8"
            value.contains("8859-1") -> "ISO-8859-1"
            value == "cp1256" -> "windows-1256"
            else -> null
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 18_000
    }
}
