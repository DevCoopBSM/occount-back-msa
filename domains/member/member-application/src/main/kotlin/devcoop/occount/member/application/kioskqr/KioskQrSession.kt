package devcoop.occount.member.application.kioskqr

import java.security.MessageDigest
import java.time.Instant
import java.util.Base64

/**
 * 키오스크 화면의 QR로 시작하는 PIN 없는 로그인 세션.
 * 세션을 만든 키오스크에만 묶이며, 폰에서 회원이 승인하면 키오스크가 한 번만 토큰을 받아 간다.
 */
data class KioskQrSession(
    val sessionId: String,
    val kioskId: String,
    val redemptionSecretDigest: String,
    val status: KioskQrSessionStatus,
    val approvedUserId: Long?,
    val expiresAt: Instant,
    val createdAt: Instant,
) {
    fun isIssuedBy(kioskId: String): Boolean = this.kioskId == kioskId

    fun acceptsRedemptionSecret(secret: String): Boolean = MessageDigest.isEqual(
        redemptionSecretDigest.toByteArray(Charsets.US_ASCII),
        digestRedemptionSecret(secret).toByteArray(Charsets.US_ASCII),
    )

    fun isApproved(): Boolean = status == KioskQrSessionStatus.APPROVED

    /** 승인 대기 중인 세션이 만료 시각을 넘겼는지. */
    fun isExpired(now: Instant = Instant.now()): Boolean = now.isAfter(expiresAt)

    /**
     * 승인된 세션은 만료 직전에 승인돼도 키오스크가 다음 조회에서 토큰을 받을 수 있도록 짧은 유예를 둔다.
     */
    fun isRedeemable(now: Instant = Instant.now()): Boolean =
        isApproved() && !now.isAfter(expiresAt.plusSeconds(APPROVED_REDEEM_GRACE_SECONDS))

    /** 승인 대기로 만료됐거나, 승인됐지만 유예까지 지나 더 이상 쓸 수 없는 세션인지. */
    fun isStale(now: Instant = Instant.now()): Boolean =
        if (isApproved()) !isRedeemable(now) else isExpired(now)

    companion object {
        const val TTL_SECONDS = 60L
        const val APPROVED_REDEEM_GRACE_SECONDS = 30L
        const val MAX_KIOSK_ID_LENGTH = 64

        fun isValidKioskId(kioskId: String): Boolean =
            kioskId.isNotBlank() && kioskId.length <= MAX_KIOSK_ID_LENGTH

        fun digestRedemptionSecret(secret: String): String = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.UTF_8)),
        )

        fun issue(sessionId: String, kioskId: String, redemptionSecretDigest: String, now: Instant = Instant.now()) = KioskQrSession(
            sessionId = sessionId,
            kioskId = kioskId,
            redemptionSecretDigest = redemptionSecretDigest,
            status = KioskQrSessionStatus.PENDING,
            approvedUserId = null,
            expiresAt = now.plusSeconds(TTL_SECONDS),
            createdAt = now,
        )
    }
}

enum class KioskQrSessionStatus {
    PENDING,
    APPROVED,
    EXPIRED,
}
