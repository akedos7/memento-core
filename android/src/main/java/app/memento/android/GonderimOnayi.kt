package app.memento.android

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties

/**
 * Gönderimden sonra "Memento aldı mı?" diye sorar. Karşı taraf telefona haber dönmez: kullanıcı orada İptal'e basmış
 * ya da sayfa hiç açılmamış olabilir. Bu yüzden kayıtlar yalnız "Evet" denince gönderildi sayılır ([onAldi]);
 * "Hayır" denirse ya da uygulama kapanırsa beklemeye devam eder. Aynı kaydın ikinci kez gitmesi zararsızdır.
 *
 * [giden] yola çıkan kayıtların kimlikleri (`Sent.ids`); null ise bir şey gösterilmez. İki cevapta da önce [onKapat]
 * çağrılır, [giden] orada null yapılmalı.
 */
@Composable
fun GonderimOnayi(giden: Collection<String>?, hedef: String = "Memento", onKapat: () -> Unit, onAldi: (Set<String>) -> Unit) {
    if (giden == null) return
    AlertDialog(
        onDismissRequest = onKapat,
        properties = DialogProperties(dismissOnClickOutside = false),
        containerColor = MementoColors.surface,
        titleContentColor = MementoColors.text,
        textContentColor = MementoColors.muted,
        title = { Text("$hedef kayıtları aldı mı?") },
        text = { Text("$hedef içinde onay verdiysen Evet'e bas. İptal ettiysen ya da açılmadıysa Hayır'a bas; ${giden.size} kayıt burada beklemeye devam eder.") },
        confirmButton = { TextButton(onClick = { onKapat(); onAldi(giden.toSet()) }) { Text("Evet, aldı", color = MementoColors.lavender) } },
        dismissButton = { TextButton(onClick = onKapat) { Text("Hayır", color = MementoColors.text) } },
    )
}
