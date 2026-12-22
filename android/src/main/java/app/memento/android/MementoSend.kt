package app.memento.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.memento.core.Envelope
import app.memento.core.Link
import app.memento.core.Reminders
import app.memento.core.Source
import kotlinx.serialization.json.JsonObject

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

    /** Hatırlatma zarfını Azimuth'a verir; Azimuth onay ister. Azimuth kurulu değilse ya da içe alma desteği yoksa false. */
    fun toPusula(ctx: Context, json: String): Boolean =
        start(ctx, Intent(Reminders.PUSULA_ACTION).setPackage(Reminders.PUSULA_PACKAGE).putExtra(Intent.EXTRA_TEXT, json))

    /**
     * Sonuç: [ids] yola çıkan kayıtlar (hata olduysa boş), [message] kullanıcıya gösterilecek cümle.
     * Yola çıkmak alınmak değildir: kayıtlar [GonderimOnayi] "Evet" deyince gönderildi sayılır.
     */
    class Sent(val ids: Set<String>, val message: String)

    /** Bekleyen kayıtları yollar: sığdığı kadarı bağlantıyla, tek kayıt bile sığmıyorsa ya da tarayıcı yoksa Paylaş menüsüyle. */
    fun send(ctx: Context, base: String, source: Source, records: List<JsonObject>, now: Long): Sent {
        val p = Envelope.packForLink(base, source, records, now)
        val json = p.json
        if (json != null && open(ctx, base, json)) return Sent(p.ids, p.message("Memento'da açıldı; almak için orada onay ver"))
        return shareAll(ctx, source, records, now)
    }

    /** Kayıtları Paylaş menüsüyle yollar (en çok 500). */
    fun shareAll(ctx: Context, source: Source, records: List<JsonObject>, now: Long): Sent {
        val p = Envelope.pack(source, records, now)
        val json = p.json ?: return Sent(emptySet(), p.message(""))
        if (!share(ctx, "${source.name}: ${p.records.size} kayıt", json)) return Sent(emptySet(), "Paylaş menüsü açılamadı.")
        return Sent(p.ids, p.message("paylaşıldı"))
    }

    /** Kayıtları Memento dosyasına yazar (en çok 500). */
    fun export(ctx: Context, uri: Uri, source: Source, records: List<JsonObject>, now: Long): Sent {
        val p = Envelope.pack(source, records, now)
        val json = p.json ?: return Sent(emptySet(), p.message(""))
        return if (write(ctx, uri, json)) Sent(p.ids, p.message("dosyaya yazıldı")) else Sent(emptySet(), "Dosya yazılamadı.")
    }

    /** `Reminders.record` ile hazırlanan hatırlatmaları Azimuth'a verir. */
    fun remind(ctx: Context, source: Source, reminders: List<JsonObject>, now: Long): Sent {
        val p = Envelope.pack(source, reminders, now)
        val json = p.json ?: return Sent(emptySet(), if (p.blocked.isEmpty()) "Azimuth'a verilecek hatırlatma yok." else p.message(""))
        return if (toPusula(ctx, json)) Sent(p.ids, p.message("Azimuth'ta açıldı; eklemek için orada onay ver"))
        else Sent(emptySet(), "Azimuth açılamadı. Kurulu ve güncel olduğundan emin ol.")
    }

    private fun start(ctx: Context, i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
