package com.epdclock.m3.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Movie
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.epdclock.m3.ble.BatteryStatus
import com.epdclock.m3.ble.BleDeviceInfo
import com.epdclock.m3.ble.BleLogEvent
import com.epdclock.m3.ble.BleManager
import com.epdclock.m3.ble.ConnectionState
import com.epdclock.m3.ble.CountdownRequest
import com.epdclock.m3.ble.DateMark
import com.epdclock.m3.ble.DeviceInfo
import com.epdclock.m3.ble.DisplayModes
import com.epdclock.m3.ble.GitHubFirmwareRelease
import com.epdclock.m3.ble.GitHubReleaseClient
import com.epdclock.m3.ble.HmClockFace
import com.epdclock.m3.ble.HmClockStatus
import com.epdclock.m3.ble.LedAlarmSchedule
import com.epdclock.m3.ble.LedEffect
import com.epdclock.m3.ble.LedPattern
import com.epdclock.m3.ble.LedStatus
import com.epdclock.m3.ble.LiveDashboardClient
import com.epdclock.m3.ble.OtaPackage
import com.epdclock.m3.ble.OtaProgress
import com.epdclock.m3.ble.OtaTarget
import com.epdclock.m3.ble.OtaManager
import com.epdclock.m3.ble.PanelSize
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.ble.SleepSchedule
import com.epdclock.m3.ble.TodoConfig
import com.epdclock.m3.ble.TodoRow
import com.epdclock.m3.ble.WeatherCity
import com.epdclock.m3.ble.WeekStart
import com.epdclock.m3.protocol.EinkCardRenderer
import com.epdclock.m3.protocol.EpdProtocol
import com.epdclock.m3.protocol.ImageProcessor
import com.epdclock.m3.protocol.ResolvedWorldTimezone
import com.epdclock.m3.protocol.VideoDecoder
import com.epdclock.m3.protocol.VietQrBuilder
import com.epdclock.m3.protocol.WorldTimezoneCatalog
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Clock face choices exposed by the Clock tab. */
enum class ClockFace(val label: String) {
  CLOCK("Clock face"),
  CALENDAR("Calendar"),
}

/** Editable countdown form plus its last known run state. */
data class CountdownUiState(
  val date: LocalDate = LocalDate.now().plusDays(1),
  val label: String = "",
  val running: Boolean = false,
)

/** Last successfully connected clock persisted for one-tap direct reconnect. */
data class SavedClockInfo(
  val address: String,
  val name: String?,
) {
  val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: address
}

/** Version comparison between the connected clock firmware and a target release/package. */
enum class FirmwareRelation { UNKNOWN, UP_TO_DATE, UPDATE_AVAILABLE, DOWNGRADE }

/** Pending confirmation when user tries to re-flash the exact same version or downgrade. */
data class PendingOtaConfirmation(
  val relation: FirmwareRelation,
  val clockVersionLabel: String,
  val packageVersionLabel: String,
)

/**
 * Application-scoped state holder for the whole Material 3 UI.
 *
 * It owns [BleManager] and [OtaManager] for the lifetime of the activity and
 * re-publishes their flows as state ready for Compose. Every device operation is
 * started on [viewModelScope] so the UI never blocks on GATT I/O.
 */
class ClockViewModel(application: Application) : AndroidViewModel(application) {

  private val ble = BleManager(application)
  private val ota = OtaManager(application)
  private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val resolver get() = getApplication<Application>().contentResolver

  // ------------------------------------------------------------ live BLE state

  val connectionState: StateFlow<ConnectionState> = ble.connectionState
  val deviceInfo: StateFlow<DeviceInfo?> = ble.deviceInfo
  val battery: StateFlow<BatteryStatus?> = ble.battery
  val scanResults: StateFlow<List<BleDeviceInfo>> = ble.scanResults
  val bleError: StateFlow<String?> = ble.lastError

  val otaProgress: StateFlow<OtaProgress> = ota.progress
  val otaError: StateFlow<String?> = ota.lastError

  private val _logs = MutableStateFlow<List<BleLogEvent>>(emptyList())
  val logs: StateFlow<List<BleLogEvent>> = _logs.asStateFlow()

  private val _scanning = MutableStateFlow(false)
  val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

  private val _clocksOnly = MutableStateFlow(true)
  val clocksOnly: StateFlow<Boolean> = _clocksOnly.asStateFlow()

  private val _busy = MutableStateFlow(false)
  val busy: StateFlow<Boolean> = _busy.asStateFlow()

  private val _savedClock = MutableStateFlow(loadSavedClock())
  val savedClock: StateFlow<SavedClockInfo?> = _savedClock.asStateFlow()

  private val _statusMessage = MutableStateFlow<String?>(null)
  val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

  // ---------------------------------------------------------------- clock state

  private val _weekStart = MutableStateFlow(WeekStart.SUNDAY)
  val weekStart: StateFlow<WeekStart> = _weekStart.asStateFlow()

  private val _clockFace = MutableStateFlow(ClockFace.CLOCK)
  val clockFace: StateFlow<ClockFace> = _clockFace.asStateFlow()

  private val _sleepSchedule = MutableStateFlow(SleepSchedule.DISABLED)
  val sleepSchedule: StateFlow<SleepSchedule> = _sleepSchedule.asStateFlow()

  private val _displayMode = MutableStateFlow<Int?>(null)
  val displayMode: StateFlow<Int?> = _displayMode.asStateFlow()

  private val _firmwareVersion = MutableStateFlow<Int?>(null)
  val firmwareVersion: StateFlow<Int?> = _firmwareVersion.asStateFlow()

  // -------------------------------------------------------------- HMCLOCK state

  private val _hmClockStatus = MutableStateFlow<HmClockStatus?>(null)
  val hmClockStatus: StateFlow<HmClockStatus?> = _hmClockStatus.asStateFlow()

  private val _hmClockFace = MutableStateFlow(HmClockFace.CLOCK)
  val hmClockFace: StateFlow<HmClockFace> = _hmClockFace.asStateFlow()

  /** Firmware has no read-back for 12/24h, so this mirrors the last toggle. */
  private val _hmClock24h = MutableStateFlow(true)
  val hmClock24h: StateFlow<Boolean> = _hmClock24h.asStateFlow()

  private val _hmEventDate = MutableStateFlow(LocalDate.now().plusDays(1))
  val hmEventDate: StateFlow<LocalDate> = _hmEventDate.asStateFlow()

  private val _hmEventTitle = MutableStateFlow("")
  val hmEventTitle: StateFlow<String> = _hmEventTitle.asStateFlow()

  private val _hmNoteDraft = MutableStateFlow("")
  val hmNoteDraft: StateFlow<String> = _hmNoteDraft.asStateFlow()

  private val _worldTzOffsetMin = MutableStateFlow(prefs.getInt(KEY_WORLD_OFFSET, 120))
  val worldTzOffsetMin: StateFlow<Int> = _worldTzOffsetMin.asStateFlow()

  private val _worldTzLabel = MutableStateFlow(
    prefs.getString(KEY_WORLD_LABEL, "TOKYO") ?: "TOKYO",
  )
  val worldTzLabel: StateFlow<String> = _worldTzLabel.asStateFlow()

  private val _worldTzDisplayName = MutableStateFlow(
    prefs.getString(KEY_WORLD_DISPLAY, "") ?: "",
  )
  val worldTzDisplayName: StateFlow<String> = _worldTzDisplayName.asStateFlow()

  private val _recentWorldTimezones = MutableStateFlow(loadRecentWorldTimezones())
  val recentWorldTimezones: StateFlow<List<ResolvedWorldTimezone>> =
    _recentWorldTimezones.asStateFlow()

  // ---------------------------------------------------------------- image state

  private val _panelSize = MutableStateFlow(PanelSize.P250x128)
  val panelSize: StateFlow<PanelSize> = _panelSize.asStateFlow()

  private val _redEnabled = MutableStateFlow(false)
  val redEnabled: StateFlow<Boolean> = _redEnabled.asStateFlow()

  private val _preview = MutableStateFlow<Bitmap?>(null)
  val preview: StateFlow<Bitmap?> = _preview.asStateFlow()

  private val _uploadProgress = MutableStateFlow(0)
  val uploadProgress: StateFlow<Int> = _uploadProgress.asStateFlow()

  private val _imageUploading = MutableStateFlow(false)
  val imageUploading: StateFlow<Boolean> = _imageUploading.asStateFlow()

  private val _uploadStatus = MutableStateFlow<String?>(null)
  val uploadStatus: StateFlow<String?> = _uploadStatus.asStateFlow()

  private val _imageCrop = MutableStateFlow(true)
  val imageCrop: StateFlow<Boolean> = _imageCrop.asStateFlow()

  private val _imageRotation = MutableStateFlow(0)
  val imageRotation: StateFlow<Int> = _imageRotation.asStateFlow()

  private val _imageZoom = MutableStateFlow(1f)
  val imageZoom: StateFlow<Float> = _imageZoom.asStateFlow()

  private val _imagePanX = MutableStateFlow(0f)
  val imagePanX: StateFlow<Float> = _imagePanX.asStateFlow()

  private val _imagePanY = MutableStateFlow(0f)
  val imagePanY: StateFlow<Float> = _imagePanY.asStateFlow()

  private val _imageContrast = MutableStateFlow(1.0f)
  val imageContrast: StateFlow<Float> = _imageContrast.asStateFlow()

  private val _imageDitherMode = MutableStateFlow(ImageProcessor.DitherMode.ATKINSON)
  val imageDitherMode: StateFlow<ImageProcessor.DitherMode> = _imageDitherMode.asStateFlow()

  private var sourceBitmap: Bitmap? = null
  private var previewJob: Job? = null

  // -------------------------------------------------------------- planner state

  private val _todos = MutableStateFlow(TodoConfig(title = "Today"))
  val todos: StateFlow<TodoConfig> = _todos.asStateFlow()

  private val _dateMarks = MutableStateFlow<List<DateMark?>>(listOf(null, null, null))
  val dateMarks: StateFlow<List<DateMark?>> = _dateMarks.asStateFlow()

  private val _quotes = MutableStateFlow(
    listOf(
      "Make today count.",
      "Small steps every day.",
      "Done is better than perfect.",
    ),
  )
  val quotes: StateFlow<List<String>> = _quotes.asStateFlow()

  private val _selectedQuote = MutableStateFlow(0)
  val selectedQuote: StateFlow<Int> = _selectedQuote.asStateFlow()

  private val _currentQuote = MutableStateFlow<String?>(null)
  val currentQuote: StateFlow<String?> = _currentQuote.asStateFlow()

  private val _countdown = MutableStateFlow(CountdownUiState())
  val countdown: StateFlow<CountdownUiState> = _countdown.asStateFlow()

  // -------------------------------------------------------------- LED/OTA state

  private val _ledStatus = MutableStateFlow<LedStatus?>(null)
  val ledStatus: StateFlow<LedStatus?> = _ledStatus.asStateFlow()

  private val _ledFeatures = MutableStateFlow(0)
  val ledFeatures: StateFlow<Int> = _ledFeatures.asStateFlow()

  private val _ledAlarm = MutableStateFlow(LedAlarmSchedule.DISABLED)
  val ledAlarm: StateFlow<LedAlarmSchedule> = _ledAlarm.asStateFlow()

  private val _otaPackage = MutableStateFlow<OtaPackage?>(null)
  val otaPackage: StateFlow<OtaPackage?> = _otaPackage.asStateFlow()

  private val _otaTarget = MutableStateFlow<OtaTarget?>(null)
  val otaTarget: StateFlow<OtaTarget?> = _otaTarget.asStateFlow()

  private val _latestRelease = MutableStateFlow<GitHubFirmwareRelease?>(null)
  val latestRelease: StateFlow<GitHubFirmwareRelease?> = _latestRelease.asStateFlow()

  private val _checkingRelease = MutableStateFlow(false)
  val checkingRelease: StateFlow<Boolean> = _checkingRelease.asStateFlow()

  private val _downloadingRelease = MutableStateFlow(false)
  val downloadingRelease: StateFlow<Boolean> = _downloadingRelease.asStateFlow()

  private val _releaseError = MutableStateFlow<String?>(null)
  val releaseError: StateFlow<String?> = _releaseError.asStateFlow()

  val currentAppVersion: String = runCatching {
    val pm = application.packageManager
    val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      pm.getPackageInfo(application.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
      @Suppress("DEPRECATION")
      pm.getPackageInfo(application.packageName, 0)
    }
    pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: "1.0.0"
  }.getOrDefault("1.0.0")

  private val _latestAppRelease = MutableStateFlow<GitHubFirmwareRelease?>(null)
  val latestAppRelease: StateFlow<GitHubFirmwareRelease?> = _latestAppRelease.asStateFlow()

  private val _hasAppUpdate = MutableStateFlow(false)
  val hasAppUpdate: StateFlow<Boolean> = _hasAppUpdate.asStateFlow()

  private val _checkingAppRelease = MutableStateFlow(false)
  val checkingAppRelease: StateFlow<Boolean> = _checkingAppRelease.asStateFlow()

  private val _downloadingAppRelease = MutableStateFlow(false)
  val downloadingAppRelease: StateFlow<Boolean> = _downloadingAppRelease.asStateFlow()

  private val _appDownloadProgress = MutableStateFlow<Float?>(null)
  val appDownloadProgress: StateFlow<Float?> = _appDownloadProgress.asStateFlow()

  private val _appReleaseError = MutableStateFlow<String?>(null)
  val appReleaseError: StateFlow<String?> = _appReleaseError.asStateFlow()

  private val _downloadedApkFile = MutableStateFlow<File?>(null)
  val downloadedApkFile: StateFlow<File?> = _downloadedApkFile.asStateFlow()

  private val _pendingOtaConfirmation = MutableStateFlow<PendingOtaConfirmation?>(null)
  val pendingOtaConfirmation: StateFlow<PendingOtaConfirmation?> = _pendingOtaConfirmation.asStateFlow()

  private val _dashboardBusy = MutableStateFlow(false)
  val dashboardBusy: StateFlow<Boolean> = _dashboardBusy.asStateFlow()

  private val _animRunning = MutableStateFlow(false)
  val animRunning: StateFlow<Boolean> = _animRunning.asStateFlow()

  private val _animStatus = MutableStateFlow<String?>(null)
  val animStatus: StateFlow<String?> = _animStatus.asStateFlow()

  private val _animProgress = MutableStateFlow<Float?>(null)
  val animProgress: StateFlow<Float?> = _animProgress.asStateFlow()

  private val _animDither = MutableStateFlow(false)
  val animDither: StateFlow<Boolean> = _animDither.asStateFlow()

  private var animJob: Job? = null
  private var scanJob: Job? = null
  private var connectJob: Job? = null
  private var otaUri: Uri? = null
  private var lastCheckedRepo: String = GitHubReleaseClient.DEFAULT_REPO
  private val autoSyncedAddresses = mutableSetOf<String>()
  private val busyCounter = AtomicInteger(0)

  init {
    checkGitHubAppRelease(silent = true)
    checkGitHubRelease(silent = true)
    viewModelScope.launch {
      ble.logEvents.collect { event ->
        _logs.update { current -> (current + event).takeLast(MAX_LOG_LINES) }
      }
    }
    viewModelScope.launch {
      ble.connectionState.collect { state ->
        if (state == ConnectionState.DISCONNECTED || state == ConnectionState.FAILED) {
          _hmClockStatus.value = null
          _pendingOtaConfirmation.value = null
          if (_animRunning.value) {
            animJob?.cancel()
            _animRunning.value = false
          }
        }
      }
    }
    viewModelScope.launch {
      ble.deviceInfo.collect { info ->
        if (info == null) return@collect
        if (info.protocol != ProtocolType.UNKNOWN) {
          saveLastClock(info.address, info.name)
        }
        info.panel?.let { _panelSize.value = it }
        info.weekStart?.let { _weekStart.value = it }
        _displayMode.value = info.displayMode
        _firmwareVersion.value = info.firmwareVersion
        if (info.protocol == ProtocolType.HMCLOCK) {
          _hmClockFace.value = HmClockFace.from(info.displayMode) ?: _hmClockFace.value
          val targetRepo = firmwareRepoFor(info)
          if (targetRepo != lastCheckedRepo) {
            _latestRelease.value = null
            _otaPackage.value = null
            _pendingOtaConfirmation.value = null
            checkGitHubRelease(silent = true)
          }
        }
      }
    }
  }

  // ------------------------------------------------------------------ helpers

  private inline fun <T> withBusyState(block: () -> T): T {
    if (busyCounter.incrementAndGet() > 0) _busy.value = true
    return try {
      block()
    } finally {
      if (busyCounter.decrementAndGet() <= 0) {
        busyCounter.set(0)
        _busy.value = false
      }
    }
  }

  private fun launchAction(block: suspend () -> Unit) {
    viewModelScope.launch {
      withBusyState {
        try {
          block()
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          _statusMessage.value = error.message ?: "Operation failed"
        }
      }
    }
  }

  fun setStatusMessage(message: String) {
    _statusMessage.value = message
  }

  fun clearStatusMessage() {
    _statusMessage.value = null
  }

  fun clearLogs() {
    _logs.value = emptyList()
  }

  // -------------------------------------------------------------------- scan

  fun setClocksOnly(enabled: Boolean) {
    _clocksOnly.value = enabled
  }

  fun scan() {
    ble.stopScan()
    scanJob?.cancel()
    scanJob = viewModelScope.launch {
      _scanning.value = true
      try {
        ble.scan(durationMs = 12_000, clocksOnly = _clocksOnly.value)
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        _statusMessage.value = error.message ?: "Scan failed"
      } finally {
        _scanning.value = false
      }
    }
  }

  fun stopScan() {
    scanJob?.cancel()
    ble.stopScan()
  }

  fun forgetSavedClock() {
    prefs.edit()
      .remove(KEY_LAST_CLOCK_ADDR)
      .remove(KEY_LAST_CLOCK_NAME)
      .apply()
    _savedClock.value = null
  }

  private fun loadSavedClock(): SavedClockInfo? {
    val address = prefs.getString(KEY_LAST_CLOCK_ADDR, null)?.takeIf { it.isNotBlank() } ?: return null
    val name = prefs.getString(KEY_LAST_CLOCK_NAME, null)?.takeIf { it.isNotBlank() }
    return SavedClockInfo(address, name)
  }

  private fun saveLastClock(address: String, name: String?) {
    val cleanName = name?.takeIf { it.isNotBlank() } ?: _savedClock.value?.takeIf { it.address == address }?.name
    prefs.edit()
      .putString(KEY_LAST_CLOCK_ADDR, address)
      .apply {
        if (cleanName != null) putString(KEY_LAST_CLOCK_NAME, cleanName)
        else remove(KEY_LAST_CLOCK_NAME)
      }
      .apply()
    _savedClock.value = SavedClockInfo(address, cleanName)
  }

  private suspend fun finishConnect(address: String, knownName: String?, timeoutMs: Long? = null) {
    if (timeoutMs != null) {
      ble.connect(address, timeoutMs = timeoutMs)
    } else {
      ble.connect(address)
    }
    saveLastClock(address, ble.deviceInfo.value?.name ?: knownName)
    ble.refreshBattery()
    syncClockStateFromDevice()
  }

  fun connect(device: BleDeviceInfo) {
    ble.stopScan()
    scanJob?.cancel()
    connectJob?.cancel()
    connectJob = viewModelScope.launch {
      withBusyState {
        try {
          finishConnect(device.address, device.name)
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          _statusMessage.value = error.message ?: "Connection failed"
        }
      }
    }
  }

  fun connect(address: String) {
    val known = ble.scanResults.value.firstOrNull { it.address == address }
    connect(known ?: BleDeviceInfo(address, null, 0))
  }

  /**
   * Two-stage quick connect:
   * 1. Tries direct GATT reconnect to the last known clock (skips BLE scan completely).
   * 2. Falls back to an early-stopping aggressive BLE scan if unseen or out of range.
   */
  fun quickConnect() {
    ble.stopScan()
    scanJob?.cancel()
    connectJob?.cancel()
    connectJob = viewModelScope.launch {
      withBusyState {
        try {
          val saved = _savedClock.value
          if (saved != null) {
            _statusMessage.value = "Đang nối nhanh tới ${saved.displayName}…"
            val directResult = runCatching {
              finishConnect(saved.address, saved.name, timeoutMs = QUICK_DIRECT_TIMEOUT_MS)
            }
            directResult.onFailure { if (it is CancellationException) throw it }
            if (directResult.isSuccess) return@withBusyState
          }

          _scanning.value = true
          _statusMessage.value = "Đang tìm đồng hồ gần bạn…"
          val results = ble.scan(
            durationMs = QUICK_SCAN_TIMEOUT_MS,
            clocksOnly = true,
            earlyMatchGraceMs = QUICK_SCAN_GRACE_MS,
          )
          _scanning.value = false
          val best = results.firstOrNull()
          if (best == null) {
            _statusMessage.value = "Không tìm thấy đồng hồ gần bạn. Hãy thử Quét BLE."
          } else {
            finishConnect(best.address, best.name)
          }
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          _statusMessage.value = error.message ?: "Kết nối nhanh thất bại"
        } finally {
          _scanning.value = false
        }
      }
    }
  }

  fun disconnect() {
    launchAction { ble.disconnect() }
  }

  fun refreshBattery() {
    launchAction { ble.refreshBattery() }
  }

  /** Reads firmware-owned settings after connect and auto-syncs clock time if unsynced or drifted. */
  private suspend fun syncClockStateFromDevice() {
    val info = ble.deviceInfo.value ?: return
    if (info.protocol == ProtocolType.HMCLOCK) {
      val status = runCatching { ble.readHmClockStatus() }.getOrNull()
      if (status != null) {
        _hmClockStatus.value = status
        if (!status.supportsRedPlane) {
          _redEnabled.value = false
        }
        val clockDt = runCatching {
          LocalDateTime.of(status.year, status.month, status.day, status.hour, status.minute, status.second)
        }.getOrNull()
        val driftSec = clockDt?.let { abs(Duration.between(it, LocalDateTime.now()).seconds) } ?: Long.MAX_VALUE
        if (!status.isSynced || driftSec > 60L) {
          runCatching {
            ble.syncTime(DisplayModes.PRESERVE_FACE)
            _hmClockStatus.value = ble.readHmClockStatus()
            _statusMessage.value = "Đã tự động đồng bộ giờ với đồng hồ"
          }
        }
      } else if (autoSyncedAddresses.add(info.address)) {
        runCatching {
          ble.syncTime(DisplayModes.PRESERVE_FACE)
          _hmClockStatus.value = ble.readHmClockStatus()
          _statusMessage.value = "Đã tự động đồng bộ giờ với đồng hồ"
        }
      }
      runCatching { ble.readHmClockBattery() }
      runCatching { _sleepSchedule.value = ble.readSleepSchedule() }
      return
    }
    if (autoSyncedAddresses.add(info.address)) {
      runCatching {
        ble.syncTime(DisplayModes.PRESERVE_FACE)
        _statusMessage.value = "Đã tự động đồng bộ giờ"
      }
    }
    if (info.protocol != ProtocolType.NRF52) return
    runCatching { ble.readSleepSchedule() }.getOrNull()?.let { _sleepSchedule.value = it }
    runCatching { ble.readLedAlarm() }.getOrNull()?.let { _ledAlarm.value = it }
  }

  // ------------------------------------------------------------------- clock

  fun syncTime() {
    launchAction {
      ble.syncTime(DisplayModes.PRESERVE_FACE)
      if (ble.deviceInfo.value?.protocol == ProtocolType.HMCLOCK) {
        runCatching { _hmClockStatus.value = ble.readHmClockStatus() }
      }
    }
  }

  fun selectClockFace(face: ClockFace) {
    _clockFace.value = face
    launchAction { ble.syncTime(clockModeFor(face)) }
  }

  private fun clockModeFor(face: ClockFace): Int {
    val protocol = ble.deviceInfo.value?.protocol
    return if (protocol == ProtocolType.DA14585) {
      if (face == ClockFace.CLOCK) 2 else 1
    } else {
      if (face == ClockFace.CLOCK) DisplayModes.CLOCK_FACE else DisplayModes.CALENDAR
    }
  }

  fun setWeekStart(weekStart: WeekStart) {
    _weekStart.value = weekStart
    launchAction {
      ble.setWeekStart(weekStart)
      ble.deviceInfo.value?.weekStart?.let { _weekStart.value = it }
    }
  }

  fun updateSleepSchedule(schedule: SleepSchedule) {
    _sleepSchedule.value = schedule
  }

  fun loadSleepSchedule() {
    launchAction { _sleepSchedule.value = ble.readSleepSchedule() }
  }

  fun saveSleepSchedule() {
    val schedule = _sleepSchedule.value
    launchAction {
      _sleepSchedule.value = ble.writeSleepSchedule(schedule)
      _statusMessage.value = "Sleep schedule saved"
    }
  }

  // --------------------------------------------------------------- HMCLOCK

  fun refreshHmClockStatus() {
    launchAction {
      _hmClockStatus.value = ble.readHmClockStatus()
      ble.refreshBattery()
    }
  }

  fun toggleHmClockFormat() {
    launchAction {
      ble.toggleHmClockFormat()
      _hmClock24h.value = !_hmClock24h.value
      _statusMessage.value = if (_hmClock24h.value) "24-hour display" else "12-hour display"
    }
  }

  fun selectHmClockFace(face: HmClockFace) {
    launchAction {
      ble.setHmClockFace(face)
      val actual = HmClockFace.from(ble.deviceInfo.value?.displayMode) ?: face
      _hmClockFace.value = actual
      _statusMessage.value = if (actual == face) {
        "Mặt: ${actual.label}"
      } else {
        "Đồng hồ đang ở ${actual.label} (cần OTA firmware 10 mặt nếu chưa lên)"
      }
    }
  }

  fun nextHmClockFace() {
    launchAction {
      ble.nextHmClockFace()
      _hmClockFace.value = HmClockFace.from(ble.deviceInfo.value?.displayMode) ?: _hmClockFace.value
      _statusMessage.value = "Mặt: ${_hmClockFace.value.label}"
    }
  }

  fun quickRefreshHmClock() {
    launchAction {
      ble.refreshHmClock()
      _statusMessage.value = "Screen refreshed"
    }
  }

  fun factoryResetHmClock() {
    launchAction {
      val resetStatus = ble.factoryResetHmClock()
      _hmClockStatus.value = resetStatus
      _hmClockFace.value = HmClockFace.CLOCK
      _hmClock24h.value = true
      _sleepSchedule.value = SleepSchedule.DISABLED
      _hmEventTitle.value = ""
      _hmNoteDraft.value = ""
      _statusMessage.value = "Đã reset trắng đồng hồ về màn hình Setup"
    }
  }

  fun calibrateHmClock() {
    launchAction {
      val delta = ble.calibrateHmClock()
      _hmClockStatus.value = ble.readHmClockStatus()
      _statusMessage.value = "Calibration applied (${delta}s)"
    }
  }

  fun updateHmEventDate(date: LocalDate) {
    _hmEventDate.value = date
  }

  fun updateHmEventTitle(title: String) {
    _hmEventTitle.value = EpdProtocol.truncateUtf8(title, EpdProtocol.HMCLOCK_EVENT_TEXT_MAX)
  }

  fun sendHmClockEvent() {
    val title = _hmEventTitle.value.trim()
    val date = _hmEventDate.value
    launchAction {
      ble.sendHmClockEvent(date, title)
      _hmClockFace.value = HmClockFace.EVENT
      _statusMessage.value = "Event sent to the clock"
    }
  }

  fun updateHmNoteDraft(text: String) {
    _hmNoteDraft.value = EpdProtocol.truncateUtf8(text, EpdProtocol.HMCLOCK_NOTE_TEXT_MAX)
  }

  fun appendHmClockNote() {
    val text = _hmNoteDraft.value
    if (text.isBlank()) return
    launchAction {
      ble.appendHmClockNote(text)
      _hmNoteDraft.value = ""
      _statusMessage.value = "Note appended"
    }
  }

  fun clearHmClockNote() {
    launchAction {
      ble.clearHmClockNote()
      _statusMessage.value = "Note cleared"
    }
  }

  fun startHmClockTimer(minutes: Int) {
    launchAction {
      ble.startHmClockTimer(minutes)
      _hmClockFace.value = HmClockFace.TIMER
      runCatching { _hmClockStatus.value = ble.readHmClockStatus() }
      _statusMessage.value = "Timer started ($minutes min)"
    }
  }

  fun pauseHmClockTimer() {
    launchAction {
      ble.pauseHmClockTimer()
      runCatching { _hmClockStatus.value = ble.readHmClockStatus() }
    }
  }

  fun stopHmClockTimer() {
    launchAction {
      ble.stopHmClockTimer()
      runCatching { _hmClockStatus.value = ble.readHmClockStatus() }
      _statusMessage.value = "Timer stopped"
    }
  }

  fun setHmClockLed(
    mask: Int,
    mode: Int,
    onTenths: Int = 3,
    offTenths: Int = 3,
    durationSec: Int = 0,
  ) {
    launchAction {
      ble.setHmClockLed(mask, mode, onTenths, offTenths, durationSec)
      _statusMessage.value = if (mode == 0) "Đã tắt LED RGB" else "Đã bật LED RGB"
    }
  }

  fun selectWorldTimezoneDraft(
    offsetMinutes: Int,
    label: String,
    displayName: String? = null,
    option: ResolvedWorldTimezone? = null,
  ) {
    val clamped = offsetMinutes.coerceIn(-840, 840)
    val cleanLabel = EpdProtocol.truncateUtf8(label.trim(), 11).ifBlank { "WORLD" }
    val cleanName = displayName?.takeIf { it.isNotBlank() } ?: cleanLabel
    _worldTzOffsetMin.value = clamped
    _worldTzLabel.value = cleanLabel
    _worldTzDisplayName.value = cleanName
    prefs.edit()
      .putInt(KEY_WORLD_OFFSET, clamped)
      .putString(KEY_WORLD_LABEL, cleanLabel)
      .putString(KEY_WORLD_DISPLAY, cleanName)
      .apply()
    val recentEntry = option?.copy(clockLabel = cleanLabel, offsetFromLocalMin = clamped)
      ?: ResolvedWorldTimezone(
        id = "custom/$cleanLabel/$clamped",
        displayName = cleanName,
        subtitleName = "$cleanLabel · ${WorldTimezoneCatalog.estimateUtcLabelFromLocalDelta(clamped)}",
        clockLabel = cleanLabel,
        offsetFromLocalMin = clamped,
        utcOffsetSeconds = (WorldTimezoneCatalog.localUtcOffsetMinutes() + clamped) * 60,
        region = com.epdclock.m3.protocol.WorldRegionFilter.ALL,
        searchIndex = "",
      )
    saveRecentWorldTimezone(recentEntry)
  }

  fun setHmClockWorldTimezone(
    offsetMinutes: Int,
    label: String,
    displayName: String? = null,
    option: ResolvedWorldTimezone? = null,
  ) {
    val clamped = offsetMinutes.coerceIn(-840, 840)
    val cleanLabel = EpdProtocol.truncateUtf8(label.trim(), 11).ifBlank { "WORLD" }
    selectWorldTimezoneDraft(clamped, cleanLabel, displayName, option)
    if (connectionState.value != ConnectionState.READY) {
      _statusMessage.value = "Đã lưu múi giờ $cleanLabel (${WorldTimezoneCatalog.formatDeltaOffset(clamped)})"
      return
    }
    launchAction {
      ble.setHmClockWorldTimezone(clamped, cleanLabel)
      _hmClockFace.value = HmClockFace.WORLD
      runCatching { _hmClockStatus.value = ble.readHmClockStatus() }
      _statusMessage.value = "Đã đặt giờ thế giới: $cleanLabel (${WorldTimezoneCatalog.formatDeltaOffset(clamped)})"
    }
  }

  private fun saveRecentWorldTimezone(entry: ResolvedWorldTimezone) {
    val updated = (listOf(entry) + _recentWorldTimezones.value)
      .distinctBy { it.clockLabel to it.offsetFromLocalMin }
      .take(MAX_RECENT_TZ)
    _recentWorldTimezones.value = updated
    val serialized = updated.joinToString("\n") {
      listOf(
        it.id.replace('|', ' ').replace('\n', ' '),
        it.displayName.replace('|', ' ').replace('\n', ' '),
        it.clockLabel.replace('|', ' ').replace('\n', ' '),
        it.offsetFromLocalMin.toString(),
      ).joinToString("|")
    }
    prefs.edit().putString(KEY_WORLD_RECENTS, serialized).apply()
  }

  private fun loadRecentWorldTimezones(): List<ResolvedWorldTimezone> {
    val raw = prefs.getString(KEY_WORLD_RECENTS, null).orEmpty()
    if (raw.isBlank()) return emptyList()
    return raw.lines().mapNotNull { line ->
      val parts = line.split('|')
      if (parts.size < 4) return@mapNotNull null
      val off = parts[3].toIntOrNull() ?: return@mapNotNull null
      ResolvedWorldTimezone(
        id = parts[0],
        displayName = parts[1],
        subtitleName = "${parts[2]} · ${WorldTimezoneCatalog.estimateUtcLabelFromLocalDelta(off)}",
        clockLabel = parts[2],
        offsetFromLocalMin = off,
        utcOffsetSeconds = (WorldTimezoneCatalog.localUtcOffsetMinutes() + off) * 60,
        region = com.epdclock.m3.protocol.WorldRegionFilter.ALL,
        searchIndex = WorldTimezoneCatalog.foldSearchText("${parts[1]} ${parts[2]}"),
      )
    }.take(MAX_RECENT_TZ)
  }

  // ------------------------------------------------------------------- image

  fun selectPanel(panel: PanelSize) {
    _panelSize.value = panel
    ble.setPanel(panel)
    if (!panelSupportsRed(panel)) {
      _redEnabled.value = false
    }
    renderPreview()
  }

  fun setImageCrop(crop: Boolean) {
    _imageCrop.value = crop
    renderPreview()
  }

  fun rotateImage90() {
    _imageRotation.value = (_imageRotation.value + 90) % 360
    renderPreview()
  }

  fun setImageZoom(zoom: Float) {
    _imageZoom.value = zoom.coerceIn(0.5f, 3f)
    renderPreview()
  }

  fun setImagePan(x: Float, y: Float) {
    _imagePanX.value = x.coerceIn(-1f, 1f)
    _imagePanY.value = y.coerceIn(-1f, 1f)
    renderPreview()
  }

  fun setImageContrast(contrast: Float) {
    _imageContrast.value = contrast.coerceIn(0.6f, 1.8f)
    renderPreview()
  }

  fun setImageDitherMode(mode: ImageProcessor.DitherMode) {
    _imageDitherMode.value = mode
    renderPreview()
  }

  fun applyImageGesture(zoomFactor: Float, panDeltaX: Float, panDeltaY: Float) {
    val newZoom = (_imageZoom.value * zoomFactor).coerceIn(0.5f, 3.0f)
    _imageZoom.value = newZoom
    // Map drag pixels to normalized [-1..1] pan; positive panX shifts image right.
    val step = 0.004f / newZoom.coerceAtLeast(0.5f)
    _imagePanX.value = (_imagePanX.value + panDeltaX * step).coerceIn(-1f, 1f)
    _imagePanY.value = (_imagePanY.value + panDeltaY * step).coerceIn(-1f, 1f)
    renderPreview()
  }

  fun resetImageTransform() {
    _imageCrop.value = true
    _imageRotation.value = 0
    _imageZoom.value = 1f
    _imagePanX.value = 0f
    _imagePanY.value = 0f
    _imageContrast.value = 1.0f
    _imageDitherMode.value = ImageProcessor.DitherMode.ATKINSON
    renderPreview()
  }

  fun setRedEnabled(enabled: Boolean) {
    _redEnabled.value = enabled && panelSupportsRed(_panelSize.value)
    renderPreview()
  }

  fun loadImage(uri: Uri) {
    viewModelScope.launch {
      try {
        val bitmap = withContext(Dispatchers.IO) {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(resolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
              decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
              // Cap ultra-high MP images to ~1280px max edge before multi-step sampling
              val maxDim = maxOf(info.size.width, info.size.height)
              if (maxDim > 1280) {
                val scale = 1280f / maxDim
                decoder.setTargetSize(
                  maxOf(1, (info.size.width * scale).toInt()),
                  maxOf(1, (info.size.height * scale).toInt()),
                )
              }
            }
          } else {
            resolver.openInputStream(uri)?.use { stream ->
              BitmapFactory.decodeStream(stream)
            }
          }
        }
        if (bitmap == null) {
          _statusMessage.value = "The selected image could not be decoded"
          return@launch
        }
        sourceBitmap = bitmap
        renderPreview()
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        _statusMessage.value = error.message ?: "Could not open the image"
      }
    }
  }

  fun reDitherPreview() {
    renderPreview()
  }

  private fun renderPreview() {
    val source = sourceBitmap ?: return
    previewJob?.cancel()
    previewJob = viewModelScope.launch {
      val panel = _panelSize.value
      val red = _redEnabled.value
      val crop = _imageCrop.value
      val rot = _imageRotation.value
      val zoom = _imageZoom.value
      val panX = _imagePanX.value
      val panY = _imagePanY.value
      val contrast = _imageContrast.value
      val mode = _imageDitherMode.value
      val rendered = withContext(Dispatchers.Default) {
        val fitted = ImageProcessor.fitToPanel(source, panel, crop, rot, zoom, panX, panY, contrast = contrast)
        val out = ImageProcessor.applyDitherMode(fitted, mode, withRed = red)
        if (out !== fitted && !fitted.isRecycled) fitted.recycle()
        out
      }
      _preview.value = rendered
    }
  }

  fun uploadImage() {
    val source = sourceBitmap
    if (source == null) {
      _statusMessage.value = "Pick an image first"
      return
    }
    val info = ble.deviceInfo.value
    val hmClock = info?.protocol == ProtocolType.HMCLOCK
    val panel = _panelSize.value
    val red = _redEnabled.value
    val crop = _imageCrop.value
    val rot = _imageRotation.value
    val zoom = _imageZoom.value
    val panX = _imagePanX.value
    val panY = _imagePanY.value
    val contrast = _imageContrast.value
    val mode = _imageDitherMode.value
    val columnMajor = panel.nrf52ColumnMajor
    viewModelScope.launch {
      _busy.value = true
      _imageUploading.value = true
      _uploadProgress.value = 0
      _uploadStatus.value = "Đang xử lý & nén ảnh…"
      try {
        val planes = withContext(Dispatchers.Default) {
          if (hmClock) {
            ImageProcessor.processHmClock(
              source = source,
              panel = panel,
              redEnabled = red,
              crop = crop,
              rotationDeg = rot,
              zoom = zoom,
              panX = panX,
              panY = panY,
              contrast = contrast,
              ditherMode = mode,
            )
          } else {
            ImageProcessor.process(
              source = source,
              panel = panel,
              redEnabled = red,
              crop = crop,
              rotationDeg = rot,
              zoom = zoom,
              panX = panX,
              panY = panY,
              columnMajor = columnMajor,
              contrast = contrast,
              ditherMode = mode,
            )
          }
        }
        val totalBytes = planes.black.size + (planes.red?.size ?: 0)
        _uploadStatus.value = "Đang truyền ảnh (${totalBytes / 1024} KB) · 0%"
        ble.uploadImage(planes, panel) { percent ->
          _uploadProgress.value = percent
          val sentBytes = (totalBytes * percent) / 100
          _uploadStatus.value = if (percent < 100) {
            "Đang truyền ảnh · $percent% ($sentBytes / $totalBytes B)"
          } else {
            "Đang hiển thị lên màn hình E-Ink… 100%"
          }
        }
        _uploadProgress.value = 100
        _uploadStatus.value = "Đã gửi xong ảnh (100%)"
        _statusMessage.value = "Image sent to the clock"
        if (hmClock) _hmClockFace.value = HmClockFace.PICTURE
      } catch (error: CancellationException) {
        _uploadStatus.value = "Đã hủy gửi ảnh"
        throw error
      } catch (error: Exception) {
        _uploadStatus.value = "Lỗi gửi ảnh: ${error.message ?: "failed"}"
        _statusMessage.value = error.message ?: "Image upload failed"
      } finally {
        _imageUploading.value = false
        _busy.value = false
      }
    }
  }

  fun applyGeneratedCard(bitmap: Bitmap, statusLabel: String, pushNow: Boolean = false) {
    sourceBitmap = bitmap
    _imageCrop.value = false
    _imageRotation.value = 0
    _imageZoom.value = 1f
    _imagePanX.value = 0f
    _imagePanY.value = 0f
    _imageContrast.value = 1f
    _imageDitherMode.value = ImageProcessor.DitherMode.THRESHOLD
    _preview.value = bitmap
    if (pushNow) {
      if (ble.isConnected) {
        uploadImage()
      } else {
        _statusMessage.value = "$statusLabel (chưa kết nối đồng hồ)"
      }
    } else {
      _statusMessage.value = statusLabel
    }
  }

  fun generateAndApplyQrCard(
    isVietQr: Boolean,
    bankBin: String,
    bankName: String,
    account: String,
    amountVnd: Long?,
    note: String,
    linkOrText: String,
    invert: Boolean,
    pushNow: Boolean,
  ) {
    val panel = _panelSize.value
    viewModelScope.launch {
      try {
        val (bmp, label) = withContext(Dispatchers.Default) {
          if (isVietQr) {
            val payload = VietQrBuilder.buildPayload(bankBin, account, amountVnd, note)
            val lines = buildList {
              add(bankName)
              add("STK: ${account.trim()}")
              if (amountVnd != null && amountVnd > 0L) {
                add("${"%,d".format(java.util.Locale.US, amountVnd)}đ")
              }
              if (note.isNotBlank()) add(note.trim())
            }
            EinkCardRenderer.renderQrCard(panel, payload, "VIETQR", lines, invert) to "Đã tạo mã VietQR $bankName"
          } else {
            val clean = linkOrText.trim().ifEmpty { "https://github.com/chiraitori" }
            EinkCardRenderer.renderQrCard(panel, clean, "MÃ QR", listOf(clean), invert) to "Đã tạo mã QR"
          }
        }
        applyGeneratedCard(bmp, label, pushNow)
      } catch (error: Exception) {
        _statusMessage.value = error.message ?: "Không tạo được mã QR"
      }
    }
  }

  fun generateAndApplyTextCard(
    title: String,
    body: String,
    centered: Boolean,
    inverted: Boolean,
    bordered: Boolean,
    pushNow: Boolean,
  ) {
    val panel = _panelSize.value
    viewModelScope.launch {
      val bmp = withContext(Dispatchers.Default) {
        EinkCardRenderer.renderTextCard(panel, title, body, centered, inverted, bordered)
      }
      applyGeneratedCard(bmp, "Đã tạo thẻ chữ E-Ink", pushNow)
    }
  }

  fun fetchAndApplyDashboard(kind: Int, city: WeatherCity, pushNow: Boolean) {
    if (_dashboardBusy.value) return
    val panel = _panelSize.value
    viewModelScope.launch {
      _dashboardBusy.value = true
      try {
        val (bmp, label) = when (kind) {
          0 -> {
            val snap = LiveDashboardClient.fetchWeather(city)
            withContext(Dispatchers.Default) {
              EinkCardRenderer.renderWeatherDashboard(panel, snap)
            } to "Đã cập nhật Thời tiết ${city.name}"
          }
          1 -> {
            val tickers = LiveDashboardClient.fetchCrypto()
            withContext(Dispatchers.Default) {
              EinkCardRenderer.renderCryptoDashboard(panel, tickers)
            } to "Đã cập nhật giá Crypto 24h"
          }
          else -> {
            val matches = LiveDashboardClient.fetchFootball()
            withContext(Dispatchers.Default) {
              EinkCardRenderer.renderFootballDashboard(panel, matches)
            } to "Đã cập nhật lịch & tỷ số bóng đá"
          }
        }
        applyGeneratedCard(bmp, label, pushNow)
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        _statusMessage.value = "Lỗi tải dữ liệu: ${error.message ?: "kiểm tra mạng"}"
      } finally {
        _dashboardBusy.value = false
      }
    }
  }

  private fun panelSupportsRed(panel: PanelSize): Boolean = when (panel) {
    PanelSize.P296x128, PanelSize.P400x300, PanelSize.P800x480 -> true
    PanelSize.P250x128 -> {
      val info = ble.deviceInfo.value
      info?.protocol == ProtocolType.HMCLOCK ||
        (info?.protocol == ProtocolType.NRF52 && info.modelId == 2)
    }
    else -> false
  }

  // ----------------------------------------------------------------- planner

  fun setTodosEnabled(enabled: Boolean) {
    _todos.update { it.copy(enabled = enabled) }
  }

  fun setTodoTitle(title: String) {
    _todos.update { it.copy(title = title.take(72)) }
  }

  fun addTodo(text: String) {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return
    _todos.update { it.copy(rows = it.rows + TodoRow(trimmed)) }
  }

  fun toggleTodo(index: Int) {
    _todos.update { config ->
      config.copy(
        rows = config.rows.mapIndexed { i, row ->
          if (i == index) row.copy(done = !row.done) else row
        },
      )
    }
  }

  fun toggleTodoRed(index: Int) {
    _todos.update { config ->
      config.copy(
        rows = config.rows.mapIndexed { i, row ->
          if (i == index) row.copy(red = !row.red) else row
        },
      )
    }
  }

  fun removeTodo(index: Int) {
    _todos.update { config ->
      config.copy(rows = config.rows.filterIndexed { i, _ -> i != index })
    }
  }

  fun loadTodos() {
    launchAction {
      val probe = ble.vnProbe()
      val stored = ble.vnRead(probe.baseAddress + 16, EpdProtocol.TODO_CONFIG_SIZE)
      _todos.value = EpdProtocol.decodeTodoConfig(stored)
      _statusMessage.value = "Task list read from the clock"
    }
  }

  fun saveTodos() {
    launchAction {
      ble.saveTodoConfig(_todos.value)
      _statusMessage.value = "Task list saved"
    }
  }

  fun updateDateMark(index: Int, mark: DateMark?) {
    _dateMarks.update { current ->
      current.mapIndexed { i, existing -> if (i == index) mark else existing }
    }
  }

  fun loadDateMarks() {
    launchAction {
      val block = ble.readDateMarks()
      val decoded = if (block == null) emptyList() else EpdProtocol.decodeDateMarks(block)
      _dateMarks.value = List(DateMark.MAX_ROWS) { decoded.getOrNull(it) }
      _statusMessage.value = "Date marks read from the clock"
    }
  }

  fun saveDateMarks() {
    val marks = _dateMarks.value.filterNotNull()
    launchAction {
      ble.saveDateMarks(marks)
      _statusMessage.value = "Date marks saved"
    }
  }

  fun selectQuote(index: Int) {
    _selectedQuote.value = index.coerceIn(0, (_quotes.value.size - 1).coerceAtLeast(0))
  }

  fun addQuote(text: String) {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return
    _quotes.update { it + trimmed }
    _selectedQuote.value = (_quotes.value.size - 1).coerceAtLeast(0)
  }

  fun removeQuote(index: Int) {
    _quotes.update { current -> current.filterIndexed { i, _ -> i != index } }
    _selectedQuote.value = _selectedQuote.value.coerceAtMost((_quotes.value.size - 1).coerceAtLeast(0))
  }

  /** Reads the quote currently shown by the clock (VNTransport opcode 14). */
  fun readQuoteFromClock() {
    launchAction {
      val reply = ble.vnRequest(EpdProtocol.VN_OP_QUOTE_READ)
      val body = EpdProtocol.vnBody(reply)
      val text = String(body, Charsets.UTF_8).trim('\u0000', ' ', '\n', '\r')
      _currentQuote.value = text.ifBlank { null }
      if (text.isNotBlank()) _statusMessage.value = "Quote read from the clock"
    }
  }

  /** Pushes the selected local quote through the VNTransport quote commit opcode. */
  fun sendQuoteToClock() {
    val quote = _quotes.value.getOrNull(_selectedQuote.value) ?: return
    launchAction {
      val bytes = quote.toByteArray(Charsets.UTF_8)
      ble.vnWriteBlob(
        bytes = bytes,
        beginOp = EpdProtocol.VN_OP_QUOTE_COMMIT,
        beginBody = EpdProtocol.vnWriteConfigBody(EpdProtocol.crc32(bytes)),
      )
      _currentQuote.value = quote
      _statusMessage.value = "Quote sent to the clock"
    }
  }

  fun updateCountdownDate(date: LocalDate) {
    _countdown.update { it.copy(date = date) }
  }

  fun updateCountdownLabel(label: String) {
    _countdown.update { it.copy(label = label.take(16)) }
  }

  fun startCountdown() {
    val state = _countdown.value
    launchAction {
      ble.startCountdown(
        CountdownRequest(
          year = state.date.year,
          month = state.date.monthValue,
          day = state.date.dayOfMonth,
          label = state.label,
        ),
      )
      _countdown.update { it.copy(running = true) }
      _statusMessage.value = "Countdown started"
    }
  }

  fun stopCountdown() {
    launchAction {
      ble.stopCountdown()
      _countdown.update { it.copy(running = false) }
      _statusMessage.value = "Countdown stopped"
    }
  }

  // --------------------------------------------------------------- LED / OTA

  fun triggerLed(effect: LedEffect, seconds: Int = 5) {
    launchAction {
      _ledStatus.value = ble.led(effect, seconds)
      if (effect == LedEffect.PROBE) {
        _ledFeatures.value = _ledStatus.value?.features ?: 0
      }
    }
  }

  fun probeLed() {
    launchAction {
      _ledStatus.value = ble.led(LedEffect.PROBE)
      _ledFeatures.value = _ledStatus.value?.features ?: 0
    }
  }

  fun readLedAlarm() {
    launchAction {
      _ledAlarm.value = ble.readLedAlarm() ?: LedAlarmSchedule.DISABLED
      _statusMessage.value = "LED alarm read from the clock"
    }
  }

  fun writeLedAlarm(alarm: LedAlarmSchedule) {
    launchAction {
      _ledAlarm.value = ble.writeLedAlarm(alarm) ?: LedAlarmSchedule.DISABLED
      _statusMessage.value = "LED alarm saved"
    }
  }

  fun clearLedAlarm() {
    writeLedAlarm(LedAlarmSchedule.DISABLED)
  }

  fun saveBootColor(mask: Int, onTenths: Int, offTenths: Int) {
    saveLedPattern(LedEffect.SAVE_BOOT_COLOR, mask, onTenths, offTenths)
  }

  fun saveHourlyChime(mask: Int, onTenths: Int, offTenths: Int) {
    saveLedPattern(LedEffect.HOURLY_CHIME, mask, onTenths, offTenths)
  }

  fun readBootColor() {
    launchAction { _ledStatus.value = ble.led(LedEffect.READ_BOOT_COLOR) }
  }

  fun readHourlyChime() {
    launchAction { _ledStatus.value = ble.led(LedEffect.READ_HOURLY_CHIME) }
  }

  private fun saveLedPattern(effect: LedEffect, mask: Int, onTenths: Int, offTenths: Int) {
    val pattern = try {
      LedPattern(
        groups = listOf(mask.coerceIn(1, 7)),
        onTenths = onTenths.coerceIn(1, 20),
        offTenths = offTenths.coerceIn(0, 20),
      )
    } catch (error: IllegalArgumentException) {
      _statusMessage.value = error.message ?: "Invalid LED pattern"
      return
    }
    launchAction {
      _ledStatus.value = ble.led(effect, seconds = 0, pattern = pattern)
      _statusMessage.value = "LED setting saved"
    }
  }

  fun selectOtaTarget(target: OtaTarget?) {
    _otaTarget.value = target
    otaUri?.let { loadOtaPackage(it) }
  }

  fun loadOtaPackage(uri: Uri) {
    otaUri = uri
    viewModelScope.launch {
      try {
        _otaPackage.value = withContext(Dispatchers.IO) {
          ota.loadPackage(uri, _otaTarget.value)
        }
        _statusMessage.value = "Firmware package loaded"
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        _statusMessage.value = error.message ?: "Could not read the firmware package"
      }
    }
  }

  fun loadBundledHmClockFirmware() {
    if (isNrf52811()) {
      _statusMessage.value = "Bản sẵn có chỉ dành cho DA14585 — hãy tải firmware nRF52811 từ GitHub."
      return
    }
    otaUri = null
    _otaTarget.value = OtaTarget.HMCLOCK_OTA
    viewModelScope.launch {
      try {
        _otaPackage.value = withContext(Dispatchers.IO) {
          ota.loadBundledHmClockPackage()
        }
        _statusMessage.value = "Đã chọn firmware tích hợp DA14585 (15 mặt đồng hồ)"
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        _statusMessage.value = error.message ?: "Không đọc được firmware tích hợp"
      }
    }
  }

  fun isNrf52811(info: DeviceInfo? = ble.deviceInfo.value): Boolean =
    info?.isNrf52811 == true

  fun isPackageArchMismatch(pkg: OtaPackage?, info: DeviceInfo? = ble.deviceInfo.value): Boolean {
    if (pkg == null || pkg.target != OtaTarget.HMCLOCK_OTA || info?.protocol != ProtocolType.HMCLOCK) {
      return false
    }
    if (pkg.arch == EpdProtocol.HmClockArch.UNKNOWN) return false
    val deviceArch = if (info.isNrf52811) {
      EpdProtocol.HmClockArch.NRF52811
    } else {
      EpdProtocol.HmClockArch.DA14585
    }
    return pkg.arch != deviceArch
  }

  fun firmwareRepoFor(info: DeviceInfo? = ble.deviceInfo.value): String =
    if (isNrf52811(info)) {
      GitHubReleaseClient.NRF52811_REPO
    } else {
      GitHubReleaseClient.DEFAULT_REPO
    }

  fun checkGitHubRelease(silent: Boolean = false) {
    if (_checkingRelease.value) return
    val isNrf = isNrf52811()
    val repo = firmwareRepoFor()
    lastCheckedRepo = repo
    viewModelScope.launch {
      _checkingRelease.value = true
      if (!silent) _releaseError.value = null
      try {
        val rel = GitHubReleaseClient.fetchLatestRelease(repo)
        _latestRelease.value = rel
        if (!silent) {
          val relBuild = rel.buildCode
          val relation = compareClockBuild(relBuild)
          val clockLabel = EpdProtocol.formatHmClockBuild(_firmwareVersion.value, isNrf52811 = isNrf)
          _statusMessage.value = when (relation) {
            FirmwareRelation.UP_TO_DATE ->
              "Đồng hồ đã ở bản mới nhất (${clockLabel ?: rel.tagName})"
            FirmwareRelation.DOWNGRADE ->
              "Đồng hồ (${clockLabel ?: ""}) đang mới hơn bản phát hành ${rel.tagName}"
            FirmwareRelation.UPDATE_AVAILABLE ->
              "Có firmware mới ${rel.tagName} (đồng hồ đang chạy ${clockLabel ?: "bản cũ"})"
            FirmwareRelation.UNKNOWN -> "Tìm thấy bản ${rel.tagName} trên GitHub"
          }
        }
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        if (!silent) {
          _releaseError.value = error.message ?: "Không kiểm tra được GitHub Release"
        }
      } finally {
        _checkingRelease.value = false
      }
    }
  }

  fun compareClockBuild(targetBuild: Int?): FirmwareRelation {
    val info = ble.deviceInfo.value
    if (info?.protocol == ProtocolType.NRF52) return FirmwareRelation.UNKNOWN
    val current = _firmwareVersion.value?.takeIf { it > 0 } ?: return FirmwareRelation.UNKNOWN
    val target = targetBuild?.takeIf { it > 0 } ?: return FirmwareRelation.UNKNOWN
    return when {
      target > current -> FirmwareRelation.UPDATE_AVAILABLE
      target == current -> FirmwareRelation.UP_TO_DATE
      else -> FirmwareRelation.DOWNGRADE
    }
  }

  fun downloadGitHubReleaseFirmware() {
    val rel = _latestRelease.value
    if (rel == null) {
      checkGitHubRelease(silent = false)
      return
    }
    if (_downloadingRelease.value) return
    otaUri = null
    _otaTarget.value = OtaTarget.HMCLOCK_OTA
    viewModelScope.launch {
      _downloadingRelease.value = true
      _releaseError.value = null
      try {
        val isNrf = isNrf52811()
        val bytes = GitHubReleaseClient.downloadAsset(rel.downloadUrl)
        _otaPackage.value = withContext(Dispatchers.IO) {
          ota.parseHmClockReleaseBytes(
            bytes = bytes,
            sourceName = rel.assetName,
            versionLabel = "GitHub ${rel.tagName}",
            buildCodeHint = rel.buildCode,
            isNrf52811 = isNrf,
          )
        }
        _statusMessage.value = "Đã tải ${rel.assetName} (${rel.tagName}) — sẵn sàng nạp OTA"
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        val msg = error.message ?: "Tải firmware từ GitHub thất bại"
        _releaseError.value = msg
        _statusMessage.value = msg
      } finally {
        _downloadingRelease.value = false
      }
    }
  }

  fun checkGitHubAppRelease(silent: Boolean = false) {
    if (_checkingAppRelease.value) return
    viewModelScope.launch {
      _checkingAppRelease.value = true
      if (!silent) _appReleaseError.value = null
      try {
        val rel = GitHubReleaseClient.fetchLatestAppRelease()
        _latestAppRelease.value = rel
        val newer = GitHubReleaseClient.isNewerVersion(rel.tagName, currentAppVersion)
        _hasAppUpdate.value = newer
        if (!silent) {
          _statusMessage.value = if (newer) {
            "Có bản cập nhật app ${rel.tagName} trên GitHub"
          } else {
            "Ứng dụng đang ở bản mới nhất (v$currentAppVersion)"
          }
        }
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        if (!silent) {
          _appReleaseError.value = error.message ?: "Không kiểm tra được bản cập nhật ứng dụng"
        }
      } finally {
        _checkingAppRelease.value = false
      }
    }
  }

  fun downloadAndInstallAppUpdate() {
    val rel = _latestAppRelease.value
    if (rel == null) {
      checkGitHubAppRelease(silent = false)
      return
    }
    if (_downloadingAppRelease.value) return
    viewModelScope.launch {
      _downloadingAppRelease.value = true
      _appDownloadProgress.value = 0f
      _appReleaseError.value = null
      try {
        val app = getApplication<Application>()
        val safeName = rel.assetName.substringAfterLast('/').ifBlank { "epd-clock-m3-${rel.tagName}.apk" }
        val destFile = File(File(app.cacheDir, "updates"), safeName)
        val expectedSize = rel.assetSize.coerceAtLeast(0L)
        val downloaded = GitHubReleaseClient.downloadAssetToFile(rel.downloadUrl, destFile) { read, total ->
          val denom = if (total > 0L) total else expectedSize
          _appDownloadProgress.value = if (denom > 0L) (read.toFloat() / denom.toFloat()).coerceIn(0f, 1f) else null
        }
        _downloadedApkFile.value = downloaded
        _appDownloadProgress.value = 1f
        installDownloadedApk()
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        val msg = error.message ?: "Tải file APK thất bại"
        _appReleaseError.value = msg
        _statusMessage.value = msg
      } finally {
        _downloadingAppRelease.value = false
      }
    }
  }

  fun installDownloadedApk() {
    val apkFile = _downloadedApkFile.value
    if (apkFile == null || !apkFile.exists()) {
      downloadAndInstallAppUpdate()
      return
    }
    val app = getApplication<Application>()
    if (!app.packageManager.canRequestPackageInstalls()) {
      runCatching {
        val intent = Intent(
          Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
          Uri.parse("package:${app.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
      }
      _statusMessage.value = "Bật 'Cho phép từ nguồn này' rồi quay lại bấm Cài đặt ngay."
      return
    }
    runCatching {
      val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", apkFile)
      val installIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      app.startActivity(installIntent)
    }.onFailure { err ->
      val msg = err.message ?: "Không mở được trình cài đặt APK"
      _appReleaseError.value = msg
      _statusMessage.value = msg
    }
  }

  fun flashFirmware(force: Boolean = false) {
    val pkg = _otaPackage.value
    val info = ble.deviceInfo.value
    val address = info?.address
    if (pkg == null) {
      _statusMessage.value = "Chọn gói firmware trước khi nạp"
      return
    }
    if (address == null) {
      _statusMessage.value = "Kết nối đồng hồ trước khi cập nhật"
      return
    }
    if (isPackageArchMismatch(pkg, info)) {
      val targetLabel = if (info.isNrf52811) "nRF52811" else "DA14585"
      _statusMessage.value =
        "Sai dòng chip! Gói này dành cho ${pkg.arch.label}, không thể nạp lên đồng hồ $targetLabel."
      return
    }
    val isNrf = isNrf52811(info)
    if (!force && pkg.target == OtaTarget.HMCLOCK_OTA) {
      val relation = compareClockBuild(pkg.buildCode)
      if (relation == FirmwareRelation.UP_TO_DATE || relation == FirmwareRelation.DOWNGRADE) {
        val clockVer = EpdProtocol.formatHmClockBuild(_firmwareVersion.value, isNrf52811 = isNrf)
          ?: "build #${_firmwareVersion.value}"
        val pkgVer = pkg.version
          ?: EpdProtocol.formatHmClockBuild(pkg.buildCode, isNrf52811 = isNrf)
          ?: (pkg.sourceName ?: "gói OTA")
        _pendingOtaConfirmation.value = PendingOtaConfirmation(
          relation = relation,
          clockVersionLabel = clockVer,
          packageVersionLabel = pkgVer,
        )
        return
      }
    }
    _pendingOtaConfirmation.value = null
    val knownName = info.name
    viewModelScope.launch {
      withBusyState {
        try {
          if (pkg.target == OtaTarget.HMCLOCK_OTA) {
            // HMCLOCK OTA shares the 0xFF00 service with the app link, so the
            // normal connection has to be released before the updater connects.
            _statusMessage.value = "Đang giải phóng kênh BLE để nạp OTA…"
            runCatching { ble.disconnect() }
            delay(450)
          }
          ota.flash(address, pkg)
          if (pkg.target == OtaTarget.HMCLOCK_OTA) {
            _statusMessage.value = "Nạp OTA xong! Đang chờ đồng hồ khởi động lại để nối lại…"
            delay(2_600)
            val reconnected = runCatching {
              finishConnect(address, knownName, timeoutMs = 10_000L)
            }
            if (reconnected.isSuccess) {
              val updatedVer = EpdProtocol.formatHmClockBuild(
                ble.deviceInfo.value?.firmwareVersion,
                isNrf52811 = isNrf52811(),
              )
              _statusMessage.value = if (updatedVer != null) {
                "Cập nhật xong & đã nối lại ($updatedVer)"
              } else {
                "Cập nhật xong & đã nối lại đồng hồ"
              }
            } else {
              _statusMessage.value = "Cập nhật xong! Nhấn Kết nối nhanh để kết nối lại."
            }
          }
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          _statusMessage.value = error.message ?: "Cập nhật firmware thất bại"
        }
      }
    }
  }

  fun confirmPendingOtaFlash() {
    _pendingOtaConfirmation.value = null
    flashFirmware(force = true)
  }

  fun dismissPendingOtaFlash() {
    _pendingOtaConfirmation.value = null
  }

  fun cancelFirmwareUpdate() {
    ota.cancel()
    setStatusMessage("Firmware update cancelled")
  }

  // ------------------------------------------------------- Animation streaming

  fun setAnimDither(enabled: Boolean) {
    _animDither.value = enabled
  }

  fun startGifAnimation(uri: Uri, fps: Int = 4) {
    if (ble.deviceInfo.value?.protocol != ProtocolType.HMCLOCK) {
      _statusMessage.value = "Chế độ Animation cần kết nối HMCLOCK"
      return
    }
    if (isNrf52811()) {
      _statusMessage.value = "Đồng hồ nRF52811 hiện chưa hỗ trợ stream Video/GIF — hãy gửi ảnh tĩnh."
      return
    }
    val panel = _panelSize.value
    val dither = _animDither.value
    val crop = _imageCrop.value
    animJob?.cancel()
    animJob = viewModelScope.launch {
      _animRunning.value = true
      _animProgress.value = null
      _animStatus.value = "Đang mở Video / GIF…"
      var failed = false
      val channel = Channel<ByteArray>(capacity = 32)
      val stepMs = (1000L / fps.coerceIn(1, 12)).coerceAtLeast(80L)
      var producer: Job? = null
      try {
        val app = getApplication<Application>()
        val probe = withContext(Dispatchers.IO) {
          val mime = app.contentResolver.getType(uri)?.lowercase() ?: ""
          val header = app.contentResolver.openInputStream(uri)?.use { stream ->
            ByteArray(6).also { buf -> stream.read(buf) }
          } ?: ByteArray(0)
          val isGif = header.size >= 6 && String(header, Charsets.US_ASCII).let { it == "GIF87a" || it == "GIF89a" }
          val durMs = if (!isGif && (mime.startsWith("video/") || VideoDecoder.probeDurationMs(app, uri) > 0L)) {
            VideoDecoder.probeDurationMs(app, uri)
          } else {
            -1L
          }
          isGif to durMs
        }
        val (isGif, durMs) = probe
        val isVideo = !isGif && durMs >= 0L
        val title = if (isVideo) "Video Stream" else "GIF Stream"
        val totalHint = if (isVideo && durMs > 0L) (durMs / stepMs).toInt().coerceAtLeast(1) else null

        producer = launch(Dispatchers.Default) {
          var decodeErr: Throwable? = null
          try {
            if (isVideo) {
              VideoDecoder.streamPackedFrames(
                context = app,
                uri = uri,
                panel = panel,
                stepMs = stepMs,
                dither = dither,
                crop = crop,
                maxFrames = 3600,
              ) { plane, _ ->
                channel.send(plane)
              }
            } else {
              streamGifToChannel(uri, panel, dither, crop, stepMs, channel)
            }
          } catch (t: CancellationException) {
            throw t
          } catch (t: Throwable) {
            decodeErr = t
          } finally {
            channel.close(decodeErr)
          }
        }

        ble.streamHmClockAnimationLive(
          frames = channel,
          totalHint = totalHint,
          fps = fps,
          cleanEvery = 25,
          loop = true,
        ) { idx, total, bytes ->
          val cur = idx + 1
          val safeTotal = total.coerceAtLeast(1)
          _animProgress.value = (cur.toFloat() / safeTotal).coerceIn(0f, 1f)
          val pct = ((cur * 100) / safeTotal).coerceIn(0, 100)
          _animStatus.value = "$title · Khung $cur/$total ($pct%) · $bytes B RLE"
        }
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        failed = true
        _animStatus.value = "Lỗi animation: ${error.message}"
        _statusMessage.value = error.message ?: "Animation failed"
      } finally {
        producer?.cancel()
        channel.close()
        _animRunning.value = false
        _animProgress.value = null
        if (!failed) {
          _animStatus.value = "Đã dừng animation"
        }
      }
    }
  }

  fun stopAnimation() {
    animJob?.cancel()
    animJob = null
    _animRunning.value = false
    _animProgress.value = null
    _animStatus.value = "Đang dừng animation..."
  }

  private fun streamGifToChannel(
    uri: Uri,
    panel: PanelSize,
    dither: Boolean,
    crop: Boolean,
    stepMs: Long,
    channel: Channel<ByteArray>,
  ) {
    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
      ?: throw IllegalStateException("Không mở được file GIF")
    var emitted = 0
    var reusableBmp: Bitmap? = null
    var accMs = stepMs.toInt()
    val stepInt = stepMs.toInt().coerceAtLeast(60)
    val maxOutputFrames = 3600
    try {
      com.epdclock.m3.protocol.GifDecoder.streamRaw(bytes) { w, h, pixels, delayMs ->
        accMs += delayMs.coerceAtLeast(20)
        if (accMs >= stepInt) {
          accMs = 0
          val bmp = reusableBmp?.takeIf { !it.isRecycled && it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
              reusableBmp?.recycle()
              reusableBmp = it
            }
          bmp.setPixels(pixels, 0, w, 0, 0, w, h)
          val plane = ImageProcessor.processHmClock(bmp, panel, redEnabled = false, crop = crop, dither = dither).black
          runBlocking(Dispatchers.IO) { channel.send(plane) }
          emitted++
        }
        emitted < maxOutputFrames
      }
    } finally {
      reusableBmp?.takeIf { !it.isRecycled }?.recycle()
    }
    if (emitted > 0) return

    @Suppress("DEPRECATION")
    val movie = Movie.decodeByteArray(bytes, 0, bytes.size)
      ?: throw IllegalStateException("File không phải GIF hoặc Video hợp lệ")
    val duration = movie.duration().coerceAtLeast(100)
    val maxFrames = 3600
    val actualStep = maxOf(stepInt, duration / maxFrames)
    val bmp = Bitmap.createBitmap(panel.width, panel.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val mw = movie.width().coerceAtLeast(1).toFloat()
    val mh = movie.height().coerceAtLeast(1).toFloat()
    val scale = if (crop) maxOf(panel.width / mw, panel.height / mh) else minOf(panel.width / mw, panel.height / mh)
    val dx = (panel.width - mw * scale) / 2f
    val dy = (panel.height - mh * scale) / 2f
    var t = 0
    try {
      while (t < duration && emitted < maxFrames) {
        canvas.drawColor(Color.WHITE)
        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        movie.setTime(t)
        movie.draw(canvas, 0f, 0f)
        canvas.restore()
        val plane = ImageProcessor.processHmClock(bmp, panel, redEnabled = false, crop = true, dither = dither).black
        runBlocking(Dispatchers.IO) { channel.send(plane) }
        emitted++
        t += actualStep
      }
    } finally {
      bmp.recycle()
    }
    if (emitted == 0) throw IllegalStateException("GIF không có frame nào")
  }

  override fun onCleared() {
    super.onCleared()
    animJob?.cancel()
    runCatching { ble.close() }
    runCatching { ota.close() }
  }

  private companion object {
    const val MAX_LOG_LINES = 300
    const val PREFS_NAME = "epd_clock_prefs"
    const val KEY_LAST_CLOCK_ADDR = "last_clock_address"
    const val KEY_LAST_CLOCK_NAME = "last_clock_name"
    const val QUICK_DIRECT_TIMEOUT_MS = 4_500L
    const val QUICK_SCAN_TIMEOUT_MS = 8_000L
    const val QUICK_SCAN_GRACE_MS = 450L
    const val KEY_WORLD_OFFSET = "world_tz_offset_min"
    const val KEY_WORLD_LABEL = "world_tz_label"
    const val KEY_WORLD_DISPLAY = "world_tz_display_name"
    const val KEY_WORLD_RECENTS = "world_tz_recents"
    const val MAX_RECENT_TZ = 6
  }
}
