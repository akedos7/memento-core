package app.memento.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Test
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreTest {
    private val ist = ZoneId.of("Europe/Istanbul")
    private val t0 = 1_798_131_600_000L // 2026-12-24T20:00:00+03:00
    private val src = Source("spor", "Kinesis", "0.2.0")

    private fun note(id: String, text: String, level: String? = null) = Envelope.record("not", id, gizlilik = level) { put("metin", text) }
    private fun parse(s: String?) = Json.parseToJsonElement(assertNotNull(s)).jsonObject
    private fun ids(p: Envelope.Packet) = p.records.map { it["kimlik"]!!.jsonPrimitive.content }

    /** Zarfın biçimi sözleşmedir: bu metin değişiyorsa memento-os/PROTOKOL.md de değişmeli. */
    @Test fun goldenEnvelope() {
        val r = Envelope.record("beden.kilo", "2026-12-24", Envelope.isoAt(t0, ist), "S2") { put("tarih", "2026-12-24"); put("kg", 56.4) }
        assertEquals(
            """{"tur":"memento-veri","v":1,"kaynak":{"uygulama":"spor","ad":"Kinesis","surum":"0.2.0"},"zaman":"2026-12-24T20:00:00+03:00",""" +
                """"kayitlar":[{"tur":"beden.kilo","kimlik":"2026-12-23","silindi":true},""" +
                """{"tur":"beden.kilo","kimlik":"2026-12-24","zaman":"2026-12-24T20:00:00+03:00","gizlilik":"S2","veri":{"tarih":"2026-12-24","kg":56.4}}]}""",
            Envelope.pack(src, listOf(r, Envelope.deletion("beden.kilo", "2026-12-23")), t0, ist).json,
        )
    }

    @Test fun sourceNameIsValidated() {
        listOf("", "Spor", "a b", "çay", "a".repeat(41)).forEach { assertFailsWith<IllegalArgumentException>(it) { Source(it, "x") } }
        assertNull(Source("synchroption", "x").version)
    }

    @Test fun sensitiveText() {
        listOf(
            "Banka şifresi 1234", "ŞİFRE", "sifrem abc", "Parolamı değiştir",
            "TR33 0006 1005 1978 6457 8413 26", "kart 4543 1234 5678 9012", "4543-1234-5678-9012",
            "sk-ant-api03-abcdefghijklmnop", "ghp_abcdefghijklmnopqrstuvwxyz0123456789", "AKIAIOSFODNN7EXAMPLE",
            "-----BEGIN OPENSSH PRIVATE KEY-----", "Windows: ABCDE-12345-FGHIJ-67890-KLMNO",
            "ABCD-1234-EFGH-5678", "1234-5678-9012-ABCD", "Ödeme TR33 0006 1005 1978 6457 8413 26", "Kart: 4543 1234 5678 9012", "password: x", "PIN 4829", "pin kodu: 4829", "CVV 123", "api_key=abcdef123456", "API anahtarı: abcdef123456",
            "Authorization: Bearer abcdefghijklmnop123", "Amex 3782 822463 10005",
        ).forEach { assertTrue(Privacy.isSensitive(it), it) }
        listOf(
            "Faturayı öde 1250 TL", "Deşifre metni oku", "Seri no: C02XK1ABJGH5", "Sipariş 123456789012345", "risk-yok bir not",
            "Yumurta, peynir · 350 kcal", "Sipariş 378282246310006", "Pinterest 2024 fikirleri", "GPIO pin 5", "password değiştir",
            "low key: hüzünlü", "Anahtar: kullanacağım tonlar", "8F14E45F-CEEA-467F-A9C5-1B2C3D4E5F60", "Anahtar kelime: yaz", "araba anahtarını al", "2026-12-24T20:00:00+03:00",
        ).forEach { assertFalse(Privacy.isSensitive(it), it) }
    }

    @Test fun s4NeverEntersEnvelope() {
        val nested = Envelope.record("beden.antrenman", "a", null) {
            putJsonArray("hareketler") { addJsonObject { put("ad", "TR330006100519786457841326") } }
        }
        val p = Envelope.pack(src, listOf(note("1", "temiz"), note("2", "şifre: 1"), note("3", "x", "S4"), note("4", "x", "S9"), nested), t0, ist)
        assertEquals(listOf("1"), ids(p))
        assertEquals(4, p.blocked.size)
        assertFalse("şifre" in p.json!!)
        val none = Envelope.pack(src, listOf(note("2", "parola")), t0, ist)
        assertTrue(none.isEmpty)
        assertEquals(1, none.blocked.size)
        assertEquals(1, Envelope.packAll(src, listOf(note("2", "parola")), t0, ist).single().blocked.size)
    }

    @Test fun deletionsGoFirstAndAreNeverBlocked() {
        val p = Envelope.pack(src, listOf(note("a", "x"), Envelope.deletion("not", "a"), note("b", "y"), Envelope.deletion("not", "c")), t0, ist)
        assertEquals(listOf("a", "c", "a", "b"), ids(p))
        assertEquals(listOf(true, true, false, false), p.records.map { "silindi" in it })
    }

    @Test fun splitsAt500() {
        val many = (0 until 1200).map { note("$it", "x") }
        val all = Envelope.packAll(src, many, t0, ist)
        assertEquals(listOf(500, 500, 200), all.map { parse(it.json)["kayitlar"]!!.jsonArray.size })
        assertEquals(listOf(700, 200, 0), all.map { it.rest })
        assertEquals(700, Envelope.pack(src, many, t0, ist).rest)
        assertTrue(Envelope.packAll(src, emptyList(), t0, ist).isEmpty())
        assertTrue(Envelope.pack(src, emptyList(), t0, ist).isEmpty)
        assertFailsWith<IllegalArgumentException> { Envelope.pack(src, many, t0, ist, 501) }
    }

    @Test fun linkPacketFits() {
        val many = (0 until 400).map { note("$it", "kayıt $it") }
        val p = Envelope.packForLink("", src, many, t0, ist)
        assertTrue(p.records.size in 20..399)
        assertEquals(400, p.records.size + p.rest)
        assertTrue(Link.url("", p.json!!).length <= Link.MAX_URL)
        val huge = Envelope.packForLink("", src, listOf(note("1", "a".repeat(9000))), t0, ist)
        assertTrue(huge.isEmpty)
        assertEquals(1, huge.rest)
    }

    @Test fun urlKeepsDataOutOfQuery() {
        val json = Envelope.pack(src, listOf(note("1", "çğıöşü İ 🌙")), t0, ist).json!!
        val u = Link.url("https://ornek.dev/memento/index.html?a=1#akis", json)
        assertTrue(u.startsWith("https://ornek.dev/memento/index.html?a=1#veri="))
        assertNull(java.net.URI(u).query?.takeIf { "veri" in it })
        assertEquals(json, Link.decode(u.substringAfter("#veri=")))
        assertFalse(u.substringAfter("#veri=").any { it in "=+/" })
        assertTrue(Link.url("  ", json).startsWith(Link.DEFAULT_BASE + "#veri="))
        val line = Link.shareText("Özet\n", json).lines()
        assertEquals(listOf("Özet", ""), line.take(2))
        assertEquals(json, Link.decode(line.last().removePrefix(Link.SHARE_PREFIX)))
        assertTrue(Link.shareText("dolap şifresi 4821", json).startsWith(Link.SHARE_PREFIX))
    }

    @Test fun reminderRecords() {
        fun veri(r: JsonObject) = r["veri"].toString()
        val z = "2026-12-24T20:00:00+03:00"
        assertEquals("""{"baslik":"Mama al","zaman":"$z","tekrar":"aralik","aralikGun":20}""", veri(Reminders.record("m", " Mama al ", t0, Reminders.Repeat.EveryDays(20), zone = ist)))
        assertEquals("""{"baslik":"Yedek","zaman":"$z","tekrar":"aylik","ayGunu":31}""", veri(Reminders.record("y", "Yedek", t0, Reminders.Repeat.Monthly(31), zone = ist)))
        assertEquals("""{"baslik":"Aşı","zaman":"$z","tekrar":"yok"}""", veri(Reminders.record("a", "Aşı", t0, zone = ist)))
        assertFailsWith<IllegalArgumentException> { Reminders.Repeat.EveryDays(0) }
    }

    @Test
    fun paketOzetiVeKimlikler() {
        fun not(k: String, m: String) = Envelope.record("not", k) { put("metin", m) }
        val p = Envelope.pack(Source("pati", "Felid"), listOf(not("a", "Kum temizlendi"), not("b", "şifre 1"), not("c", "Mama")), 0, limit = 1)
        assertEquals(setOf("a"), p.ids)
        assertEquals("1 kayıt açıldı. 1 kayıt sığmadı, yeniden gönder. 1 kayıt şifre, IBAN, kart ya da anahtar içerdiği için telefonda kaldı.", p.message("açıldı"))
        assertEquals("Gönderilecek kayıt yok.", Envelope.pack(Source("pati", "Felid"), emptyList(), 0).message("açıldı"))
    }
}
