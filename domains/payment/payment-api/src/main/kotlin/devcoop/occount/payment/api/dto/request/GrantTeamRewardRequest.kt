package devcoop.occount.payment.api.dto.request

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size
import tools.jackson.core.JsonParser
import tools.jackson.core.JsonToken
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.ValueDeserializer
import tools.jackson.databind.annotation.JsonDeserialize

data class GrantTeamRewardRequest(
    @field:JsonDeserialize(using = RewardAmountDeserializer::class)
    @field:Positive val amount: Long,
    @field:JsonDeserialize(using = RewardStringDeserializer::class)
    @field:NotBlank
    @field:Size(max = 128)
    @field:Pattern(regexp = "[\\p{ASCII}]+")
    val operationKey: String,
    @field:JsonDeserialize(using = RewardStringDeserializer::class)
    @field:Pattern(regexp = "(?s).{0,500}") val reason: String? = null,
)

// Jackson otherwise truncates fractional amounts when binding them to Long.
class RewardAmountDeserializer : ValueDeserializer<Long>() {
    override fun deserialize(parser: JsonParser, context: DeserializationContext): Long =
        if (parser.hasToken(JsonToken.VALUE_NUMBER_INT)) parser.longValue
        else context.reportInputMismatch(Long::class.java, "amount must be a JSON integer")
}

class RewardStringDeserializer : ValueDeserializer<String>() {
    override fun deserialize(parser: JsonParser, context: DeserializationContext): String =
        if (parser.hasToken(JsonToken.VALUE_STRING)) parser.string
        else context.reportInputMismatch(String::class.java, "expected a JSON string")
}
