package com.clusterjam.mobile.features.auth.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.*
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.core.validation.TextInputRules
import com.clusterjam.mobile.features.auth.domain.validation.AuthValidator
import com.clusterjam.mobile.features.auth.presentation.AuthMessage
import kotlinx.coroutines.delay

/** The app root owns safe system insets. This is the only IME-inset owner for forms. */
@Composable
fun AuthForm(
    title: String,
    subtitle: String,
    action: @Composable () -> Unit,
    feedback: @Composable ColumnScope.() -> Unit = {},
    feedbackKey: Any? = null,
    accountLink: (@Composable () -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    backEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(
            Modifier.fillMaxSize().imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            val feedbackHeight = maxHeight * 0.32f
            val feedbackScroll = rememberScrollState()
            // On short viewports the account link scrolls with the fields to leave room for the
            // IME.
            val linkBelowAction = accountLink != null && maxHeight >= 500.dp
            LaunchedEffect(feedbackKey) { feedbackScroll.scrollTo(0) }
            Column(Modifier.widthIn(max = JamSpacing.FormWidth).fillMaxWidth()) {
                if (onBack != null) {
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = JamSpacing.Small),
                        contentAlignment = Alignment.Center,
                    ) {
                        BrandHeader()
                        BackNavigationButton(
                            onBack,
                            modifier = Modifier.align(Alignment.CenterStart),
                            enabled = backEnabled,
                        )
                    }
                }
                Column(
                    Modifier.weight(1f, fill = accountLink == null)
                        .verticalScroll(rememberScrollState())
                        .fillMaxWidth()
                        .padding(horizontal = JamSpacing.Page)
                        .padding(top = JamSpacing.Page, bottom = JamSpacing.Small),
                    verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(bottom = JamSpacing.Small),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(JamSpacing.Page),
                    ) {
                        if (onBack == null) BrandHeader()
                        ScreenHeading(title, subtitle, centered = true)
                    }
                    content()
                    if (!linkBelowAction && accountLink != null) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            accountLink()
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = JamSpacing.Page)
                        .padding(top = JamSpacing.ExtraSmall, bottom = JamSpacing.Large),
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .heightIn(max = feedbackHeight)
                            .verticalScroll(feedbackScroll),
                        verticalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                        content = feedback,
                    )
                    Column(
                        Modifier.fillMaxWidth().padding(top = JamSpacing.Small),
                        verticalArrangement = Arrangement.spacedBy(JamSpacing.Medium),
                    ) {
                        action()
                    }
                    if (linkBelowAction) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            accountLink()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AuthField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean = true,
    error: String? = null,
    hint: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    onDone: (() -> Unit)? = null,
    maxLength: Int? = null,
    digitsOnly: Boolean = false,
    acceptsInput: (String) -> Boolean = { true },
) {
    var visible by remember { mutableStateOf(false) }
    var limitReached by remember(value) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val bringIntoView = remember { BringIntoViewRequester() }
    val fieldIcon =
        when {
            password -> R.drawable.ic_lock
            keyboardType == KeyboardType.Email -> R.drawable.ic_mail
            else -> null
        }
    LaunchedEffect(error) { if (error != null) bringIntoView.bringIntoView() }
    OutlinedTextField(
        value = value,
        onValueChange = { incoming ->
            val candidate = if (digitsOnly) TextInputRules.digits(incoming) else incoming
            limitReached =
                maxLength != null && !TextInputRules.withinLimit(value, candidate, maxLength)
            if (!limitReached && acceptsInput(candidate)) onValueChange(candidate)
        },
        label = { Text(label) },
        leadingIcon =
            fieldIcon?.let { icon ->
                {
                    Icon(
                        painterResource(icon),
                        contentDescription = null,
                        modifier = Modifier.size(JamSpacing.Icon),
                    )
                }
            },
        placeholder =
            if (keyboardType == KeyboardType.Email) {
                { Text(stringResource(R.string.auth_email_example)) }
            } else null,
        enabled = enabled,
        singleLine = true,
        isError = error != null || limitReached,
        supportingText =
            if (error != null || hint != null || maxLength != null) {
                {
                    Column {
                        when {
                            limitReached ->
                                Text(stringResource(R.string.input_max_length, maxLength ?: 0))
                            error != null -> Text(error)
                            hint != null -> Text(hint)
                        }
                        maxLength?.let {
                            Text(
                                stringResource(
                                    R.string.input_character_count,
                                    TextInputRules.length(value),
                                    it,
                                ),
                            )
                        }
                    }
                }
            } else null,
        visualTransformation =
            if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon =
            if (password) {
                {
                    IconButton(onClick = { visible = !visible }, enabled = enabled) {
                        Icon(
                            painterResource(
                                if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye,
                            ),
                            contentDescription =
                                stringResource(
                                    if (visible) R.string.auth_hide_password
                                    else R.string.auth_show_password,
                                ),
                            modifier = Modifier.size(JamSpacing.Icon),
                        )
                    }
                }
            } else null,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = if (password) KeyboardType.Password else keyboardType,
                imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next,
            ),
        keyboardActions =
            KeyboardActions(
                onNext = { focus.moveFocus(FocusDirection.Next) },
                onDone = {
                    if (enabled) {
                        keyboard?.hide()
                        focus.clearFocus()
                        onDone?.invoke()
                    }
                },
            ),
        shape = MaterialTheme.shapes.medium,
        colors = jamFieldColors(),
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView),
    )
}

@Composable
fun PasswordRequirements(password: String) {
    Column(verticalArrangement = Arrangement.spacedBy(JamSpacing.ExtraSmall)) {
        val requirements =
            listOf(
                R.string.auth_password_length_rule to
                    (TextInputRules.length(password) in
                        AuthValidator.MIN_PASSWORD_LENGTH..AuthValidator.MAX_PASSWORD_LENGTH),
                R.string.auth_password_uppercase_rule to password.any(Char::isUpperCase),
                R.string.auth_password_lowercase_rule to password.any(Char::isLowerCase),
                R.string.auth_password_digit_rule to AuthValidator.hasDigit(password),
                R.string.auth_password_special_rule to AuthValidator.hasSpecialCharacter(password),
            )
        for ((label, met) in requirements) {
            Text(
                stringResource(
                    if (met) R.string.input_requirement_met else R.string.input_requirement_pending,
                    stringResource(label),
                ),
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (met) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

enum class AuthFieldKind {
    Email,
    Password,
    Code,
}

/** Classify existing mapped messages only; business error codes stay in AuthMessageMapper. */
fun AuthMessage.fieldKind(): AuthFieldKind? =
    when (resourceId) {
        R.string.auth_error_invalid_email,
        R.string.auth_error_email_registered,
        R.string.auth_validation_email -> AuthFieldKind.Email
        R.string.auth_error_weak_password,
        R.string.auth_validation_password_required,
        R.string.auth_validation_password_short,
        R.string.auth_validation_password_long,
        R.string.auth_validation_password_case,
        R.string.auth_validation_password_digit,
        R.string.auth_validation_password_special -> AuthFieldKind.Password
        R.string.auth_error_confirmation_code,
        R.string.auth_error_recovery_code,
        R.string.auth_validation_code -> AuthFieldKind.Code
        else -> null
    }

fun AuthMessage.isCodeRejection(): Boolean =
    resourceId == R.string.auth_error_confirmation_code ||
        resourceId == R.string.auth_error_recovery_code

@Composable
fun fieldMessage(message: AuthMessage?, kind: AuthFieldKind): String? =
    message?.takeIf { it.fieldKind() == kind }?.resolve(LocalContext.current)

@Composable
fun AuthFeedback(
    error: AuthMessage? = null,
    notice: AuthMessage? = null,
    remainingSeconds: Long = 0,
    noticeTone: FeedbackTone = FeedbackTone.Info,
) {
    val context = LocalContext.current
    val message = listOfNotNull(error, notice).distinct().joinToString("\n") { it.resolve(context) }
    val tone =
        when {
            error == null -> noticeTone
            error.isCodeRejection() ||
                error.resourceId == R.string.auth_password_mismatch ||
                error.resourceId == R.string.auth_error_validation -> FeedbackTone.Info
            else -> FeedbackTone.Error
        }
    TransientFeedback(message.ifEmpty { null }, tone = tone)
    RetryCountdown(remainingSeconds)
}

@Composable
fun RetryCountdown(remainingSeconds: Long) {
    if (remainingSeconds > 0) {
        Text(
            pluralStringResource(
                R.plurals.auth_retry_after,
                remainingSeconds.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                remainingSeconds,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Display clock only. Never requests, resends or validates a server code. */
@Composable
fun rememberRetrySeconds(retryAtMillis: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(retryAtMillis) {
        now = System.currentTimeMillis()
        while (now < retryAtMillis) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val millis = (retryAtMillis - now).coerceAtLeast(0)
    return millis / 1000 + if (millis % 1000 > 0) 1 else 0
}
