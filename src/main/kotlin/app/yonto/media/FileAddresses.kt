package app.yonto.media

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The addresses files are played at: `/files/<file id>.<signature>/<variant>.<extension>`. Nothing sends the token for a video or a picture, so the
 * signature, made with the token, stands for it, and opens that one file. It holds until the token changes, since the
 * apps keep an address with the viewer's place and play it again weeks later. [ORIGINAL], the file as it is, is the one variant.
 */
class FileAddresses(token: String?) {
    private val key = SecretKeySpec(stretched(token ?: "open"), HMAC)

    fun pathOf(file: MediaFile): String = file.fileId.let { "$PREFIX$it.${signatureOf(it)}/$ORIGINAL.${file.extension}" }

    /** The id of the file [rawPath] opens, or null where it isn't one of [pathOf]'s. */
    fun fileId(rawPath: String): String? {
        val parts = rawPath.removePrefix(PREFIX).split('/')
        if (!rawPath.startsWith(PREFIX) || parts.size != 2 || parts[1].substringBefore('.') != ORIGINAL) return null
        val id = parts[0].substringBefore('.')
        val signature = parts[0].substringAfter('.', "")
        return id.takeIf { MessageDigest.isEqual(signature.toByteArray(), signatureOf(id).toByteArray()) }
    }

    private fun signatureOf(id: String): String {
        val mac = Mac.getInstance(HMAC).apply { init(key) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(id.toByteArray()).copyOf(16))
    }

    companion object {
        const val PREFIX = "/files/"
        private const val ORIGINAL = "original"
        private const val HMAC = "HmacSHA256"

        /** Slow on purpose, so an address that leaked is no quick way to try passwords for the token behind it. */
        private fun stretched(token: String): ByteArray =
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(token.toCharArray(), "yonto-media-server/files".toByteArray(), 200_000, 256))
                .encoded
    }
}
