package app.memento.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Gönderen uygulama. [app] bir kez seçilir ve değişmez: Memento kayıtları `app/kimlik` ile tekilleştirir,
 * ad değişirse bütün kayıtlar ikinci kez yazılır.
 */
data class Source(val app: String, val name: String, val version: String? = null) {
    init { require(APP.matches(app)) { "Uygulama adı küçük harf, rakam, tire; 1-40 karakter olmalı: $app" } }

    private companion object { val APP = Regex("[a-z0-9-]{1,40}") }
}

/**
 * Memento veri protokolü, sürüm 1. Sözleşme: memento-os/PROTOKOL.md.
 * Veri türlerinin alanlarını (`finans.islem`, `beden.kilo`...) uygulama kendi yazar; zarf, S4 süzgeci ve sınırlar burada.
 */
object Envelope {
    const val TUR = "memento-veri"
    const val VERSION = 1
    const val MAX_RECORDS = 500

    private val LEVELS = setOf("S0", "S1", "S2", "S3")
    private val iso = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    fun isoAt(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        OffsetDateTime.ofInstant(Instant.ofEpochMilli(ms), zone).truncatedTo(ChronoUnit.SECONDS).format(iso)

    /** [gizlilik] verilmezse Memento türün varsayılanını kullanır. */
    fun record(tur: String, kimlik: String, zaman: String? = null, gizlilik: String? = null, veri: JsonObjectBuilder.() -> Unit): JsonObject =
        buildJsonObject {
            put("tur", tur)
            put("kimlik", kimlik)
            zaman?.let { put("zaman", it) }
            gizlilik?.let { put("gizlilik", it) }
            putJsonObject("veri", veri)
        }

    fun deletion(tur: String, kimlik: String): JsonObject = buildJsonObject {
        put("tur", tur)
        put("kimlik", kimlik)
        put("silindi", true)
    }

    /** Cihazdan çıkabilir mi: S4 ya da tanınmayan seviye taşımıyor ve metinlerinde S4 bilgi yok. */
    fun canLeave(r: JsonObject): Boolean {
        val level = r["gizlilik"]
        if (level != null && (level as? JsonPrimitive)?.content !in LEVELS) return false
        return r["veri"]?.let { !Privacy.isSensitive(it) } ?: true
    }

    /**
     * Gönderilecek paket. [json] null ise gönderilecek kayıt yoktur.
     * [records] zarfa girenler, [blocked] S4 olduğu için telefonda kalanlar, [rest] sınıra sığmayıp sonraya kalanların sayısı.
     */
    class Packet(val json: String?, val records: List<JsonObject>, val blocked: List<JsonObject>, val rest: Int) {
        val isEmpty get() = json == null
        /** Zarfa giren kayıtların kimlikleri; uygulama yalnız bunları "gönderildi" diye işaretler. */
        val ids: Set<String> get() = records.mapTo(LinkedHashSet()) { (it["kimlik"] as JsonPrimitive).content }

        /** Kullanıcıya gösterilecek özet. [done]: paket gerçekten yola çıktıysa ne olduğu, ör. "Memento'da açıldı". */
        fun message(done: String): String = listOfNotNull(
            if (json == null) null else "${records.size} kayıt $done.",
            if (rest > 0) "$rest kayıt sığmadı, yeniden gönder." else null,
            if (blocked.isNotEmpty()) "${blocked.size} kayıt şifre, IBAN, kart ya da anahtar içerdiği için telefonda kaldı." else null,
        ).joinToString(" ").ifEmpty { "Gönderilecek kayıt yok." }
    }

    /** İlk [limit] kaydı paketler. S4 kayıtlar hiçbir zaman zarfa girmez; zarf üretmenin başka yolu yoktur. */
    fun pack(source: Source, records: List<JsonObject>, now: Long, zone: ZoneId = ZoneId.systemDefault(), limit: Int = MAX_RECORDS): Packet {
        require(limit in 1..MAX_RECORDS) { "Bir zarfta 1-$MAX_RECORDS kayıt olur" }
        val (clean, blocked) = ordered(records).partition(::canLeave)
        val take = clean.take(limit)
        return Packet(if (take.isEmpty()) null else json(source, take, now, zone), take, blocked, clean.size - take.size)
    }

    /** Hepsi, en çok 500'er kayıtlık paketler halinde (dosyaya aktarmak için). Bloklananlar ilk pakette bildirilir. */
    fun packAll(source: Source, records: List<JsonObject>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Packet> {
        val (clean, blocked) = ordered(records).partition(::canLeave)
        if (clean.isEmpty()) return if (blocked.isEmpty()) emptyList() else listOf(Packet(null, emptyList(), blocked, 0))
        val chunks = clean.chunked(MAX_RECORDS)
        return chunks.mapIndexed { i, c ->
            Packet(json(source, c, now, zone), c, if (i == 0) blocked else emptyList(), clean.size - (i * MAX_RECORDS + c.size))
        }
    }

    /**
     * Bağlantıya sığacak kadar kayıt. [Packet.json] null değilse `Link.url(base, json)` [Link.MAX_URL]'i geçmez.
     * Tek kayıt bile sığmıyorsa json null, rest > 0 olur: Paylaş ya da dosya kullanılmalı.
     */
    fun packForLink(base: String, source: Source, records: List<JsonObject>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Packet {
        var n = MAX_RECORDS
        while (true) {
            val p = pack(source, records, now, zone, n)
            if (p.json == null || Link.fits(base, p.json)) return p
            if (p.records.size == 1) return Packet(null, emptyList(), p.blocked, p.rest + 1)
            n = p.records.size.let { if (it > 8) it * 3 / 4 else it - 1 }
        }
    }

    /** Silmeler önce gider: Memento sırayla işler, sonda gitselerdi silinip yeniden girilen kaydı da silerlerdi. */
    private fun ordered(records: List<JsonObject>) = records.partition { "silindi" in it }.let { (del, put) -> del + put }

    private fun json(source: Source, records: List<JsonObject>, now: Long, zone: ZoneId): String = buildJsonObject {
        put("tur", TUR)
        put("v", VERSION)
        putJsonObject("kaynak") {
            put("uygulama", source.app)
            put("ad", source.name)
            source.version?.let { put("surum", it) }
        }
        put("zaman", isoAt(now, zone))
        put("kayitlar", JsonArray(records))
    }.toString()
}
