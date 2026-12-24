package app.memento.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject

/** Ayarlar'daki "Memento'ya kendiliğinden gönder" satırı. Renkler uygulamanın görünümünden gelir. */
@Composable
fun KutuAyari(metin: Color, soluk: Color, vurgu: Color, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var acik by remember { mutableStateOf(MementoKutu.acik(ctx)) }
    val durum = MementoKutu.durum
    val calisiyor = remember(durum) { MementoKutu.calisiyor(ctx) }
    LaunchedEffect(Unit) { MementoKutu.simdi(ctx) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text("Memento'ya kendiliğinden gönder", Modifier.weight(1f), color = metin, fontSize = 15.sp)
            Switch(acik, { acik = it; MementoKutu.ayarla(ctx, it) })
        }
        Text(
            if (acik) durum.metin.ifEmpty { "Kayıtlar şifrelenip sunucundaki kutuya bırakılır, Memento açılınca alır." }
            else "Kapalı. Kayıtlar yalnız sen gönderince gider.",
            color = soluk, fontSize = 13.sp,
        )
        if (acik && durum.onayBekleyen == null && calisiyor) TextButton({ MementoKutu.bastanGonder(ctx) }) { Text("Hepsini baştan gönder", color = vurgu) }
        if (acik && durum.onayBekleyen != null) {
            Text(
                "Memento'da kutuyu başka bir cihaza sen aldıysan ya da Memento'yu yeniden kurduysan onayla. Yapmadıysan onaylama.",
                color = soluk, fontSize = 13.sp,
            )
            TextButton({ MementoKutu.anahtariOnayla(ctx) }) { Text("Evet, ben yaptım", color = vurgu) }
        }
    }
}

/**
 * Uygulamanın kendi "bekliyor" işaretini kutuyla uyumlu tutar: [bekleyen] değişince gönderimi başlatır, kutuya
 * bırakılanları [onGitti] ile bildirir. Gönderildikten sonra değişmiş kayıt bildirilmez, beklemeye devam eder.
 */
@Composable
fun KutuTakip(bekleyen: List<JsonObject>, onGitti: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    val gitti by rememberUpdatedState(onGitti)
    val surum = MementoKutu.durum.surum
    LaunchedEffect(bekleyen, surum) {
        if (bekleyen.isEmpty() || !MementoKutu.acik(ctx)) return@LaunchedEffect
        val ids = MementoKutu.gidenler(ctx, bekleyen)
        if (ids.isNotEmpty()) gitti(ids)
    }
    LaunchedEffect(bekleyen) { if (bekleyen.isNotEmpty()) MementoKutu.degisti(ctx) }
}
