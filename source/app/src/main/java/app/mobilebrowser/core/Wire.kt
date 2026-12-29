package app.mobilebrowser.core

import java.security.*
import java.security.spec.*
import java.util.Base64
import javax.crypto.*
import javax.crypto.spec.*

/**
 * What the phone and the browser extension say to each other, and how it is kept between the two of them.
 *
 * Pairing: the phone shows a one-time code with its address and a secret in it. Both sides make a fresh P-256 key, prove with the
 * code that theirs is the real one, and agree on a key of their own. From then on every message is sealed with AES-256-GCM.
 * extension/link.js is the other half of this file.
 */
object Wire {
    const val PORT = 47615
    private const val LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val random = SecureRandom()

    /** Twelve letters: 26 bits for an address on a home network, 34 that nobody can guess in time. Null for any other address. */
    fun code(ip: List<Int>, secret: Long = random.nextLong()): String? {
        val (kind, place) = when {
            ip[0] == 192 && ip[1] == 168 -> 0L to (ip[2] shl 8 or ip[3])
            ip[0] == 10 -> 1L to (ip[1] shl 16 or (ip[2] shl 8) or ip[3])
            ip[0] == 172 && ip[1] in 16..31 -> 2L to ((ip[1] - 16) shl 16 or (ip[2] shl 8) or ip[3])
            else -> return null
        }
        val all = kind shl 58 or (place.toLong() shl 34) or (secret and 0x3FFFFFFFFL)
        return (11 downTo 0).map { LETTERS[(all shr (it * 5) and 31).toInt()] }.joinToString("")
    }

    fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)

    /** Slow on purpose, so a code that was overheard can't be tried out quickly. */
    fun stretch(code: String): ByteArray = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(code.toCharArray(), "mobile-browser pairing".toByteArray(), 200_000, 256)).encoded
    fun mac(key: ByteArray, vararg parts: String): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(parts.joinToString("|").toByteArray()) }
    fun same(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

    fun keys(): KeyPair = KeyPairGenerator.getInstance("EC").run { initialize(ECGenParameterSpec("secp256r1"), random); generateKeyPair() }

    /** The key both ends arrive at. It depends on the exchange and on the code, so knowing one of them is not enough. */
    fun agree(own: PrivateKey, theirs: ByteArray, proof: ByteArray): ByteArray {
        val pub = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(theirs))
        val shared = KeyAgreement.getInstance("ECDH").run { init(own); doPhase(pub, true); generateSecret() }
        // HKDF with one block of output.
        val prk = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(proof, "HmacSHA256")); doFinal(shared) }
        return Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(prk, "HmacSHA256")); update("mobile-browser link".toByteArray()); doFinal(byteArrayOf(1)) }
    }

    /** [about] is not sent along but has to match: it ties an answer to its question. */
    fun seal(key: ByteArray, text: String, about: String): String {
        val iv = ByteArray(12).also(random::nextBytes)
        return b64(iv + Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)); updateAAD(about.toByteArray()); doFinal(text.toByteArray()) })
    }
    fun open(key: ByteArray, box: String, about: String): String? = runCatching {
        val b = unb64(box)
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, b, 0, 12)); updateAAD(about.toByteArray()); String(doFinal(b, 12, b.size - 12)) }
    }.getOrNull()
}
