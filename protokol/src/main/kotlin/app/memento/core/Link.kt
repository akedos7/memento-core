package app.memento.core

import java.util.Base64

/** Zarfın taşınması (PROTOKOL.md bölüm 4): bağlantı ve Paylaş metni. */
object Link {
    const val DEFAULT_BASE = "https://akedos7.github.io/memento-os/index.html"
    const val SHARE_PREFIX = "memento-veri:"
    /** Bundan uzun bağlantı yerine Paylaş ya da dosya kullanılır. */
    const val MAX_URL = 8000

    fun encode(json: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(Charsets.UTF_8))

    fun decode(b64: String): String = String(Base64.getUrlDecoder().decode(b64), Charsets.UTF_8)

    /**
     * Veri `#` kısmında gider: tarayıcı orayı sunucuya göndermez, yalnız Memento sayfası okur.
     * `?veri=` kullanılmaz; sorgu kısmı sunucu kayıtlarına düşer.
     */
    fun url(base: String, json: String): String =
        base.trim().ifEmpty { DEFAULT_BASE }.substringBefore('#') + "#veri=" + encode(json)

    fun fits(base: String, json: String): Boolean = url(base, json).length <= MAX_URL

    /** Üstte insanın okuyacağı özet, altta Memento'nun okuyacağı satır. S4 içeren özet hiç yazılmaz. */
    fun shareText(summary: String, json: String): String =
        (if (summary.isBlank() || Privacy.isSensitive(summary)) "" else summary.trim() + "\n\n") + SHARE_PREFIX + encode(json)
}
