package app.memento.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import java.time.ZoneId

/**
 * Azimuth'a hatırlatma aktarma. Azimuth zarfı okur, ne ekleneceğini gösterir ve kullanıcı onaylamadan yazmaz.
 * Memento'ya hatırlatmayı Azimuth gönderir; aktaran uygulama aynı kaydı Memento'ya ayrıca yollamaz, yoksa iki kez görünür.
 * Azimuth'un eski adı Pusula'dır; paketi ve intent adı değişmedi.
 */
object Reminders {
    const val TUR = "hatirlatma"
    const val PUSULA_PACKAGE = "app.pusula"
    const val PUSULA_ACTION = "app.pusula.HATIRLATMA_AL"

    sealed interface Repeat {
        data object None : Repeat
        data object Daily : Repeat
        data object Weekly : Repeat
        /** Kısa aylarda ayın son günü çalar. */
        data class Monthly(val day: Int) : Repeat { init { require(day in 1..31) } }
        data class EveryDays(val days: Int) : Repeat { init { require(days in 1..365) } }
    }

    /** [kimlik] kalıcı olmalı: aynı kimlik yeniden gelince Azimuth'taki hatırlatma güncellenir. */
    fun record(kimlik: String, baslik: String, at: Long, repeat: Repeat = Repeat.None, gizlilik: String? = null, zone: ZoneId = ZoneId.systemDefault()): JsonObject {
        val zaman = Envelope.isoAt(at, zone)
        return Envelope.record(TUR, kimlik, zaman, gizlilik) {
            put("baslik", baslik.trim().take(200))
            put("zaman", zaman)
            when (repeat) {
                Repeat.None -> put("tekrar", "yok")
                Repeat.Daily -> put("tekrar", "gunluk")
                Repeat.Weekly -> put("tekrar", "haftalik")
                is Repeat.Monthly -> { put("tekrar", "aylik"); put("ayGunu", repeat.day) }
                is Repeat.EveryDays -> { put("tekrar", "aralik"); put("aralikGun", repeat.days) }
            }
        }
    }

    fun deletion(kimlik: String): JsonObject = Envelope.deletion(TUR, kimlik)
}
