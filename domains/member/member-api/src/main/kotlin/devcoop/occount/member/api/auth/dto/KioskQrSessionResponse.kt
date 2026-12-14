package devcoop.occount.member.api.auth.dto

import java.time.Instant

data class KioskQrSessionResponse(
    val sessionId: String,
    val qrUrl: String,
    val expiresAt: Instant,
)
