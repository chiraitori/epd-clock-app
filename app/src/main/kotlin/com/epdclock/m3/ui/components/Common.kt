package com.epdclock.m3.ui.components

import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
 * Material 3 Expressive card with M3 shape tokens and an expressive [MaterialShapes] icon badge.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionCard(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  icon: ImageVector? = null,
  badgeShape: Shape? = null,
  trailing: (@Composable () -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val iconShape = badgeShape ?: MaterialShapes.Square.toShape()
  OutlinedCard(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.medium,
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
            shape = iconShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(38.dp),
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

/** Uniform-height primary button with M3 Expressive morphing press shapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    shapes = ButtonDefaults.shapes(),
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

/** Uniform-height tonal button matching [AppPrimaryButton] with M3 Expressive shapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    shapes = ButtonDefaults.shapes(),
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

/** Uniform-height outlined button matching [AppPrimaryButton] with M3 Expressive shapes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    shapes = ButtonDefaults.shapes(),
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
      LoadingIndicator(
        modifier = Modifier.size(18.dp),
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

/** Expressive shape-morphing hero icon badge / ContainedLoadingIndicator. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveHeroBadge(
  icon: ImageVector,
  active: Boolean,
  loading: Boolean = false,
  modifier: Modifier = Modifier,
) {
  if (loading) {
    ContainedLoadingIndicator(
      modifier = modifier.size(46.dp),
      containerColor = MaterialTheme.colorScheme.primaryContainer,
      indicatorColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )
  } else {
    val shape = if (active) MaterialShapes.Cookie9Sided.toShape() else MaterialShapes.Square.toShape()
    Surface(
      shape = shape,
      color = if (active) {
        MaterialTheme.colorScheme.primary
      } else {
        MaterialTheme.colorScheme.secondaryContainer
      },
      modifier = modifier.size(46.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = if (active) {
            MaterialTheme.colorScheme.onPrimary
          } else {
            MaterialTheme.colorScheme.onSecondaryContainer
          },
          modifier = Modifier.size(22.dp),
        )
      }
    }
  }
}

/** Equal-width selectable pill card with M3 Expressive corner morphing on selection. */
@Composable
fun SelectablePillButton(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  showCheck: Boolean = true,
) {
  val cornerRadius by animateDpAsState(
    targetValue = if (selected) 22.dp else 12.dp,
    label = "pillShapeMorph",
  )
  Surface(
    onClick = onClick,
    enabled = enabled,
    modifier = modifier.height(40.dp),
    shape = RoundedCornerShape(cornerRadius),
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

/** Compact metric tile used in dashboard hero headers with an M3 Expressive icon badge. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    shape = MaterialTheme.shapes.small,
    color = containerColor,
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Surface(
        shape = MaterialShapes.Square.toShape(),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
        modifier = Modifier.size(28.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
          )
        }
      }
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

/** Small rounded status pill using M3 Pill shape. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatusPill(
  text: String,
  containerColor: Color,
  contentColor: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = MaterialShapes.Pill.toShape(),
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
