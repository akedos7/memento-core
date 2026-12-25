package app.memento.android

import android.content.ContentProviderClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Ayarlar'daki "Duyulardan kayıt al" satırı ve gelen kayıtlar: ne zaman, hangi duyudan, hangi sözden. Renkler uygulamanın görünümünden gelir. */
@Composable
fun DuyuAyari(metin: Color, soluk: Color, vurgu: Color, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val surum = DuyuKapisi.surum
    val acik = remember(surum) { DuyuKapisi.acik(ctx) }
    val izler = remember(surum) { DuyuKapisi.defter(ctx).izler }
    var hepsi by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text("Duyulardan kayıt al", Modifier.weight(1f), color = metin, fontSize = 15.sp)
            Switch(acik, { DuyuKapisi.ayarla(ctx, it) })
        }
        if (izler.isEmpty()) Text(
            if (acik) "Doppler duyduğunu buraya kendisi yazar, sen yalnız yanlışı düzeltirsin." else "Kapalı. Doppler buraya bir şey yazamaz.",
            color = soluk, fontSize = 13.sp,
        )
        izler.take(if (hepsi) 50 else 5).forEach { i ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(i.metin, color = if (i.geriAlindi) soluk else metin, fontSize = 14.sp, textDecoration = if (i.geriAlindi) TextDecoration.LineThrough else null)
                    Text("${i.duyu} · ${MementoKutu.tarih(i.an)} · “${i.soz}”", color = soluk, fontSize = 12.sp, maxLines = 2)
                }
                if (i.geri != null && !i.geriAlindi) TextButton({ kapi(ctx)?.let { DuyuKapisi.geriAl(ctx, it, i.kimlik) } }) { Text("Geri al", color = vurgu) }
            }
        }
        if (!hepsi && izler.size > 5) TextButton({ hepsi = true }) { Text("Daha eskileri göster", color = vurgu) }
    }
}

private fun kapi(ctx: android.content.Context): DuyuKapisi? {
    val c: ContentProviderClient = ctx.contentResolver.acquireContentProviderClient("${ctx.packageName}.duyu") ?: return null
    return c.use { it.localContentProvider as? DuyuKapisi }
}
