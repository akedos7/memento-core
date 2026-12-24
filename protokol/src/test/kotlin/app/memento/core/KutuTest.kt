package app.memento.core

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KutuTest {
    private val memento = KutuAnahtari.uret()
    private val kutu = sortedMapOf<String, String>()
    private var anahtar: String? = memento.acik
    private var donus: String? = null
    private var kod = 200
    private var baslik = true
    private val klasor: File = Files.createTempDirectory("kutu").toFile()
    private val sunucu = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
        createContext("/esit/") { x ->
            val yol = x.requestURI.path.removePrefix("/esit/")
            val (k, g) = when {
                yol == "anahtar" -> anahtar?.let { 200 to """{"v":1,"anahtar":"$it"}""" } ?: (404 to "{}")
                x.requestMethod == "PUT" -> { val b = x.requestBody.readBytes().decodeToString(); if (kod == 200) kutu[yol] = b; kod to "{}" }
                else -> donus?.let { 200 to it } ?: (404 to "{}")
            }
            if (baslik) x.responseHeaders.add("X-Memento-Esit", "1")
            val b = g.toByteArray()
            x.sendResponseHeaders(k, b.size.toLong()); x.responseBody.use { it.write(b) }
        }
        start()
    }
    private val defter = File(klasor, "defter.json")
    private val istemci = KutuIstemci("http://localhost:${sunucu.address.port}/index.html#x", Source("odak", "Azimuth"), defter)

    @AfterTest fun kapat() { sunucu.stop(0); klasor.deleteRecursively() }

    private fun not(id: String, metin: String) = Envelope.record("not", id) { put("metin", metin) }
    private fun gelen(): List<String> = kutu.map { (yol, p) ->
        KutuSifre.ac(memento, KutuDefteri.oku(defter).ben.acik, "kutu:odak:" + yol.substringAfterLast('/'), p)!!
    }
    private fun gonder(vararg r: JsonObject, now: Long = 1000) = istemci.gonder(r.toList(), now)

    @Test fun sifreYalnizDogruAliciyaVeEtiketeAcilir() {
        val ben = KutuAnahtari.uret()
        val p = KutuSifre.kapat(ben, memento.acik, "kutu:odak:5", "şu iş")
        assertEquals("şu iş", KutuSifre.ac(memento, ben.acik, "kutu:odak:5", p))
        assertNull(KutuSifre.ac(memento, ben.acik, "kutu:odak:6", p))
        assertNull(KutuSifre.ac(ben, ben.acik, "kutu:odak:5", p))
        assertNull(KutuSifre.ac(memento, KutuAnahtari.uret().acik, "kutu:odak:5", p))
        assertNull(KutuSifre.ac(memento, ben.acik, "kutu:odak:5", "{bozuk"))
        assertTrue("iş" !in p)
        assertEquals(87, ben.acik.length)
    }

    /** Memento'nun tarayıcıda (WebCrypto) ürettiği paket; biçim değişirse bu test kırılır. */
    @Test fun tarayicininPaketiAcilir() {
        val v = KutuTest::class.java.getResource("/tarayici-paketi.txt")!!.readText().trim().lines()
        assertEquals("""{"v":1,"yanitlar":"çğış"}""", KutuSifre.ac(KutuAnahtari(v[0], v[1]), v[2], "donus:odak", v[3]))
    }

    @Test fun yalnizDegisenGider() {
        assertEquals(KutuSonucu.Tamam(2, 0), gonder(not("a", "bir"), not("b", "iki")))
        assertEquals(KutuSonucu.Tamam(0, 0), gonder(not("a", "bir"), not("b", "iki")))
        assertEquals(KutuSonucu.Tamam(1, 0), gonder(not("a", "bir"), not("b", "üç")))
        assertEquals(2, kutu.size)
        assertTrue("üç" in gelen().last() && "bir" !in gelen().last())
    }

    @Test fun silmeOnceVeBirKezGiderYenidenGirilenGeriGelir() {
        gonder(not("a", "bir"))
        val sil = Envelope.deletion("not", "a")
        assertEquals(KutuSonucu.Tamam(2, 0), gonder(not("b", "iki"), sil))
        assertTrue(gelen().last().let { it.indexOf("silindi") < it.indexOf("iki") })
        assertEquals(KutuSonucu.Tamam(0, 0), gonder(not("b", "iki"), sil))
        assertEquals(KutuSonucu.Tamam(0, 0), gonder(not("b", "iki")))
        assertEquals(KutuSonucu.Tamam(1, 0), gonder(not("b", "iki"), not("a", "bir"), sil))
        assertTrue("silindi" !in gelen().last())
    }

    @Test fun s4GitmezGitmeyenGittiSayilmaz() {
        assertEquals(KutuSonucu.Tamam(1, 1), gonder(not("a", "wifi şifresi 1234"), not("b", "iki")))
        assertEquals(setOf("b"), KutuDefteri.oku(defter).gidenler(listOf(not("a", "wifi şifresi 1234"), not("b", "iki"), not("b", "başka"))))
        kod = 507
        assertEquals(KutuSonucu.Dolu, gonder(not("c", "x")))
        kod = 500
        assertEquals(KutuSonucu.Ulasilamadi, gonder(not("c", "x")))
        kod = 200
        assertEquals(KutuSonucu.Tamam(1, 0), gonder(not("c", "x")))
    }

    @Test fun siraHepArtarCokKayitBolunur() {
        assertEquals(KutuSonucu.Tamam(250, 0), istemci.gonder((1..250).map { not("n$it", "x$it") }, 5000))
        assertEquals(listOf("5000", "5001", "5002"), kutu.keys.map { it.substringAfterLast('/') })
        gonder(not("y", "saat geri alındı"), now = 10)
        assertTrue("kutu/odak/5003" in kutu)
    }

    @Test fun anahtarDegisinceOnaysizGitmez() {
        gonder(not("a", "bir"))
        val yeni = KutuAnahtari.uret()
        anahtar = yeni.acik
        assertEquals(KutuSonucu.AnahtarDegisti(yeni.acik), gonder(not("a", "bir"), not("b", "iki")))
        assertEquals(1, kutu.size)
        KutuDefteri.oku(defter).yeniMemento(yeni.acik).yaz(defter)
        assertEquals(KutuSonucu.Tamam(2, 0), gonder(not("a", "bir"), not("b", "iki")))
    }

    @Test fun kutuYoksaBeklerSunucuKapaliysaHata() {
        anahtar = null
        assertEquals(KutuSonucu.Kurulmamis, gonder(not("a", "bir")))
        baslik = false; anahtar = memento.acik
        assertEquals(KutuSonucu.Kurulmamis, gonder(not("a", "bir")))
        sunucu.stop(0)
        assertEquals(KutuSonucu.Ulasilamadi, gonder(not("a", "bir")))
    }

    @Test fun yanitBirKezVerilir() {
        gonder(not("a", "bir"))
        val ben = KutuDefteri.oku(defter).ben
        fun cevap(sira: Long, y: String, kim: KutuAnahtari = memento) { donus = KutuSifre.kapat(kim, ben.acik, "donus:odak", """{"v":1,"sira":$sira,"yanitlar":[$y]}""") }
        val alinan = mutableListOf<KutuYaniti>()
        fun al() = istemci.yanitlariAl { alinan += it }
        val a = """{"kimlik":"a","tamamlandi":true,"an":7}"""
        cevap(1, a); al(); al()
        assertEquals(listOf(KutuYaniti("a", true, 7)), alinan)
        cevap(2, """$a,{"kimlik":"b","tamamlandi":false,"an":null}"""); al()
        assertEquals(KutuYaniti("b", false, null), alinan.last())
        assertEquals(2, alinan.size)
        cevap(1, """{"kimlik":"c","tamamlandi":true,"an":8}"""); al()
        cevap(9, """{"kimlik":"d","tamamlandi":true,"an":8}""", KutuAnahtari.uret()); al()
        assertEquals(2, alinan.size)
    }

    @Test fun bozukDefterYeniAnahtarlaBaslar() {
        gonder(not("a", "bir"))
        val eski = KutuDefteri.oku(defter)
        assertEquals(eski, KutuDefteri.oku(defter))
        defter.writeText("{yarım")
        assertNotEquals(eski.ben, KutuDefteri.oku(defter).ben)
    }
}
