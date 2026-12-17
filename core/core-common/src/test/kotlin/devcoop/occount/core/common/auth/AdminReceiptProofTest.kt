package devcoop.occount.core.common.auth

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class AdminReceiptProofTest {
    @Test
    fun `grant requires matching key and a recent timestamp`() {
        val key = ByteArray(32)
        fun at(second: Long) = Clock.fixed(Instant.ofEpochSecond(second), ZoneOffset.UTC)
        val proof = AdminReceiptProof(key, at(100)).issue(7, 42)
        assertTrue(AdminReceiptProof(key, at(101)).valid(proof, 7, 42))
        assertFalse(AdminReceiptProof(ByteArray(32) { 1 }, at(101)).valid(proof, 7, 42))
        assertFalse(AdminReceiptProof(key, at(131)).valid(proof, 7, 42))
        assertFalse(AdminReceiptProof(key, at(94)).valid(proof, 7, 42))
    }
}
