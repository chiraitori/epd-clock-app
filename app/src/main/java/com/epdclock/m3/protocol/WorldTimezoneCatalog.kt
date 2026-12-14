package com.epdclock.m3.protocol

import android.icu.text.TimeZoneNames
import android.icu.util.ULocale
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone as JdkTimeZone
import kotlin.math.abs

enum class WorldRegionFilter(val label: String) {
  ALL("Tất cả"),
  ASIA("Châu Á"),
  EUROPE("Châu Âu"),
  AMERICA("Châu Mỹ"),
  OCEANIA("Châu Úc"),
  AFRICA("Châu Phi"),
}

data class ResolvedWorldTimezone(
  val id: String,
  val displayName: String,
  val subtitleName: String,
  val clockLabel: String,
  val offsetFromLocalMin: Int,
  val utcOffsetSeconds: Int,
  val region: WorldRegionFilter,
  val searchIndex: String,
)

/**
 * Dynamic, zero-hardcode world timezone catalog backed by Android ICU / CLDR
 * (`android.icu.util.TimeZone`, `TimeZoneNames`, `Locale`) with pure-JDK fallback
 * for local JVM unit tests.
 */
object WorldTimezoneCatalog {

  interface MetadataProvider {
    fun canonicalId(zoneId: String): String
    fun regionCode(canonicalId: String): String?
    fun countryName(regionCode: String, locale: Locale): String
    fun exemplarLocation(canonicalId: String, locale: Locale): String?
    fun genericZoneName(canonicalId: String, locale: Locale, nowMillis: Long): String?
  }

  /** Uses Android ICU (API 24+) when on device, and gracefully falls back on JVM host tests. */
  object DefaultMetadataProvider : MetadataProvider {
    private val icuAvailable: Boolean by lazy {
      try {
        android.icu.util.TimeZone.getRegion("Asia/Tokyo")
        true
      } catch (_: Throwable) {
        false
      }
    }

    override fun canonicalId(zoneId: String): String {
      if (!icuAvailable) return zoneId
      return runCatching { android.icu.util.TimeZone.getCanonicalID(zoneId) ?: zoneId }
        .getOrDefault(zoneId)
    }

    override fun regionCode(canonicalId: String): String? {
      if (!icuAvailable) return null
      return runCatching {
        android.icu.util.TimeZone.getRegion(canonicalId)
          ?.takeIf { it.length == 2 && it != "001" && it != "ZZ" }
      }.getOrNull()
    }

    override fun countryName(regionCode: String, locale: Locale): String =
      runCatching {
        Locale.Builder().setRegion(regionCode).build().getDisplayCountry(locale)
      }.getOrDefault("")

    override fun exemplarLocation(canonicalId: String, locale: Locale): String? {
      if (!icuAvailable) return null
      return runCatching {
        val uLocale = ULocale.forLocale(locale)
        TimeZoneNames.getInstance(uLocale).getExemplarLocationName(canonicalId)
      }.getOrNull()
    }

    override fun genericZoneName(canonicalId: String, locale: Locale, nowMillis: Long): String? {
      if (!icuAvailable) return null
      return runCatching {
        val uLocale = ULocale.forLocale(locale)
        TimeZoneNames.getInstance(uLocale).getDisplayName(
          canonicalId,
          TimeZoneNames.NameType.LONG_GENERIC,
          nowMillis,
        )
      }.getOrNull() ?: runCatching {
        JdkTimeZone.getTimeZone(canonicalId).getDisplayName(false, JdkTimeZone.LONG, locale)
      }.getOrNull()
    }
  }

  fun buildAllOptions(
    localZone: ZoneId = ZoneId.systemDefault(),
    now: Instant = Instant.now(),
    provider: MetadataProvider = DefaultMetadataProvider,
  ): List<ResolvedWorldTimezone> {
    val viLocale = Locale.forLanguageTag("vi-VN")
    val enLocale = Locale.ENGLISH
    val localOffsetSec = localZone.rules.getOffset(now).totalSeconds
    val nowMs = now.toEpochMilli()

    val canonicalIds = ZoneId.getAvailableZoneIds()
      .asSequence()
      .filter { id ->
        '/' in id &&
          !id.startsWith("Etc/") &&
          !id.startsWith("SystemV/") &&
          !id.startsWith("US/") &&
          !id.startsWith("Canada/")
      }
      .map { provider.canonicalId(it) }
      .filter { id -> '/' in id && !id.startsWith("Etc/") }
      .distinct()
      .toList()

    val resolved = ArrayList<ResolvedWorldTimezone>(canonicalIds.size)
    for (canonicalId in canonicalIds) {
      val zone = runCatching { ZoneId.of(canonicalId) }.getOrNull() ?: continue
      val regionFilter = mapRegionFilter(canonicalId)
      val targetOffsetSec = zone.rules.getOffset(now).totalSeconds
      val deltaMin = ((targetOffsetSec - localOffsetSec) / 60).coerceIn(-840, 840)

      val rawCity = canonicalId.substringAfterLast('/').replace('_', ' ')
      val cityEn = provider.exemplarLocation(canonicalId, enLocale)?.takeIf { it.isNotBlank() } ?: rawCity
      val cityVi = provider.exemplarLocation(canonicalId, viLocale)?.takeIf { it.isNotBlank() } ?: cityEn

      val isoCountry = provider.regionCode(canonicalId)
      val countryVi = isoCountry?.let { provider.countryName(it, viLocale) }.orEmpty()
      val countryEn = isoCountry?.let { provider.countryName(it, enLocale) }.orEmpty()

      val zoneNameVi = provider.genericZoneName(canonicalId, viLocale, nowMs).orEmpty()
      val zoneNameEn = provider.genericZoneName(canonicalId, enLocale, nowMs).orEmpty()

      val displayName = when {
        countryVi.isNotBlank() && !countryVi.equals(cityVi, ignoreCase = true) ->
          "$cityVi · $countryVi"
        else -> cityVi
      }

      val clockLabel = EpdProtocol.truncateUtf8(cityEn.uppercase(Locale.US), 11)
      val utcStr = formatUtcOffset(targetOffsetSec)
      val deltaStr = formatDeltaOffset(deltaMin)
      val subtitleName = buildString {
        append(clockLabel)
        append(" · ")
        append(utcStr)
        if (zoneNameVi.isNotBlank()) {
          append(" · ")
          append(zoneNameVi)
        }
      }

      val searchRaw = listOf(
        cityEn,
        cityVi,
        countryVi,
        countryEn,
        isoCountry.orEmpty(),
        canonicalId,
        zoneNameVi,
        zoneNameEn,
        clockLabel,
        utcStr,
        utcStr.replace("UTC", "GMT"),
        deltaStr,
      ).joinToString(" ")

      resolved += ResolvedWorldTimezone(
        id = canonicalId,
        displayName = displayName,
        subtitleName = subtitleName,
        clockLabel = clockLabel,
        offsetFromLocalMin = deltaMin,
        utcOffsetSeconds = targetOffsetSec,
        region = regionFilter,
        searchIndex = foldSearchText(searchRaw),
      )
    }

    return resolved.sortedWith(
      compareBy<ResolvedWorldTimezone>(
        { majorLandGroup(it.id) },
        { abs(it.offsetFromLocalMin) },
        { continentSortOrder(it.id) },
        { it.displayName.lowercase(Locale.ROOT) },
      ),
    )
  }

  private fun majorLandGroup(zoneId: String): Int = when {
    zoneId.startsWith("Asia/") ||
      zoneId.startsWith("Europe/") ||
      zoneId.startsWith("America/") ||
      zoneId.startsWith("Australia/") ||
      zoneId.startsWith("Africa/") -> 0
    else -> 1
  }

  private fun continentSortOrder(zoneId: String): Int = when {
    zoneId.startsWith("Asia/") -> 0
    zoneId.startsWith("Europe/") -> 1
    zoneId.startsWith("America/") -> 2
    zoneId.startsWith("Australia/") -> 3
    zoneId.startsWith("Africa/") -> 4
    zoneId.startsWith("Pacific/") -> 5
    else -> 6
  }

  fun filterOptions(
    options: List<ResolvedWorldTimezone>,
    query: String,
    region: WorldRegionFilter = WorldRegionFilter.ALL,
  ): List<ResolvedWorldTimezone> {
    val regionScoped = if (region == WorldRegionFilter.ALL) {
      options
    } else {
      options.filter { it.region == region }
    }
    val foldedQuery = foldSearchText(query)
    if (foldedQuery.isEmpty()) return regionScoped

    val tokens = foldedQuery.split(' ').filter { it.isNotBlank() }
    if (tokens.isEmpty()) return regionScoped

    return regionScoped
      .asSequence()
      .filter { opt -> tokens.all { token -> opt.searchIndex.contains(token) } }
      .sortedWith(
        compareBy<ResolvedWorldTimezone>(
          { rankMatch(it, foldedQuery) },
          { abs(it.offsetFromLocalMin) },
          { it.displayName.lowercase(Locale.ROOT) },
        ),
      )
      .toList()
  }

  private fun rankMatch(option: ResolvedWorldTimezone, query: String): Int {
    val name = foldSearchText(option.displayName)
    val label = foldSearchText(option.clockLabel)
    return when {
      label == query || name.startsWith(query) -> 0
      name.split(' ', '·').any { it.startsWith(query) } -> 1
      name.contains(query) || label.contains(query) -> 2
      else -> 3
    }
  }

  private fun mapRegionFilter(zoneId: String): WorldRegionFilter = when {
    zoneId.startsWith("Asia/") -> WorldRegionFilter.ASIA
    zoneId.startsWith("Europe/") -> WorldRegionFilter.EUROPE
    zoneId.startsWith("America/") -> WorldRegionFilter.AMERICA
    zoneId.startsWith("Australia/") || zoneId.startsWith("Pacific/") -> WorldRegionFilter.OCEANIA
    zoneId.startsWith("Africa/") -> WorldRegionFilter.AFRICA
    else -> WorldRegionFilter.ALL
  }

  fun formatDeltaOffset(offsetMinutes: Int): String {
    if (offsetMinutes == 0) return "0h"
    val sign = if (offsetMinutes > 0) "+" else "-"
    val totalAbs = abs(offsetMinutes)
    val h = totalAbs / 60
    val m = totalAbs % 60
    return if (m == 0) "$sign${h}h" else "$sign${h}h%02dp".format(m)
  }

  fun formatUtcOffset(utcOffsetSeconds: Int): String {
    val totalMin = utcOffsetSeconds / 60
    if (totalMin == 0) return "UTC+0"
    val sign = if (totalMin > 0) "+" else "-"
    val absMin = abs(totalMin)
    val h = absMin / 60
    val m = absMin % 60
    return if (m == 0) "UTC$sign$h" else "UTC$sign$h:%02d".format(m)
  }

  fun computeWorldTime(
    baseHour: Int,
    baseMinute: Int,
    offsetMinutes: Int,
  ): Triple<Int, Int, Int> {
    var total = baseHour * 60 + baseMinute + offsetMinutes
    var dayShift = 0
    while (total < 0) {
      total += 1440
      dayShift -= 1
    }
    while (total >= 1440) {
      total -= 1440
      dayShift += 1
    }
    return Triple(total / 60, total % 60, dayShift)
  }

  fun currentLocalHourMinute(): Pair<Int, Int> {
    val now = LocalDateTime.now()
    return now.hour to now.minute
  }

  fun localUtcOffsetMinutes(localZone: ZoneId = ZoneId.systemDefault()): Int =
    localZone.rules.getOffset(Instant.now()).totalSeconds / 60

  fun estimateUtcLabelFromLocalDelta(
    offsetFromLocalMin: Int,
    localZone: ZoneId = ZoneId.systemDefault(),
  ): String {
    val utcSec = localUtcOffsetMinutes(localZone) * 60 + offsetFromLocalMin * 60
    return formatUtcOffset(utcSec)
  }

  fun foldSearchText(raw: String): String {
    val trimmed = raw.trim().lowercase(Locale.ROOT)
    if (trimmed.isEmpty()) return ""
    val nfd = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
    val sb = StringBuilder(nfd.length)
    for (ch in nfd) {
      when {
        ch == 'đ' -> sb.append('d')
        Character.getType(ch) == Character.NON_SPACING_MARK.toInt() -> Unit
        else -> sb.append(ch)
      }
    }
    return sb.toString()
  }
}
