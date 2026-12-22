package devcoop.occount.core.common.auth

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.time.Clock
import java.util.Base64

enum class AdminGrantScope(internal val audience: String, internal val method: String, internal val operation: String) {
    ORDER_RECEIPT("order-api", "GET", "receipt"),
    WALLET_BATCH_LIST("payment-api", "GET", "wallet-batch-list"),
    WALLET_BATCH_RETRY("payment-api", "POST", "wallet-batch-retry"),
}

class AdminGrantSigner(private val key: PrivateKey?, private val clock: Clock = Clock.systemUTC()) {
    fun issue(scope: AdminGrantScope, userId: Long, target: String = ""): String? {
        if (key == null) return null
        val issued = clock.instant().epochSecond
        return cryptoOrNull {
            val signature = Signature.getInstance(ALGORITHM).apply {
                initSign(key)
                update(payload(scope, userId, target, issued))
            }.sign()
            "$VERSION.$issued.${Base64.getUrlEncoder().withoutPadding().encodeToString(signature)}"
        }
    }

    companion object {
        fun fromBase64(encoded: String) = AdminGrantSigner(decodeKey(encoded) { factory, bytes ->
            factory.generatePrivate(PKCS8EncodedKeySpec(bytes))
        })
    }
}

class AdminGrantVerifier(private val key: PublicKey?, private val clock: Clock = Clock.systemUTC()) {
    fun valid(proof: String?, method: String, scope: AdminGrantScope, userId: Long, target: String = ""): Boolean {
        if (key == null || method != scope.method || proof == null || proof.length > MAX_PROOF_LENGTH) return false
        val fields = proof.split('.', limit = 3)
        if (fields.size != 3 || fields[0] != VERSION || fields[2].length != SIGNATURE_LENGTH) return false
        val issued = fields[1].toLongOrNull() ?: return false
        val now = clock.instant().epochSecond
        if (fields[1] != issued.toString() || issued !in (now - TTL_SECONDS)..(now + CLOCK_SKEW_SECONDS)) return false
        return cryptoOrNull {
            val signature = Base64.getUrlDecoder().decode(fields[2])
            Signature.getInstance(ALGORITHM).apply {
                initVerify(key)
                update(payload(scope, userId, target, issued))
            }.verify(signature)
        } == true
    }

    companion object {
        fun fromBase64(encoded: String) = AdminGrantVerifier(decodeKey(encoded) { factory, bytes ->
            factory.generatePublic(X509EncodedKeySpec(bytes))
        })
    }
}

private const val ALGORITHM = "Ed25519"
private const val VERSION = "v1"
private const val TTL_SECONDS = 30L
private const val CLOCK_SKEW_SECONDS = 5L
private const val SIGNATURE_LENGTH = 86 // Base64url without padding for a 64-byte Ed25519 signature.
private const val MAX_PROOF_LENGTH = 4 + 20 + SIGNATURE_LENGTH // Version, two separators and signed Long epoch seconds.

private fun payload(scope: AdminGrantScope, userId: Long, target: String, issued: Long): ByteArray =
    "occount-admin-grant:$VERSION:${scope.audience}:${scope.method}:${scope.operation}:$userId:$issued:$target".encodeToByteArray()

private fun <T> decodeKey(encoded: String, parse: (KeyFactory, ByteArray) -> T): T? =
    if (encoded.isBlank()) null else cryptoOrNull {
        parse(KeyFactory.getInstance(ALGORITHM), Base64.getDecoder().decode(encoded.trim()))
    }

private inline fun <T> cryptoOrNull(action: () -> T): T? = try {
    action()
} catch (_: GeneralSecurityException) {
    null
} catch (_: IllegalArgumentException) {
    null
}
