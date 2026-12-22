package app.memento.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.memento.core.Link
import app.memento.core.Reminders

/** Zarfı telefondan çıkaran yollar. Hepsi hazır zarf alır; zarf yalnız `Envelope` ile üretilir (S4 orada süzülür). */
object MementoSend {
    /** Memento'yu `#veri=` bağlantısıyla açar. Bağlantı çok uzunsa ya da tarayıcı yoksa false: [share] kullanılmalı. */
    fun open(ctx: Context, base: String, json: String): Boolean {
        if (!Link.fits(base, json)) return false
        return start(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(Link.url(base, json))))
    }

    /** Paylaş menüsü; kullanıcı Memento'yu seçer. */
    fun share(ctx: Context, summary: String, json: String): Boolean {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Link.shareText(summary, json))
        return start(ctx, Intent.createChooser(send, "Memento'ya gönder"))
    }

    /** Kullanıcının seçtiği dosyaya yazar (Memento › JSON Yükle). */
    fun write(ctx: Context, uri: Uri, json: String): Boolean = try {
        // "wt": var olan daha uzun bir dosyanın sonu kalıp JSON'u bozmasın.
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray(Charsets.UTF_8)) } != null
    } catch (_: Exception) {
        false
    }

    /** Hatırlatma zarfını Pusula'ya verir; Pusula onay ister. Pusula kurulu değilse ya da içe alma desteği yoksa false. */
    fun toPusula(ctx: Context, json: String): Boolean =
        start(ctx, Intent(Reminders.PUSULA_ACTION).setPackage(Reminders.PUSULA_PACKAGE).putExtra(Intent.EXTRA_TEXT, json))

    private fun start(ctx: Context, i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
