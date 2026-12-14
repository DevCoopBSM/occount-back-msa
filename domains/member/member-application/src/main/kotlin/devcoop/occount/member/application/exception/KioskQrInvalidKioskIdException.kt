package devcoop.occount.member.application.exception

import devcoop.occount.core.common.error.ErrorMessage
import devcoop.occount.core.common.exception.BusinessBaseException

class KioskQrInvalidKioskIdException : BusinessBaseException(ErrorMessage.KIOSK_QR_INVALID_KIOSK_ID)
