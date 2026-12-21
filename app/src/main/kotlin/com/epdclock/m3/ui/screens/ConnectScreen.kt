package com.epdclock.m3.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.epdclock.m3.ble.BleLogEvent
import com.epdclock.m3.ble.ConnectionState
import com.epdclock.m3.ble.LogDirection
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.protocol.EpdProtocol
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.components.AppOutlinedButton
import com.epdclock.m3.ui.components.AppPrimaryButton
import com.epdclock.m3.ui.components.AppTonalButton
import com.epdclock.m3.ui.components.ExpressiveHeroBadge
import com.epdclock.m3.ui.components.InfoRow
import com.epdclock.m3.ui.components.MetricTile
import com.epdclock.m3.ui.components.SectionCard
import com.epdclock.m3.ui.components.StatusPill
import com.epdclock.m3.ui.components.label
import com.epdclock.m3.ui.hasBlePermissions
import com.epdclock.m3.ui.requiredBlePermissions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectScreen(viewModel: ClockViewModel, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val devices by viewModel.scanResults.collectAsStateWithLifecycle()
  val connection by viewModel.connectionState.collectAsStateWithLifecycle()
  val scanning by viewModel.scanning.collectAsStateWithLifecycle()
  val clocksOnly by viewModel.clocksOnly.collectAsStateWithLifecycle()
  val deviceInfo by viewModel.deviceInfo.collectAsStateWithLifecycle()
  val hmStatus by viewModel.hmClockStatus.collectAsStateWithLifecycle()
  val battery by viewModel.battery.collectAsStateWithLifecycle()
  val savedClock by viewModel.savedClock.collectAsStateWithLifecycle()
  val logs by viewModel.logs.collectAsStateWithLifecycle()
  val busy by viewModel.busy.collectAsStateWithLifecycle()

  var showLogs by remember { mutableStateOf(false) }
  val ready = connection == ConnectionState.READY

  var pendingQuickConnect by remember { mutableStateOf(false) }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions(),
  ) { grants ->
    if (grants.values.all { it }) {
      if (pendingQuickConnect) viewModel.quickConnect() else viewModel.scan()
    } else {
      viewModel.setStatusMessage("Cần cấp quyền Bluetooth để quét đồng hồ.")
    }
    pendingQuickConnect = false
  }

  fun startScan() {
    if (context.hasBlePermissions()) {
      viewModel.scan()
    } else {
      pendingQuickConnect = false
      permissionLauncher.launch(requiredBlePermissions())
    }
  }

  fun startQuickConnect() {
    if (context.hasBlePermissions()) {
      viewModel.quickConnect()
    } else {
      pendingQuickConnect = true
      permissionLauncher.launch(requiredBlePermissions())
    }
  }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 1. Hero status banner
    item {
      ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(
          containerColor = if (ready) {
            MaterialTheme.colorScheme.primaryContainer
          } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
          },
        ),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            ExpressiveHeroBadge(
              icon = if (ready) Icons.Rounded.BluetoothConnected else Icons.Rounded.Watch,
              active = ready,
              loading = scanning || connection == ConnectionState.CONNECTING || connection == ConnectionState.DISCOVERING,
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (ready) {
                  deviceInfo?.name ?: "DLG-CLOCK"
                } else {
                  "Chưa kết nối đồng hồ"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (ready) {
                  MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                  MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = if (ready) {
                  val fwText = if (deviceInfo?.protocol == ProtocolType.NRF52) {
                    deviceInfo?.firmwareVersion?.let { " · v$it" }.orEmpty()
                  } else {
                    EpdProtocol.formatHmClockBuild(
                      deviceInfo?.firmwareVersion,
                      isNrf52811 = viewModel.isNrf52811(deviceInfo),
                    )?.let { " · $it" }.orEmpty()
                  }
                  "${deviceInfo?.address ?: "BLE GATT sẵn sàng"}$fwText"
                } else {
                  "Quét hoặc kết nối nhanh với đồng hồ gần bạn"
                },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = if (ready) FontFamily.Monospace else FontFamily.Default,
                color = if (ready) {
                  MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                } else {
                  MaterialTheme.colorScheme.onSurfaceVariant
                },
              )
            }
            StatusPill(
              text = connection.label,
              containerColor = if (ready) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.surface
              },
              contentColor = if (ready) {
                MaterialTheme.colorScheme.onPrimary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
            )
          }

          if (ready) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              MetricTile(
                label = "Điện áp pin",
                value = battery?.let { String.format(Locale.US, "%.2f V", it.volts) } ?: "—",
                icon = Icons.Rounded.BatteryChargingFull,
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
              )
              MetricTile(
                label = "Màn hình",
                value = hmStatus?.let { st ->
                  if (st.uiWidth != null && st.uiHeight != null) "${st.uiWidth}×${st.uiHeight}" else null
                } ?: deviceInfo?.panel?.sizeLabel ?: "212×104",
                icon = Icons.Rounded.Watch,
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
              )
              MetricTile(
                label = "Nhiệt độ IC",
                value = hmStatus?.temperatureC?.let { "$it °C" } ?: "—",
                icon = Icons.Rounded.Thermostat,
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              AppPrimaryButton(
                text = "Đồng bộ giờ",
                onClick = viewModel::syncTime,
                enabled = !busy,
                icon = Icons.Rounded.Sync,
                modifier = Modifier.weight(1f),
              )
              AppOutlinedButton(
                text = "Ngắt kết nối",
                onClick = viewModel::disconnect,
                icon = Icons.Rounded.BluetoothDisabled,
                modifier = Modifier.weight(1f),
              )
            }
          } else {
            if (scanning || connection == ConnectionState.CONNECTING || connection == ConnectionState.DISCOVERING) {
              LinearProgressIndicator(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(6.dp)
                  .clip(CircleShape),
              )
            }
            if (savedClock != null) {
              val saved = savedClock!!
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = "Đã nhớ: ${saved.displayName}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                TextButton(
                  onClick = viewModel::forgetSavedClock,
                  enabled = !busy,
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                  Text("Quên", maxLines = 1, softWrap = false)
                }
              }
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              AppPrimaryButton(
                text = "Kết nối nhanh",
                onClick = ::startQuickConnect,
                enabled = !busy,
                icon = Icons.Rounded.BluetoothConnected,
                modifier = Modifier.weight(1f),
              )
              AppTonalButton(
                text = if (scanning) "Dừng quét" else "Quét BLE",
                onClick = { if (scanning) viewModel.stopScan() else startScan() },
                enabled = scanning || (!busy && connection != ConnectionState.CONNECTING),
                icon = Icons.Rounded.Search,
                modifier = Modifier.weight(1f),
              )
            }
            if (connection == ConnectionState.CONNECTING || connection == ConnectionState.DISCOVERING) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                LoadingIndicator(modifier = Modifier.size(22.dp))
                Text(
                  text = "Đang thiết lập kênh BLE & tự đồng bộ giờ…",
                  style = MaterialTheme.typography.bodySmall,
                )
              }
            }
          }
        }
      }
    }

    // 2. Scanner filter & nearby devices
    item {
      SectionCard(
        title = "Quét thiết bị",
        subtitle = if (devices.isEmpty()) "Nhấn Quét BLE để tìm đồng hồ." else "Tìm thấy ${devices.size} thiết bị",
        icon = Icons.Rounded.SettingsInputAntenna,
        trailing = {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = "Chỉ đồng hồ",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              softWrap = false,
            )
            Switch(checked = clocksOnly, onCheckedChange = viewModel::setClocksOnly)
          }
        },
      ) {
        if (devices.isEmpty()) {
          Text(
            text = "Hỗ trợ DLG-CLOCK (DA14585), NRF_EPD (nRF52811) và EPD-nRF52. Nếu chưa thấy thiết bị, hãy tắt lọc 'Chỉ đồng hồ' để kiểm tra.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    items(devices, key = { it.address }) { device ->
      OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            shape = MaterialShapes.Cookie4Sided.toShape(),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(38.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.Bluetooth,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
              )
            }
          }
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            Text(
              text = device.displayName,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = device.address,
              style = MaterialTheme.typography.bodySmall,
              fontFamily = FontFamily.Monospace,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${device.rssi} dBm · ${device.protocolHint.displayName}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          FilledTonalButton(
            onClick = { viewModel.connect(device) },
            shapes = ButtonDefaults.shapes(),
            enabled = !busy && connection != ConnectionState.CONNECTING,
            modifier = Modifier
              .defaultMinSize(minWidth = 1.dp, minHeight = 40.dp)
              .height(40.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
          ) {
            Text(
              text = if (ready && deviceInfo?.address == device.address) "Nối lại" else "Kết nối",
              maxLines = 1,
              softWrap = false,
            )
          }
        }
      }
    }

    // 3. Detailed telemetry when connected
    if (ready && deviceInfo != null) {
      item {
        val info = deviceInfo!!
        SectionCard(
          title = "Thông tin thiết bị",
          icon = Icons.Rounded.Devices,
          trailing = {
            IconButton(onClick = viewModel::refreshBattery, enabled = ready && !busy) {
              Icon(Icons.Rounded.Refresh, contentDescription = "Đọc lại pin")
            }
          },
        ) {
          InfoRow("Tên thiết bị", info.name ?: "Không rõ")
          InfoRow("Địa chỉ MAC", info.address, mono = true)
          InfoRow("Giao thức", info.protocol.displayName)
          InfoRow("Tấm nền", info.panel?.label ?: "—")
          InfoRow("MTU đàm phán", "${info.mtu} byte")
          hmStatus?.let { st ->
            HorizontalDivider()
            InfoRow("Giờ trên đồng hồ", st.timeText, mono = true)
            InfoRow("Trạng thái đồng bộ", if (st.isSynced) "Đã đồng bộ (${st.calMinute} phút)" else "Chưa đồng bộ")
          }
        }
      }
    }

    // 4. Collapsible live BLE log
    item {
      SectionCard(
        title = "Nhật ký BLE (${logs.size})",
        subtitle = "Dùng khi cần kiểm tra gói tin GATT",
        icon = Icons.Rounded.Terminal,
        trailing = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            if (showLogs && logs.isNotEmpty()) {
              IconButton(onClick = viewModel::clearLogs) {
                Icon(Icons.Rounded.Delete, contentDescription = "Xóa nhật ký")
              }
            }
            TextButton(onClick = { showLogs = !showLogs }) {
              Text(if (showLogs) "Thu gọn" else "Mở", maxLines = 1, softWrap = false)
              Spacer(Modifier.width(2.dp))
              Icon(
                imageVector = if (showLogs) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        },
      ) {
        if (showLogs) {
          if (logs.isEmpty()) {
            Text(
              text = "Chưa có gói tin BLE nào.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              logs.takeLast(50).forEach { event -> LogLine(event) }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun LogLine(event: BleLogEvent) {
  val color = when (event.direction) {
    LogDirection.ERROR -> MaterialTheme.colorScheme.error
    LogDirection.OUT -> MaterialTheme.colorScheme.primary
    LogDirection.IN -> MaterialTheme.colorScheme.tertiary
    LogDirection.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
  }
  Text(
    text = "${formatTime(event.timestamp)} ${event.direction.name.take(3)}  ${event.message}",
    style = MaterialTheme.typography.bodySmall,
    fontFamily = FontFamily.Monospace,
    color = color,
  )
}

private fun formatTime(timestamp: Long): String =
  SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestamp))
