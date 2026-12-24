package app.memento.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.io.File
import java.security.MessageDigest

/**
 * Kutuya neyin bırakıldığının kaydı. Uygulamanın kendi "gönderildi" işaretinden ayrıdır: her kaydın son giden hâlinin
 * özeti tutulur, özeti değişen ya da yeni olan kayıt yeniden gider.
 */
data class KutuDefteri(
    val ben: KutuAnahtari,
    /** Bu uygulamanın tanıdığı Memento'nun açık anahtarı; ilk görülen benimsenir, değişirse kullanıcıya sorulur. */
    val memento: String? = null,
    val sira: Long = 0,
    /** `tur/kimlik` → son giden kaydın özeti. */
    val giden: Map<String, String> = emptyMap(),
    val sonGonderim: Long = 0,
    val donusSira: Long = 0,
    val donusler: Set<String> = emptySet(),
) {
    /** Gitmesi gereken kayıtlar; silmeler önce. Aynı kayıt hem silinmiş hem yeniden girilmişse yalnız yenisi gider. */
    fun fark(kayitlar: List<JsonObject>): List<JsonObject> =
        tekil(kayitlar).filter { (k, r) -> giden[k] != ozet(r) }.values.sortedBy { "silindi" !in it }

    /** Uygulamada artık bulunmayan kayıtların özetini atar; aynı kayıt geri gelirse yeniden gider. */
    fun buda(kayitlar: List<JsonObject>): KutuDefteri = tekil(kayitlar).keys.let { k -> copy(giden = giden.filterKeys(k::contains)) }

    fun gitti(kayitlar: List<JsonObject>, sira: Long, an: Long): KutuDefteri =
        copy(giden = giden + kayitlar.associate { anahtar(it) to ozet(it) }, sira = sira, sonGonderim = an)

    /** [kayitlar] içinden şu anki hâliyle kutuya bırakılmış olanların kimlikleri. */
    fun gidenler(kayitlar: List<JsonObject>): Set<String> =
        kayitlar.filter { giden[anahtar(it)] == ozet(it) }.mapTo(LinkedHashSet()) { it.getValue("kimlik").jsonPrimitive.content }

    /** Yeni Memento kutuda hiçbir şey bulamaz: bütün kayıtlar baştan gider. */
    fun yeniMemento(acik: String) = copy(memento = acik, giden = emptyMap(), donusSira = 0, donusler = emptySet())

    fun yaz(dosya: File) {
        val json = buildJsonObject {
            put("acik", ben.acik); put("gizli", ben.gizli)
            memento?.let { put("memento", it) }
            put("sira", sira); put("sonGonderim", sonGonderim); put("donusSira", donusSira)
            put("giden", JsonObject(giden.mapValues { JsonPrimitive(it.value) }))
            put("donusler", JsonArray(donusler.map(::JsonPrimitive)))
        }
        val gecici = File(dosya.parentFile, dosya.name + ".tmp")
        gecici.writeText(json.toString())
        if (!gecici.renameTo(dosya)) { dosya.delete(); check(gecici.renameTo(dosya)) { "defter yazılamadı" } }
    }

    companion object {
        /** Dosya yoksa ya da okunamıyorsa yeni anahtarla boş defter; Memento o uygulama için bir kez daha izin sorar. */
        fun oku(dosya: File): KutuDefteri = try {
            val d = Json.parseToJsonElement(dosya.readText()).jsonObject
            fun s(k: String) = d.getValue(k).jsonPrimitive.content
            fun n(k: String) = d.getValue(k).jsonPrimitive.long
            KutuDefteri(
                KutuAnahtari(s("acik"), s("gizli")), d["memento"]?.jsonPrimitive?.content, n("sira"),
                d.getValue("giden").jsonObject.mapValues { it.value.jsonPrimitive.content }, n("sonGonderim"), n("donusSira"),
                d.getValue("donusler").jsonArray.mapTo(LinkedHashSet()) { it.jsonPrimitive.content },
            )
        } catch (_: Exception) {
            KutuDefteri(KutuAnahtari.uret())
        }

        private fun anahtar(r: JsonObject) = r.getValue("tur").jsonPrimitive.content + "/" + r.getValue("kimlik").jsonPrimitive.content

        private fun tekil(kayitlar: List<JsonObject>): Map<String, JsonObject> {
            val son = LinkedHashMap<String, JsonObject>()
            kayitlar.sortedBy { "silindi" !in it }.forEach { son[anahtar(it)] = it }
            return son
        }

        internal fun ozet(r: JsonObject): String =
            b64(MessageDigest.getInstance("SHA-256").digest(r.toString().toByteArray(Charsets.UTF_8)).copyOf(12))
    }
}
