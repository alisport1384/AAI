package ir.aai.hushyar.data

import ir.aai.hushyar.core.HttpRequest
import ir.aai.hushyar.core.HttpResponse
import ir.aai.hushyar.core.HttpTransport
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Hugging Face GET transport with bounded redirects. A private-dataset bearer token is sent only
 * to huggingface.co; it is stripped before following the signed download redirect to the HF CDN.
 */
class HuggingFaceHttpTransport(private val maxBytes: Int = 10_000_000) : HttpTransport {
    override fun get(request: HttpRequest): HttpResponse {
        var current = runCatching { URL(request.url) }.getOrElse {
            return HttpResponse(request.url, 0, "", error = "نشانی درخواست HF نامعتبر است")
        }
        val originalHost = current.host.lowercase()
        if (!isHuggingFaceHost(originalHost)) return HttpResponse(request.url, 0, "", error = "میزبان غیرمجاز برای HF")
        var headers = request.headers.toMutableMap()
        repeat(MAX_REDIRECTS + 1) { hop ->
            var conn: HttpURLConnection? = null
            try {
                conn = (current.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = false
                    headers.forEach { (name, value) -> setRequestProperty(name, value) }
                }
                val status = conn.responseCode
                if (status in REDIRECT_CODES) {
                    if (hop >= MAX_REDIRECTS) return HttpResponse(current.toString(), status, "", error = "تعداد تغییرمسیرهای HF بیش از حد شد")
                    val location = conn.getHeaderField("Location")
                        ?: return HttpResponse(current.toString(), status, "", error = "پاسخ تغییرمسیر HF نشانی مقصد نداشت")
                    val next = URL(current, location)
                    if (next.protocol != "https" || next.userInfo != null || !isHuggingFaceHost(next.host.lowercase())) {
                        return HttpResponse(current.toString(), status, "", error = "مقصد تغییرمسیر HF امن/مجاز نیست")
                    }
                    if (!next.host.equals(current.host, ignoreCase = true)) {
                        headers = headers.filterKeys { !it.equals("Authorization", true) && !it.equals("Cookie", true) }.toMutableMap()
                    }
                    current = next
                    return@repeat
                }
                val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                val bytes = stream?.use { input ->
                    val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (total + n > maxBytes) return HttpResponse(current.toString(), status, "", error = "پاسخ HF از سقف ${maxBytes / 1_000_000}MB عبور کرد")
                        out.write(buffer, 0, n); total += n
                    }
                    out.toByteArray()
                } ?: ByteArray(0)
                val body = String(bytes, Charsets.UTF_8)
                return HttpResponse(current.toString(), status, body, conn.contentType)
            } catch (e: Exception) {
                return HttpResponse(current.toString(), 0, "", error = e.message ?: e.javaClass.simpleName)
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        return HttpResponse(current.toString(), 0, "", error = "درخواست HF ناموفق شد")
    }

    private fun isHuggingFaceHost(host: String): Boolean =
        host == "huggingface.co" || host.endsWith(".huggingface.co") || host == "hf.co" || host.endsWith(".hf.co")

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 45_000
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
