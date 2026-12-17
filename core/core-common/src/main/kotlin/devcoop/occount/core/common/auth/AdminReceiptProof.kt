package devcoop.occount.core.common.auth

import java.security.MessageDigest
import java.time.Clock
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// Legacy gateways overwrite the user ID but forward arbitrary client headers.
// Only the gateway's web-admin check may issue this short-lived, order-specific grant.
class AdminReceiptProof(secret: ByteArray, private val clock: Clock = Clock.systemUTC()) {
    private val key = SecretKeySpec(secret, "HmacSHA256")

    init {
        require(secret.size >= 32)
    }

    fun issue(userId: Long, orderId: Long): String = sign(userId, orderId, clock.instant().epochSecond)

    fun valid(proof: String?, userId: Long, orderId: Long): Boolean {
        val issued = proof?.substringBefore('.')?.toLongOrNull() ?: return false
        val now = clock.instant().epochSecond
        if (issued !in (now - 30)..(now + 5)) return false
        return MessageDigest.isEqual(sign(userId, orderId, issued).toByteArray(), proof.toByteArray())
    }

    private fun sign(userId: Long, orderId: Long, issued: Long): String {
        val mac = Mac.getInstance(key.algorithm)
        mac.init(key)
        val signature = mac.doFinal("admin-receipt:v1:$userId:$orderId:$issued".toByteArray())
        return "$issued.${Base64.getUrlEncoder().withoutPadding().encodeToString(signature)}"
    }
}
