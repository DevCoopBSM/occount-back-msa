package devcoop.occount.member.infrastructure.kioskqr

import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(
    name = "kiosk_qr_session",
    indexes = [Index(name = "idx_kiosk_qr_session_expires_at", columnList = "expiresAt")],
)
class KioskQrSessionJpaEntity(
    @Id
    @Column(nullable = false, length = 64)
    val sessionId: String,

    @Column(nullable = false, length = 64)
    val kioskId: String,

    @Column(nullable = false, updatable = false, length = 44)
    val redemptionSecretDigest: String,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    val status: KioskQrSessionStatus,

    @Column
    val approvedUserId: Long?,

    @Column(nullable = false)
    val expiresAt: Instant,

    @Column(nullable = false, updatable = false)
    val createdAt: Instant = Instant.now(),
) {
    protected constructor() : this(
        sessionId = "",
        kioskId = "",
        redemptionSecretDigest = "",
        status = KioskQrSessionStatus.PENDING,
        approvedUserId = null,
        expiresAt = Instant.EPOCH,
    )
}
