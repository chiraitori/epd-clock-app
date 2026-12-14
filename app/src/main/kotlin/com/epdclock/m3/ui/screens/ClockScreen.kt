package com.epdclock.m3.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.epdclock.m3.ble.ConnectionState
import com.epdclock.m3.ble.HmClockFace
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.ble.WeekStart
import com.epdclock.m3.ui.ClockFace
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.components.AppOutlinedButton
import com.epdclock.m3.ui.components.AppPrimaryButton
import com.epdclock.m3.ui.components.AppTonalButton
import com.epdclock.m3.ui.components.InfoRow
import com.epdclock.m3.ui.components.SectionCard
import com.epdclock.m3.ui.components.StatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClockScreen(viewModel: ClockViewModel, modifier: Modifier = Modifier) {
  val connection by viewModel.connectionState.collectAsStateWithLifecycle()
  val info by viewModel.deviceInfo.collectAsStateWithLifecycle()
  val weekStart by viewModel.weekStart.collectAsStateWithLifecycle()
  val face by viewModel.clockFace.collectAsStateWithLifecycle()
  val sleep by viewModel.sleepSchedule.collectAsStateWithLifecycle()
  val hmFace by viewModel.hmClockFace.collectAsStateWithLifecycle()
  val hmStatus by viewModel.hmClockStatus.collectAsStateWithLifecycle()
  val hm24h by viewModel.hmClock24h.collectAsStateWithLifecycle()

  val ready = connection == ConnectionState.READY
  val isNrf52 = info?.protocol == ProtocolType.NRF52
  val isHmClock = info == null || info?.protocol == ProtocolType.HMCLOCK
  var editingStart by remember { mutableStateOf(false) }
  var editingEnd by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier
      .fillMaxSize()
      .imePadding(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 1. Live Clock Hero Card
    item {
      ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = hmStatus?.let { "%02d:%02d".format(it.hour, it.minute) } ?: "--:--",
                style = MaterialTheme.typography.displaySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = hmStatus?.let { "%02d/%02d/%04d".format(it.day, it.month, it.year) }
                  ?: if (ready) "Đang đọc giờ từ đồng hồ…" else "Kết nối đồng hồ để điều khiển",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            if (isHmClock) {
              StatusPill(
                text = faceShortName(hmFace),
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppPrimaryButton(
              text = "Đồng bộ giờ",
              onClick = viewModel::syncTime,
              enabled = ready,
              icon = Icons.Rounded.Sync,
              modifier = Modifier.weight(1f),
            )
            if (isHmClock) {
              AppTonalButton(
                text = "Làm mới EPD",
                onClick = viewModel::quickRefreshHmClock,
                enabled = ready,
                icon = Icons.Rounded.Refresh,
                modifier = Modifier.weight(1f),
              )
            }
          }

          if (isHmClock) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
              SegmentedButton(
                selected = hm24h,
                onClick = { if (!hm24h) viewModel.toggleHmClockFormat() },
                shape = SegmentedButtonDefaults.itemShape(0, 2),
                enabled = ready,
                label = { Text("Định dạng 24h", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
              )
              SegmentedButton(
                selected = !hm24h,
                onClick = { if (hm24h) viewModel.toggleHmClockFormat() },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                enabled = ready,
                label = { Text("12h (SA/CH)", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
              )
            }
          }
        }
      }
    }

    // 2. 15 Watch Faces Visual 3-column Grid
    if (isHmClock) {
      item {
        SectionCard(
          title = "15 mặt đồng hồ",
          subtitle = if (ready) "Chạm thẻ để đổi mặt ngay." else "Kết nối để đổi mặt đồng hồ.",
          icon = Icons.Rounded.GridView,
          trailing = {
            FilledTonalButton(
              onClick = viewModel::nextHmClockFace,
              enabled = ready,
              modifier = Modifier
                .defaultMinSize(minWidth = 1.dp, minHeight = 36.dp)
                .height(36.dp),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            ) {
              Icon(Icons.Rounded.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("Kế tiếp", maxLines = 1, softWrap = false)
            }
          },
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HmClockFace.entries.chunked(3).forEach { rowFaces ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                rowFaces.forEach { candidate ->
                  FaceGridTile(
                    face = candidate,
                    selected = hmFace == candidate,
                    enabled = ready,
                    onClick = { viewModel.selectHmClockFace(candidate) },
                    modifier = Modifier.weight(1f),
                  )
                }
                repeat(3 - rowFaces.size) {
                  Spacer(modifier = Modifier.weight(1f))
                }
              }
            }
          }
        }
      }

      // 3. Pomodoro Timer (Face 7)
      item {
        SectionCard(
          title = "Đếm ngược Pomodoro (Mặt 7)",
          subtitle = hmStatus?.let { st ->
            when (st.timerState) {
              1 -> "Đang chạy · còn ${st.timerRemainingMin ?: 0} phút"
              2 -> "Tạm dừng · còn ${st.timerRemainingMin ?: 0} phút"
              3 -> "Đã hết giờ!"
              else -> "Chọn nhanh số phút để chạy đồng hồ đếm ngược."
            }
          } ?: "Chọn nhanh số phút để chạy đồng hồ đếm ngược.",
          icon = Icons.Rounded.Timer,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            listOf(5, 15, 25, 45).forEach { mins ->
              FilledTonalButton(
                onClick = { viewModel.startHmClockTimer(mins) },
                enabled = ready,
                modifier = Modifier
                  .weight(1f)
                  .defaultMinSize(minWidth = 1.dp, minHeight = 42.dp)
                  .height(42.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
              ) {
                Text("${mins}p", maxLines = 1, softWrap = false)
              }
            }
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppOutlinedButton(
              text = if (hmStatus?.timerState == 2) "Tiếp tục" else "Tạm dừng",
              onClick = viewModel::pauseHmClockTimer,
              enabled = ready,
              icon = if (hmStatus?.timerState == 2) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
              modifier = Modifier.weight(1f),
            )
            AppOutlinedButton(
              text = "Dừng",
              onClick = viewModel::stopHmClockTimer,
              enabled = ready,
              icon = Icons.Rounded.Stop,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      // 4. World Clock (Face 9) — crisp 2-column × 3-row uniform grid
      item {
        SectionCard(
          title = "Giờ thế giới (Mặt 9)",
          subtitle = "Chọn múi giờ thứ 2 so với Việt Nam (UTC+7).",
          icon = Icons.Rounded.Public,
        ) {
          val zones = listOf(
            Triple("Tokyo (+2h)", 120, "TOKYO"),
            Triple("Singapore (+1h)", 60, "SINGAPORE"),
            Triple("Dubai (-3h)", -180, "DUBAI"),
            Triple("Moscow (-4h)", -240, "MOSCOW"),
            Triple("London (-7h)", -420, "LONDON"),
            Triple("New York (-12h)", -720, "NEW YORK"),
          )
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            zones.chunked(2).forEach { rowZones ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                rowZones.forEach { (title, offsetMin, label) ->
                  AppTonalButton(
                    text = title,
                    onClick = { viewModel.setHmClockWorldTimezone(offsetMin, label) },
                    enabled = ready,
                    modifier = Modifier.weight(1f),
                  )
                }
                if (rowZones.size == 1) Spacer(Modifier.weight(1f))
              }
            }
          }
        }
      }

      // 5. Drift Calibration
      item {
        SectionCard(
          title = "Hiệu chuẩn sai số đồng hồ",
          subtitle = "Khả dụng sau 2 ngày chạy liên tục kể từ lúc đồng bộ giờ.",
          icon = Icons.Rounded.Tune,
        ) {
          InfoRow("Thời gian từ lần sync", hmStatus?.calMinute?.let { "$it phút" } ?: "—")
          InfoRow("Bù sai số đang lưu", hmStatus?.fixup?.let { "$it giây" } ?: "—")
          InfoRow("Nhiệt độ IC màn hình", hmStatus?.temperatureC?.let { "$it °C" } ?: "—")
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppPrimaryButton(
              text = "Hiệu chuẩn",
              onClick = viewModel::calibrateHmClock,
              enabled = ready && hmStatus?.canCalibrate == true,
              modifier = Modifier.weight(1f),
            )
            AppTonalButton(
              text = "Đọc trạng thái",
              onClick = viewModel::refreshHmClockStatus,
              enabled = ready,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    } else {
      // Legacy nRF52 / DA14585 controls
      item {
        SectionCard(
          title = "Ngày đầu tuần",
          subtitle = if (isNrf52) "Chọn ngày bắt đầu cột đầu tiên trên lịch." else "Chỉ hỗ trợ trên firmware nRF52.",
        ) {
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            WeekStart.entries.forEachIndexed { index, start ->
              SegmentedButton(
                selected = weekStart == start,
                onClick = { viewModel.setWeekStart(start) },
                shape = SegmentedButtonDefaults.itemShape(index, WeekStart.entries.size),
                enabled = ready && isNrf52,
                label = { Text(start.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
              )
            }
          }
        }
      }

      item {
        SectionCard(title = "Chế độ hiển thị") {
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            ClockFace.entries.forEach { candidate ->
              FilterChip(
                selected = face == candidate,
                onClick = { viewModel.selectClockFace(candidate) },
                enabled = ready,
                label = { Text(candidate.label) },
              )
            }
          }
        }
      }
    }

    // 6. Sleep Schedule
    item {
      SectionCard(
        title = "Giờ ngủ ban đêm",
        subtitle = "Tạm dừng làm mới màn hình E-Ink trong khung giờ ngủ để tiết kiệm pin.",
        icon = Icons.Rounded.Bedtime,
        trailing = {
          Switch(
            checked = sleep.enabled,
            onCheckedChange = { viewModel.updateSleepSchedule(sleep.copy(enabled = it)) },
          )
        },
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AppOutlinedButton(
            text = "Bắt đầu ${formatTime(sleep.startHour, sleep.startMinute)}",
            onClick = { editingStart = true },
            modifier = Modifier.weight(1f),
          )
          AppOutlinedButton(
            text = "Kết thúc ${formatTime(sleep.endHour, sleep.endMinute)}",
            onClick = { editingEnd = true },
            modifier = Modifier.weight(1f),
          )
        }
        sleep.active?.let { active ->
          Text(
            text = if (active) "Đồng hồ đang ở chế độ ngủ" else "Đồng hồ đang hoạt động",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AppPrimaryButton(
            text = "Lưu lịch ngủ",
            onClick = viewModel::saveSleepSchedule,
            enabled = ready,
            modifier = Modifier.weight(1f),
          )
          if (!isHmClock) {
            AppTonalButton(
              text = "Đọc đồng hồ",
              onClick = viewModel::loadSleepSchedule,
              enabled = ready,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }
  }

  if (editingStart) {
    SleepTimeDialog(
      title = "Giờ bắt đầu ngủ",
      initialHour = sleep.startHour,
      initialMinute = sleep.startMinute,
      onDismiss = { editingStart = false },
      onConfirm = { hour, minute ->
        viewModel.updateSleepSchedule(
          sleep.copy(startHour = hour, startMinute = if (isHmClock) 0 else minute),
        )
        editingStart = false
      },
    )
  }
  if (editingEnd) {
    SleepTimeDialog(
      title = "Giờ kết thúc ngủ",
      initialHour = sleep.endHour,
      initialMinute = sleep.endMinute,
      onDismiss = { editingEnd = false },
      onConfirm = { hour, minute ->
        viewModel.updateSleepSchedule(
          sleep.copy(endHour = hour, endMinute = if (isHmClock) 0 else minute),
        )
        editingEnd = false
      },
    )
  }
}

@Composable
private fun FaceGridTile(
  face: HmClockFace,
  selected: Boolean,
  enabled: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.height(74.dp),
    shape = RoundedCornerShape(14.dp),
    color = if (selected) {
      MaterialTheme.colorScheme.primaryContainer
    } else {
      MaterialTheme.colorScheme.surface
    },
    border = BorderStroke(
      width = if (selected) 2.dp else 1.dp,
      color = if (selected) {
        MaterialTheme.colorScheme.primary
      } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
      },
    ),
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 6.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = faceIcon(face),
        contentDescription = null,
        tint = if (selected) {
          MaterialTheme.colorScheme.primary
        } else {
          MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.size(22.dp),
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text = faceShortName(face),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        color = if (selected) {
          MaterialTheme.colorScheme.onPrimaryContainer
        } else {
          MaterialTheme.colorScheme.onSurface
        },
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

private fun faceIcon(face: HmClockFace): ImageVector = when (face) {
  HmClockFace.CLOCK -> Icons.Rounded.Schedule
  HmClockFace.CALENDAR -> Icons.Rounded.CalendarMonth
  HmClockFace.PICTURE -> Icons.Rounded.Image
  HmClockFace.EVENT -> Icons.Rounded.Event
  HmClockFace.DASHBOARD -> Icons.Rounded.Dashboard
  HmClockFace.MINIMAL -> Icons.Rounded.Fullscreen
  HmClockFace.NOTES -> Icons.Rounded.StickyNote2
  HmClockFace.TIMER -> Icons.Rounded.Timer
  HmClockFace.PROGRESS -> Icons.Rounded.TrendingUp
  HmClockFace.WORLD -> Icons.Rounded.Public
  HmClockFace.ANALOG -> Icons.Rounded.AccessTime
  HmClockFace.HORSE -> Icons.Rounded.AutoAwesome
  HmClockFace.WEEK_VERT -> Icons.Rounded.ViewWeek
  HmClockFace.PET -> Icons.Rounded.Pets
  HmClockFace.SETUP -> Icons.Rounded.Info
}

private fun faceShortName(face: HmClockFace): String = when (face) {
  HmClockFace.CLOCK -> "Đồng hồ"
  HmClockFace.CALENDAR -> "Lịch tháng"
  HmClockFace.PICTURE -> "Ảnh nền"
  HmClockFace.EVENT -> "Sự kiện"
  HmClockFace.DASHBOARD -> "Tổng quan"
  HmClockFace.MINIMAL -> "Tối giản"
  HmClockFace.NOTES -> "Ghi chú"
  HmClockFace.TIMER -> "Pomodoro"
  HmClockFace.PROGRESS -> "Tiến độ"
  HmClockFace.WORLD -> "Giờ kép"
  HmClockFace.ANALOG -> "Kim cổ điển"
  HmClockFace.HORSE -> "Lịch Ngựa"
  HmClockFace.WEEK_VERT -> "Lịch dọc"
  HmClockFace.PET -> "Thú cưng"
  HmClockFace.SETUP -> "Can Chi"
}

private fun formatTime(hour: Int, minute: Int): String =
  "%02d:%02d".format(hour, minute)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimeDialog(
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
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Hủy") }
    },
  )
}
