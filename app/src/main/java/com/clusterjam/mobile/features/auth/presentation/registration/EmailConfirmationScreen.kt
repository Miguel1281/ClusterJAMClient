package com.clusterjam.mobile.features.auth.presentation.registration

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.JamPanel
import com.clusterjam.mobile.core.ui.components.PrimaryButton
import com.clusterjam.mobile.core.ui.theme.ClusterJAMClientTheme
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.features.auth.domain.validation.AuthValidator
import com.clusterjam.mobile.features.auth.presentation.AuthMessageMapper
import com.clusterjam.mobile.features.auth.presentation.components.*

@Composable
fun EmailConfirmationScreen(
    state: RegistrationUiState,
    onCodeChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onResend: () -> Unit,
    onBackToLogin: () -> Unit,
    nowMillis: () -> Long = { System.currentTimeMillis() },
) {
    val remaining = rememberRetrySeconds(state.retryAtMillis, nowMillis)
    val resendRemaining =
        rememberRetrySeconds(maxOf(state.retryAtMillis, state.resendAtMillis), nowMillis)
    val canSubmit =
        !state.isBusy && remaining == 0L && AuthValidator.emailError(state.email.trim()) == null
    val canSend = canSubmit && resendRemaining == 0L
    val canConfirm = canSubmit && AuthValidator.codeError(state.code) == null
    val codeError = if (state.code.isEmpty()) null else AuthValidator.codeError(state.code)
    val codeRejection = state.error?.takeIf { it.isCodeRejection() }
    AuthForm(
        title = stringResource(R.string.auth_confirmation_title),
        subtitle = stringResource(R.string.auth_confirmation_instructions),
        feedbackKey = state.error ?: state.notice,
        onBack = onBackToLogin,
        backEnabled = !state.isBusy,
        action = {
            PrimaryButton(
                stringResource(
                    if (state.operation == RegistrationOperation.CONFIRMING)
                        R.string.auth_confirmation_confirming
                    else R.string.auth_confirmation_submit,
                ),
                onClick = onConfirm,
                enabled = canConfirm,
                loading = state.operation == RegistrationOperation.CONFIRMING,
            )
        },
        feedback = {
            AuthFeedback(
                error =
                    codeRejection ?: state.error?.takeIf { it.fieldKind() != AuthFieldKind.Code },
                notice = state.notice,
                remainingSeconds = remaining,
            )
        },
    ) {
        JamPanel {
            Row(
                modifier = Modifier.fillMaxWidth().padding(JamSpacing.Medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(JamSpacing.Small),
            ) {
                Icon(
                    painterResource(R.drawable.ic_mail),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(JamSpacing.Icon),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.auth_confirmation_email),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        state.email,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        AuthField(
            state.code,
            onCodeChange,
            stringResource(R.string.auth_confirmation_code),
            enabled = !state.isBusy,
            keyboardType = KeyboardType.Number,
            maxLength = 6,
            digitsOnly = true,
            error =
                fieldMessage(state.error.takeUnless { codeRejection != null }, AuthFieldKind.Code)
                    ?: codeError?.let { stringResource(AuthMessageMapper.validation(it)) },
            onDone = { if (canConfirm) onConfirm() },
        )
        TextButton(onClick = onResend, enabled = canSend) {
            if (state.operation == RegistrationOperation.RESENDING) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            }
            Text(
                if (resendRemaining > 0)
                    stringResource(R.string.auth_confirmation_resend_countdown, resendRemaining)
                else stringResource(R.string.auth_confirmation_resend),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 844)
@Preview(
    name = "Texto grande",
    showBackground = true,
    widthDp = 320,
    heightDp = 568,
    fontScale = 1.6f,
)
@Composable
private fun ConfirmationPreview() {
    ClusterJAMClientTheme {
        EmailConfirmationScreen(
            RegistrationUiState(
                email = "cliente@ejemplo.com",
                step = RegistrationStep.WAITING_CODE,
            ),
            {},
            {},
            {},
            {},
        )
    }
}
