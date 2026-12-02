package com.baverelci.accessgrab.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun DownloadCompletedCard(
    title: String,
    format: String,
    hasActiveSearchList: Boolean = false,
    onOpenFile: () -> Unit,
    onDismissKeepList: (() -> Unit)? = null,
    onNewMedia: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dismissLabel = if (hasActiveSearchList) "Tamam (Listede Kal)" else "Yeni Medya"
    val dismissAction = if (hasActiveSearchList && onDismissKeepList != null) onDismissKeepList else onNewMedia

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f)),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenFile)
            .semantics {
                this.liveRegion = LiveRegionMode.Polite
                this.contentDescription = if (hasActiveSearchList) {
                    "İndirme tamamlandı: $title, $format. Arama listeniz aşağıda korunuyor."
                } else {
                    "İndirme tamamlandı! $title, $format."
                }
                this.role = Role.Button
                this.customActions = listOf(
                    CustomAccessibilityAction("Kütüphanede Gör") {
                        onOpenFile()
                        true
                    },
                    CustomAccessibilityAction(dismissLabel) {
                        dismissAction()
                        true
                    }
                )
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
                .clearAndSetSemantics { },
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "İndirme Tamamlandı! (%100)",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = format,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                    )
                }
            }

            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AccessibleButton(
                    text = "Kütüphanede Gör",
                    contentDesc = "Kütüphane sekmesine geç ve indirilen dosyayı görüntüle",
                    icon = Icons.Default.FolderOpen,
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenFile
                )

                AccessibleButton(
                    text = dismissLabel,
                    contentDesc = if (hasActiveSearchList) "Bu bildirimi kapat ve mevcut arama listesinde kal" else "Yeni bir medya indirmek için sıfırla",
                    icon = if (hasActiveSearchList) Icons.Default.Close else null,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    onClick = dismissAction
                )
            }
        }
    }
}
