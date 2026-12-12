package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.Kitchen
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.AppIconKind

/**
 * Distinct app badge artwork differentiating same-named apps across collections
 * (e.g. Home Pantry Cards vs Garden Pantry Cards).
 */
@Composable
fun CatalogAppBadge(
    iconKind: AppIconKind,
    appName: String,
    collectionName: String,
    size: Dp = 48.dp,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val (containerColor, contentColor, icon) = when (iconKind) {
        AppIconKind.PANTRY_JAR -> Triple(
            colorScheme.primaryContainer,
            colorScheme.onPrimaryContainer,
            Icons.Outlined.Kitchen,
        )
        AppIconKind.SEED_PACKET -> Triple(
            colorScheme.secondaryContainer,
            colorScheme.onSecondaryContainer,
            Icons.Outlined.Spa,
        )
        AppIconKind.HOME_LEDGER -> Triple(
            colorScheme.tertiaryContainer,
            colorScheme.onTertiaryContainer,
            Icons.Outlined.TaskAlt,
        )
        AppIconKind.RECIPE_BOOK -> Triple(
            colorScheme.surfaceContainerHigh,
            colorScheme.onSurface,
            Icons.AutoMirrored.Outlined.MenuBook,
        )
        AppIconKind.LEAF_GAUGE -> Triple(
            colorScheme.secondaryContainer,
            colorScheme.primary,
            Icons.Outlined.Eco,
        )
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .semantics {
                contentDescription = "$appName icon in $collectionName collection"
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(size * 0.54f),
        )
    }
}

/**
 * Nonfunctional geometric QR illustration for the enrollment landing page.
 * Displays an explicit notice that it is an illustration only — never a live token or camera flow.
 */
@Composable
fun QrIllustrationCard(
    grantLabel: String,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val surface = MaterialTheme.colorScheme.surface
    val outline = MaterialTheme.colorScheme.outlineVariant
    val label = stringResource(R.string.qr_illustration_label)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier
                    .size(84.dp)
                    .semantics { contentDescription = "$label for $grantLabel" },
                shape = RoundedCornerShape(12.dp),
                color = surface,
                border = BorderStroke(1.dp, outline),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                ) {
                    val grid = 9
                    val cell = this.size.minDimension / grid
                    fun drawFinder(col: Int, row: Int, color: Color) {
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(col * cell, row * cell),
                            size = Size(cell * 3f, cell * 3f),
                            cornerRadius = CornerRadius(cell * 0.4f, cell * 0.4f),
                        )
                        drawRect(
                            color = surface,
                            topLeft = Offset((col + 0.6f) * cell, (row + 0.6f) * cell),
                            size = Size(cell * 1.8f, cell * 1.8f),
                        )
                        drawRect(
                            color = color,
                            topLeft = Offset((col + 1.05f) * cell, (row + 1.05f) * cell),
                            size = Size(cell * 0.9f, cell * 0.9f),
                        )
                    }
                    drawFinder(0, 0, primary)
                    drawFinder(6, 0, primary)
                    drawFinder(0, 6, secondary)

                    val decorativeCells = listOf(
                        4 to 1, 4 to 2, 3 to 4, 4 to 4, 5 to 4,
                        4 to 5, 6 to 4, 7 to 5, 5 to 6, 6 to 7, 8 to 7, 7 to 8,
                    )
                    decorativeCells.forEach { (c, r) ->
                        drawRoundRect(
                            color = if ((c + r) % 2 == 0) primary else secondary,
                            topLeft = Offset(c * cell + 1f, r * cell + 1f),
                            size = Size(cell - 2f, cell - 2f),
                            cornerRadius = CornerRadius(2f, 2f),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Invite Landing Card",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Scanning or copying a link alone grants nothing. Complete identity confirmation, owner approval, and single-use redemption within 60 seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
