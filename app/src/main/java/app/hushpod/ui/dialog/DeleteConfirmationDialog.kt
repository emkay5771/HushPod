package app.hushpod.ui.dialog

import app.hushpod.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * D5: an action-specific confirmation ("Delete download?" with Delete / Cancel), never
 * "Are you sure? / Yes / Abort".  Callers name the action in [title] and, when it isn't a plain
 * delete, in [confirmLabel].
 */
@Composable
fun DeleteConfirmationDialog(
    onDismiss: () -> Unit,
    itemName: String,
    additionalText: String = "",
    title: String = stringResource(R.string.player_text_dialog_delete_title),
    confirmLabel: String = stringResource(R.string.common_action_delete),
    dismissLabel: String = stringResource(R.string.common_action_cancel),
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = {
            onDismiss()
        },
        icon = {
            Icon(
                Icons.Rounded.Warning,
                contentDescription = null
            )
        },
        title = {
            Text(title)
        },
        text = {
            Text(text = deleteConfirmationBody(itemName, additionalText, stringResource(R.string.player_text_dialog_will_be_deleted, itemName.trim())))
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Text(dismissLabel)
            }
        },
        containerColor = MaterialTheme.colorScheme.errorContainer,
        iconContentColor = MaterialTheme.colorScheme.error,
        titleContentColor = MaterialTheme.colorScheme.onErrorContainer,
        textContentColor = MaterialTheme.colorScheme.onErrorContainer,
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(confirmLabel)
            }
        }
    )
}

/**
 * "“Name” will be deleted. <extra>", or just the extra text when there's no name.  The dialog
 * passes the translated first sentence as [namedLead].
 */
fun deleteConfirmationBody(
    itemName: String,
    additionalText: String,
    namedLead: String = "“${itemName.trim()}” will be deleted."
): String {
    val name = itemName.trim()
    val extra = additionalText.trim()
    val lead = if (name.isNotEmpty()) namedLead else ""
    return listOf(lead, extra).filter { it.isNotEmpty() }.joinToString(" ")
}
