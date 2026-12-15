package com.epdclock.m3.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.EventNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.epdclock.m3.ble.ConnectionState
import com.epdclock.m3.ui.screens.ClockScreen
import com.epdclock.m3.ui.screens.ConnectScreen
import com.epdclock.m3.ui.screens.ImageScreen
import com.epdclock.m3.ui.screens.LedOtaScreen
import com.epdclock.m3.ui.screens.PlannerScreen
import java.util.Locale

private enum class AppTab(
  val navLabel: String,
  val headerTitle: String,
  val icon: ImageVector,
) {
  CONNECT("Kết nối", "Đồng hồ E-Ink", Icons.Rounded.Bluetooth),
  CLOCK("Đồng hồ", "Mặt đồng hồ", Icons.Rounded.Watch),
  IMAGE("Ảnh & GIF", "Ảnh & Video", Icons.Rounded.PhotoLibrary),
  PLANNER("Sự kiện", "Sự kiện & Ghi chú", Icons.Rounded.EventNote),
  OTA("Cập nhật", "Cập nhật", Icons.Rounded.SystemUpdateAlt),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EPDClockApp(viewModel: ClockViewModel = viewModel()) {
  val context = LocalContext.current
  val connection by viewModel.connectionState.collectAsStateWithLifecycle()
  val deviceInfo by viewModel.deviceInfo.collectAsStateWithLifecycle()
  val battery by viewModel.battery.collectAsStateWithLifecycle()
  val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
  val hasAppUpdate by viewModel.hasAppUpdate.collectAsStateWithLifecycle()

  var selectedTab by rememberSaveable { mutableIntStateOf(0) }
  val snackbarHostState = remember { SnackbarHostState() }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions(),
  ) { grants ->
    if (grants.values.all { it }) {
      viewModel.quickConnect()
    } else {
      viewModel.setStatusMessage("Cần cấp quyền Bluetooth để kết nối đồng hồ.")
    }
  }

  LaunchedEffect(statusMessage) {
    val message = statusMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(message)
    viewModel.clearStatusMessage()
  }

  fun quickConnectOrDisconnect() {
    if (connection == ConnectionState.READY) {
      viewModel.disconnect()
      return
    }
    if (context.hasBlePermissions()) viewModel.quickConnect()
    else permissionLauncher.launch(requiredBlePermissions())
  }

  val activeTab = AppTab.entries[selectedTab]
  val ready = connection == ConnectionState.READY

  Scaffold(
    topBar = {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.surface,
        ),
        title = {
          Column {
            Text(
              text = activeTab.headerTitle,
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (ready) {
              val clockName = deviceInfo?.name?.takeIf { it.isNotBlank() }
                ?: deviceInfo?.address
                ?: "DLG-CLOCK"
              Text(
                text = clockName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        },
        actions = {
          Row(
            modifier = Modifier.padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Surface(
              onClick = { selectedTab = AppTab.CONNECT.ordinal },
              modifier = Modifier.height(34.dp),
              shape = CircleShape,
              color = if (ready) {
                MaterialTheme.colorScheme.primaryContainer
              } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
              },
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Icon(
                  imageVector = if (ready) Icons.Rounded.BluetoothConnected else Icons.Rounded.Bluetooth,
                  contentDescription = null,
                  tint = if (ready) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = if (ready) {
                    battery?.let { String.format(Locale.US, "%.2fV", it.volts) } ?: "Đã nối"
                  } else {
                    "Offline"
                  },
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  softWrap = false,
                  color = if (ready) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                )
              }
            }
            FilledTonalIconButton(
              onClick = ::quickConnectOrDisconnect,
              shapes = IconButtonDefaults.shapes(),
              modifier = Modifier.size(34.dp),
              colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
              ),
            ) {
              Icon(
                imageVector = if (ready) Icons.Rounded.BluetoothDisabled else Icons.Rounded.Bluetooth,
                contentDescription = if (ready) "Ngắt kết nối" else "Kết nối nhanh",
                modifier = Modifier.size(18.dp),
              )
            }
          }
        },
      )
    },
    bottomBar = {
      NavigationBar {
        AppTab.entries.forEachIndexed { index, tab ->
          NavigationBarItem(
            selected = selectedTab == index,
            onClick = { selectedTab = index },
            icon = {
              if (tab == AppTab.OTA && hasAppUpdate) {
                BadgedBox(badge = { Badge() }) {
                  Icon(tab.icon, contentDescription = null)
                }
              } else {
                Icon(tab.icon, contentDescription = null)
              }
            },
            label = {
              Text(
                text = tab.navLabel,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
              )
            },
          )
        }
      }
    },
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      when (activeTab) {
        AppTab.CONNECT -> ConnectScreen(viewModel)
        AppTab.CLOCK -> ClockScreen(viewModel)
        AppTab.IMAGE -> ImageScreen(viewModel)
        AppTab.PLANNER -> PlannerScreen(viewModel)
        AppTab.OTA -> LedOtaScreen(viewModel)
      }
    }
  }
}
