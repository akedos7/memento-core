# memento-core

Memento ekosistemindeki Android uygulamalarının ortak çekirdeği. Uygulamalar bunu **git submodule** olarak bağlar; iş mantığı uygulamanın kendi `core` modülünde kalır, telefondan dışarı çıkış yalnız buradan geçer.

Veri sözleşmesinin kendisi [memento-os/PROTOKOL.md](https://github.com/akedos7/memento-os/blob/main/PROTOKOL.md)'dedir; bu repo onun Kotlin karşılığıdır.

| Modül | İçinde ne var |
|---|---|
| `:memento-protokol` (`protokol/`, saf Kotlin) | `Envelope` (zarf, 500 kayıt sınırı, silmeler önce), `Privacy` (S4 süzgeci), `Link` (`#veri=` bağlantısı ve Paylaş metni), `Reminders` (Pusula'ya hatırlatma) |
| `:memento-android` (`android/`) | `MementoSend` (Memento'yu açma, Paylaş, dosya, Pusula'ya verme), `MementoColors` ve `MementoTheme` |

## Kurallar

- **S4 telefondan çıkmaz.** Zarfı yalnız `Envelope` üretir ve şifre, IBAN, kart numarası ya da erişim anahtarı içeren kaydı içine almaz. Dışarıda kalanlar `blocked` ile döner; uygulama bunu kullanıcıya söyler.
- **Veri `#veri=` ile gider, `?veri=` ile değil.** `#` kısmı sunucuya gönderilmez.
- `Source.app` (`spor`, `finans`, `mutfak`...) bir kez seçilir ve değişmez; değişirse Memento'da bütün kayıtlar ikinci kez oluşur.
- `kimlik` kalıcıdır; aynı kimlik yeniden gönderilince kayıt güncellenir.
- Hatırlatma Pusula'ya verilir, Memento'ya ayrıca gönderilmez. Memento'ya onu Pusula yollar.
- Buraya yalnız en az iki uygulamanın kullandığı kod girer. Uygulamaya özgü süzgeç (Kese'nin banka mesajı temizliği gibi) uygulamada kalır.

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
val kaynak = Source("mutfak", "Mutfak", BuildConfig.VERSION_NAME)
val kayit = Envelope.record("not", "tarif-12", Envelope.isoAt(System.currentTimeMillis())) { put("metin", "Mercimek pişti") }

val p = Envelope.packForLink(adres, kaynak, listOf(kayit), System.currentTimeMillis())
p.json?.let { MementoSend.open(ctx, adres, it) || MementoSend.share(ctx, "Mutfak: 1 kayıt", it) }
if (p.blocked.isNotEmpty()) { /* "1 kayıt şifre/IBAN/kart içerdiği için telefonda kaldı" */ }

// Pusula'ya hatırlatma (Pusula onay ister):
val h = Reminders.record("sut", "Süt al", yarin1815, Reminders.Repeat.EveryDays(7))
Envelope.pack(kaynak, listOf(h), System.currentTimeMillis()).json?.let { MementoSend.toPusula(ctx, it) }
```

## Çekmek ve güncellemek

- Bir uygulamayı ilk kez klonlarken: `git clone --recurse-submodules <repo>`. Klon zaten varsa: `git submodule update --init`. GitHub Desktop submodule'leri klonlarken kendisi alır.
- **GitHub'ın "Download ZIP" düğmesi submodule'ü içermez**; o zip'te `memento-core/` boştur ve proje derlenmez.
- Çekirdek değişince uygulamalar kendiliğinden değişmez, her biri bağlandığı sürümde kalır. Yükseltmek için uygulamada: `git submodule update --remote memento-core`, sonra commit ve PR.

## Geliştirme

`./gradlew :memento-protokol:test`. GitHub Actions her PR'da testleri çalıştırır ve Android modülünü derler. `goldenEnvelope` testi zarfın harfi harfine biçimini sabitler; o test değişecekse önce PROTOKOL.md değişmelidir.
