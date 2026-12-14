package com.epdclock.m3.ble

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class GitHubFirmwareRelease(
  val tagName: String,
  val title: String,
  val notes: String,
  val publishedAt: String?,
  val assetName: String,
  val downloadUrl: String,
  val assetSize: Long,
  val htmlUrl: String?,
)

/**
 * Lightweight client for checking and downloading `hmclock.img` firmware
 * artifacts published on GitHub Releases (`chiraitori/epd-clock-fw`).
 */
object GitHubReleaseClient {

  const val DEFAULT_REPO = "chiraitori/epd-clock-fw"
  private const val USER_AGENT = "EPD-Clock-M3-Android"
  private const val CONNECT_TIMEOUT_MS = 10_000
  private const val READ_TIMEOUT_MS = 20_000
  private const val MAX_REDIRECTS = 5

  suspend fun fetchLatestRelease(repo: String = DEFAULT_REPO): GitHubFirmwareRelease =
    withContext(Dispatchers.IO) {
      val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
      val jsonText = httpGetText(apiUrl)
      parseLatestReleaseJson(jsonText)
    }

  /** Pure-Kotlin parser for GitHub `/releases/latest` JSON (runs cleanly on both Android & local JVM tests). */
  @Suppress("UNCHECKED_CAST")
  fun parseLatestReleaseJson(json: String): GitHubFirmwareRelease {
    val root = MiniJson.parse(json) as? Map<String, Any?>
      ?: throw IOException("Phản hồi GitHub Release không phải JSON hợp lệ")

    val tag = (root["tag_name"] as? String)?.takeIf { it.isNotBlank() }
      ?: throw IOException("GitHub Release không có tag_name")
    val title = (root["name"] as? String)?.takeIf { it.isNotBlank() } ?: tag
    val notes = (root["body"] as? String)?.trim().orEmpty()
    val publishedAt = (root["published_at"] as? String)?.takeIf { it.isNotBlank() }
    val htmlUrl = (root["html_url"] as? String)?.takeIf { it.isNotBlank() }
    val assets = root["assets"] as? List<*>
      ?: throw IOException("Release $tag chưa có file đính kèm nào")

    var preferred: Map<String, Any?>? = null
    var fallback: Map<String, Any?>? = null
    for (entry in assets) {
      val item = entry as? Map<String, Any?> ?: continue
      val name = (item["name"] as? String)?.lowercase() ?: continue
      val url = item["browser_download_url"] as? String ?: continue
      if (url.isBlank()) continue
      if (name == "hmclock.img") {
        preferred = item
        break
      }
      if (preferred == null && name.endsWith(".img")) {
        preferred = item
      } else if (fallback == null && name.endsWith(".bin")) {
        fallback = item
      }
    }
    val chosen = preferred ?: fallback
      ?: throw IOException("Release $tag không chứa file firmware (.img/.bin)")

    return GitHubFirmwareRelease(
      tagName = tag,
      title = title,
      notes = notes,
      publishedAt = publishedAt,
      assetName = (chosen["name"] as? String).orEmpty(),
      downloadUrl = (chosen["browser_download_url"] as? String).orEmpty(),
      assetSize = (chosen["size"] as? Number)?.toLong() ?: 0L,
      htmlUrl = htmlUrl,
    )
  }

  suspend fun downloadAsset(
    url: String,
    onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> },
  ): ByteArray = withContext(Dispatchers.IO) {
    val conn = openFollowedConnection(url, accept = "application/octet-stream")
    try {
      val code = conn.responseCode
      if (code !in 200..299) {
        throw IOException("Tải firmware thất bại (HTTP $code)")
      }
      val total = conn.contentLengthLong.coerceAtLeast(0L)
      val out = ByteArrayOutputStream(if (total in 1..262_144) total.toInt() else 65_536)
      val buf = ByteArray(8192)
      var readTotal = 0L
      conn.inputStream.use { input ->
        while (true) {
          val n = input.read(buf)
          if (n <= 0) break
          out.write(buf, 0, n)
          readTotal += n
          onProgress(readTotal, total)
        }
      }
      out.toByteArray()
    } finally {
      conn.disconnect()
    }
  }

  private fun httpGetText(url: String): String {
    val conn = openFollowedConnection(url, accept = "application/vnd.github+json")
    try {
      val code = conn.responseCode
      if (code == 404) {
        throw IOException("Chưa có bản Release nào trên GitHub ($DEFAULT_REPO)")
      }
      if (code !in 200..299) {
        throw IOException("Không kiểm tra được GitHub Release (HTTP $code)")
      }
      return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally {
      conn.disconnect()
    }
  }

  private fun openFollowedConnection(initialUrl: String, accept: String): HttpURLConnection {
    var currentUrl = initialUrl
    repeat(MAX_REDIRECTS) {
      val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        instanceFollowRedirects = false
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        setRequestProperty("User-Agent", USER_AGENT)
        setRequestProperty("Accept", accept)
      }
      val code = conn.responseCode
      if (code in intArrayOf(301, 302, 303, 307, 308)) {
        val loc = conn.getHeaderField("Location")
        conn.disconnect()
        if (loc.isNullOrBlank()) throw IOException("Redirect thiếu Location header")
        currentUrl = URL(URL(currentUrl), loc).toString()
      } else {
        return conn
      }
    }
    throw IOException("Quá nhiều lượt chuyển hướng khi tải từ GitHub")
  }
}

/** Tiny RFC-8259 JSON parser with zero Android framework dependencies. */
private class MiniJson private constructor(private val s: String) {
  private var pos = 0

  fun parseValue(): Any? {
    skipWs()
    if (pos >= s.length) throw IOException("Unexpected end of JSON")
    return when (s[pos]) {
      '{' -> parseObject()
      '[' -> parseArray()
      '"' -> parseString()
      't' -> { expect("true"); true }
      'f' -> { expect("false"); false }
      'n' -> { expect("null"); null }
      else -> parseNumber()
    }
  }

  private fun parseObject(): Map<String, Any?> {
    pos++ // '{'
    val map = LinkedHashMap<String, Any?>()
    skipWs()
    if (pos < s.length && s[pos] == '}') {
      pos++
      return map
    }
    while (true) {
      skipWs()
      val key = parseString()
      skipWs()
      if (pos >= s.length || s[pos] != ':') throw IOException("Expected ':'")
      pos++
      map[key] = parseValue()
      skipWs()
      if (pos >= s.length) throw IOException("Unterminated object")
      when (s[pos]) {
        ',' -> pos++
        '}' -> { pos++; return map }
        else -> throw IOException("Expected ',' or '}'")
      }
    }
  }

  private fun parseArray(): List<Any?> {
    pos++ // '['
    val list = ArrayList<Any?>()
    skipWs()
    if (pos < s.length && s[pos] == ']') {
      pos++
      return list
    }
    while (true) {
      list += parseValue()
      skipWs()
      if (pos >= s.length) throw IOException("Unterminated array")
      when (s[pos]) {
        ',' -> pos++
        ']' -> { pos++; return list }
        else -> throw IOException("Expected ',' or ']'")
      }
    }
  }

  private fun parseString(): String {
    if (pos >= s.length || s[pos] != '"') throw IOException("Expected '\"'")
    pos++
    val sb = StringBuilder()
    while (pos < s.length) {
      val c = s[pos++]
      when (c) {
        '"' -> return sb.toString()
        '\\' -> {
          if (pos >= s.length) throw IOException("Unterminated escape")
          when (val e = s[pos++]) {
            '"', '\\', '/' -> sb.append(e)
            'b' -> sb.append('\b')
            'f' -> sb.append('\u000C')
            'n' -> sb.append('\n')
            'r' -> sb.append('\r')
            't' -> sb.append('\t')
            'u' -> {
              if (pos + 4 > s.length) throw IOException("Bad unicode escape")
              sb.append(s.substring(pos, pos + 4).toInt(16).toChar())
              pos += 4
            }
            else -> sb.append(e)
          }
        }
        else -> sb.append(c)
      }
    }
    throw IOException("Unterminated string")
  }

  private fun parseNumber(): Number {
    val start = pos
    if (pos < s.length && s[pos] == '-') pos++
    while (pos < s.length && s[pos] in '0'..'9') pos++
    var isFloat = false
    if (pos < s.length && s[pos] == '.') {
      isFloat = true
      pos++
      while (pos < s.length && s[pos] in '0'..'9') pos++
    }
    if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
      isFloat = true
      pos++
      if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
      while (pos < s.length && s[pos] in '0'..'9') pos++
    }
    val token = s.substring(start, pos)
    return if (isFloat) token.toDouble() else token.toLong()
  }

  private fun expect(lit: String) {
    if (!s.startsWith(lit, pos)) throw IOException("Expected $lit")
    pos += lit.length
  }

  private fun skipWs() {
    while (pos < s.length && s[pos] in " \t\r\n") pos++
  }

  companion object {
    fun parse(text: String): Any? = MiniJson(text).parseValue()
  }
}
