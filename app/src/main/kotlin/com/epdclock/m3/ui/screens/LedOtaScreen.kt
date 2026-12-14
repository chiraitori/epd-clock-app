package com.epdclock.m3.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.text.style.TextOverflow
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
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.components.InfoRow
import com.epdclock.m3.ui.components.SectionCard
import com.epdclock.m3.ui.components.StatusPill
import kotlin.math.roundToInt

private val COLOR_OPTIONS = listOf(1 to "Đỏ", 2 to "Xanh lá", 4 to "Xanh dương")

@OptIn(ExperimentalMaterial3Api::class)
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
  val busy by viewModel.busy.collectAsStateWithLifecycle()
  val info by viewModel.deviceInfo.collectAsStateWithLifecycle()

  val ready = connection == ConnectionState.READY
  val isNrf52 = info?.protocol == ProtocolType.NRF52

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
    // 1. GitHub Releases OTA Card (Primary!)
    item {
      SectionCard(
        title = "Cập nhật từ GitHub Release",
        subtitle = "Nguồn: github.com/${GitHubReleaseClient.DEFAULT_REPO}",
        icon = Icons.Rounded.CloudSync,
        trailing = {
          latestRelease?.let { rel ->
            StatusPill(
              text = rel.tagName,
              containerColor = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
          }
        },
      ) {
        if (latestRelease != null) {
          val rel = latestRelease!!
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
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
          FilledTonalButton(
            onClick = viewModel::checkGitHubRelease,
            enabled = !checkingRelease && !downloadingRelease && !otaProgress.phase.isActive,
            modifier = Modifier.weight(1f),
          ) {
            if (checkingRelease) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(if (checkingRelease) "Đang kiểm tra…" else "Kiểm tra bản mới", maxLines = 1)
          }
          if (latestRelease != null) {
            Button(
              onClick = viewModel::downloadGitHubReleaseFirmware,
              enabled = !downloadingRelease && !otaProgress.phase.isActive,
              modifier = Modifier.weight(1f),
            ) {
              if (downloadingRelease) {
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
              } else {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
              }
              Spacer(Modifier.width(6.dp))
              Text(if (downloadingRelease) "Đang tải…" else "Tải về máy", maxLines = 1)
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
          FilledTonalButton(
            onClick = viewModel::loadBundledHmClockFirmware,
            enabled = !otaProgress.phase.isActive,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Bản tích hợp sẵn", maxLines = 1)
          }
          OutlinedButton(
            onClick = { otaPicker.launch(arrayOf("*/*")) },
            enabled = !otaProgress.phase.isActive,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Chọn file…", maxLines = 1)
          }
        }

        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(
            null to "Tự động",
            OtaTarget.HMCLOCK_OTA to "HMCLOCK",
            OtaTarget.DA14585_SUOTA to "DA14585 SUOTA",
            OtaTarget.NRF52_SECURE_DFU to "nRF52 DFU",
          ).forEach { (target, label) ->
            FilterChip(
              selected = otaTarget == target,
              onClick = { viewModel.selectOtaTarget(target) },
              enabled = !otaProgress.phase.isActive,
              label = { Text(label) },
            )
          }
        }
      }
    }

    // 3. Flash Firmware & Live Progress
    item {
      SectionCard(
        title = "Nạp firmware qua BLE (OTA)",
        subtitle = "Kênh 0xFF00 sẽ tự chuyển sang chế độ nạp và khởi động lại đồng hồ khi hoàn tất.",
        icon = Icons.Rounded.SystemUpdateAlt,
      ) {
        otaPackage?.let { pkg ->
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
          ) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              InfoRow("Gói đã nạp", pkg.sourceName ?: "firmware", mono = true)
              InfoRow("Phiên bản", pkg.version ?: "—")
              InfoRow("Giao thức OTA", pkg.target.name)
              InfoRow("Kích thước", formatBytes(pkg.firmwareSize))
            }
          }
        } ?: Text(
          text = "Chưa chọn gói firmware nào. Hãy tải từ GitHub Release hoặc chọn bản tích hợp ở trên.",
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
                .clip(RoundedCornerShape(4.dp)),
            )
          } else {
            LinearProgressIndicator(
              progress = { animatedFraction },
              modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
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
          Button(
            onClick = viewModel::flashFirmware,
            enabled = ready && otaPackage != null && !otaProgress.phase.isActive,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Bắt đầu cập nhật")
          }
          if (otaProgress.phase.isActive) {
            OutlinedButton(onClick = viewModel::cancelFirmwareUpdate) {
              Text("Hủy")
            }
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
                FilledTonalButton(
                  onClick = { viewModel.triggerLed(effect) },
                  enabled = ready && !busy,
                  modifier = Modifier.weight(1f),
                ) {
                  Icon(
                    imageVector = if (effect == LedEffect.STOP) Icons.Rounded.Stop else Icons.Rounded.Lightbulb,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(Modifier.width(6.dp))
                  Text(effect.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
              }
              if (rowEffects.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = viewModel::probeLed, enabled = ready && !busy) { Text("Kiểm tra LED") }
            OutlinedButton(onClick = viewModel::readBootColor, enabled = ready && !busy) { Text("Màu khởi động") }
            OutlinedButton(onClick = viewModel::readHourlyChime, enabled = ready && !busy) { Text("Báo giờ") }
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
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
              onClick = { viewModel.saveBootColor(mask, onTenths.roundToInt(), offTenths.roundToInt()) },
              enabled = ready && !busy,
            ) { Text("Lưu màu khởi động") }
            FilledTonalButton(
              onClick = { viewModel.saveHourlyChime(mask, onTenths.roundToInt(), offTenths.roundToInt()) },
              enabled = ready && !busy,
            ) { Text("Lưu báo giờ") }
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
          OutlinedButton(onClick = { editingAlarmTime = true }) {
            Text("Giờ báo %02d:%02d".format(alarmHour, alarmMinute))
          }
          ColorMaskRow(selected = setOf(alarmMask)) { option -> alarmMask = option }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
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
            ) { Text("Lưu") }
            OutlinedButton(onClick = viewModel::readLedAlarm, enabled = ready && !busy) { Text("Đọc") }
            OutlinedButton(onClick = viewModel::clearLedAlarm, enabled = ready && !busy) { Text("Xóa") }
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
}

@Composable
private fun ColorMaskRow(selected: Set<Int>, onToggle: (Int) -> Unit) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    COLOR_OPTIONS.forEach { (value, label) ->
      FilterChip(
        selected = value in selected,
        onClick = { onToggle(value) },
        label = { Text(label) },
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
