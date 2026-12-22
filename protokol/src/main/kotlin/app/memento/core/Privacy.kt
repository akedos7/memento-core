package app.memento.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * S4 kuralı (memento-os/PROTOKOL.md bölüm 2): şifre, IBAN, kart numarası ve erişim anahtarı cihazdan çıkmaz.
 * IBAN, kart ve şifre denetimi Memento'nun alıcısındakiyle (`mvSensitive`) aynıdır; anahtarlar burada ek olarak
 * yakalanır. [Envelope] her kaydı bundan geçirir, uygulamanın ayrıca çağırması yalnız kullanıcıyı erken uyarmak içindir.
 */
object Privacy {
    private val IBAN = Regex("TR\\d{24}", RegexOption.IGNORE_CASE)
    private val CARD = Regex("(?<!\\d)\\d{16}(?!\\d)")
    private val SECRET_WORD = Regex("(?<![a-z])(sifre|parola)")
    private val GAPS = Regex("[\\s-]")

    /** Biçiminden tanınan anahtarlar: OpenAI/Anthropic, GitHub, AWS, Google, Slack, JWT, PEM ve 5x5 ürün anahtarı. */
    private val KEYS = listOf(
        Regex("(?<![A-Za-z0-9])sk-[A-Za-z0-9_-]{16,}"),
        Regex("(?<![A-Za-z0-9])(gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})"),
        Regex("(?<![A-Za-z0-9])AKIA[0-9A-Z]{16}(?![0-9A-Z])"),
        Regex("(?<![A-Za-z0-9])AIza[A-Za-z0-9_-]{30,}"),
        Regex("(?<![A-Za-z0-9])xox[abprs]-[A-Za-z0-9-]{10,}"),
        Regex("(?<![A-Za-z0-9])eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"),
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
        Regex("(?<![A-Za-z0-9-])([A-Z0-9]{5}-){4}[A-Z0-9]{5}(?![A-Za-z0-9-])"),
    )

    fun isSensitive(text: String): Boolean {
        val flat = text.replace(GAPS, "")
        return IBAN.containsMatchIn(flat) || CARD.containsMatchIn(flat) ||
            SECRET_WORD.containsMatchIn(foldTr(text)) || KEYS.any { it.containsMatchIn(text) }
    }

    /** İçindeki herhangi bir metin S4 ise true. Sayılar ve alan adları denetlenmez. */
    fun isSensitive(e: JsonElement): Boolean = when (e) {
        is JsonPrimitive -> e.isString && isSensitive(e.content)
        is JsonArray -> e.any(::isSensitive)
        is JsonObject -> e.values.any(::isSensitive)
    }
}

/** Türkçe küçük harf + Türkçe harfleri ASCII'ye katlar ("ŞİFRE" → "sifre"). Uzunluk korunur. */
fun foldTr(s: String): String = buildString(s.length) {
    for (ch in s) append(
        when (ch) {
            'İ', 'I', 'ı' -> 'i'
            'Ç', 'ç' -> 'c'
            'Ğ', 'ğ' -> 'g'
            'Ö', 'ö' -> 'o'
            'Ş', 'ş' -> 's'
            'Ü', 'ü' -> 'u'
            'Â', 'â' -> 'a'
            'Î', 'î' -> 'i'
            'Û', 'û' -> 'u'
            else -> ch.lowercaseChar()
        },
    )
}
