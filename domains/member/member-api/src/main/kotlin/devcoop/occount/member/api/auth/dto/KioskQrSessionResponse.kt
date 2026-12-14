package devcoop.occount.member.api.auth.dto

import java.time.Instant

class KioskQrSessionResponse(
    val sessionId: String,
    val redemptionSecret: String,
    val qrUrl: String,
    val expiresAt: Instant,
)
