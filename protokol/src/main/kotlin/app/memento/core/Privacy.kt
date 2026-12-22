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
    private val AMEX = Regex("(?<!\\d)3[47]\\d{13}(?!\\d)")
    private val GAPS = Regex("[\\s-]")

    /** Biçiminden tanınan anahtarlar: OpenAI/Anthropic, GitHub, AWS, Google, Slack, JWT, PEM, 5x5 ve en az bir harfli 4x4 ürün anahtarı. */
    private val KEYS = listOf(
        Regex("(?<![A-Za-z0-9])sk-[A-Za-z0-9_-]{16,}"),
        Regex("(?<![A-Za-z0-9])(gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})"),
        Regex("(?<![A-Za-z0-9])AKIA[0-9A-Z]{16}(?![0-9A-Z])"),
        Regex("(?<![A-Za-z0-9])AIza[A-Za-z0-9_-]{30,}"),
        Regex("(?<![A-Za-z0-9])xox[abprs]-[A-Za-z0-9-]{10,}"),
        Regex("(?<![A-Za-z0-9])eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"),
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
        Regex("(?<![A-Za-z0-9-])([A-Z0-9]{5}-){4}[A-Z0-9]{5}(?![A-Za-z0-9-])"),
        Regex("(?<![A-Za-z0-9-])(?=[0-9-]*[A-Z])([A-Z0-9]{4}-){3}[A-Z0-9]{4}(?![A-Za-z0-9-])"),
    )

    /** Etiketinden tanınanlar; katlanmış (küçük harf, Türkçesiz) metinde aranır. Etiket tek başına yetmez, değeri de olmalı. */
    private val LABELED = listOf(
        Regex("(?<![a-z])(password|passwd|passcode|pwd)\\s*[:=]\\s*\\S"),
        Regex("(?<![a-z])pin(\\s*kod[a-z]*)?\\s*[:=]?\\s*\\d{4,8}(?!\\d)"),
        Regex("(?<![a-z])cv[vc]2?\\s*[:=]?\\s*\\d{3,4}(?!\\d)"),
        Regex("(?<![a-z])((api|access|secret|private|client|lisans|license)[\\s_-]*(key|anahtar[a-z]*)|secret|token)\\s*[:=]\\s*\\S{8,}"),
        Regex("(?<![a-z])bearer\\s+[a-z0-9._~+/-]{16,}"),
    )

    fun isSensitive(text: String): Boolean {
        val flat = text.replace(GAPS, "")
        val folded = foldTr(text)
        return IBAN.containsMatchIn(flat) || CARD.containsMatchIn(flat) ||
            AMEX.findAll(flat).any { luhn(it.value) } || SECRET_WORD.containsMatchIn(folded) ||
            KEYS.any { it.containsMatchIn(text) } || LABELED.any { it.containsMatchIn(folded) }
    }

    /** Kart numarası sağlaması; 15 haneli sipariş ve seri numaralarını Amex sanmamak için. */
    private fun luhn(digits: String): Boolean = digits.reversed().mapIndexed { i, c ->
        val d = c.digitToInt()
        if (i % 2 == 0) d else (d * 2).let { if (it > 9) it - 9 else it }
    }.sum() % 10 == 0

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
