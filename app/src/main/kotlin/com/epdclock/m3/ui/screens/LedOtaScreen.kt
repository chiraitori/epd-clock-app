package com.epdclock.m3.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.epdclock.m3.ble.ConnectionState
import com.epdclock.m3.ble.GitHubReleaseClient
import com.epdclock.m3.ble.LedAlarmSchedule
import com.epdclock.m3.ble.LedEffect
import com.epdclock.m3.ble.LedStatus
import com.epdclock.m3.ble.OtaPhase
import com.epdclock.m3.ble.OtaTarget
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.protocol.EpdProtocol
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.FirmwareRelation
import com.epdclock.m3.ui.components.AppOutlinedButton
import com.epdclock.m3.ui.components.AppPrimaryButton
import com.epdclock.m3.ui.components.AppTonalButton
import com.epdclock.m3.ui.components.InfoRow
import com.epdclock.m3.ui.components.SectionCard
import com.epdclock.m3.ui.components.SelectablePillButton
import com.epdclock.m3.ui.components.StatusPill
import kotlin.math.roundToInt

private val COLOR_OPTIONS = listOf(1 to "Đỏ", 2 to "Xanh lá", 4 to "Xanh dương")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LedOtaScreen(viewModel: ClockViewModel, modifier: Modifier = Modifier) {
  val connection by viewModel.connectionState.collectAsStateWithLifecycle()
  val ledStatus by viewModel.ledStatus.collectAsStateWithLifecycle()
  val ledFeatures by viewModel.ledFeatures.collectAsStateWithLifecycle()
  val ledAlarm by viewModel.ledAlarm.collectAsStateWithLifecycle()
  val otaProgress by viewModel.otaProgress.collectAsStateWithLifecycle()
  val otaPackage by viewModel.otaPackage.collectAsStateWithLifecycle()
  val otaTarget by viewModel.otaTarget.collectAsStateWithLifecycle()
  val otaError by viewModel.otaError.collectAsStateWithLifecycle()
  val latestRelease by viewModel.latestRelease.collectAsStateWithLifecycle()
  val checkingRelease by viewModel.checkingRelease.collectAsStateWithLifecycle()
  val downloadingRelease by viewModel.downloadingRelease.collectAsStateWithLifecycle()
  val releaseError by viewModel.releaseError.collectAsStateWithLifecycle()
  val latestAppRelease by viewModel.latestAppRelease.collectAsStateWithLifecycle()
  val hasAppUpdate by viewModel.hasAppUpdate.collectAsStateWithLifecycle()
  val checkingAppRelease by viewModel.checkingAppRelease.collectAsStateWithLifecycle()
  val downloadingAppRelease by viewModel.downloadingAppRelease.collectAsStateWithLifecycle()
  val appDownloadProgress by viewModel.appDownloadProgress.collectAsStateWithLifecycle()
  val appReleaseError by viewModel.appReleaseError.collectAsStateWithLifecycle()
  val downloadedApkFile by viewModel.downloadedApkFile.collectAsStateWithLifecycle()
  val busy by viewModel.busy.collectAsStateWithLifecycle()
  val info by viewModel.deviceInfo.collectAsStateWithLifecycle()
  val clockFirmwareVersion by viewModel.firmwareVersion.collectAsStateWithLifecycle()
  val pendingOtaConfirmation by viewModel.pendingOtaConfirmation.collectAsStateWithLifecycle()

  val ready = connection == ConnectionState.READY
  val isNrf52 = info?.protocol == ProtocolType.NRF52
  val isNrf52811 = ready && viewModel.isNrf52811(info)
  val clockBuildLabel = when {
    !ready -> null
    isNrf52 -> clockFirmwareVersion?.let { "v$it" }
    else -> EpdProtocol.formatHmClockBuild(clockFirmwareVersion, isNrf52811 = isNrf52811)
      ?: "Chưa rõ (nâng ≥ v1.2.5)"
  }

  var masks by remember { mutableStateOf(setOf(2)) }
  var onTenths by remember { mutableStateOf(5f) }
  var offTenths by remember { mutableStateOf(5f) }

  var alarmEnabled by remember { mutableStateOf(false) }
  var alarmHour by remember { mutableStateOf(7) }
  var alarmMinute by remember { mutableStateOf(30) }
  var alarmMask by remember { mutableStateOf(2) }
  var editingAlarmTime by remember { mutableStateOf(false) }

  LaunchedEffect(ledAlarm) {
    alarmEnabled = ledAlarm.isEnabled
    alarmHour = ledAlarm.hour
    alarmMinute = ledAlarm.minute
    alarmMask = ledAlarm.colorA.takeIf { it in 1..7 } ?: 2
  }

  val otaPicker = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    uri?.let(viewModel::loadOtaPackage)
  }

  val mask = masks.fold(0) { acc, value -> acc or value }.coerceIn(1, 7)

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 0. Android App Self-Update from GitHub Releases
    item {
      val downloadedMatchesLatest = downloadedApkFile != null &&
        downloadedApkFile?.exists() == true &&
        latestAppRelease != null &&
        downloadedApkFile?.name == latestAppRelease?.assetName?.substringAfterLast('/')
      SectionCard(
        title = "Cập nhật ứng dụng (GitHub)",
        subtitle = "Bản hiện tại: v${viewModel.currentAppVersion} · github.com/${GitHubReleaseClient.APP_REPO}",
        icon = Icons.Rounded.PhoneAndroid,
        badgeShape = MaterialShapes.Cookie6Sided.toShape(),
        trailing = {
          latestAppRelease?.let { rel ->
            StatusPill(
              text = if (hasAppUpdate) "Mới: ${rel.tagName}" else "Đã mới nhất",
              containerColor = if (hasAppUpdate) {
                MaterialTheme.colorScheme.tertiaryContainer
              } else {
                MaterialTheme.colorScheme.secondaryContainer
              },
              contentColor = if (hasAppUpdate) {
                MaterialTheme.colorScheme.onTertiaryContainer
              } else {
                MaterialTheme.colorScheme.onSecondaryContainer
              },
            )
          }
        },
      ) {
        latestAppRelease?.let { rel ->
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = rel.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
              )
              InfoRow("File cài đặt", rel.assetName, mono = true)
              if (rel.assetSize > 0) {
                InfoRow("Dung lượng", formatBytes(rel.assetSize))
              }
              if (rel.notes.isNotBlank()) {
                HorizontalDivider()
                Text(
                  text = rel.notes.take(240),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
        if (downloadingAppRelease) {
          val pct = appDownloadProgress
          if (pct != null) {
            val animPct by animateFloatAsState(targetValue = pct, label = "appApkPct")
            LinearProgressIndicator(
              progress = { animPct },
              modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
            )
            Text(
              text = "Đang tải APK… ${(pct * 100f).roundToInt()}%",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            LinearProgressIndicator(
              modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
            )
          }
        }
        appReleaseError?.let {
          Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AppTonalButton(
            text = when {
              checkingAppRelease -> "Đang tìm…"
              latestAppRelease != null -> "Kiểm tra"
              else -> "Kiểm tra bản mới"
            },
            onClick = { viewModel.checkGitHubAppRelease(silent = false) },
            enabled = !checkingAppRelease && !downloadingAppRelease,
            icon = Icons.Rounded.CloudSync,
            loading = checkingAppRelease,
            modifier = Modifier.weight(1f),
          )
          if (latestAppRelease != null && (hasAppUpdate || downloadedMatchesLatest)) {
            AppPrimaryButton(
              text = when {
                downloadingAppRelease -> "Đang tải…"
                downloadedMatchesLatest -> "Cài đặt ngay"
                else -> "Tải & cài APK"
              },
              onClick = {
                if (downloadedMatchesLatest) viewModel.installDownloadedApk()
                else viewModel.downloadAndInstallAppUpdate()
              },
              enabled = !downloadingAppRelease,
              icon = if (downloadedMatchesLatest) Icons.Rounded.InstallMobile else Icons.Rounded.CloudDownload,
              loading = downloadingAppRelease,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    // 1. GitHub Releases Firmware OTA Card
    item {
      val remoteRelation = viewModel.compareClockBuild(latestRelease?.buildCode)
      val firmwareRepo = viewModel.firmwareRepoFor(info)
      SectionCard(
        title = "Cập nhật Firmware đồng hồ (GitHub)",
        subtitle = clockBuildLabel?.let { "Đang chạy: $it · $firmwareRepo" }
          ?: "Nguồn: github.com/$firmwareRepo",
        icon = Icons.Rounded.CloudSync,
        badgeShape = MaterialShapes.SoftBurst.toShape(),
        trailing = {
          latestRelease?.let { rel ->
            val pillText = when {
              ready && remoteRelation == FirmwareRelation.UP_TO_DATE -> "Đã mới nhất"
              ready && remoteRelation == FirmwareRelation.UPDATE_AVAILABLE -> "Mới: ${rel.tagName}"
              else -> rel.tagName
            }
            val (bg, fg) = when {
              ready && remoteRelation == FirmwareRelation.UP_TO_DATE ->
                MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
              ready && remoteRelation == FirmwareRelation.UPDATE_AVAILABLE ->
                MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
              else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
            }
            StatusPill(text = pillText, containerColor = bg, contentColor = fg)
          }
        },
      ) {
        if (latestRelease != null) {
          val rel = latestRelease!!
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = rel.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
              )
              InfoRow("File phát hành", rel.assetName, mono = true)
              if (rel.assetSize > 0) {
                InfoRow("Dung lượng", formatBytes(rel.assetSize))
              }
              if (rel.notes.isNotBlank()) {
                HorizontalDivider()
                Text(
                  text = rel.notes.take(240),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
        releaseError?.let {
          Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AppTonalButton(
            text = when {
              checkingRelease -> "Đang tìm…"
              latestRelease != null -> "Kiểm tra"
              else -> "Kiểm tra bản mới"
            },
            onClick = { viewModel.checkGitHubRelease(silent = false) },
            enabled = !checkingRelease && !downloadingRelease && !otaProgress.phase.isActive,
            icon = Icons.Rounded.CloudSync,
            loading = checkingRelease,
            modifier = Modifier.weight(1f),
          )
          if (latestRelease != null) {
            val isSameRemote = ready && remoteRelation == FirmwareRelation.UP_TO_DATE
            if (isSameRemote) {
              AppOutlinedButton(
                text = if (downloadingRelease) "Đang tải…" else "Tải lại",
                onClick = viewModel::downloadGitHubReleaseFirmware,
                enabled = !downloadingRelease && !otaProgress.phase.isActive,
                icon = Icons.Rounded.CloudDownload,
                modifier = Modifier.weight(1f),
              )
            } else {
              AppPrimaryButton(
                text = if (downloadingRelease) "Đang tải…" else "Tải về máy",
                onClick = viewModel::downloadGitHubReleaseFirmware,
                enabled = !downloadingRelease && !otaProgress.phase.isActive,
                icon = Icons.Rounded.CloudDownload,
                loading = downloadingRelease,
                modifier = Modifier.weight(1f),
              )
            }
          }
        }
      }
    }

    // 2. Offline Firmware Sources
    item {
      SectionCard(
        title = "Nguồn firmware cục bộ",
        subtitle = "Dùng bản tích hợp sẵn trong app hoặc chọn file .img / .bin / .zip từ máy.",
        icon = Icons.Rounded.Inventory2,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AppTonalButton(
            text = if (isNrf52811) "Chỉ DA14585" else "Bản sẵn có",
            onClick = viewModel::loadBundledHmClockFirmware,
            enabled = !otaProgress.phase.isActive && !isNrf52811,
            icon = Icons.Rounded.Memory,
            modifier = Modifier.weight(1f),
          )
          AppOutlinedButton(
            text = "Chọn file…",
            onClick = { otaPicker.launch(arrayOf("*/*")) },
            enabled = !otaProgress.phase.isActive,
            icon = Icons.Rounded.FolderOpen,
            modifier = Modifier.weight(1f),
          )
        }

        // Crisp 2×2 aligned target selector grid
        val targets = listOf(
          null to "Tự động",
          OtaTarget.HMCLOCK_OTA to "HMCLOCK",
          OtaTarget.DA14585_SUOTA to "DA14585 SUOTA",
          OtaTarget.NRF52_SECURE_DFU to "nRF52 DFU",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          targets.chunked(2).forEach { rowItems ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              rowItems.forEach { (target, label) ->
                SelectablePillButton(
                  label = label,
                  selected = otaTarget == target,
                  onClick = { viewModel.selectOtaTarget(target) },
                  enabled = !otaProgress.phase.isActive,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }
      }
    }

    // 3. Flash Firmware & Live Progress
    item {
      val pkgArchMismatch = ready && viewModel.isPackageArchMismatch(otaPackage, info)
      val pkgRelation = if (ready && !pkgArchMismatch && otaPackage?.target == OtaTarget.HMCLOCK_OTA) {
        viewModel.compareClockBuild(otaPackage?.buildCode)
      } else {
        FirmwareRelation.UNKNOWN
      }
      SectionCard(
        title = "Nạp firmware qua BLE (OTA)",
        subtitle = "Kênh 0xFF00 sẽ tự chuyển sang chế độ nạp và khởi động lại đồng hồ khi hoàn tất.",
        icon = Icons.Rounded.SystemUpdateAlt,
        badgeShape = MaterialShapes.Cookie4Sided.toShape(),
      ) {
        otaPackage?.let { pkg ->
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              InfoRow("Gói đã nạp", pkg.sourceName ?: "firmware", mono = true)
              InfoRow("Phiên bản gói", pkg.version ?: "—")
              if (pkg.arch != EpdProtocol.HmClockArch.UNKNOWN) {
                InfoRow("Dòng chip gói", pkg.arch.label)
              }
              if (clockBuildLabel != null) {
                InfoRow("Đang chạy", clockBuildLabel)
              }
              InfoRow("Giao thức OTA", pkg.target.name)
              InfoRow("Kích thước", formatBytes(pkg.firmwareSize))
            }
          }
          if (pkgArchMismatch) {
            Text(
              text = "Sai dòng chip! Gói ${pkg.arch.label} không tương thích với đồng hồ đang kết nối — đã khóa nút nạp để tránh brick.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          } else when (pkgRelation) {
            FirmwareRelation.UP_TO_DATE -> Text(
              text = "Đồng hồ đang chạy sẵn phiên bản này rồi — không cần nạp lại.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FirmwareRelation.DOWNGRADE -> Text(
              text = "Cảnh báo: gói này cũ hơn phiên bản đang chạy trên đồng hồ.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
            FirmwareRelation.UPDATE_AVAILABLE -> Text(
              text = "Có bản cập nhật mới hơn phiên bản trên đồng hồ.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
            )
            FirmwareRelation.UNKNOWN -> Unit
          }
        } ?: Text(
          text = "Chưa chọn gói firmware nào. Hãy tải từ GitHub Release hoặc chọn bản sẵn có ở trên.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (otaProgress.phase != OtaPhase.IDLE) {
          val targetFraction = (otaProgress.percent / 100f).coerceIn(0f, 1f)
          val animatedFraction by animateFloatAsState(targetValue = targetFraction, label = "otaProgress")
          val indeterminate =
            otaProgress.phase == OtaPhase.CONNECTING ||
              (otaProgress.phase == OtaPhase.INITIALIZING && otaProgress.percent == 0)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = phaseLabel(otaProgress.phase),
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
            )
            Text(
              text = "${otaProgress.percent}%",
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          if (indeterminate) {
            LinearProgressIndicator(
              modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            )
          } else {
            LinearProgressIndicator(
              progress = { animatedFraction },
              modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            )
          }
          Text(
            text = otaProgress.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (otaProgress.totalBytes > 0) {
            Text(
              text = "${formatBytes(otaProgress.bytesSent)} / ${formatBytes(otaProgress.totalBytes)}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        otaError?.let {
          Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          val flashEnabled = ready && otaPackage != null && !pkgArchMismatch && !otaProgress.phase.isActive && !busy
          if (pkgRelation == FirmwareRelation.UP_TO_DATE) {
            AppOutlinedButton(
              text = "Nạp lại (cùng bản)",
              onClick = { viewModel.flashFirmware() },
              enabled = flashEnabled,
              icon = Icons.Rounded.SystemUpdateAlt,
              modifier = Modifier.weight(1f),
            )
          } else {
            AppPrimaryButton(
              text = if (pkgRelation == FirmwareRelation.DOWNGRADE) "Vẫn nạp (hạ cấp)" else "Bắt đầu cập nhật",
              onClick = { viewModel.flashFirmware() },
              enabled = flashEnabled,
              icon = Icons.Rounded.SystemUpdateAlt,
              modifier = Modifier.weight(1f),
            )
          }
          if (otaProgress.phase.isActive) {
            AppOutlinedButton(
              text = "Hủy",
              onClick = viewModel::cancelFirmwareUpdate,
            )
          }
        }
      }
    }

    // 4. nRF52 LED cards — ONLY shown when connected to an nRF52 clock
    if (isNrf52) {
      item {
        SectionCard(
          title = "Hiệu ứng LED (nRF52)",
          icon = Icons.Rounded.Lightbulb,
        ) {
          val effects = listOf(LedEffect.GREEN, LedEffect.RED, LedEffect.SOS, LedEffect.POLICE, LedEffect.STOP)
          effects.chunked(2).forEach { rowEffects ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              rowEffects.forEach { effect ->
                AppTonalButton(
                  text = effect.name,
                  onClick = { viewModel.triggerLed(effect) },
                  enabled = ready && !busy,
                  icon = if (effect == LedEffect.STOP) Icons.Rounded.Stop else Icons.Rounded.Lightbulb,
                  modifier = Modifier.weight(1f),
                )
              }
              if (rowEffects.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton("Kiểm tra", onClick = viewModel::probeLed, enabled = ready && !busy, modifier = Modifier.weight(1f))
            AppOutlinedButton("Màu boot", onClick = viewModel::readBootColor, enabled = ready && !busy, modifier = Modifier.weight(1f))
            AppOutlinedButton("Báo giờ", onClick = viewModel::readHourlyChime, enabled = ready && !busy, modifier = Modifier.weight(1f))
          }
          LedStatusBlock(ledStatus, ledFeatures)
        }
      }

      item {
        SectionCard(title = "Màu LED khởi động & báo giờ (nRF52)") {
          ColorMaskRow(selected = masks) { option ->
            masks = if (option in masks) {
              if (masks.size == 1) masks else masks - option
            } else {
              masks + option
            }
          }
          Text("Bật: ${onTenths.roundToInt()} × 0.1 s", style = MaterialTheme.typography.bodySmall)
          Slider(value = onTenths, onValueChange = { onTenths = it }, valueRange = 1f..20f, steps = 18)
          Text("Tắt: ${offTenths.roundToInt()} × 0.1 s", style = MaterialTheme.typography.bodySmall)
          Slider(value = offTenths, onValueChange = { offTenths = it }, valueRange = 0f..20f, steps = 19)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppPrimaryButton(
              text = "Lưu màu boot",
              onClick = { viewModel.saveBootColor(mask, onTenths.roundToInt(), offTenths.roundToInt()) },
              enabled = ready && !busy,
              modifier = Modifier.weight(1f),
            )
            AppTonalButton(
              text = "Lưu báo giờ",
              onClick = { viewModel.saveHourlyChime(mask, onTenths.roundToInt(), offTenths.roundToInt()) },
              enabled = ready && !busy,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      item {
        SectionCard(title = "Báo thức LED (nRF52)") {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Bật báo thức LED")
            Switch(checked = alarmEnabled, onCheckedChange = { alarmEnabled = it })
          }
          AppOutlinedButton(
            text = "Giờ báo %02d:%02d".format(alarmHour, alarmMinute),
            onClick = { editingAlarmTime = true },
            modifier = Modifier.fillMaxWidth(),
          )
          ColorMaskRow(selected = setOf(alarmMask)) { option -> alarmMask = option }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppPrimaryButton(
              text = "Lưu",
              onClick = {
                viewModel.writeLedAlarm(
                  LedAlarmSchedule(
                    minuteOfDay = alarmHour * 60 + alarmMinute,
                    onceDateDays = 0,
                    mode = if (alarmEnabled) 1 else 0,
                    seconds = 5,
                    colorA = alarmMask,
                    colorB = 0,
                    colorC = 0,
                    onTenths = onTenths.roundToInt().coerceIn(1, 20),
                    offTenths = offTenths.roundToInt().coerceIn(0, 20),
                  ),
                )
              },
              enabled = ready && !busy,
              modifier = Modifier.weight(1f),
            )
            AppOutlinedButton("Đọc", onClick = viewModel::readLedAlarm, enabled = ready && !busy, modifier = Modifier.weight(1f))
            AppOutlinedButton("Xóa", onClick = viewModel::clearLedAlarm, enabled = ready && !busy, modifier = Modifier.weight(1f))
          }
        }
      }
    } else if (isNrf52811) {
      item {
        var rgbMode by remember { mutableStateOf(2) }
        var rgbAutoOff by remember { mutableStateOf(15f) }
        SectionCard(
          title = "Đèn LED RGB (nRF52811)",
          subtitle = "Tận dụng LED 3 màu trên board để báo hiệu, nháy hoặc tìm thẻ.",
          icon = Icons.Rounded.Lightbulb,
        ) {
          ColorMaskRow(selected = masks) { option ->
            masks = if (option in masks) {
              if (masks.size == 1) masks else masks - option
            } else {
              masks + option
            }
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1 to "Tĩnh", 2 to "Nháy", 3 to "Police", 4 to "SOS").forEach { (m, label) ->
              SelectablePillButton(
                label = label,
                selected = rgbMode == m,
                onClick = { rgbMode = m },
                modifier = Modifier.weight(1f),
              )
            }
          }
          Text("Nhịp bật: ${onTenths.roundToInt()} × 0.1 s · Tự tắt: ${if (rgbAutoOff.roundToInt() == 0) "Không" else "${rgbAutoOff.roundToInt()}s"}",
            style = MaterialTheme.typography.bodySmall)
          Slider(value = onTenths, onValueChange = { onTenths = it }, valueRange = 1f..20f, steps = 18)
          Slider(value = rgbAutoOff, onValueChange = { rgbAutoOff = it }, valueRange = 0f..60f, steps = 11)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppPrimaryButton(
              text = "Bật LED",
              onClick = {
                viewModel.setHmClockLed(
                  mask = mask,
                  mode = rgbMode,
                  onTenths = onTenths.roundToInt(),
                  offTenths = onTenths.roundToInt(),
                  durationSec = rgbAutoOff.roundToInt(),
                )
              },
              enabled = ready && !busy,
              icon = Icons.Rounded.Lightbulb,
              modifier = Modifier.weight(1f),
            )
            AppOutlinedButton(
              text = "Tắt LED",
              onClick = { viewModel.setHmClockLed(mask = 0, mode = 0) },
              enabled = ready && !busy,
              icon = Icons.Rounded.Stop,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }
  }

  if (editingAlarmTime) {
    TimePickerDialog(
      title = "Giờ báo thức LED",
      initialHour = alarmHour,
      initialMinute = alarmMinute,
      onDismiss = { editingAlarmTime = false },
      onConfirm = { hour, minute ->
        alarmHour = hour
        alarmMinute = minute
        editingAlarmTime = false
      },
    )
  }

  pendingOtaConfirmation?.let { pending ->
    val isDowngrade = pending.relation == FirmwareRelation.DOWNGRADE
    AlertDialog(
      onDismissRequest = viewModel::dismissPendingOtaFlash,
      title = {
        Text(if (isDowngrade) "Hạ cấp firmware đồng hồ?" else "Đồng hồ đã ở phiên bản này")
      },
      text = {
        Text(
          if (isDowngrade) {
            "Đồng hồ đang chạy ${pending.clockVersionLabel}, mới hơn gói ${pending.packageVersionLabel}. Bạn vẫn muốn nạp bản cũ hơn không?"
          } else {
            "Đồng hồ đang chạy sẵn ${pending.clockVersionLabel} trùng với gói ${pending.packageVersionLabel}. Nạp đè lặp lại sẽ làm hao bộ nhớ Flash. Bạn vẫn muốn tiếp tục?"
          },
        )
      },
      confirmButton = {
        TextButton(onClick = viewModel::confirmPendingOtaFlash) {
          Text(
            text = if (isDowngrade) "Vẫn hạ cấp" else "Vẫn nạp đè",
            color = if (isDowngrade) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
          )
        }
      },
      dismissButton = {
        TextButton(onClick = viewModel::dismissPendingOtaFlash) {
          Text("Hủy")
        }
      },
    )
  }
}

@Composable
private fun ColorMaskRow(selected: Set<Int>, onToggle: (Int) -> Unit) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    COLOR_OPTIONS.forEach { (value, label) ->
      FilterChip(
        selected = value in selected,
        onClick = { onToggle(value) },
        label = { Text(label, maxLines = 1, softWrap = false) },
      )
    }
  }
}

@Composable
private fun LedStatusBlock(status: LedStatus?, features: Int) {
  if (status == null) return
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    InfoRow("Trạng thái", status.state.toString())
    InfoRow("Hiệu ứng", "0x%02X".format(status.effect))
    InfoRow("Giá trị", status.value.toString())
    if (features != 0) {
      val labels = buildList {
        if (features and LedStatus.FEATURE_CUSTOM != 0) add("tùy chỉnh")
        if (features and LedStatus.FEATURE_TRIPLE_GROUP != 0) add("3 nhóm")
        if (features and LedStatus.FEATURE_BOOT_COLOR != 0) add("màu khởi động")
        if (features and LedStatus.FEATURE_HOURLY_CHIME != 0) add("báo giờ")
      }
      InfoRow("Tính năng", labels.joinToString(", ").ifBlank { "không" })
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(
  title: String,
  initialHour: Int,
  initialMinute: Int,
  onDismiss: () -> Unit,
  onConfirm: (Int, Int) -> Unit,
) {
  val state = rememberTimePickerState(
    initialHour = initialHour,
    initialMinute = initialMinute,
    is24Hour = true,
  )
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { TimeInput(state = state) },
    confirmButton = {
      TextButton(onClick = { onConfirm(state.hour, state.minute) }) { Text("Áp dụng") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
  )
}

private val OtaPhase.isActive: Boolean
  get() = this == OtaPhase.CONNECTING ||
    this == OtaPhase.INITIALIZING ||
    this == OtaPhase.TRANSFERRING_INIT ||
    this == OtaPhase.TRANSFERRING_FIRMWARE ||
    this == OtaPhase.VERIFYING ||
    this == OtaPhase.ACTIVATING

private fun phaseLabel(phase: OtaPhase): String = when (phase) {
  OtaPhase.IDLE -> "Sẵn sàng"
  OtaPhase.CONNECTING -> "Đang kết nối BLE"
  OtaPhase.INITIALIZING -> "Đang xóa flash & chuẩn bị"
  OtaPhase.TRANSFERRING_INIT -> "Đang gửi gói init"
  OtaPhase.TRANSFERRING_FIRMWARE -> "Đang nạp firmware"
  OtaPhase.VERIFYING -> "Đang kiểm tra"
  OtaPhase.ACTIVATING -> "Đang khởi động lại"
  OtaPhase.COMPLETED -> "Hoàn tất"
  OtaPhase.ABORTED -> "Đã hủy"
  OtaPhase.FAILED -> "Thất bại"
}

private fun formatBytes(bytes: Long): String = when {
  bytes >= 1_048_576 -> "%.2f MB".format(bytes / 1_048_576.0)
  bytes >= 1_024 -> "%.1f KB".format(bytes / 1_024.0)
  else -> "$bytes B"
}
