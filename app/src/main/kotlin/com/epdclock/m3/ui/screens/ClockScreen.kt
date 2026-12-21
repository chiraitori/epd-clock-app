package com.epdclock.m3.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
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
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.epdclock.m3.ble.ConnectionState
import com.epdclock.m3.ble.HmClockFace
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.ble.WeekStart
import com.epdclock.m3.protocol.EpdProtocol
import com.epdclock.m3.protocol.ResolvedWorldTimezone
import com.epdclock.m3.protocol.WorldRegionFilter
import com.epdclock.m3.protocol.WorldTimezoneCatalog
import com.epdclock.m3.ui.ClockFace
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.components.AppOutlinedButton
import com.epdclock.m3.ui.components.AppPrimaryButton
import com.epdclock.m3.ui.components.AppTonalButton
import com.epdclock.m3.ui.components.ExpressiveHeroBadge
import com.epdclock.m3.ui.components.InfoRow
import com.epdclock.m3.ui.components.SectionCard
import com.epdclock.m3.ui.components.StatusPill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
  val worldTzOffsetMin by viewModel.worldTzOffsetMin.collectAsStateWithLifecycle()
  val worldTzLabel by viewModel.worldTzLabel.collectAsStateWithLifecycle()
  val worldTzDisplayName by viewModel.worldTzDisplayName.collectAsStateWithLifecycle()
  val recentWorldTimezones by viewModel.recentWorldTimezones.collectAsStateWithLifecycle()
  val busy by viewModel.busy.collectAsStateWithLifecycle()

  val ready = connection == ConnectionState.READY
  val canSend = ready && !busy
  val isNrf52 = info?.protocol == ProtocolType.NRF52
  val isHmClock = info == null || info?.protocol == ProtocolType.HMCLOCK
  var editingStart by remember { mutableStateOf(false) }
  var editingEnd by remember { mutableStateOf(false) }
  var pickingWorldTz by remember { mutableStateOf(false) }
  var confirmingFactoryReset by remember { mutableStateOf(false) }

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
        shape = MaterialTheme.shapes.extraLarge,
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
            ExpressiveHeroBadge(
              icon = Icons.Rounded.AccessTime,
              active = ready,
            )
            Column(modifier = Modifier.weight(1f)) {
              val activeStatus = if (ready) hmStatus else null
              var tickOffsetSec by remember(activeStatus) { mutableStateOf(0L) }
              var phoneTimeText by remember { mutableStateOf("") }
              LaunchedEffect(activeStatus) {
                tickOffsetSec = 0L
                if (activeStatus == null) return@LaunchedEffect
                while (true) {
                  val nowPhone = java.time.LocalTime.now()
                  phoneTimeText = "%02d:%02d:%02d".format(nowPhone.hour, nowPhone.minute, nowPhone.second)
                  val waitMs = 1000L - (System.currentTimeMillis() % 1000L)
                  kotlinx.coroutines.delay(waitMs.coerceIn(100L, 1000L))
                  tickOffsetSec++
                }
              }
              val liveClockText = activeStatus?.let { st ->
                val baseSec = st.hour * 3600L + st.minute * 60L + st.second + tickOffsetSec
                val secOfDay = ((baseSec % 86400L) + 86400L) % 86400L
                "%02d:%02d:%02d".format(secOfDay / 3600L, (secOfDay % 3600L) / 60L, secOfDay % 60L)
              } ?: "--:--:--"
              Text(
                text = liveClockText,
                style = MaterialTheme.typography.displaySmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = activeStatus?.let {
                  "%02d/%02d/%04d · ĐT %s".format(it.day, it.month, it.year, phoneTimeText)
                } ?: if (ready) "Đang đọc giờ từ đồng hồ…" else "Kết nối đồng hồ để điều khiển",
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
              enabled = canSend,
              icon = Icons.Rounded.Sync,
              modifier = Modifier.weight(1f),
            )
            if (isHmClock) {
              AppTonalButton(
                text = "Làm mới EPD",
                onClick = viewModel::quickRefreshHmClock,
                enabled = canSend,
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
                enabled = canSend,
                label = { Text("Định dạng 24h", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
              )
              SegmentedButton(
                selected = !hm24h,
                onClick = { if (hm24h) viewModel.toggleHmClockFormat() },
                shape = SegmentedButtonDefaults.itemShape(1, 2),
                enabled = canSend,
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
              enabled = canSend,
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
                    enabled = canSend,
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
                enabled = canSend,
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
              enabled = canSend,
              icon = if (hmStatus?.timerState == 2) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
              modifier = Modifier.weight(1f),
            )
            AppOutlinedButton(
              text = "Dừng",
              onClick = viewModel::stopHmClockTimer,
              enabled = canSend,
              icon = Icons.Rounded.Stop,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      // 4. World Clock (Face 9) — user-selectable global city / custom timezone
      item {
        val (baseH, baseM) = hmStatus?.let { it.hour to it.minute }
          ?: WorldTimezoneCatalog.currentLocalHourMinute()
        val (wHour, wMin, wShift) = WorldTimezoneCatalog.computeWorldTime(baseH, baseM, worldTzOffsetMin)
        val shiftText = when {
          wShift > 0 -> "Ngày mai"
          wShift < 0 -> "Hôm qua"
          else -> "Hôm nay"
        }
        val deltaStr = WorldTimezoneCatalog.formatDeltaOffset(worldTzOffsetMin)
        val utcStr = WorldTimezoneCatalog.estimateUtcLabelFromLocalDelta(worldTzOffsetMin)

        SectionCard(
          title = "Giờ thế giới (Mặt 9)",
          subtitle = "Tự chọn bất kỳ thành phố hoặc nhập tay múi giờ & nhãn đồng hồ.",
          icon = Icons.Rounded.Public,
          badgeShape = MaterialShapes.Cookie7Sided.toShape(),
        ) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                Text(
                  text = worldTzLabel,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = worldTzDisplayName.ifBlank { "Múi giờ thứ 2 · $utcStr" },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "Chênh $deltaStr · $utcStr",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                  maxLines = 1,
                  softWrap = false,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Column(horizontalAlignment = Alignment.End) {
                Text(
                  text = "%02d:%02d".format(wHour, wMin),
                  style = MaterialTheme.typography.headlineMedium,
                  fontFamily = FontFamily.Monospace,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                )
                Text(
                  text = shiftText,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            AppTonalButton(
              text = "Chọn múi giờ…",
              onClick = { pickingWorldTz = true },
              icon = Icons.Rounded.Search,
              modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
              text = "Gửi Mặt 9",
              onClick = {
                viewModel.setHmClockWorldTimezone(worldTzOffsetMin, worldTzLabel, worldTzDisplayName)
              },
              enabled = canSend,
              icon = Icons.AutoMirrored.Rounded.Send,
              modifier = Modifier.weight(1f),
            )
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
              enabled = canSend && hmStatus?.canCalibrate == true,
              modifier = Modifier.weight(1f),
            )
            AppTonalButton(
              text = "Đọc trạng thái",
              onClick = viewModel::refreshHmClockStatus,
              enabled = canSend,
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
                enabled = canSend && isNrf52,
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
                enabled = canSend,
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
            enabled = canSend,
            modifier = Modifier.weight(1f),
          )
          if (!isHmClock) {
            AppTonalButton(
              text = "Đọc đồng hồ",
              onClick = viewModel::loadSleepSchedule,
              enabled = canSend,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    if (isHmClock) {
      // 7. Factory Reset back to Setup Screen
      item {
        SectionCard(
          title = "Khôi phục mặc định",
          subtitle = "Xóa giờ, ảnh, sự kiện và cấu hình trong flash rồi chớp toàn màn hình về Setup.",
          icon = Icons.Rounded.RestartAlt,
          badgeShape = MaterialShapes.SoftBurst.toShape(),
        ) {
          Button(
            onClick = { confirmingFactoryReset = true },
            enabled = canSend,
            shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.error,
              contentColor = MaterialTheme.colorScheme.onError,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .defaultMinSize(minWidth = 1.dp, minHeight = 44.dp)
              .height(44.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          ) {
            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Reset trắng đồng hồ", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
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
  if (pickingWorldTz) {
    val (baseH, baseM) = hmStatus?.let { it.hour to it.minute }
      ?: WorldTimezoneCatalog.currentLocalHourMinute()
    WorldTimezonePickerDialog(
      initialOffsetMin = worldTzOffsetMin,
      initialLabel = worldTzLabel,
      initialDisplayName = worldTzDisplayName,
      recentOptions = recentWorldTimezones,
      baseHour = baseH,
      baseMinute = baseM,
      isConnected = ready,
      onDismiss = { pickingWorldTz = false },
      onConfirm = { offsetMin, label, displayName, chosenOption ->
        pickingWorldTz = false
        viewModel.setHmClockWorldTimezone(offsetMin, label, displayName, chosenOption)
      },
    )
  }
  if (confirmingFactoryReset) {
    AlertDialog(
      onDismissRequest = { confirmingFactoryReset = false },
      title = { Text("Reset trắng đồng hồ?") },
      text = {
        Text("Toàn bộ giờ đã đồng bộ, ảnh tùy chỉnh, lịch ngủ, sự kiện, ghi chú và cấu hình lưu trên flash sẽ bị xóa. Đồng hồ sẽ full-refresh về màn Setup ban đầu.")
      },
      confirmButton = {
        Button(
          onClick = {
            confirmingFactoryReset = false
            viewModel.factoryResetHmClock()
          },
          shapes = ButtonDefaults.shapes(),
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError,
          ),
        ) {
          Text("Reset đồng hồ")
        }
      },
      dismissButton = {
        TextButton(onClick = { confirmingFactoryReset = false }) {
          Text("Hủy")
        }
      },
    )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WorldTimezonePickerDialog(
  initialOffsetMin: Int,
  initialLabel: String,
  initialDisplayName: String,
  recentOptions: List<ResolvedWorldTimezone>,
  baseHour: Int,
  baseMinute: Int,
  isConnected: Boolean,
  onDismiss: () -> Unit,
  onConfirm: (offsetMin: Int, label: String, displayName: String, option: ResolvedWorldTimezone?) -> Unit,
) {
  var modeIndex by remember { mutableIntStateOf(0) }
  var searchQuery by remember { mutableStateOf("") }
  var selectedRegion by remember { mutableStateOf(WorldRegionFilter.ALL) }
  var draftOffsetMin by remember { mutableIntStateOf(initialOffsetMin) }
  var draftLabel by remember { mutableStateOf(initialLabel) }
  var draftDisplayName by remember { mutableStateOf(initialDisplayName) }
  var draftOption by remember { mutableStateOf<ResolvedWorldTimezone?>(null) }

  val allOptions by produceState<List<ResolvedWorldTimezone>?>(initialValue = null) {
    value = withContext(Dispatchers.Default) {
      WorldTimezoneCatalog.buildAllOptions()
    }
  }
  val filtered = remember(allOptions, searchQuery, selectedRegion) {
    allOptions?.let { list ->
      WorldTimezoneCatalog.filterOptions(list, searchQuery, selectedRegion)
    }.orEmpty()
  }

  val (previewH, previewM, previewShift) = WorldTimezoneCatalog.computeWorldTime(
    baseHour,
    baseMinute,
    draftOffsetMin,
  )
  val shiftLabel = when {
    previewShift > 0 -> "Ngày mai"
    previewShift < 0 -> "Hôm qua"
    else -> "Hôm nay"
  }
  val utf8Bytes = draftLabel.trim().toByteArray(Charsets.UTF_8).size

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .imePadding()
        .heightIn(max = 660.dp),
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Chọn giờ thế giới",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, contentDescription = "Đóng")
          }
        }

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          listOf("Tìm từ hệ thống", "Tự nhập tay").forEachIndexed { idx, tabTitle ->
            SegmentedButton(
              selected = modeIndex == idx,
              onClick = { modeIndex = idx },
              shape = SegmentedButtonDefaults.itemShape(idx, 2),
              label = { Text(tabTitle, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            )
          }
        }

        if (modeIndex == 0) {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
              Text(
                text = "Tìm nước, thành phố, UTC…",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
              )
            },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
              {
                IconButton(onClick = { searchQuery = "" }) {
                  Icon(Icons.Rounded.Close, contentDescription = "Xóa")
                }
              }
            } else null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            items(WorldRegionFilter.entries) { region ->
              FilterChip(
                selected = selectedRegion == region,
                onClick = { selectedRegion = region },
                label = { Text(region.label, maxLines = 1, softWrap = false) },
              )
            }
          }

          if (allOptions == null) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .height(180.dp),
              horizontalArrangement = Arrangement.Center,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              LoadingIndicator(modifier = Modifier.size(32.dp))
              Spacer(Modifier.width(12.dp))
              Text("Đang tải dữ liệu múi giờ…", style = MaterialTheme.typography.bodyMedium)
            }
          } else {
            LazyColumn(
              modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(min = 160.dp, max = 300.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              val showRecents = searchQuery.isBlank() &&
                selectedRegion == WorldRegionFilter.ALL &&
                recentOptions.isNotEmpty()
              if (showRecents) {
                item(key = "hdr_recents") {
                  Text(
                    text = "Vừa chọn gần đây",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                  )
                }
                items(recentOptions, key = { "recent_${it.id}_${it.clockLabel}_${it.offsetFromLocalMin}" }) { option ->
                  WorldTimezoneOptionRow(
                    option = option,
                    selected = option.clockLabel == draftLabel &&
                      option.offsetFromLocalMin == draftOffsetMin,
                    baseHour = baseHour,
                    baseMinute = baseMinute,
                    onClick = {
                      draftOffsetMin = option.offsetFromLocalMin
                      draftLabel = option.clockLabel
                      draftDisplayName = option.displayName
                      draftOption = option
                    },
                  )
                }
                item(key = "hdr_all") {
                  Text(
                    text = "Tất cả múi giờ (${filtered.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp),
                  )
                }
              }

              if (filtered.isEmpty()) {
                item(key = "empty_tz") {
                  Text(
                    text = "Không tìm thấy múi giờ phù hợp. Thử đổi từ khóa hoặc dùng tab \"Tự nhập tay\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                  )
                }
              } else {
                items(filtered, key = { "tz_${it.id}" }) { option ->
                  WorldTimezoneOptionRow(
                    option = option,
                    selected = option.clockLabel == draftLabel &&
                      option.offsetFromLocalMin == draftOffsetMin &&
                      option.displayName == draftDisplayName,
                    baseHour = baseHour,
                    baseMinute = baseMinute,
                    onClick = {
                      draftOffsetMin = option.offsetFromLocalMin
                      draftLabel = option.clockLabel
                      draftDisplayName = option.displayName
                      draftOption = option
                    },
                  )
                }
              }
            }
          }
        } else {
          OutlinedTextField(
            value = draftLabel,
            onValueChange = { raw ->
              draftLabel = EpdProtocol.truncateUtf8(raw, 11)
              draftDisplayName = draftLabel.ifBlank { "Tùy chỉnh" }
              draftOption = null
            },
            label = { Text("Nhãn trên đồng hồ (tối đa 11 byte)") },
            supportingText = { Text("$utf8Bytes / 11 byte UTF-8 (khuyên viết HOA ngắn gọn)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )

          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "Chênh lệch so với đồng hồ: ${WorldTimezoneCatalog.formatDeltaOffset(draftOffsetMin)} " +
                "(${WorldTimezoneCatalog.estimateUtcLabelFromLocalDelta(draftOffsetMin)})",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
              fontWeight = FontWeight.SemiBold,
            )
            Slider(
              value = draftOffsetMin.toFloat(),
              onValueChange = { raw ->
                val snapped = ((raw / 30f).roundToInt() * 30).coerceIn(-840, 840)
                draftOffsetMin = snapped
                draftOption = null
              },
              valueRange = -840f..840f,
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            listOf(
              "-1h" to -60,
              "-30p" to -30,
              "+30p" to 30,
              "+1h" to 60,
            ).forEach { (stepLabel, stepDelta) ->
              FilledTonalButton(
                onClick = {
                  draftOffsetMin = (draftOffsetMin + stepDelta).coerceIn(-840, 840)
                  draftOption = null
                },
                modifier = Modifier
                  .weight(1f)
                  .defaultMinSize(minWidth = 1.dp, minHeight = 40.dp)
                  .height(40.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
              ) {
                Text(stepLabel, maxLines = 1, softWrap = false)
              }
            }
          }
        }

        HorizontalDivider()

        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surface,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = draftLabel.ifBlank { "WORLD" },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${draftDisplayName.ifBlank { draftLabel.ifBlank { "Tùy chỉnh" } }} · ${WorldTimezoneCatalog.formatDeltaOffset(draftOffsetMin)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Text(
              text = "%02d:%02d · %s".format(previewH, previewM, shiftLabel),
              style = MaterialTheme.typography.labelLarge,
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              softWrap = false,
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AppOutlinedButton(
            text = "Đóng",
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
          )
          AppPrimaryButton(
            text = if (isConnected) "Gửi lên ĐH" else "Lưu chọn",
            onClick = {
              val clean = EpdProtocol.truncateUtf8(draftLabel.trim(), 11).ifBlank { "WORLD" }
              onConfirm(draftOffsetMin, clean, draftDisplayName.ifBlank { clean }, draftOption)
            },
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

@Composable
private fun WorldTimezoneOptionRow(
  option: ResolvedWorldTimezone,
  selected: Boolean,
  baseHour: Int,
  baseMinute: Int,
  onClick: () -> Unit,
) {
  val (optH, optM, _) = WorldTimezoneCatalog.computeWorldTime(
    baseHour,
    baseMinute,
    option.offsetFromLocalMin,
  )
  Surface(
    onClick = onClick,
    shape = MaterialTheme.shapes.small,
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
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
      },
    ),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = option.displayName,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = option.subtitleName,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Column(horizontalAlignment = Alignment.End) {
        Text(
          text = "%02d:%02d".format(optH, optM),
          style = MaterialTheme.typography.titleMedium,
          fontFamily = FontFamily.Monospace,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = WorldTimezoneCatalog.formatDeltaOffset(option.offsetFromLocalMin),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.SemiBold,
        )
      }
    }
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
  val corner by animateDpAsState(
    targetValue = if (selected) 22.dp else 14.dp,
    label = "faceTileShape",
  )
  Surface(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.height(74.dp),
    shape = RoundedCornerShape(corner),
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
