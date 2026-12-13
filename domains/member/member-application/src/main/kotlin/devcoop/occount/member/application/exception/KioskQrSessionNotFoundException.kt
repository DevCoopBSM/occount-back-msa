package devcoop.occount.member.application.exception

import devcoop.occount.core.common.error.ErrorMessage
import devcoop.occount.core.common.exception.BusinessBaseException

class KioskQrSessionNotFoundException : BusinessBaseException(ErrorMessage.KIOSK_QR_SESSION_NOT_FOUND)
