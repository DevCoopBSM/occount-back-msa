package devcoop.occount.core.common.auth

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

class AdminGrantTest {
    private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val scope = AdminGrantScope.ORDER_RECEIPT
    private val proof = requireNotNull(AdminGrantSigner(keys.private, at(100)).issue(scope, 7, "42"))

    @Test
    fun `grant binds version method operation audience identity and target`() {
        val verifier = AdminGrantVerifier(keys.public, at(100))
        assertTrue(verifier.valid(proof, "GET", scope, 7, "42"))
        assertFalse(verifier.valid(proof, "HEAD", scope, 7, "42"))
        assertFalse(verifier.valid(proof, "GET", scope, 8, "42"))
        assertFalse(verifier.valid(proof, "GET", scope, 7, "43"))
        assertFalse(verifier.valid(proof, "GET", AdminGrantScope.WALLET_BATCH_LIST, 7, "42"))
        assertFalse(verifier.valid(proof, "POST", AdminGrantScope.WALLET_BATCH_RETRY, 7, "42"))
        assertFalse(verifier.valid(proof.replaceFirst("v1", "v2"), "GET", scope, 7, "42"))
        assertFalse(verifier.valid(proof.replaceFirst("100", "101"), "GET", scope, 7, "42"))
        assertFalse(verifier.valid("100.${proof.substringAfterLast('.')}", "GET", scope, 7, "42"))
        assertFalse(verifier.valid(proof.dropLast(1) + "!", "GET", scope, 7, "42"))
    }

    @Test
    fun `grant requires the matching public key and a recent timestamp`() {
        fun validAt(second: Long) = AdminGrantVerifier(keys.public, at(second)).valid(proof, "GET", scope, 7, "42")
        assertTrue(validAt(130))
        assertTrue(validAt(95))
        assertFalse(validAt(131))
        assertFalse(validAt(94))
        val other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        assertFalse(AdminGrantVerifier(other.public, at(100)).valid(proof, "GET", scope, 7, "42"))
    }

    @Test
    fun `missing malformed and wrong key types disable grants`() {
        val encoder = Base64.getEncoder()
        for (invalid in listOf("", "!", encoder.encodeToString(keys.public.encoded), encoder.encodeToString(ByteArray(32)))) {
            assertNull(AdminGrantSigner.fromBase64(invalid).issue(scope, 7, "42"))
        }
        for (invalid in listOf("", "!", encoder.encodeToString(keys.private.encoded), encoder.encodeToString(ByteArray(32)))) {
            assertFalse(AdminGrantVerifier.fromBase64(invalid).valid(proof, "GET", scope, 7, "42"))
        }
    }

    private fun at(second: Long) = Clock.fixed(Instant.ofEpochSecond(second), ZoneOffset.UTC)
}
