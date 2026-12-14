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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.epdclock.m3.ble.PanelSize
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.protocol.ImageProcessor
import com.epdclock.m3.ui.ClockViewModel
import com.epdclock.m3.ui.components.SectionCard
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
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

  val ready = connection == ConnectionState.READY
  val isHmClock = info == null || info?.protocol == ProtocolType.HMCLOCK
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
      ) {
        val bitmap = preview
        // Simulated white E-Ink bezel housing
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          color = Color(0xFFF3F3EE),
          tonalElevation = 1.dp,
        ) {
          val screenShape = RoundedCornerShape(8.dp)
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
          FilledTonalButton(
            onClick = {
              imagePicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
              )
            },
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Chọn ảnh", maxLines = 1)
          }
          Button(
            onClick = viewModel::uploadImage,
            enabled = ready && preview != null && !busy,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Gửi lên đồng hồ", maxLines = 1)
          }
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
                .clip(RoundedCornerShape(4.dp)),
            )
          } else {
            LinearProgressIndicator(
              progress = { animUp },
              modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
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

    // 2. Animation / Video / Bad Apple BLE Stream
    if (isHmClock) {
      item {
        SectionCard(
          title = "Video & GIF Stream (Bad Apple!!)",
          subtitle = "Hỗ trợ chọn Video MP4/WebM/MKV hoặc GIF dài 3+ phút (~4 FPS khớp nhịp E-Ink, phát trực tiếp ngay).",
          icon = Icons.Rounded.Movie,
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { mediaPicker.launch(arrayOf("video/*", "image/gif")) },
              enabled = ready && !busy && !animRunning,
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Chọn Video / GIF", maxLines = 1)
            }
            FilledTonalButton(
              onClick = { viewModel.startBadAppleDemoAnimation() },
              enabled = ready && !busy && !animRunning,
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Demo Bad Apple", maxLines = 1)
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            FilterChip(
              selected = animDither,
              onClick = { viewModel.setAnimDither(!animDither) },
              enabled = !animRunning,
              label = { Text("Bật Dither (video màu)") },
            )
            Spacer(Modifier.weight(1f))
            if (animRunning) {
              OutlinedButton(onClick = viewModel::stopAnimation) {
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Dừng")
              }
            }
          }

          if (animRunning) {
            val p = animProgress
            if (p == null) {
              LinearProgressIndicator(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(8.dp)
                  .clip(RoundedCornerShape(4.dp)),
              )
            } else {
              val animatedP by animateFloatAsState(targetValue = p, label = "animProgress")
              LinearProgressIndicator(
                progress = { animatedP },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(8.dp)
                  .clip(RoundedCornerShape(4.dp)),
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
    item {
      SectionCard(
        title = "Cắt ghép & Chỉnh màu",
        subtitle = "Áp dụng cho cả ảnh tĩnh và tỷ lệ khung của Video/GIF.",
        icon = Icons.Rounded.Crop,
      ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
          val fitModes = listOf(true to "Lấp đầy (Crop)", false to "Vừa khung (Fit)")
          fitModes.forEachIndexed { index, (crop, label) ->
            SegmentedButton(
              selected = imageCrop == crop,
              onClick = { viewModel.setImageCrop(crop) },
              shape = SegmentedButtonDefaults.itemShape(index, fitModes.size),
              label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = viewModel::rotateImage90,
            enabled = preview != null,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Xoay 90° ($imageRotation°)", maxLines = 1)
          }
          OutlinedButton(
            onClick = viewModel::resetImageTransform,
            enabled = preview != null,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Đặt lại", maxLines = 1)
          }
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
            text = "Căn ngang / dọc (hoặc kéo trực tiếp lên ảnh)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Slider(
              value = imagePanX,
              onValueChange = { viewModel.setImagePan(it, imagePanY) },
              valueRange = -1f..1f,
              enabled = preview != null,
              modifier = Modifier.weight(1f),
            )
            Slider(
              value = imagePanY,
              onValueChange = { viewModel.setImagePan(imagePanX, it) },
              valueRange = -1f..1f,
              enabled = preview != null,
              modifier = Modifier.weight(1f),
            )
          }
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
              label = { Text(mode.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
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
          horizontalArrangement = Arrangement.SpaceBetween,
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
            OutlinedButton(onClick = { panelMenuOpen = true }) {
              Text(panel.sizeLabel)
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
          val modes = listOf(false to "Đen / Trắng", true to "3 màu (Đen/Trắng/Đỏ)")
          modes.forEachIndexed { index, (red, label) ->
            SegmentedButton(
              selected = redEnabled == red,
              onClick = { viewModel.setRedEnabled(red) },
              shape = SegmentedButtonDefaults.itemShape(index, modes.size),
              enabled = !red || redCapable,
              label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
          }
        }
      }
    }
  }
}
