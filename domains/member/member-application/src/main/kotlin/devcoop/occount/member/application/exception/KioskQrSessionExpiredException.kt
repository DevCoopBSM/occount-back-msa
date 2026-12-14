package devcoop.occount.member.application.exception

import devcoop.occount.core.common.error.ErrorMessage
import devcoop.occount.core.common.exception.BusinessBaseException

class KioskQrSessionExpiredException : BusinessBaseException(ErrorMessage.KIOSK_QR_SESSION_EXPIRED)
