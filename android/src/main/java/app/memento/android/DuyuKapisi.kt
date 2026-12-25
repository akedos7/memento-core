package app.memento.android

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import app.memento.core.DuyuCevabi
import app.memento.core.DuyuDefteri
import app.memento.core.DuyuIstegi
import app.memento.core.DuyuIzi
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Uygulamanın yazdığı kayıt: [metin] kullanıcıya gösterilir, [geri] geri almak için [DuyuKapisi.geriAl]'a döner. */
class DuyuSonucu(val cevap: DuyuCevabi, val geri: String? = null) {
    constructor(metin: String, geri: String?) : this(DuyuCevabi.Yazildi(metin, geri != null), geri)
}

/**
 * Doppler ve Fovea bu kapıdan kayıt yazdırır. Uygulama manifestine `<paket>.duyu` yetkisiyle dışa açık bir
 * `provider` olarak konur. Uygulamaların imza anahtarları ayrı olduğu için imza izni kullanılamaz: çağıranın
 * paketi ve sertifikası burada denetlenir, başka kimse giremez.
 */
abstract class DuyuKapisi : ContentProvider() {
    /** Ana iş parçacığında çalışır; açık ekranla aynı anda yazılmaz. */
    protected abstract fun yaz(ctx: Context, i: DuyuIstegi): DuyuSonucu
    /** [geri]: [DuyuSonucu.geri]. false: kayıt artık yok. */
    protected abstract fun geriAl(ctx: Context, geri: String): Boolean

    final override fun onCreate(): Boolean = true

    final override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = requireNotNull(context)
        val kim = callingPackage
        if (kim == null || !(kim == ctx.packageName || (kim in DUYULAR && imzali(ctx, kim)))) throw SecurityException("Bu kapı yalnız Doppler ve Fovea içindir")
        val c = when (method) {
            YAZ -> anaIsParcaciginda { istek(ctx, arg.orEmpty()) }
            GERI -> anaIsParcaciginda { if (geriAl(ctx, this, arg.orEmpty())) DuyuCevabi.Yazildi("") else DuyuCevabi.Olmaz("Kayıt bulunamadı") }
            else -> DuyuCevabi.Olmaz("Bilinmeyen istek")
        }
        return paketle(c)
    }

    private fun istek(ctx: Context, metin: String): DuyuCevabi {
        val i = try { DuyuIstegi.oku(metin) } catch (e: IllegalArgumentException) { return DuyuCevabi.Olmaz(e.message ?: "Okunamadı") }
        if (!acik(ctx)) return DuyuCevabi.Olmaz("Bu uygulamada duyulardan kayıt kapalı")
        // İlk cevap yolda kaybolduysa aynı istek yeniden gelir.
        defter(ctx).bul(i.kimlik)?.let { return DuyuCevabi.Yazildi(it.metin, it.geri != null && !it.geriAlindi) }
        val s = try { yaz(ctx, i) } catch (e: Exception) {
            Log.w("Duyu", "Yazılamadı", e)
            return DuyuCevabi.Olmaz("Yazılamadı")
        }
        (s.cevap as? DuyuCevabi.Yazildi)?.let { c -> kaydet(ctx) { it.ekle(DuyuIzi(i.kimlik, i.an, i.duyu, i.soz, c.metin, s.geri)) } }
        return s.cevap
    }

    private fun anaIsParcaciginda(f: () -> DuyuCevabi): DuyuCevabi {
        if (Looper.myLooper() == Looper.getMainLooper()) return f()
        var c: DuyuCevabi = DuyuCevabi.Sonra("Uygulama meşgul")
        val bitti = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post { try { c = f() } finally { bitti.countDown() } }
        // Süre dolarsa kayıt yine de yazılabilir; aynı kimlikle yeniden denenince ikinci kez yazılmaz.
        return if (bitti.await(8, TimeUnit.SECONDS)) c else DuyuCevabi.Sonra("Uygulama meşgul")
    }

    final override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    final override fun getType(u: Uri): String? = null
    final override fun insert(u: Uri, v: ContentValues?): Uri? = null
    final override fun delete(u: Uri, s: String?, a: Array<out String>?): Int = 0
    final override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        internal const val YAZ = "yaz"
        internal const val GERI = "geri"
        private val DUYULAR = setOf("app.kulak", "app.goz")
        /** Doppler ile Fovea'nın ortak imza sertifikası (SHA-256). */
        private const val IMZA = "3858c0fbdb65f0e0898843234e4a62b79ec4f72adea75c85ca000c64309b8802"

        /** Ekranlardaki liste kayıt gelince yenilensin. */
        internal var surum by mutableIntStateOf(0)
            private set

        private fun tercih(ctx: Context) = ctx.getSharedPreferences("duyu", Context.MODE_PRIVATE)
        fun acik(ctx: Context) = tercih(ctx).getBoolean("acik", true)
        internal fun ayarla(ctx: Context, acik: Boolean) { tercih(ctx).edit().putBoolean("acik", acik).apply(); surum++ }
        internal fun defter(ctx: Context) = DuyuDefteri.oku(tercih(ctx).getString("defter", null) ?: "[]")
        private fun kaydet(ctx: Context, f: (DuyuDefteri) -> DuyuDefteri) { tercih(ctx).edit().putString("defter", f(defter(ctx)).yaz()).apply(); surum++ }

        internal fun geriAl(ctx: Context, kapi: DuyuKapisi, kimlik: String): Boolean {
            val iz = defter(ctx).bul(kimlik) ?: return false
            if (iz.geriAlindi) return true
            val oldu = iz.geri != null && try { kapi.geriAl(ctx, iz.geri!!) } catch (e: Exception) { Log.w("Duyu", "Geri alınamadı", e); false }
            // Kullanıcı kaydı uygulamada zaten silmişse de liste geri alındı gösterir.
            kaydet(ctx) { it.geriAlindi(kimlik) }
            return oldu
        }

        @Suppress("DEPRECATION", "PackageManagerGetSignatures")
        private fun imzali(ctx: Context, paket: String): Boolean = try {
            val pm = ctx.packageManager
            val imzalar = if (Build.VERSION.SDK_INT >= 28) pm.getPackageInfo(paket, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
            else pm.getPackageInfo(paket, PackageManager.GET_SIGNATURES).signatures
            imzalar?.singleOrNull()?.let { i -> MessageDigest.getInstance("SHA-256").digest(i.toByteArray()).joinToString("") { "%02x".format(it) } } == IMZA
        } catch (_: PackageManager.NameNotFoundException) { false }

        private fun paketle(c: DuyuCevabi) = Bundle().apply {
            when (c) {
                is DuyuCevabi.Yazildi -> { putString("sonuc", "yazildi"); putString("metin", c.metin); putBoolean("geri", c.geriAlinir) }
                DuyuCevabi.Sor -> putString("sonuc", "sor")
                is DuyuCevabi.Olmaz -> { putString("sonuc", "olmaz"); putString("metin", c.neden) }
                is DuyuCevabi.Sonra -> { putString("sonuc", "sonra"); putString("metin", c.neden) }
            }
        }

        internal fun coz(b: Bundle?): DuyuCevabi = when (b?.getString("sonuc")) {
            "yazildi" -> DuyuCevabi.Yazildi(b.getString("metin").orEmpty(), b.getBoolean("geri"))
            "sor" -> DuyuCevabi.Sor
            "olmaz" -> DuyuCevabi.Olmaz(b.getString("metin").orEmpty())
            else -> DuyuCevabi.Sonra(b?.getString("metin") ?: "Uygulama cevap vermedi")
        }
    }
}

/** Duyunun tarafı: Doppler ve Fovea kullanır. Manifestte uygulamalar `queries` içinde olmalı. Ana iş parçacığında çağrılmaz. */
object Duyu {
    enum class Hedef { VAR, ESKI, YOK }

    /** [Hedef.ESKI]: uygulama kurulu ama duyulardan kayıt almayı bilmeyen bir sürüm. */
    fun hedef(ctx: Context, paket: String): Hedef = when {
        ctx.packageManager.resolveContentProvider("$paket.duyu", 0) != null -> Hedef.VAR
        try { ctx.packageManager.getPackageInfo(paket, 0); true } catch (_: PackageManager.NameNotFoundException) { false } -> Hedef.ESKI
        else -> Hedef.YOK
    }

    fun yaz(ctx: Context, paket: String, i: DuyuIstegi): DuyuCevabi = cagir(ctx, paket, DuyuKapisi.YAZ, i.yaz())
    fun geriAl(ctx: Context, paket: String, kimlik: String): Boolean = cagir(ctx, paket, DuyuKapisi.GERI, kimlik) is DuyuCevabi.Yazildi

    private fun cagir(ctx: Context, paket: String, ne: String, metin: String): DuyuCevabi = try {
        DuyuKapisi.coz(ctx.contentResolver.call(Uri.parse("content://$paket.duyu"), ne, metin, null))
    } catch (e: SecurityException) {
        DuyuCevabi.Olmaz("Uygulama Doppler'i tanımadı")
    } catch (e: Exception) {
        // Xiaomi, kapalı uygulamanın arkadan açılmasını engelleyebilir.
        Log.w("Duyu", "$paket açılmadı", e)
        DuyuCevabi.Sonra("Uygulama açılamadı")
    }
}

/**
 * Kayıtlarını ekranında tutan uygulamalar için: ekran açıkken duyudan gelen kayıt ekrandaki duruma işlenir, yoksa
 * ekranın bir sonraki kaydı onu ezerdi. Yalnız ana iş parçacığında kullanılır.
 */
class CanliDurum<S : Any> {
    internal class Ekran<S>(val oku: () -> S, val yaz: (S) -> Unit)
    internal var ekran: Ekran<S>? = null

    /** Ekran açıksa ekrandaki durumu, değilse [oku] ile dosyadakini değiştirir. */
    fun degistir(oku: () -> S, yaz: (S) -> Boolean, f: (S) -> S) {
        val e = ekran
        val once = e?.oku?.invoke() ?: oku()
        val sonra = f(once)
        if (sonra == once) return
        if (e != null) e.yaz(sonra) else check(yaz(sonra)) { "Telefona yazılamadı" }
    }
}

@Composable
fun <S : Any> CanliDurum<S>.Izle(oku: () -> S, yaz: (S) -> Unit) {
    val o by rememberUpdatedState(oku)
    val y by rememberUpdatedState(yaz)
    DisposableEffect(this) {
        val e = CanliDurum.Ekran({ o() }, { y(it) })
        ekran = e
        onDispose { if (ekran === e) ekran = null }
    }
}
