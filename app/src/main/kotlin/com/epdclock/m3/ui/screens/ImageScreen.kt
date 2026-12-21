package com.epdclock.m3.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CurrencyBitcoin
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.epdclock.m3.ble.ConnectionState
import com.epdclock.m3.ble.LiveDashboardClient
import com.epdclock.m3.ble.PanelSize
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.protocol.EinkCardRenderer
import com.epdclock.m3.protocol.ImageProcessor
import com.epdclock.m3.protocol.VietQrBuilder
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.components.AppOutlinedButton
import com.epdclock.m3.ui.components.AppPrimaryButton
import com.epdclock.m3.ui.components.AppTonalButton
import com.epdclock.m3.ui.components.SectionCard
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ImageScreen(viewModel: ClockViewModel, modifier: Modifier = Modifier) {
  val connection by viewModel.connectionState.collectAsStateWithLifecycle()
  val info by viewModel.deviceInfo.collectAsStateWithLifecycle()
  val panel by viewModel.panelSize.collectAsStateWithLifecycle()
  val redEnabled by viewModel.redEnabled.collectAsStateWithLifecycle()
  val preview by viewModel.preview.collectAsStateWithLifecycle()
  val uploadProgress by viewModel.uploadProgress.collectAsStateWithLifecycle()
  val imageUploading by viewModel.imageUploading.collectAsStateWithLifecycle()
  val uploadStatus by viewModel.uploadStatus.collectAsStateWithLifecycle()
  val busy by viewModel.busy.collectAsStateWithLifecycle()
  val animRunning by viewModel.animRunning.collectAsStateWithLifecycle()
  val animStatus by viewModel.animStatus.collectAsStateWithLifecycle()
  val animProgress by viewModel.animProgress.collectAsStateWithLifecycle()
  val animDither by viewModel.animDither.collectAsStateWithLifecycle()
  val imageCrop by viewModel.imageCrop.collectAsStateWithLifecycle()
  val imageRotation by viewModel.imageRotation.collectAsStateWithLifecycle()
  val imageZoom by viewModel.imageZoom.collectAsStateWithLifecycle()
  val imagePanX by viewModel.imagePanX.collectAsStateWithLifecycle()
  val imagePanY by viewModel.imagePanY.collectAsStateWithLifecycle()
  val imageContrast by viewModel.imageContrast.collectAsStateWithLifecycle()
  val imageDitherMode by viewModel.imageDitherMode.collectAsStateWithLifecycle()
  val dashboardBusy by viewModel.dashboardBusy.collectAsStateWithLifecycle()

  var subTab by rememberSaveable { mutableIntStateOf(0) } // 0: Ảnh/GIF, 1: QR/VietQR, 2: Thẻ chữ, 3: Live Dashboard
  var qrIsBank by rememberSaveable { mutableStateOf(true) }
  var qrBankIdx by rememberSaveable { mutableIntStateOf(0) }
  var qrBankMenuOpen by remember { mutableStateOf(false) }
  var qrAccount by rememberSaveable { mutableStateOf("") }
  var qrAmount by rememberSaveable { mutableStateOf("") }
  var qrNote by rememberSaveable { mutableStateOf("") }
  var qrLink by rememberSaveable { mutableStateOf("https://github.com/chiraitori") }
  var qrInvert by rememberSaveable { mutableStateOf(false) }

  var cardTitle by rememberSaveable { mutableStateOf("GHI CHÚ") }
  var cardBody by rememberSaveable { mutableStateOf(EinkCardRenderer.FUN_QUOTES.first()) }
  var cardCentered by rememberSaveable { mutableStateOf(true) }
  var cardInverted by rememberSaveable { mutableStateOf(false) }
  var cardBordered by rememberSaveable { mutableStateOf(true) }

  var dashCityIdx by rememberSaveable { mutableIntStateOf(0) }
  var dashCityMenuOpen by remember { mutableStateOf(false) }

  val ready = connection == ConnectionState.READY
  val isHmClock = info == null || info?.protocol == ProtocolType.HMCLOCK
  val isNrf52811 = ready && viewModel.isNrf52811(info)
  val hmClockStatus by viewModel.hmClockStatus.collectAsStateWithLifecycle()
  val redCapable = if (info?.protocol == ProtocolType.HMCLOCK) {
    hmClockStatus?.supportsRedPlane ?: (panel != PanelSize.P212x104)
  } else {
    panel == PanelSize.P296x128 ||
      (panel == PanelSize.P250x128 && info?.modelId == 2) ||
      panel == PanelSize.P400x300 ||
      panel == PanelSize.P800x480
  }

  val imagePicker = rememberLauncherForActivityResult(
    ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    uri?.let(viewModel::loadImage)
  }

  val mediaPicker = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocument(),
  ) { uri ->
    uri?.let { viewModel.startGifAnimation(it) }
  }

  var panelMenuOpen by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // 1. Live E-Ink Preview & Primary Upload Card (right at top!)
    item {
      SectionCard(
        title = "Xem trước màn E-Ink (${panel.sizeLabel})",
        subtitle = if (preview != null) {
          "Chạm kéo hoặc chụm 2 ngón trực tiếp trên màn hình để căn khung."
        } else {
          "Chọn ảnh từ thư viện để xem trước và gửi lên mặt Ảnh (Mặt 2)."
        },
        icon = Icons.Rounded.Image,
        badgeShape = MaterialShapes.Clover4Leaf.toShape(),
      ) {
        val bitmap = preview
        // Simulated white E-Ink bezel housing
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = MaterialTheme.shapes.small,
          color = Color(0xFFF3F3EE),
          tonalElevation = 1.dp,
        ) {
          val screenShape = MaterialTheme.shapes.extraSmall
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .padding(10.dp)
              .aspectRatio(panel.width.toFloat() / panel.height.toFloat())
              .clip(screenShape)
              .background(Color(0xFFFAFAFA))
              .border(1.5.dp, Color(0xFF222222), screenShape),
            contentAlignment = Alignment.Center,
          ) {
            if (bitmap == null) {
              Text(
                text = "Chưa chọn ảnh\n(${panel.label})",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF666666),
                textAlign = TextAlign.Center,
              )
            } else {
              val painter = remember(bitmap) {
                BitmapPainter(
                  image = bitmap.asImageBitmap(),
                  filterQuality = FilterQuality.None,
                )
              }
              Image(
                painter = painter,
                contentDescription = "Xem trước ảnh E-Ink",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                  .fillMaxSize()
                  .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                      viewModel.applyImageGesture(zoom, pan.x, pan.y)
                    }
                  },
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AppTonalButton(
            text = "Chọn ảnh",
            onClick = {
              imagePicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
              )
            },
            icon = Icons.Rounded.Image,
            modifier = Modifier.weight(1f),
          )
          AppPrimaryButton(
            text = "Gửi ảnh",
            onClick = viewModel::uploadImage,
            enabled = ready && preview != null && !busy,
            icon = Icons.Rounded.Upload,
            modifier = Modifier.weight(1f),
          )
        }

        if (imageUploading || uploadStatus != null) {
          val animUp by animateFloatAsState(
            targetValue = (uploadProgress / 100f).coerceIn(0f, 1f),
            label = "uploadProgress",
          )
          if (imageUploading && uploadProgress == 0) {
            LinearProgressIndicator(
              modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            )
          } else {
            LinearProgressIndicator(
              progress = { animUp },
              modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            )
          }
          Text(
            text = uploadStatus ?: "$uploadProgress%",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    // Sub-mode switcher: Ảnh/GIF · QR/Bank · Thẻ chữ · Dashboard
    item {
      val subTabs = listOf("Ảnh/GIF", "QR/Bank", "Thẻ chữ", "Dashboard")
      SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        subTabs.forEachIndexed { idx, label ->
          SegmentedButton(
            selected = subTab == idx,
            onClick = { subTab = idx },
            shape = SegmentedButtonDefaults.itemShape(idx, subTabs.size),
            label = { Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
          )
        }
      }
    }

    if (subTab == 1) {
      item {
        val selectedBank = VietQrBuilder.BANKS[qrBankIdx.coerceIn(0, VietQrBuilder.BANKS.lastIndex)]
        SectionCard(
          title = "Tạo mã QR & VietQR Chuyển khoản",
          subtitle = "Vẽ QR chuẩn 1-bit pixel sắc nét kèm chữ không răng cưa lên màn E-Ink.",
          icon = Icons.Rounded.QrCode2,
        ) {
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf(true to "VietQR Ngân hàng", false to "Link / Chữ").forEachIndexed { i, (isBank, lbl) ->
              SegmentedButton(
                selected = qrIsBank == isBank,
                onClick = { qrIsBank = isBank },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                label = { Text(lbl, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
              )
            }
          }
          if (qrIsBank) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Ngân hàng", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
              Box {
                OutlinedButton(onClick = { qrBankMenuOpen = true }) {
                  Text(selectedBank.shortName, maxLines = 1, softWrap = false)
                }
                DropdownMenu(expanded = qrBankMenuOpen, onDismissRequest = { qrBankMenuOpen = false }) {
                  VietQrBuilder.BANKS.forEachIndexed { i, b ->
                    DropdownMenuItem(
                      text = { Text("${b.shortName} (${b.bin})") },
                      onClick = {
                        qrBankIdx = i
                        qrBankMenuOpen = false
                      },
                    )
                  }
                }
              }
            }
            OutlinedTextField(
              value = qrAccount,
              onValueChange = { qrAccount = it },
              label = { Text("Số tài khoản") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = qrAmount,
              onValueChange = { qrAmount = it.filter { ch -> ch.isDigit() } },
              label = { Text("Số tiền VND (tuỳ chọn)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = qrNote,
              onValueChange = { qrNote = it },
              label = { Text("Nội dung chuyển khoản (tuỳ chọn)") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
          } else {
            OutlinedTextField(
              value = qrLink,
              onValueChange = { qrLink = it },
              label = { Text("Link URL hoặc văn bản") },
              maxLines = 3,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Đảo nền đen / chữ trắng", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = qrInvert, onCheckedChange = { qrInvert = it })
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTonalButton(
              text = "Xem trước",
              onClick = {
                viewModel.generateAndApplyQrCard(
                  isVietQr = qrIsBank,
                  bankBin = selectedBank.bin,
                  bankName = selectedBank.shortName,
                  account = qrAccount,
                  amountVnd = qrAmount.toLongOrNull(),
                  note = qrNote,
                  linkOrText = qrLink,
                  invert = qrInvert,
                  pushNow = false,
                )
              },
              icon = Icons.Rounded.QrCode2,
              modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
              text = "Tạo & Đẩy",
              onClick = {
                viewModel.generateAndApplyQrCard(
                  isVietQr = qrIsBank,
                  bankBin = selectedBank.bin,
                  bankName = selectedBank.shortName,
                  account = qrAccount,
                  amountVnd = qrAmount.toLongOrNull(),
                  note = qrNote,
                  linkOrText = qrLink,
                  invert = qrInvert,
                  pushNow = true,
                )
              },
              enabled = ready && !busy,
              icon = Icons.Rounded.Upload,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    if (subTab == 2) {
      item {
        SectionCard(
          title = "Thẻ Chữ Tiếng Việt & Câu Vui",
          subtitle = "Render 1-bit không khử răng cưa giúp chữ nhỏ đọc rõ trên E-Ink.",
          icon = Icons.Rounded.TextFields,
        ) {
          OutlinedTextField(
            value = cardTitle,
            onValueChange = { cardTitle = it },
            label = { Text("Tiêu đề (để trống nếu muốn bỏ thanh đen)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = cardBody,
            onValueChange = { cardBody = it },
            label = { Text("Nội dung hiển thị") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
          )
          AppOutlinedButton(
            text = "Gợi ý câu vui",
            onClick = {
              val nextIdx = (EinkCardRenderer.FUN_QUOTES.indexOf(cardBody) + 1) % EinkCardRenderer.FUN_QUOTES.size
              cardBody = EinkCardRenderer.FUN_QUOTES[nextIdx]
            },
            icon = Icons.Rounded.Casino,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Căn giữa chữ", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = cardCentered, onCheckedChange = { cardCentered = it })
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Khung viền", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = cardBordered, onCheckedChange = { cardBordered = it })
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Đảo màu đen/trắng", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = cardInverted, onCheckedChange = { cardInverted = it })
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTonalButton(
              text = "Xem trước",
              onClick = { viewModel.generateAndApplyTextCard(cardTitle, cardBody, cardCentered, cardInverted, cardBordered, pushNow = false) },
              icon = Icons.Rounded.TextFields,
              modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
              text = "Tạo & Đẩy",
              onClick = { viewModel.generateAndApplyTextCard(cardTitle, cardBody, cardCentered, cardInverted, cardBordered, pushNow = true) },
              enabled = ready && !busy,
              icon = Icons.Rounded.Upload,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    if (subTab == 3) {
      item {
        val selectedCity = LiveDashboardClient.CITIES[dashCityIdx.coerceIn(0, LiveDashboardClient.CITIES.lastIndex)]
        SectionCard(
          title = "Live Dashboard E-Ink",
          subtitle = "Lấy dữ liệu Thời tiết (Open-Meteo), Crypto (Binance) và Bóng đá (ESPN) đẩy thẳng lên màn hình.",
          icon = Icons.Rounded.CloudSync,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Khu vực Thời tiết", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Box {
              OutlinedButton(onClick = { dashCityMenuOpen = true }) {
                Text(selectedCity.name, maxLines = 1, softWrap = false)
              }
              DropdownMenu(expanded = dashCityMenuOpen, onDismissRequest = { dashCityMenuOpen = false }) {
                LiveDashboardClient.CITIES.forEachIndexed { idx, c ->
                  DropdownMenuItem(
                    text = { Text(c.name) },
                    onClick = {
                      dashCityIdx = idx
                      dashCityMenuOpen = false
                    },
                  )
                }
              }
            }
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTonalButton(
              text = "Thời tiết",
              onClick = { viewModel.fetchAndApplyDashboard(0, selectedCity, pushNow = false) },
              enabled = !dashboardBusy,
              icon = Icons.Rounded.WbSunny,
              loading = dashboardBusy,
              modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
              text = "Đẩy Thời tiết",
              onClick = { viewModel.fetchAndApplyDashboard(0, selectedCity, pushNow = true) },
              enabled = ready && !busy && !dashboardBusy,
              icon = Icons.Rounded.Upload,
              modifier = Modifier.weight(1f),
            )
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTonalButton(
              text = "Crypto 24h",
              onClick = { viewModel.fetchAndApplyDashboard(1, selectedCity, pushNow = false) },
              enabled = !dashboardBusy,
              icon = Icons.Rounded.CurrencyBitcoin,
              modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
              text = "Đẩy Crypto",
              onClick = { viewModel.fetchAndApplyDashboard(1, selectedCity, pushNow = true) },
              enabled = ready && !busy && !dashboardBusy,
              icon = Icons.Rounded.Upload,
              modifier = Modifier.weight(1f),
            )
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTonalButton(
              text = "Bóng đá",
              onClick = { viewModel.fetchAndApplyDashboard(2, selectedCity, pushNow = false) },
              enabled = !dashboardBusy,
              icon = Icons.Rounded.SportsSoccer,
              modifier = Modifier.weight(1f),
            )
            AppPrimaryButton(
              text = "Đẩy Bóng đá",
              onClick = { viewModel.fetchAndApplyDashboard(2, selectedCity, pushNow = true) },
              enabled = ready && !busy && !dashboardBusy,
              icon = Icons.Rounded.Upload,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }

    // 2. Video & GIF BLE Stream (DA14585 HMCLOCK only)
    if (subTab == 0 && isHmClock && !isNrf52811) {
      item {
        SectionCard(
          title = "Video & GIF Stream",
          subtitle = "Chọn Video MP4/WebM/MKV hoặc GIF từ máy (~4 FPS khớp nhịp E-Ink, phát trực tiếp).",
          icon = Icons.Rounded.Movie,
        ) {
          AppPrimaryButton(
            text = "Chọn Video / GIF",
            onClick = { mediaPicker.launch(arrayOf("video/*", "image/gif")) },
            enabled = ready && !busy && !animRunning,
            icon = Icons.Rounded.VideoLibrary,
            modifier = Modifier.fillMaxWidth(),
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Bật Dither (video màu)",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
              )
              Text(
                text = "Giảm bệt mảng tối khi phát video hoặc ảnh màu",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = animDither,
              onCheckedChange = viewModel::setAnimDither,
              enabled = !animRunning,
            )
          }

          if (animRunning) {
            AppOutlinedButton(
              text = "Dừng phát",
              onClick = viewModel::stopAnimation,
              icon = Icons.Rounded.Stop,
              modifier = Modifier.fillMaxWidth(),
            )
            val p = animProgress
            if (p == null) {
              LinearProgressIndicator(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(8.dp)
                  .clip(CircleShape),
              )
            } else {
              val animatedP by animateFloatAsState(targetValue = p, label = "animProgress")
              LinearProgressIndicator(
                progress = { animatedP },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(8.dp)
                  .clip(CircleShape),
              )
            }
          }
          animStatus?.let { msg ->
            Text(
              text = msg,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    // 3. Crop, Rotate, Contrast & Dither Controls
    if (subTab == 0) {
      item {
      SectionCard(
        title = "Cắt ghép & Chỉnh màu",
        subtitle = "Áp dụng cho cả ảnh tĩnh và tỷ lệ khung của Video/GIF.",
        icon = Icons.Rounded.Crop,
      ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          val fitModes = listOf(true to "Lấp đầy", false to "Vừa khung")
          fitModes.forEachIndexed { index, (crop, label) ->
            SegmentedButton(
              selected = imageCrop == crop,
              onClick = { viewModel.setImageCrop(crop) },
              shape = SegmentedButtonDefaults.itemShape(index, fitModes.size),
              label = { Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            )
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          AppOutlinedButton(
            text = "Xoay 90° ($imageRotation°)",
            onClick = viewModel::rotateImage90,
            enabled = preview != null,
            icon = Icons.AutoMirrored.Rounded.RotateRight,
            modifier = Modifier.weight(1f),
          )
          AppOutlinedButton(
            text = "Đặt lại",
            onClick = viewModel::resetImageTransform,
            enabled = preview != null,
            icon = Icons.Rounded.Refresh,
            modifier = Modifier.weight(1f),
          )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "Thu phóng: ${String.format(Locale.US, "%.2fx", imageZoom)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Slider(
            value = imageZoom,
            onValueChange = viewModel::setImageZoom,
            valueRange = 0.5f..3.0f,
            enabled = preview != null,
          )
          Text(
            text = "Độ tương phản: ${String.format(Locale.US, "%.2fx", imageContrast)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Slider(
            value = imageContrast,
            onValueChange = viewModel::setImageContrast,
            valueRange = 0.6f..1.8f,
            enabled = preview != null,
          )
          Text(
            text = "Căn ngang: ${(imagePanX * 100).roundToInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Slider(
            value = imagePanX,
            onValueChange = { viewModel.setImagePan(it, imagePanY) },
            valueRange = -1f..1f,
            enabled = preview != null,
          )
          Text(
            text = "Căn dọc: ${(imagePanY * 100).roundToInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Slider(
            value = imagePanY,
            onValueChange = { viewModel.setImagePan(imagePanX, it) },
            valueRange = -1f..1f,
            enabled = preview != null,
          )
        }

        Text(
          text = "Thuật toán đen trắng",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          val modes = ImageProcessor.DitherMode.entries
          modes.forEachIndexed { index, mode ->
            SegmentedButton(
              selected = imageDitherMode == mode,
              onClick = { viewModel.setImageDitherMode(mode) },
              shape = SegmentedButtonDefaults.itemShape(index, modes.size),
              label = { Text(mode.label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            )
          }
        }
      }
      }
    }

    // 4. Panel Size & Color Plane Settings
    item {
      SectionCard(
        title = "Cấu hình tấm nền",
        subtitle = "Tự động nhận kích thước từ đồng hồ (2.13\" BW 212×104, 2.13\" BWR 250×128, 2.9\" 296×128).",
        icon = Icons.Rounded.AspectRatio,
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Kích thước màn hình", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
              text = panel.label,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Box {
            OutlinedButton(
              onClick = { panelMenuOpen = true },
              modifier = Modifier
                .defaultMinSize(minWidth = 1.dp, minHeight = 40.dp)
                .height(40.dp),
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
              Text(panel.sizeLabel, maxLines = 1, softWrap = false)
            }
            DropdownMenu(
              expanded = panelMenuOpen,
              onDismissRequest = { panelMenuOpen = false },
            ) {
              PanelSize.entries.forEach { candidate ->
                DropdownMenuItem(
                  text = { Text(candidate.label) },
                  onClick = {
                    panelMenuOpen = false
                    viewModel.selectPanel(candidate)
                  },
                )
              }
            }
          }
        }
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          val modes = listOf(false to "Đen / Trắng", true to "3 màu (+Đỏ)")
          modes.forEachIndexed { index, (red, label) ->
            SegmentedButton(
              selected = redEnabled == red,
              onClick = { viewModel.setRedEnabled(red) },
              shape = SegmentedButtonDefaults.itemShape(index, modes.size),
              enabled = !red || redCapable,
              label = { Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            )
          }
        }
      }
    }
  }
}
