package app.memento.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Bir duyunun (Doppler, Fovea) aynı telefondaki uygulamaya yazdırmak istediği kayıt. Memento'ya giden zarftan
 * ayrıdır: kaydı uygulama kendi defterine yazar, Memento'ya da kendisi gönderir.
 */
sealed interface DuyuKaydi {
    /** Azimuth. */
    data class Hatirlatma(val baslik: String, val zaman: Long, val tekrar: Tekrar = Tekrar.YOK) : DuyuKaydi
    /** Azimuth: "bunu almak istiyorum" isteği bekletilir. */
    data class Fren(val istek: String, val tutar: Double? = null) : DuyuKaydi
    /** Parity. [onayli] değilse Parity yalnız bankadan gelen bir hareketle eşleşirse yazar, yoksa sorulmasını ister.
     * [nakit]: nakit ödendiği biliniyor, bankadan gelen hiçbir hareketin eşi olamaz. */
    data class Harcama(val kurus: Long, val yer: String, val kategori: String, val onayli: Boolean, val nakit: Boolean = false) : DuyuKaydi
    /** Kinesis. */
    data class Ogun(val metin: String) : DuyuKaydi
    data class Su(val ml: Int) : DuyuKaydi
    data class Kilo(val kg: Double) : DuyuKaydi
    /** [hareket] söylenmediyse açık antrenmanın son hareketi. */
    data class Set(val hareket: String?, val kg: Double?, val tekrar: Int, val kez: Int = 1) : DuyuKaydi
    /** Maillard. */
    data class Stok(val urun: String, val durum: Durum) : DuyuKaydi { enum class Durum { VAR, AZ, BITTI } }
    data class Alinacak(val urun: String) : DuyuKaydi
    data class Pisti(val yemek: String) : DuyuKaydi
    /** Felid. */
    data class KediBakimi(val is_: Is) : DuyuKaydi { enum class Is { MAMA, MAMA_TAZE, KUM, SU } }
    data class KediKilosu(val kedi: String, val kg: Double) : DuyuKaydi
    /** Overtone. */
    data class Fikir(val metin: String) : DuyuKaydi
    /** Strata: [metin] içinde adı geçen cihaza bakım kaydı. */
    data class CihazBakimi(val metin: String) : DuyuKaydi

    enum class Tekrar { YOK, GUNLUK, HAFTA_ICI, HAFTA_SONU, HAFTALIK, AYLIK }
}

/**
 * [kimlik] kalıcıdır: aynı istek ikinci kez gelirse yeniden yazılmaz. [soz] duyulan cümle, [acik] kullanıcı
 * bunu açıkça istedi ("hatırlat", "listeye ekle") demektir.
 */
data class DuyuIstegi(val kimlik: String, val an: Long, val duyu: String, val soz: String, val acik: Boolean, val kayit: DuyuKaydi) {
    fun yaz(): String = buildJsonObject {
        put("surum", 1); put("kimlik", kimlik); put("an", an); put("duyu", duyu); put("soz", soz); put("acik", acik)
        kaydi(kayit)
    }.toString()

    companion object {
        /** Tanınmayan tür ya da eksik alan için [IllegalArgumentException]: uygulama eski kalmış olabilir. */
        fun oku(metin: String): DuyuIstegi {
            require(metin.length <= 8_000)
            val o = try { Json.parseToJsonElement(metin).jsonObject } catch (e: Exception) { throw IllegalArgumentException("Okunamadı", e) }
            val i = DuyuIstegi(
                kimlik = o.s("kimlik").also { require(it.length in 1..80) }, an = o.l("an"), duyu = o.s("duyu").take(40),
                soz = o.s("soz").take(1_000), acik = o.evet("acik"), kayit = kayit(o),
            )
            require(!Privacy.isSensitive(i.soz)) { "Şifre, IBAN ya da kart içeriyor" }
            return i
        }

        private fun JsonObject.s(ad: String) = requireNotNull(this[ad]?.jsonPrimitive?.contentOrNull) { "$ad yok" }.trim()
        private fun JsonObject.evet(ad: String) = this[ad]?.jsonPrimitive?.contentOrNull == "true"
        private fun JsonObject.metin(ad: String) = s(ad).take(500).also { require(it.isNotEmpty()) { "$ad boş" } }
        private fun JsonObject.l(ad: String) = requireNotNull(this[ad]?.jsonPrimitive?.longOrNull) { "$ad yok" }
        private fun JsonObject.n(ad: String) = requireNotNull(this[ad]?.jsonPrimitive?.intOrNull) { "$ad yok" }
        private fun JsonObject.d(ad: String) = this[ad]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() }
        private inline fun <reified E : Enum<E>> JsonObject.e(ad: String) = enumValueOf<E>(s(ad))

        private fun JsonObjectBuilder.kaydi(k: DuyuKaydi) {
            fun tur(ad: String) = put("tur", ad)
            when (k) {
                is DuyuKaydi.Hatirlatma -> { tur("hatirlatma"); put("baslik", k.baslik); put("zaman", k.zaman); put("tekrar", k.tekrar.name) }
                is DuyuKaydi.Fren -> { tur("fren"); put("istek", k.istek); k.tutar?.let { put("tutar", it) } }
                is DuyuKaydi.Harcama -> { tur("harcama"); put("kurus", k.kurus); put("yer", k.yer); put("kategori", k.kategori); put("onayli", k.onayli); put("nakit", k.nakit) }
                is DuyuKaydi.Ogun -> { tur("ogun"); put("metin", k.metin) }
                is DuyuKaydi.Su -> { tur("su"); put("ml", k.ml) }
                is DuyuKaydi.Kilo -> { tur("kilo"); put("kg", k.kg) }
                is DuyuKaydi.Set -> { tur("set"); k.hareket?.let { put("hareket", it) }; k.kg?.let { put("kg", it) }; put("tekrar", k.tekrar); put("kez", k.kez) }
                is DuyuKaydi.Stok -> { tur("stok"); put("urun", k.urun); put("durum", k.durum.name) }
                is DuyuKaydi.Alinacak -> { tur("alinacak"); put("urun", k.urun) }
                is DuyuKaydi.Pisti -> { tur("pisti"); put("yemek", k.yemek) }
                is DuyuKaydi.KediBakimi -> { tur("kedi.bakim"); put("is", k.is_.name) }
                is DuyuKaydi.KediKilosu -> { tur("kedi.kilo"); put("kedi", k.kedi); put("kg", k.kg) }
                is DuyuKaydi.Fikir -> { tur("fikir"); put("metin", k.metin) }
                is DuyuKaydi.CihazBakimi -> { tur("cihaz.bakim"); put("metin", k.metin) }
            }
        }

        private fun kayit(o: JsonObject): DuyuKaydi = when (val tur = o.s("tur")) {
            "hatirlatma" -> DuyuKaydi.Hatirlatma(o.metin("baslik").take(200), o.l("zaman"), o.e("tekrar"))
            "fren" -> DuyuKaydi.Fren(o.metin("istek").take(200), o.d("tutar")?.takeIf { it > 0 })
            "harcama" -> DuyuKaydi.Harcama(o.l("kurus").also { require(it in 1..99_999_999_99) }, o.s("yer").take(60), o.s("kategori").take(40), o.evet("onayli"), o.evet("nakit"))
            "ogun" -> DuyuKaydi.Ogun(o.metin("metin"))
            "su" -> DuyuKaydi.Su(o.n("ml").also { require(it in 1..5_000) })
            "kilo" -> DuyuKaydi.Kilo(requireNotNull(o.d("kg")).also { require(it in 20.0..400.0) })
            "set" -> DuyuKaydi.Set(o["hareket"]?.jsonPrimitive?.contentOrNull?.take(80), o.d("kg")?.also { require(it in 0.0..1_000.0) }, o.n("tekrar").also { require(it in 1..500) }, o.n("kez").also { require(it in 1..20) })
            "stok" -> DuyuKaydi.Stok(o.metin("urun").take(80), o.e("durum"))
            "alinacak" -> DuyuKaydi.Alinacak(o.metin("urun").take(80))
            "pisti" -> DuyuKaydi.Pisti(o.metin("yemek").take(120))
            "kedi.bakim" -> DuyuKaydi.KediBakimi(o.e("is"))
            "kedi.kilo" -> DuyuKaydi.KediKilosu(o.metin("kedi").take(60), requireNotNull(o.d("kg")).also { require(it in 0.05..30.0) })
            "fikir" -> DuyuKaydi.Fikir(o.metin("metin"))
            "cihaz.bakim" -> DuyuKaydi.CihazBakimi(o.metin("metin"))
            else -> throw IllegalArgumentException("Bilinmeyen tür: $tur")
        }
    }
}

/** Uygulamanın cevabı. */
sealed interface DuyuCevabi {
    /** [metin] kullanıcıya gösterilir: "Yarın 15:00 · Süt al". [geriAlinir] değilse yeni bir şey yazılmadı ("Zaten kurulu"). */
    data class Yazildi(val metin: String, val geriAlinir: Boolean = true) : DuyuCevabi
    /** Tek işaret yetmedi, kullanıcıya sorulmalı. */
    data object Sor : DuyuCevabi
    /** Bu kayıt yazılamaz; yeniden denemenin yararı yok. */
    data class Olmaz(val neden: String) : DuyuCevabi
    /** Şimdi olmadı (kayıtlar kilitli gibi); istek saklanıp yeniden denenmeli. */
    data class Sonra(val neden: String) : DuyuCevabi
}

/** İsteğin uygulamanın kayıtlarına işlenmiş hâli. [geri]: kaydı geri almak için uygulamanın kendine bıraktığı iz. */
class DuyuYazimi<S>(val durum: S, val cevap: DuyuCevabi, val geri: String? = null) {
    constructor(durum: S, metin: String, geri: String?) : this(durum, DuyuCevabi.Yazildi(metin, geri != null), geri)
}

/** Söylenen cümlede bir adı arar: "ekmeği", "kameranın" gibi ekli hâller de tutar. */
object Sozcuk {
    private val AYRAC = Regex("[^a-z0-9]+")
    fun parcala(s: String) = foldTr(s).split(AYRAC).filter { it.isNotEmpty() }

    /** [ad]daki her sözcük [metin]de geçiyor mu. */
    fun gecer(ad: String, metin: String): Boolean {
        val m = parcala(metin)
        return parcala(ad).let { a -> a.isNotEmpty() && a.all { x -> m.any { uyar(x, it) } } }
    }

    /** [ad]daki sözcüklerden kaçı [metin]de geçiyor. */
    fun kaci(ad: String, metin: String): Int = parcala(metin).let { m -> parcala(ad).count { x -> m.any { uyar(x, it) } } }

    /** [kok], ek almış ya da son harfi yumuşamış olarak (ekmek, ekmeği) [soz]ün başı mı. */
    fun uyar(kok: String, soz: String): Boolean {
        if (kok == soz) return true
        if (kok.length < 3) return false
        val ek = when {
            soz.startsWith(kok) -> soz.substring(kok.length)
            kok.length > 3 && kok.last() in YUMUSAR && soz.startsWith(kok.dropLast(1)) && soz.getOrNull(kok.length - 1) == YUMUSAR[kok.last()] -> soz.substring(kok.length)
            else -> return false
        }
        return EK.matches(ek)
    }
    private val YUMUSAR = mapOf('k' to 'g', 'p' to 'b', 't' to 'd', 'c' to 'c')
    /** Çoğul, iyelik, durum. "sut" + "lac" ek değildir. */
    private val EK = Regex("(l[ae]r)?(i?m|i?n|s?i|s?u|u?m|u?n)?(i?z|u?z)?(y?[aeiu]|n?[iu]n|n?[ae]|n?[iu]|n?d[ae]n?|n?t[ae]n?|y?l[ae])?")
}

/** Uygulamanın duyulardan aldığı bir kayıt. [geri] kaydı geri almak için uygulamanın kendine bıraktığı iz. */
data class DuyuIzi(val kimlik: String, val an: Long, val duyu: String, val soz: String, val metin: String, val geri: String?, val geriAlindi: Boolean = false)

/** Son duyu kayıtları, en yenisi başta. Aynı isteğin iki kez yazılmaması ve geri alınabilmesi için tutulur. */
data class DuyuDefteri(val izler: List<DuyuIzi> = emptyList()) {
    fun bul(kimlik: String) = izler.find { it.kimlik == kimlik }
    fun ekle(iz: DuyuIzi) = DuyuDefteri((listOf(iz) + izler.filter { it.kimlik != iz.kimlik }).take(EN_COK))
    fun geriAlindi(kimlik: String) = DuyuDefteri(izler.map { if (it.kimlik == kimlik) it.copy(geriAlindi = true) else it })

    fun yaz(): String = JsonArray(izler.map { i ->
        buildJsonObject {
            put("kimlik", i.kimlik); put("an", i.an); put("duyu", i.duyu); put("soz", i.soz); put("metin", i.metin)
            i.geri?.let { put("geri", it) }; put("geriAlindi", i.geriAlindi)
        }
    }).toString()

    companion object {
        const val EN_COK = 200

        fun oku(metin: String): DuyuDefteri = try {
            DuyuDefteri(Json.parseToJsonElement(metin).jsonArray.map { e ->
                val o = e.jsonObject
                fun s(ad: String) = (o[ad] as? JsonPrimitive)?.contentOrNull
                DuyuIzi(s("kimlik")!!, s("an")!!.toLong(), s("duyu").orEmpty(), s("soz").orEmpty(), s("metin").orEmpty(), s("geri"), s("geriAlindi") == "true")
            })
        } catch (_: Exception) { DuyuDefteri() }
    }
}
