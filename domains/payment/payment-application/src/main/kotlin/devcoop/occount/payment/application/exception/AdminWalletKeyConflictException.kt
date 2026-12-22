package devcoop.occount.payment.application.exception

import devcoop.occount.core.common.error.ErrorMessage
import devcoop.occount.core.common.exception.BusinessBaseException

class AdminWalletKeyConflictException : BusinessBaseException(ErrorMessage.ADMIN_WALLET_KEY_CONFLICT)
