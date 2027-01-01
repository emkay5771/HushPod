package app.hushpod.billing

import app.hushpod.automute.desktop.CloudApiException
import app.hushpod.automute.desktop.CloudEntitlementRepository
import app.hushpod.automute.desktop.CloudEntitlementState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Asks the server to bring back a plan that was paid with this email address. */
internal class PlanFinder(private val repository: CloudEntitlementRepository) {

    enum class Problem { WRONG_ADDRESS, WRONG_CODE, NO_PLAN, HAS_PLAN, TOO_MANY, NOT_DONE }

    sealed interface Answer {
        data class Found(val entitlement: CloudEntitlementState) : Answer
        data class NotFound(val problem: Problem) : Answer
    }

    @Serializable
    private data class Request(val email: String, val code: String? = null)

    /** Null when it worked. That doesn't say there is a plan: the server never tells. */
    suspend fun sendCode(email: String): Problem? =
        repository.billingCall(FIND_PATH, json.encodeToString(Request(email.trim())))
            .exceptionOrNull()
            ?.toProblem(badRequest = Problem.WRONG_ADDRESS)

    suspend fun find(email: String, code: String): Answer =
        repository.billingCall(CONFIRM_PATH, json.encodeToString(Request(email.trim(), code))).fold(
            onSuccess = { Answer.Found(repository.entitlementState.value) },
            onFailure = { Answer.NotFound(it.toProblem(badRequest = Problem.WRONG_CODE)) }
        )

    private fun Throwable.toProblem(badRequest: Problem): Problem = when ((this as? CloudApiException)?.statusCode) {
        400 -> badRequest
        404 -> Problem.NO_PLAN
        409 -> Problem.HAS_PLAN
        429 -> Problem.TOO_MANY
        else -> Problem.NOT_DONE
    }

    companion object {
        const val CODE_LENGTH = 6
        private const val FIND_PATH = "/v1/billing/stripe/find"
        private const val CONFIRM_PATH = "/v1/billing/stripe/find/confirm"
        private val json = Json { explicitNulls = false }
    }
}
