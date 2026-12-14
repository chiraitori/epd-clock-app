package com.epdclock.m3.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.epdclock.m3.ble.ConnectionState

val AppButtonHeight = 44.dp
val AppButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

/** Short Vietnamese label used by the top app bar and the connect screen. */
val ConnectionState.label: String
  get() = when (this) {
    ConnectionState.DISCONNECTED -> "Chưa kết nối"
    ConnectionState.SCANNING -> "Đang quét"
    ConnectionState.CONNECTING -> "Đang kết nối"
    ConnectionState.DISCOVERING -> "Đang đọc dịch vụ"
    ConnectionState.READY -> "Đã kết nối"
    ConnectionState.FAILED -> "Thất bại"
  }

/**
 * Clean Material 3 card with subtle hairline border and optional leading icon badge.
 */
@Composable
fun SectionCard(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  icon: ImageVector? = null,
  trailing: (@Composable () -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  OutlinedCard(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    colors = CardDefaults.outlinedCardColors(
      containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (icon != null) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(36.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }
        Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          subtitle?.let {
            Text(
              text = it,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        trailing?.invoke()
      }
      content()
    }
  }
}

/** Uniform-height primary button with compact padding so narrow phone columns never wrap or clip. */
@Composable
fun AppPrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  icon: ImageVector? = null,
  loading: Boolean = false,
) {
  Button(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier
      .defaultMinSize(minWidth = 1.dp, minHeight = AppButtonHeight)
      .height(AppButtonHeight),
    contentPadding = AppButtonPadding,
  ) {
    AppButtonContent(
      text = text,
      icon = icon,
      loading = loading,
      progressColor = MaterialTheme.colorScheme.onPrimary,
    )
  }
}

/** Uniform-height tonal button matching [AppPrimaryButton] pixel-for-pixel. */
@Composable
fun AppTonalButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  icon: ImageVector? = null,
  loading: Boolean = false,
) {
  FilledTonalButton(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier
      .defaultMinSize(minWidth = 1.dp, minHeight = AppButtonHeight)
      .height(AppButtonHeight),
    contentPadding = AppButtonPadding,
  ) {
    AppButtonContent(
      text = text,
      icon = icon,
      loading = loading,
      progressColor = MaterialTheme.colorScheme.onSecondaryContainer,
    )
  }
}

/** Uniform-height outlined button matching [AppPrimaryButton] pixel-for-pixel. */
@Composable
fun AppOutlinedButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  icon: ImageVector? = null,
) {
  OutlinedButton(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier
      .defaultMinSize(minWidth = 1.dp, minHeight = AppButtonHeight)
      .height(AppButtonHeight),
    contentPadding = AppButtonPadding,
  ) {
    AppButtonContent(
      text = text,
      icon = icon,
      loading = false,
      progressColor = MaterialTheme.colorScheme.primary,
    )
  }
}

@Composable
private fun AppButtonContent(
  text: String,
  icon: ImageVector?,
  loading: Boolean,
  progressColor: Color,
) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.Center,
  ) {
    if (loading) {
      CircularProgressIndicator(
        modifier = Modifier.size(16.dp),
        strokeWidth = 2.dp,
        color = progressColor,
      )
      Spacer(Modifier.width(6.dp))
    } else if (icon != null) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(6.dp))
    }
    Text(
      text = text,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/** Equal-width selectable pill card for uniform grids (no ragged FlowRow edges). */
@Composable
fun SelectablePillButton(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  showCheck: Boolean = true,
) {
  Surface(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.height(40.dp),
    shape = RoundedCornerShape(12.dp),
    color = if (selected) {
      MaterialTheme.colorScheme.secondaryContainer
    } else {
      MaterialTheme.colorScheme.surface
    },
    border = BorderStroke(
      width = 1.dp,
      color = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
      } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
      },
    ),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      if (selected && showCheck) {
        Icon(
          imageVector = Icons.Rounded.Check,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
      }
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        color = if (!enabled) {
          MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        } else if (selected) {
          MaterialTheme.colorScheme.onSecondaryContainer
        } else {
          MaterialTheme.colorScheme.onSurface
        },
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** Compact metric tile used in dashboard hero headers. */
@Composable
fun MetricTile(
  label: String,
  value: String,
  icon: ImageVector,
  modifier: Modifier = Modifier,
  containerColor: Color = MaterialTheme.colorScheme.surface,
  contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(14.dp),
    color = containerColor,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(18.dp),
      )
      Text(
        text = value,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = contentColor,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** Small rounded status pill. */
@Composable
fun StatusPill(
  text: String,
  containerColor: Color,
  contentColor: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(999.dp),
    color = containerColor,
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.SemiBold,
      color = contentColor,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    )
  }
}

/** One label/value pair inside a details card. */
@Composable
fun InfoRow(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
  mono: Boolean = false,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
      fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
      fontWeight = FontWeight.SemiBold,
      textAlign = TextAlign.End,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
  }
}
