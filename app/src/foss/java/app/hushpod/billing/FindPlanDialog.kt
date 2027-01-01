package app.hushpod.billing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import kotlinx.coroutines.launch

/**
 * Brings a plan back after a reinstall or on a new phone. Stripe only knows the email address it was paid
 * with, so a code goes there first.
 */
@Composable
internal fun FindPlanDialog(
    onFound: (CloudEntitlementState) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val finder = remember(context) { PlanFinder(HushCastBillingGraph.entitlementRepository(context)) }
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<PlanFinder.Problem?>(null) }

    val canContinue = !busy && if (sent) code.length == PlanFinder.CODE_LENGTH else email.isNotBlank()
    fun next() {
        if (!canContinue) return
        busy = true
        problem = null
        scope.launch {
            if (!sent) {
                problem = finder.sendCode(email)
                if (problem == null) sent = true
            } else {
                when (val answer = finder.find(email, code)) {
                    is PlanFinder.Answer.Found -> onFound(answer.entitlement)
                    is PlanFinder.Answer.NotFound -> problem = answer.problem
                }
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.find_plan_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!sent) {
                    Text(stringResource(R.string.find_plan_message))
                } else {
                    Text(stringResource(R.string.find_plan_sent, email.trim()))
                    Text(stringResource(R.string.find_plan_moves))
                }
                OutlinedTextField(
                    value = if (sent) code else email,
                    onValueChange = {
                        problem = null
                        if (sent) code = it.filter(Char::isDigit).take(PlanFinder.CODE_LENGTH) else email = it
                    },
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(stringResource(if (sent) R.string.find_plan_code else R.string.find_plan_email)) },
                    isError = problem != null,
                    supportingText = problem?.let { { Text(stringResource(it.message)) } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (sent) KeyboardType.Number else KeyboardType.Email,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { next() }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(enabled = canContinue, onClick = { next() }) {
                Text(stringResource(if (sent) R.string.find_plan_use else R.string.find_plan_send))
            }
        },
        dismissButton = {
            if (sent) {
                TextButton(enabled = !busy, onClick = {
                    sent = false
                    code = ""
                    problem = null
                }) { Text(stringResource(R.string.find_plan_other_address)) }
            } else {
                TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.web_sync_cancel)) }
            }
        }
    )
}

private val PlanFinder.Problem.message: Int
    get() = when (this) {
        PlanFinder.Problem.WRONG_ADDRESS -> R.string.find_plan_wrong_address
        PlanFinder.Problem.WRONG_CODE -> R.string.find_plan_wrong_code
        PlanFinder.Problem.NO_PLAN -> R.string.find_plan_none
        PlanFinder.Problem.HAS_PLAN -> R.string.find_plan_has_plan
        PlanFinder.Problem.TOO_MANY -> R.string.find_plan_too_many
        PlanFinder.Problem.NOT_DONE -> R.string.find_plan_failed
    }
