# memento-core

Memento ekosistemindeki Android uygulamalarının ortak çekirdeği. Uygulamalar bunu **git submodule** olarak bağlar; iş mantığı uygulamanın kendi `core` modülünde kalır, telefondan dışarı çıkış yalnız buradan geçer.

Veri sözleşmesinin kendisi [memento-os/PROTOKOL.md](https://github.com/akedos7/memento-os/blob/main/PROTOKOL.md)'dedir; bu repo onun Kotlin karşılığıdır.

| Modül | İçinde ne var |
|---|---|
| `:memento-protokol` (`protokol/`, saf Kotlin) | `Envelope` (zarf, 500 kayıt sınırı, silmeler önce), `Privacy` (S4 süzgeci), `Link` (`#veri=` bağlantısı ve Paylaş metni), `Reminders` (Azimuth'a hatırlatma), `DuyuIstegi` (Doppler ve Fovea'dan gelen kayıt) |
| `:memento-android` (`android/`) | `MementoSend` (Memento'yu açma, Paylaş, dosya, Azimuth'a verme), `GonderimOnayi` ("Memento aldı mı?" sorusu), `MementoKutu` (kendiliğinden gönderim), `KutuAyari` ve `KutuTakip` (ekranları), `DuyuKapisi` ve `DuyuAyari` (duyulardan kayıt), `MementoColors` ve `MementoTheme` |

## Kurallar

- **S4 telefondan çıkmaz.** Zarfı yalnız `Envelope` üretir ve şifre, IBAN, kart numarası ya da erişim anahtarı içeren kaydı içine almaz. Dışarıda kalanlar `blocked` ile döner; uygulama bunu kullanıcıya söyler.
- **Veri `#veri=` ile gider, `?veri=` ile değil.** `#` kısmı sunucuya gönderilmez.
- `Source.app` (`spor`, `finans`, `mutfak`...) bir kez seçilir ve değişmez; değişirse Memento'da bütün kayıtlar ikinci kez oluşur.
- Kayıt, bağlantı açılınca değil `GonderimOnayi` ile "aldı" denince gönderildi sayılır. Paylaş ya da dosyayla da çıkmış olabilecek bir kayıt silinince `silindi` yollanır.
- `kimlik` kalıcıdır; aynı kimlik yeniden gönderilince kayıt güncellenir.
- Hatırlatma Azimuth'a verilir, Memento'ya ayrıca gönderilmez. Memento'ya onu Azimuth yollar.
- Buraya yalnız en az iki uygulamanın kullandığı kod girer. Uygulamaya özgü süzgeç (Parity'nin banka mesajı temizliği gibi) uygulamada kalır.

## Uygulamaya bağlama

```bash
git submodule add https://github.com/akedos7/memento-core.git memento-core
```

`settings.gradle.kts`:

```kotlin
include(":memento-protokol", ":memento-android")
project(":memento-protokol").projectDir = file("memento-core/protokol")
project(":memento-android").projectDir = file("memento-core/android")
```

Kök `build.gradle.kts`'de `com.android.library` eklentisi de tanımlı olmalı (`com.android.application` ile aynı sürüm, `apply false`). Sonra:

- `core/build.gradle.kts`: `api(project(":memento-protokol"))`
- `app/build.gradle.kts`: `implementation(project(":memento-android"))`
- `.github/workflows/build.yml`: `actions/checkout` adımına `with: { submodules: true }`

## Kullanım

```kotlin
val kaynak = Source("mutfak", "Maillard", BuildConfig.VERSION_NAME)
val kayit = Envelope.record("not", "tarif-12", Envelope.isoAt(System.currentTimeMillis())) { put("metin", "Mercimek pişti") }

val s = MementoSend.send(ctx, adres, kaynak, listOf(kayit), System.currentTimeMillis())
// s.message: kullanıcıya göster. s.ids: yola çıkanlar; Memento'nun aldığı henüz belli değil.
if (s.ids.isNotEmpty()) giden = ArrayList(s.ids)

// Ekranın kökünde: yalnız "Evet" denince gönderildi diye işaretle.
GonderimOnayi(giden, onKapat = { giden = null }) { ids -> isaretle(ids) }

// Azimuth'a hatırlatma (Azimuth onay ister; paketi ve intent adı eski `app.pusula` olarak kalır):
val h = Reminders.record("sut", "Süt al", yarin1815, Reminders.Repeat.EveryDays(7))
MementoSend.remind(ctx, kaynak, listOf(h), System.currentTimeMillis())
```

## Kendiliğinden gönderim

`MementoKutu` kayıtları Memento sunucusundaki kutuya bırakır (PROTOKOL.md bölüm 4.1). Uygulama yalnız bütün kayıtlarını verir; neyin değiştiğini `KutuDefteri` bulur. Modül `INTERNET` iznini kendisi ekler; yalnız `adres()`teki sunucuya bağlanır.

```kotlin
// Application.onCreate
MementoKutu.kur(this, object : KutuKaynagi {
    override val kaynak = Source("mutfak", "Maillard")
    override fun adres(ctx: Context) = MEMENTO_URL
    override fun kayitlar(ctx: Context) = Protocol.records(Store(ctx).goz(), onlyPending = false)
})

// Ayarlar'da aç/kapat ve son durum
KutuAyari(metin = C.text, soluk = C.muted, vurgu = C.accent)

// Ekranın kökünde: kayıt değişince gönderir, gidenleri "bekliyor"dan düşürür
KutuTakip(bekleyen) { ids -> isaretle(ids) }
```

- `kayitlar()` silmeleri de içermeli; listeden kaybolan kayıt silinmiş sayılmaz (kayıt dosyası bozulursa Memento'yu boşaltmasın diye).
- Kaydın içinde her çağrıda değişen bir alan (şimdiki saat gibi) olmamalı, yoksa her seferinde yeniden gider.
- `kayitlar()` ve `yanit()` arka planda, uygulama kapalıyken de çalışır.

## Duyulardan kayıt (Doppler, Fovea)

`DuyuKapisi`, aynı telefondaki Doppler'in uygulamaya kayıt yazmasını sağlar. Kaydı uygulama tutar ve Memento'ya kendisi gönderir. Uygulamaların imza anahtarları ayrı olduğu için imza izni kullanılamaz; kapı çağıranın paketini ve sertifikasını denetler.

```kotlin
class Duyular : DuyuKapisi() {
    override fun yaz(ctx: Context, i: DuyuIstegi) = when (val k = i.kayit) {
        is DuyuKaydi.Su -> DuyuSonucu("Su: ${k.ml} ml", geri = "su:${k.ml}")
        else -> DuyuSonucu(DuyuCevabi.Olmaz("Bu uygulamanın işi değil"))
    }
    override fun geriAl(ctx: Context, geri: String): Boolean = ...
}
```

```xml
<provider android:name=".Duyular" android:authorities="app.mutfak.duyu" android:exported="true" />
```

- Ayarlar'da `KutuAyari`'nın altına `DuyuAyari` konur: aç/kapat, gelen kayıtlar, hangi duyudan ve hangi sözden geldikleri, "Geri al".
- Aynı `kimlik` ikinci kez yazılmaz; bunu kapı kendisi sağlar.
- Kayıtlarını ekranda tutan uygulama `CanliDurum` kullanır, yoksa açık ekran gelen kaydın üstüne yazar.
- `Sor` tek işaretin yetmediğini söyler (Parity: bankadan eşi gelmemiş harcama). `Sonra` isteği Doppler'in sırasında bekletir.
- Yeni bir `DuyuKaydi` türü eklenince eski sürümler onu "bilinmeyen tür" diye geri çevirir, bozulmaz.

## Çekmek ve güncellemek

- Bir uygulamayı ilk kez klonlarken: `git clone --recurse-submodules <repo>`. Klon zaten varsa: `git submodule update --init`. GitHub Desktop submodule'leri klonlarken kendisi alır.
- **GitHub'ın "Download ZIP" düğmesi submodule'ü içermez**; o zip'te `memento-core/` boştur ve proje derlenmez.
- Çekirdek değişince uygulamalar kendiliğinden değişmez, her biri bağlandığı sürümde kalır. Yükseltmek için uygulamada: `git submodule update --remote memento-core`, sonra commit ve PR.

## Geliştirme

`./gradlew :memento-protokol:test`. GitHub Actions her PR'da testleri çalıştırır ve Android modülünü derler. `goldenEnvelope` testi zarfın harfi harfine biçimini sabitler; o test değişecekse önce PROTOKOL.md değişmelidir.
