package com.baverelci.accessgrab.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun UserGuideDialog(
    onDismiss: () -> Unit
) {
    val guideItems = listOf(
        "1. AccessGrab Canlı Radyo & Radyodaki Şarkıyı Bulma" to "İndir sekmesindeki 'AccessGrab Radyo' butonuna basarak Türkü, Arabesk, Pop, Haber, Tasavvuf kategorilerini veya şehir adıyla yerel/dünya radyolarını canlı dinleyebilirsiniz. Radyo çalarken 'Radyoda Çalan Bu Şarkıyı Bul & İndir' butonuyla yayını kesmeden şarkıyı tanıyıp MP3 indirebilirsiniz.",
        "2. Çalan Şarkıyı Bul (Müzik Tanıma Asistanı)" to "Dışarıda veya televizyonda bir müzik duyduğunuzda 'Çalan Şarkıyı Bul (Müzik Asistanı)' butonuna basın. Uygulama ortam müziğini 6 saniye dinleyip şarkıyı tanır, doğrudan HD oynatıcıda açar ve indirme listesini hazırlar.",
        "3. Bas Güçlendirici, Tekrarla, Karışık Çal & Saniye İşaretle" to "Oynatıcıda 'Ekolayzır' butonuyla Güçlü Bas veya Net Konuşma profiline geçebilir, 'Tekrarla' ile tek şarkıyı döngüye alabilir, 'Karışık' ile rastgele çalabilir ve 'Saniyeyi İşaretle' ile uzun kayıtlarda yer imi bırakabilirsiniz.",
        "4. Şarkı Sözleri & Akıllı Kısa Video Özeti" to "Oynatıcıda veya arama sonuçlarının seçenekler menüsünde 'Şarkı Sözleri' ile sözleri okuyup kopyalayabilir, 'Videonun Kısa Özetini Çıkar' ile uzun videoları saniyeler içinde maddeler halinde okuyabilirsiniz.",
        "5. İnternetsiz Sese Dönüştür & Çoklu Seçim (Kütüphane)" to "Kütüphane'de indirdiğiniz bir videonun seçeneklerinden 'İnternetsiz Sese Dönüştür' diyerek internet harcamadan ses dosyasını çıkarabilir, üstteki 'Çoklu Seç' butonuyla birden fazla dosyayı tek seferde WhatsApp/Telegram'da paylaşabilirsiniz.",
        "6. %200 Ses Güçlendirici ve Çift SIM Uyumlu Zil Sesi" to "Oynatıcıdaki '%150 / %200 Ses' butonuyla kısık sesleri güçlendirebilir, 'Bu Saniyeden 30 Sn Zil Sesi Yap' veya Kütüphane seçenekleriyle Samsung, Xiaomi ve tüm çift SIM cihazlarda garantili zil/alarm/bildirim sesi atayabilirsiniz."
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.AccessibilityNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Kullanım ve Kısayol Rehberi",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() }
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                guideItems.forEach { (title, desc) ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.semantics { heading() }
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            AccessibleButton(
                text = "Kapat",
                contentDesc = "Kullanım rehberi bilgi penceresini kapat",
                icon = Icons.Default.Close,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                onClick = onDismiss
            )
        },
        shape = RoundedCornerShape(18.dp),
        containerColor = MaterialTheme.colorScheme.surface
    )
}
