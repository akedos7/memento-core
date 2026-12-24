package app.memento.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** P-256 anahtar çifti. [acik] 65 baytlık nokta (Memento'nun WebCrypto'suyla aynı biçim), [gizli] PKCS#8; ikisi de base64url. */
data class KutuAnahtari(val acik: String, val gizli: String) {
    companion object {
        fun uret(): KutuAnahtari {
            val k = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
            return KutuAnahtari(b64(k.public.encoded.takeLast(NOKTA).toByteArray()), b64(k.private.encoded))
        }
    }
}

private const val NOKTA = 65

internal fun b64(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
private fun unb64(s: String): ByteArray = Base64.getUrlDecoder().decode(s)

/**
 * Uygulama ile Memento arasındaki şifre (PROTOKOL.md bölüm 4.1). Sunucu yalnız şifreli hâli taşır.
 *
 * İki ortak sır birleşir: biri her zarfta yeni üretilen anahtardan, biri gönderenin kalıcı anahtarından. İkincisi
 * zarfı kimin yazdığını kanıtlar. Etiket (`kutu:<uygulama>:<sira>`, `donus:<uygulama>`) anahtara karışır; zarf başka
 * bir ada ya da sıraya taşınırsa açılmaz.
 */
object KutuSifre {
    private const val AD = "memento-kutu/1"
    /** P-256 açık anahtarının X.509 başlığı; arkasına 65 baytlık nokta gelir. */
    private val X509_BASI = Base64.getDecoder().decode("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE").dropLast(1).toByteArray()

    fun kapat(ben: KutuAnahtari, kime: String, etiket: String, metin: String): String {
        val gecici = KutuAnahtari.uret()
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val key = anahtar(ortak(gecici.gizli, kime) + ortak(ben.gizli, kime), etiket, ben.acik, kime, gecici.acik)
        val ct = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            doFinal(metin.toByteArray(Charsets.UTF_8))
        }
        return buildJsonObject {
            put("v", 1); put("kimden", ben.acik); put("kime", kime); put("gecici", gecici.acik); put("iv", b64(iv)); put("ct", b64(ct))
        }.toString()
    }

    /** [kimden]: beklenen gönderenin açık anahtarı. Paket başkasından, başkasına ya da bozuksa null. */
    fun ac(ben: KutuAnahtari, kimden: String, etiket: String, paket: String): String? = try {
        val p = Json.parseToJsonElement(paket).jsonObject
        val gecici = p.metin("gecici")
        if (p.metin("v") != "1" || p.metin("kimden") != kimden || p.metin("kime") != ben.acik) null
        else Cipher.getInstance("AES/GCM/NoPadding").run {
            val key = anahtar(ortak(ben.gizli, gecici) + ortak(ben.gizli, kimden), etiket, kimden, ben.acik, gecici)
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, unb64(p.metin("iv"))))
            String(doFinal(unb64(p.metin("ct"))), Charsets.UTF_8)
        }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) { // bozuk JSON ya da base64
        null
    }

    fun gecerli(acik: String): Boolean = try { nokta(acik); true } catch (_: Exception) { false }

    private fun JsonObject.metin(k: String) = (this[k] as? JsonPrimitive)?.content ?: throw IllegalArgumentException("$k yok")

    private fun nokta(acik: String) = unb64(acik).let {
        require(it.size == NOKTA && it[0] == 4.toByte()) { "Açık anahtar tanınmadı" }
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(X509_BASI + it))
    }

    private fun ortak(gizli: String, acik: String): ByteArray = KeyAgreement.getInstance("ECDH").run {
        init(KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(unb64(gizli))))
        doPhase(nokta(acik), true)
        generateSecret()
    }

    /** HKDF-SHA256; 32 bayt istendiği için tek tur yeter. */
    private fun anahtar(ikm: ByteArray, etiket: String, kimden: String, kime: String, gecici: String): SecretKeySpec {
        fun hmac(k: ByteArray, v: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(v) }
        val info = listOf(AD, etiket, kimden, kime, gecici).joinToString("|").toByteArray(Charsets.UTF_8)
        return SecretKeySpec(hmac(hmac(ByteArray(32), ikm), info + 1), "AES")
    }
}
