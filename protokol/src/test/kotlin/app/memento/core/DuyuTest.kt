package app.memento.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DuyuTest {
    private fun istek(k: DuyuKaydi, soz: String = "yarın üçte sütü hatırlat") = DuyuIstegi("d-1", 1_800_000_000_000, "Doppler", soz, true, k)

    @Test fun herTurGidipGelir() {
        listOf(
            DuyuKaydi.Hatirlatma("Süt al", 1_800_000_100_000, DuyuKaydi.Tekrar.HAFTALIK),
            DuyuKaydi.Fren("Kulaklık", 3500.0), DuyuKaydi.Fren("Kulaklık"),
            DuyuKaydi.Harcama(25_650, "Migros", "Market", false), DuyuKaydi.Harcama(25_650, "", "", true, nakit = true),
            DuyuKaydi.Ogun("yumurta, peynir"), DuyuKaydi.Su(250), DuyuKaydi.Kilo(78.5),
            DuyuKaydi.Set("squat", 80.0, 8, 3), DuyuKaydi.Set(null, null, 12),
            DuyuKaydi.Stok("süt", DuyuKaydi.Stok.Durum.BITTI), DuyuKaydi.Alinacak("ekmek"), DuyuKaydi.Pisti("mercimek"),
            DuyuKaydi.KediBakimi(DuyuKaydi.KediBakimi.Is.KUM), DuyuKaydi.KediKilosu("Leyla", 4.2),
            DuyuKaydi.Fikir("sekizlik bas"), DuyuKaydi.CihazBakimi("kameranın sensörünü temizledim"),
        ).forEach { k -> assertEquals(istek(k), DuyuIstegi.oku(istek(k).yaz())) }
    }

    @Test fun bozukVeGizliIstekAlinmaz() {
        assertFailsWith<IllegalArgumentException> { DuyuIstegi.oku("{") }
        assertFailsWith<IllegalArgumentException> { DuyuIstegi.oku(istek(DuyuKaydi.Su(250)).yaz().replace("\"su\"", "\"ay\"")) }
        assertFailsWith<IllegalArgumentException> { DuyuIstegi.oku(istek(DuyuKaydi.Su(99_999)).yaz()) }
        assertFailsWith<IllegalArgumentException> { DuyuIstegi.oku(istek(DuyuKaydi.Ogun("x"), "şifrem kedi123").yaz()) }
    }

    @Test fun defterAyniKimligiBirKezTutar() {
        fun iz(k: String, m: String) = DuyuIzi(k, 1, "Doppler", "söz", m, "r:$k")
        val d = DuyuDefteri().ekle(iz("a", "1")).ekle(iz("b", "2")).ekle(iz("a", "3")).geriAlindi("b")
        assertEquals(listOf("a" to "3", "b" to "2"), d.izler.map { it.kimlik to it.metin })
        assertEquals(d, DuyuDefteri.oku(d.yaz()))
        assertTrue(d.bul("b")!!.geriAlindi)
        assertEquals(DuyuDefteri.EN_COK, (1..300).fold(DuyuDefteri()) { x, n -> x.ekle(iz("$n", "")) }.izler.size)
        assertEquals(DuyuDefteri(), DuyuDefteri.oku("bozuk"))
    }

    @Test fun ekliSozlerAdiBulur() {
        assertTrue(Sozcuk.gecer("Ekmek", "ekmeği bitirdim"))
        assertTrue(Sozcuk.gecer("Süt", "sütümüz kalmadı"))
        assertTrue(Sozcuk.gecer("Kaşar Peyniri", "kaşar peynirini aldım"))
        assertTrue(Sozcuk.gecer("Kamera", "kameranın sensörünü temizledim"))
        assertTrue(!Sozcuk.gecer("Süt", "sütlaç bitti"))
        assertTrue(!Sozcuk.gecer("Muz", "müzik bitti"))
        assertTrue(!Sozcuk.gecer("Tavuk Göğsü", "tavuk aldım"))
    }
}
