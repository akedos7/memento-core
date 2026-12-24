package app.memento.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZoneId

/** Memento'da bir kaydın ✓'i uygulamadakinden farklı. [an]: ✓ konduğu an; ✓ kaldırıldıysa null. */
data class KutuYaniti(val kimlik: String, val tamamlandi: Boolean, val an: Long?)

sealed interface KutuSonucu {
    /** [kayit] bırakıldı (0: yeni bir şey yoktu); [kalan] S4 olduğu için telefonda kaldı. */
    data class Tamam(val kayit: Int, val kalan: Int) : KutuSonucu
    /** Sunucuda kutu yok ya da Memento henüz açılıp anahtarını bırakmadı. */
    data object Kurulmamis : KutuSonucu
    /** Tanıdığımız Memento'nun anahtarı değişmiş; kullanıcı onaylamadan hiçbir şey gönderilmez. */
    data class AnahtarDegisti(val yeni: String) : KutuSonucu
    /** Memento uzun süredir açılmamış; kayıtlar telefonda bekler. */
    data object Dolu : KutuSonucu
    data object Ulasilamadi : KutuSonucu
}

/**
 * Sunucudaki kutuya zarf bırakır, Memento'nun cevabını okur (PROTOKOL.md bölüm 4.1). Ağ kullanır, ana iş parçacığında
 * çağrılmaz. [adres] Memento'nun adresi (`https://.../index.html`), [dosya] [KutuDefteri]'nin durduğu yer.
 */
class KutuIstemci(adres: String, private val kaynak: Source, private val dosya: File, private val bekleMs: Int = 15_000) {
    private val kok = adres.trim().substringBefore('#').substringBefore('?').substringBeforeLast('/') + "/esit/"

    init { require(kok.startsWith("https://") || kok.startsWith("http://localhost:")) { "Kutu yalnız https ile kullanılır" } }

    private class Cevap(val kod: Int, val govde: String)

    /** Eşitleme sunucusu her cevabına X-Memento-Esit koyar; koymayan (GitHub Pages, hata sayfası) sunucu sayılmaz. */
    private fun iste(yol: String, yontem: String = "GET", govde: String? = null): Cevap? {
        val c = URL(kok + yol).openConnection() as HttpURLConnection
        try {
            c.requestMethod = yontem
            c.connectTimeout = bekleMs; c.readTimeout = bekleMs
            c.instanceFollowRedirects = false; c.useCaches = false
            if (govde != null) {
                val b = govde.toByteArray(Charsets.UTF_8)
                c.doOutput = true
                c.setFixedLengthStreamingMode(b.size)
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(b) }
            }
            val kod = c.responseCode
            val metin = (if (kod < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            return if (c.getHeaderField("X-Memento-Esit") == null) null else Cevap(kod, metin)
        } finally {
            c.disconnect()
        }
    }

    /** [kayitlar]: uygulamanın Memento'da durması gereken bütün kayıtları ve silmeleri; yalnız değişenler gider. */
    fun gonder(kayitlar: List<JsonObject>, now: Long, zone: ZoneId = ZoneId.systemDefault()): KutuSonucu = try {
        gonderHemen(kayitlar, now, zone)
    } catch (_: IOException) {
        KutuSonucu.Ulasilamadi
    }

    private fun gonderHemen(kayitlar: List<JsonObject>, now: Long, zone: ZoneId): KutuSonucu {
        val c = iste("anahtar") ?: return KutuSonucu.Kurulmamis
        if (c.kod == 404) return KutuSonucu.Kurulmamis
        if (c.kod != 200) return KutuSonucu.Ulasilamadi
        val memento = runCatching { Json.parseToJsonElement(c.govde).jsonObject.getValue("anahtar").jsonPrimitive.content }.getOrNull()
            ?.takeIf(KutuSifre::gecerli) ?: return KutuSonucu.Ulasilamadi
        var d = KutuDefteri.oku(dosya)
        if (d.memento != null && d.memento != memento) return KutuSonucu.AnahtarDegisti(memento)
        d = d.copy(memento = memento).buda(kayitlar)
        d.yaz(dosya)
        var n = 0
        var kalan = 0
        for (parca in d.fark(kayitlar).chunked(PARCA)) {
            val p = Envelope.pack(kaynak, parca, now, zone)
            kalan += p.blocked.size
            val json = p.json ?: continue
            val sira = maxOf(d.sira + 1, now)
            val kod = iste("kutu/${kaynak.app}/$sira", "PUT", KutuSifre.kapat(d.ben, memento, "kutu:${kaynak.app}:$sira", json))?.kod
            if (kod == 507) return KutuSonucu.Dolu
            if (kod != 200) return KutuSonucu.Ulasilamadi
            d = d.gitti(p.records, sira, now)
            d.yaz(dosya)
            n += p.records.size
        }
        return KutuSonucu.Tamam(n, kalan)
    }

    /**
     * Memento'nun cevabındaki yeni ✓'ler [uygula]'ya verilir; o dönmeden işlendi sayılmaz. Ulaşılamazsa false.
     * Bir cevap yalnız bir kez verilir: kullanıcı işi uygulamada yeniden açarsa eski ✓ onu bir daha kapatmaz.
     */
    fun yanitlariAl(uygula: (List<KutuYaniti>) -> Unit): Boolean = try {
        val d = KutuDefteri.oku(dosya)
        val c = if (d.memento == null) null else iste("donus/${kaynak.app}")
        val metin = c?.takeIf { it.kod == 200 }?.let { KutuSifre.ac(d.ben, d.memento!!, "donus:${kaynak.app}", it.govde) }
        if (metin != null) {
            val j = Json.parseToJsonElement(metin).jsonObject
            val sira = j.getValue("sira").jsonPrimitive.long
            if (sira > d.donusSira) {
                val hepsi = j.getValue("yanitlar").jsonArray.map { it.jsonObject }.associate { y ->
                    val an = y["an"]?.takeIf { it != JsonNull }?.jsonPrimitive?.long
                    val v = KutuYaniti(y.getValue("kimlik").jsonPrimitive.content, y.getValue("tamamlandi").jsonPrimitive.boolean, an)
                    "${v.kimlik}|${v.tamamlandi}|${v.an}" to v
                }
                val yeni = hepsi.filterKeys { it !in d.donusler }.values.toList()
                if (yeni.isNotEmpty()) uygula(yeni)
                d.copy(donusSira = sira, donusler = hepsi.keys).yaz(dosya)
            }
        }
        c != null
    } catch (_: IOException) {
        false
    }

    private companion object {
        /** Uzun notlarla bile sunucunun 2 MB sınırını aşmayan zarf boyu. */
        const val PARCA = 100
    }
}
