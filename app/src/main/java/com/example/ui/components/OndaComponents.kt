package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Fastfood
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.GroupCategory
import com.example.domain.model.SyncTransportType
import com.example.ui.theme.LocalOndaColors
import com.example.ui.theme.MemberAvatarPalette
import com.example.ui.theme.OutfitFontFamily

/**
 * Clean, breathable editorial card surface with warm hairline framing and generous padding.
 */
@Composable
fun EditorialCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentPadding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, LocalOndaColors.current.subtleBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

/**
 * Gentle, organic concentric ripple visualization for discovering nearby phones without internet.
 */
@Composable
fun NearbyRippleCanvas(
    isActive: Boolean,
    isSuccess: Boolean,
    transport: SyncTransportType,
    modifier: Modifier = Modifier
) {
    val ondaColors = LocalOndaColors.current
    val pulseColor = when {
        isSuccess -> ondaColors.owedMint
        transport == SyncTransportType.BLUETOOTH_RFCOMM -> ondaColors.meshCobalt
        else -> ondaColors.brandTerracotta
    }

    val transition = rememberInfiniteTransition(label = "nearby_ripple")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ripple_phase"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = (minOf(size.width, size.height) / 2f) * 0.92f
            val baseRing = maxRadius * 0.30f

            // Quiet concentric guides
            listOf(0.50f, 0.78f).forEach { factor ->
                drawCircle(
                    color = pulseColor.copy(alpha = 0.10f),
                    radius = maxRadius * factor,
                    center = center,
                    style = Stroke(width = 1.8f)
                )
            }

            if (isActive) {
                for (i in 0..2) {
                    val p = (phase + i * 0.33f) % 1f
                    val radius = baseRing + (maxRadius - baseRing) * p
                    val alpha = (1f - p) * 0.45f
                    drawCircle(
                        color = pulseColor.copy(alpha = alpha),
                        radius = radius,
                        center = center,
                        style = Stroke(width = 4f)
                    )
                }
            }

            drawCircle(
                color = pulseColor.copy(alpha = if (isActive || isSuccess) 0.16f else 0.08f),
                radius = baseRing,
                center = center
            )
        }

        Surface(
            shape = CircleShape,
            color = pulseColor,
            modifier = Modifier.size(56.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = transportIcon(transport),
                    contentDescription = transport.label,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

/**
 * Crisp Outfit-styled currency figure with clean tabular legibility.
 */
@Composable
fun AmountText(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    fontSize: TextUnit = 17.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        color = color,
        fontFamily = OutfitFontFamily,
        fontSize = fontSize,
        fontWeight = fontWeight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
fun EncryptedNoticeRow(
    text: String = "End-to-end encrypted",
    modifier: Modifier = Modifier
) {
    val ondaColors = LocalOndaColors.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.Lock,
            contentDescription = null,
            tint = ondaColors.owedMint,
            modifier = Modifier.size(13.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MemberAvatar(
    name: String,
    colorIndex: Int,
    size: Dp = 38.dp,
    isShadow: Boolean = false
) {
    val bg = MemberAvatarPalette[colorIndex.coerceAtLeast(0) % MemberAvatarPalette.size]
    val initials = name.trim()
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifBlank { "?" }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (isShadow) bg.copy(alpha = 0.18f) else bg),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (isShadow) bg else Color.White
        )
    }
}

fun groupCategoryIcon(categoryName: String): ImageVector = when (categoryName) {
    GroupCategory.TRIP.name -> Icons.Filled.FlightTakeoff
    GroupCategory.HOME.name -> Icons.Filled.Home
    GroupCategory.EXPEDITION.name -> Icons.Filled.Terrain
    GroupCategory.EVENT.name -> Icons.Filled.Groups
    GroupCategory.COUPLE.name -> Icons.Filled.AccountBalanceWallet
    else -> Icons.Filled.ReceiptLong
}

fun expenseCategoryIcon(categoryName: String): ImageVector = when (categoryName) {
    ExpenseCategory.FOOD.name -> Icons.Filled.Fastfood
    ExpenseCategory.STAY.name -> Icons.Filled.Hotel
    ExpenseCategory.TRANSPORT.name -> Icons.Filled.DirectionsCar
    ExpenseCategory.GROCERIES.name -> Icons.Filled.ShoppingBag
    ExpenseCategory.ENTERTAINMENT.name -> Icons.Filled.Movie
    ExpenseCategory.GEAR.name -> Icons.Filled.ShoppingBag
    ExpenseCategory.UTILITIES.name -> Icons.Filled.Home
    else -> Icons.Filled.ReceiptLong
}

fun transportIcon(transport: SyncTransportType): ImageVector = when (transport) {
    SyncTransportType.WIFI_DIRECT -> Icons.Filled.WifiTethering
    SyncTransportType.BLUETOOTH_RFCOMM -> Icons.Filled.Bluetooth
    SyncTransportType.LOCAL_NSD -> Icons.Filled.Wifi
    SyncTransportType.DELTA_SNAPSHOT -> Icons.Filled.QrCode2
    SyncTransportType.CLOUDFLARE_EDGE -> Icons.Filled.CloudQueue
}

@Composable
fun SectionHeader(
    title: String,
    trailing: @Composable (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}
