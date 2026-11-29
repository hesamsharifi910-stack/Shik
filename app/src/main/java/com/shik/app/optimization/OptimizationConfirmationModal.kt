package com.shik.app.optimization

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shik.app.ui.locale.shikString
import com.shik.app.ui.theme.ShikColors

sealed interface OptimizationConfirmationAction {
    data class DeleteFiles(val paths: List<String>) : OptimizationConfirmationAction
    data object ClearShikCache : OptimizationConfirmationAction
}

data class OptimizationPendingConfirmation(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val cancelLabel: String,
    val impactSummary: String? = null,
    val affectedPaths: List<String> = emptyList(),
    val isDestructive: Boolean = true,
    val icon: ImageVector = if (isDestructive) Icons.Outlined.DeleteOutline else Icons.Outlined.CleaningServices,
    val testTag: String = "optimization_confirmation_modal",
    val action: OptimizationConfirmationAction
)

/**
 * Generic confirmation modal used across Device Optimization before deleting residual/duplicate/large
 * files or clearing application caches.
 */
@Composable
fun OptimizationConfirmationModal(
    pending: OptimizationPendingConfirmation?,
    busy: Boolean,
    onConfirm: (OptimizationPendingConfirmation) -> Unit,
    onDismiss: () -> Unit
) {
    if (pending == null) return

    val accentColor = if (pending.isDestructive) ShikColors.DangerRed else ShikColors.RoyalBlue
    val accentTint = if (pending.isDestructive) ShikColors.DangerTint else ShikColors.SurfaceTint

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        modifier = Modifier.testTag(pending.testTag),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(accentTint),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = pending.icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = pending.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = accentColor,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = pending.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = ShikColors.TextPrimary
                )

                pending.impactSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accentTint,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelLarge,
                            color = accentColor,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                if (pending.affectedPaths.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ShikColors.SurfaceMuted,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            pending.affectedPaths.take(6).forEach { path ->
                                Text(
                                    text = "• $path",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ShikColors.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (pending.affectedPaths.size > 6) {
                                Text(
                                    text = shikString(
                                        "و ${pending.affectedPaths.size - 6} مورد دیگر…",
                                        "and ${pending.affectedPaths.size - 6} more item(s)…"
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ShikColors.DeepBlue,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                onClick = { onConfirm(pending) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("optimization_confirm_action_button")
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(Modifier.size(6.dp))
                }
                Text(pending.confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy,
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("optimization_confirm_cancel_button")
            ) {
                Text(pending.cancelLabel)
            }
        }
    )
}
