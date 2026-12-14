package devcoop.occount.member.api.auth.dto

import devcoop.occount.member.application.kioskqr.KioskQrSessionStatus

data class KioskQrSessionStatusResponse(
    val status: KioskQrSessionStatus,
)
