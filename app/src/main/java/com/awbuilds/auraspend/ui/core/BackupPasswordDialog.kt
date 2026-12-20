package com.awbuilds.auraspend.ui.core

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.awbuilds.auraspend.R
import com.awbuilds.auraspend.data.local.BackupCrypto
import com.awbuilds.auraspend.ui.designsystem.AuraSpacing

/** Which password flow the dialog is collecting for. */
enum class BackupPasswordMode {
    /** New backup: password twice, validated locally before anything runs. */
    CREATE,

    /** Existing encrypted payload: password once, verified by decryption. */
    UNLOCK,
}

/**
 * Password prompt for the encrypted Drive backup.
 *
 * [BackupPasswordMode.CREATE] collects a password with a confirmation field and
 * validates it here — length against [BackupCrypto.isAcceptablePassword] so the
 * UI and the crypto agree on the rule in one place, and a match, because a typo
 * at backup time is only discovered at restore time, when it is too late.
 *
 * [BackupPasswordMode.UNLOCK] collects it once against a payload the caller has
 * already downloaded; a wrong password is reported back through [error] and the
 * dialog stays open, because the only recovery is retyping. Decryption itself
 * runs in the caller's coroutine — PBKDF2 at production iterations is about a
 * second of CPU and must not happen on the main thread — so [busy] disables the
 * buttons while it does.
 *
 * The password is passed out through [onConfirm] and never stored here beyond
 * the text fields' own state, which dies with the dialog.
 */
@Composable
fun BackupPasswordDialog(
    mode: BackupPasswordMode,
    confirmLabel: String,
    busy: Boolean,
    error: String? = null,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    // Re-keyed on every change of the caller's error so a second wrong password
    // (the same string as the first) still reaches the field after the user has
    // cleared it by typing.
    var shownError by remember(error) { mutableStateOf(error) }

    val titleRes = when (mode) {
        BackupPasswordMode.CREATE -> R.string.backup_password_title
        BackupPasswordMode.UNLOCK -> R.string.restore_password_title
    }
    val messageRes = when (mode) {
        BackupPasswordMode.CREATE -> R.string.backup_password_message
        BackupPasswordMode.UNLOCK -> R.string.restore_password_message
    }
    val tooShortMessage = stringResource(R.string.backup_password_too_short)
    val mismatchMessage = stringResource(R.string.backup_password_mismatch)
    val displayError = localError ?: shownError

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Text(
                stringResource(titleRes),
                modifier = Modifier.semantics { heading() }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AuraSpacing.md)) {
                Text(
                    stringResource(messageRes),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        localError = null
                        shownError = null
                    },
                    label = { Text(stringResource(R.string.backup_password_label)) },
                    singleLine = true,
                    isError = displayError != null,
                    supportingText = if (displayError != null) {
                        { Text(displayError) }
                    } else null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                if (mode == BackupPasswordMode.CREATE) {
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = {
                            confirmation = it
                            localError = null
                        },
                        label = { Text(stringResource(R.string.backup_password_confirm_label)) },
                        singleLine = true,
                        isError = localError != null,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            if (busy) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                TextButton(
                    onClick = {
                        val validationError = when {
                            !BackupCrypto.isAcceptablePassword(password) -> tooShortMessage
                            mode == BackupPasswordMode.CREATE && password != confirmation ->
                                mismatchMessage
                            else -> null
                        }
                        if (validationError != null) {
                            localError = validationError
                        } else {
                            onConfirm(password)
                        }
                    }
                ) { Text(confirmLabel) }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { if (!busy) onDismiss() },
                enabled = !busy
            ) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
