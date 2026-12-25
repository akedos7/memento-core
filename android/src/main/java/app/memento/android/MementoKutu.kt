package app.memento.android

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.memento.core.KutuDefteri
import app.memento.core.KutuIstemci
import app.memento.core.KutuSonucu
import app.memento.core.KutuYaniti
import app.memento.core.Source
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.concurrent.Executors

/** Uygulamanın kutuya verdiği bilgi. Metotlar arka planda, uygulama kapalıyken de çağrılır. */
interface KutuKaynagi {
    val kaynak: Source
    /** Kaç dakikada bir bakılsın; en az 15. Değişiklikler bunu beklemez. */
    val siklikDk: Int get() = 180

    fun adres(ctx: Context): String

    /** Memento'da durması gereken bütün kayıtlar ve silmeler; şu an okunamıyorsa null. */
    fun kayitlar(ctx: Context): List<JsonObject>?

    /** Memento'daki ✓'leri alan uygulama true döner. */
    val yanitAlir: Boolean get() = false
    fun yanit(ctx: Context, yanitlar: List<KutuYaniti>) {}
}

/** Kayıtları Memento'nun kutusuna kendiliğinden bırakır. `Application.onCreate`'te [kur] çağrılır. */
object MementoKutu {
    /** [onayBekleyen]: Memento'nun anahtarı değişti, kullanıcı onaylayana kadar gönderilmez. [surum] her denemede artar. */
    data class Durum(val metin: String = "", val onayBekleyen: String? = null, val surum: Int = 0)

    private const val IS_SURELI = 730_101
    private const val IS_TEK = 730_102
    private const val GECIKME_MS = 10_000L

    private var kaynak: KutuKaynagi? = null
    private val sirada = Executors.newSingleThreadExecutor()

    /** Ekranlar okur; değişince yeniden çizilir. */
    var durum by mutableStateOf(Durum())
        private set

    private fun tercih(ctx: Context) = ctx.getSharedPreferences("memento_kutu", Context.MODE_PRIVATE)
    /** Yedeğe girmez: anahtar bu telefona özeldir. */
    private fun dosya(ctx: Context) = File(ctx.noBackupFilesDir, "memento_kutu.json")

    fun acik(ctx: Context): Boolean = tercih(ctx).getBoolean("acik", true)

    /** Açık ve kutuya en az bir kez kayıt bırakılmış: uygulamanın kendi otomatik gönderimine gerek yok. */
    fun calisiyor(ctx: Context): Boolean = acik(ctx) && dosya(ctx).let { it.exists() && KutuDefteri.oku(it).sonGonderim > 0 }

    fun ayarla(ctx: Context, acik: Boolean) {
        tercih(ctx).edit().putBoolean("acik", acik).apply()
        val js = ctx.getSystemService(JobScheduler::class.java)
        if (acik) { zamanla(ctx); simdi(ctx) } else { js.cancel(IS_SURELI); js.cancel(IS_TEK) }
        durum = Durum(if (acik) "Gönderiliyor…" else "", surum = durum.surum + 1)
    }

    fun kur(ctx: Context, k: KutuKaynagi) {
        kaynak = k
        if (acik(ctx)) zamanla(ctx)
    }

    private fun isKur(ctx: Context, id: Int) = JobInfo.Builder(id, ComponentName(ctx, KutuIsi::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

    private fun zamanla(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        val ms = (kaynak ?: return).siklikDk.coerceAtLeast(15) * 60_000L
        // Her açılışta yeniden kurmak süreyi baştan başlatırdı.
        if (js.getPendingJob(IS_SURELI)?.intervalMillis != ms) js.schedule(isKur(ctx, IS_SURELI).setPeriodic(ms).setPersisted(true).build())
    }

    /** Kayıt değişti: birkaç saniye içinde gönderilir. Peş peşe değişiklikler tek seferde gider. */
    fun degisti(ctx: Context) {
        if (kaynak == null || !acik(ctx)) return
        ctx.getSystemService(JobScheduler::class.java)
            .schedule(isKur(ctx, IS_TEK).setMinimumLatency(GECIKME_MS).setBackoffCriteria(60_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL).setPersisted(true).build())
    }

    /** Beklemeden gönderir (ekrandaki düğme, uygulama açılışı). */
    fun simdi(ctx: Context) {
        val app = ctx.applicationContext
        if (acik(app)) sirada.execute { calistir(app) }
    }

    /** [bitince] işin yeniden denenmesi gerekip gerekmediğini alır. */
    internal fun sirayaKoy(ctx: Context, bitince: (Boolean) -> Unit) = sirada.execute { bitince(!calistir(ctx)) }

    private fun istemci(ctx: Context, k: KutuKaynagi, bekleMs: Int = 15_000) = KutuIstemci(k.adres(ctx), k.kaynak, dosya(ctx), bekleMs)

    /** false: sonra yeniden denenmeli. */
    @Synchronized private fun calistir(ctx: Context): Boolean {
        val k = kaynak ?: return true
        if (!acik(ctx)) return true
        return try {
            val i = istemci(ctx, k)
            // Önce ✓'ler: uygulama onları işleyince kaydın yeni hâli aynı seferde gider.
            if (k.yanitAlir) i.yanitlariAl { k.yanit(ctx, it) }
            val kayitlar = k.kayitlar(ctx) ?: return false
            val now = System.currentTimeMillis()
            val s = i.gonder(kayitlar, now)
            val son = KutuDefteri.oku(dosya(ctx)).sonGonderim
            val metin = when (s) {
                is KutuSonucu.Tamam -> listOfNotNull(
                    if (son == 0L) "Gönderilecek kayıt yok." else "Bütün kayıtlar gönderildi. Son gönderim ${tarih(son)}.",
                    if (s.kalan > 0) "${s.kalan} kayıt şifre, IBAN, kart ya da anahtar içerdiği için telefonda kaldı." else null,
                ).joinToString(" ")
                KutuSonucu.Kurulmamis -> "Memento'nun kutusu henüz hazır değil. Sunucuyu güncelle, sonra Memento'yu bir kez aç."
                is KutuSonucu.AnahtarDegisti -> "Memento'nun anahtarı değişti; onaylayana kadar gönderilmez."
                KutuSonucu.Dolu -> "Kutu dolu. Memento'yu açınca boşalır; kayıtlar burada bekliyor."
                KutuSonucu.Ulasilamadi -> "Sunucuya ulaşılamadı. Tailscale açık mı? Bağlanınca kendiliğinden gönderilir."
            }
            durum = Durum(metin, (s as? KutuSonucu.AnahtarDegisti)?.yeni, durum.surum + 1)
            s != KutuSonucu.Ulasilamadi
        } catch (e: Exception) {
            durum = Durum("Kendiliğinden gönderilemedi: ${e.message ?: e.javaClass.simpleName}", surum = durum.surum + 1)
            true
        }
    }

    /** Alarm çalmadan hemen önce: Memento'da ✓ konmuş mu? [bekleMs]'den uzun sürmez, ulaşılamazsa sessizce döner. Ana iş parçacığında çağrılmaz. */
    fun yanitlaraBak(ctx: Context, bekleMs: Int) {
        val k = kaynak ?: return
        if (!k.yanitAlir || !acik(ctx)) return
        val bakis = sirada.submit { try { istemci(ctx, k, bekleMs).yanitlariAl { k.yanit(ctx, it) } } catch (_: Exception) {} }
        try { bakis.get(bekleMs.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: Exception) {}
    }

    /** Kullanıcı Memento'yu yeniden kurduğunu onayladı: yeni anahtar benimsenir, kayıtlar baştan gider. */
    fun anahtariOnayla(ctx: Context) {
        val yeni = durum.onayBekleyen ?: return
        val app = ctx.applicationContext
        sirada.execute {
            KutuDefteri.oku(dosya(app)).yeniMemento(yeni).yaz(dosya(app))
            calistir(app)
        }
    }

    /** Memento eski bir yedeğe döndüyse: bütün kayıtlar yeniden gider. Memento'da silinenler geri gelmez. */
    fun bastanGonder(ctx: Context) {
        val app = ctx.applicationContext
        durum = Durum("Gönderiliyor…", surum = durum.surum)
        sirada.execute {
            KutuDefteri.oku(dosya(app)).copy(giden = emptyMap()).yaz(dosya(app))
            calistir(app)
        }
    }

    internal fun gidenler(ctx: Context, kayitlar: List<JsonObject>): Set<String> =
        dosya(ctx).takeIf { it.exists() }?.let { KutuDefteri.oku(it).gidenler(kayitlar) }.orEmpty()

    internal fun tarih(ms: Long) =
        java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale("tr", "TR")).format(java.util.Date(ms))
}

class KutuIsi : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        MementoKutu.sirayaKoy(applicationContext) { yeniden -> jobFinished(p, yeniden) }
        return true
    }

    /** Ağ koptu ya da süre doldu; giden zarflar deftere yazıldı, kalanlar sonraki seferde gider. */
    override fun onStopJob(p: JobParameters): Boolean = true
}
