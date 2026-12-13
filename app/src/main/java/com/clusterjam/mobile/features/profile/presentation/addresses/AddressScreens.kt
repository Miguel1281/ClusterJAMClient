package com.clusterjam.mobile.features.profile.presentation.addresses

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.components.*
import com.clusterjam.mobile.core.ui.components.RefreshableContent
import com.clusterjam.mobile.core.ui.theme.JamSpacing
import com.clusterjam.mobile.features.auth.presentation.components.*
import com.clusterjam.mobile.features.profile.domain.model.CustomerAddress
import com.clusterjam.mobile.features.profile.domain.model.PostalSettlement
import com.clusterjam.mobile.features.profile.domain.model.PostalStatus
import com.clusterjam.mobile.features.profile.domain.validation.AddressField
import com.clusterjam.mobile.features.profile.domain.validation.AddressValidator

@Composable
fun AddressListScreen(
    state: AddressUiState,
    onCreate: () -> Unit,
    onEdit: (String) -> Unit,
    onDefault: (String) -> Unit,
    onPrepareDelete: (String) -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDelete: () -> Unit,
    onReload: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { if (!state.isWriting) onBack() }
    val remaining = rememberRetrySeconds(state.retryAtMillis)
    AuthFeedback(error = state.error, notice = state.notice, noticeTone = FeedbackTone.Success)
    RefreshableContent(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
        isRefreshing = state.isLoading,
        onRefresh = onReload,
        enabled = !state.isBusy && remaining == 0L,
    ) {
        Column(Modifier.widthIn(max = JamSpacing.ContentWidth).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = JamSpacing.Small, end = JamSpacing.Page),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackNavigationButton(onBack, enabled = !state.isWriting)
                ScreenHeading(stringResource(R.string.address_title))
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = JamSpacing.Page),
                verticalArrangement = Arrangement.spacedBy(JamSpacing.Large),
                contentPadding = PaddingValues(top = JamSpacing.Small, bottom = JamSpacing.Page),
            ) {
                item {
                    Text(
                        stringResource(R.string.address_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    RetryCountdown(remaining)
                    if (state.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    PrimaryButton(
                        stringResource(R.string.address_create),
                        onCreate,
                        enabled =
                            !state.isBusy &&
                                !state.needsRead &&
                                state.book != null &&
                                remaining == 0L,
                    )
                }
                if (state.book?.items?.isEmpty() == true && !state.needsRead)
                    item { Text(stringResource(R.string.address_empty)) }
                items(state.book?.items.orEmpty(), key = { it.id }) { address ->
                    AddressCard(
                        address,
                        enabled = !state.isBusy && !state.needsRead && remaining == 0L,
                        onEdit = { onEdit(address.id) },
                        onDefault = { onDefault(address.id) },
                        onDelete = { onPrepareDelete(address.id) },
                    )
                }
            }
        }
    }
    state.pendingDelete?.address?.let { address ->
        AlertDialog(
            onDismissRequest = { if (!state.isWriting) onCancelDelete() },
            title = { Text(stringResource(R.string.address_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.address_delete_body,
                        address.fields.label,
                        address.fields.street,
                        address.fields.exteriorNumber,
                    ),
                    modifier =
                        Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmDelete, enabled = !state.isBusy) {
                    Text(stringResource(R.string.address_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelDelete, enabled = !state.isWriting) {
                    Text(stringResource(R.string.address_cancel))
                }
            },
        )
    }
}

@Composable
private fun AddressCard(
    address: CustomerAddress,
    enabled: Boolean,
    onEdit: () -> Unit,
    onDefault: () -> Unit,
    onDelete: () -> Unit,
) {
    JamPanel {
        Column(
            Modifier.padding(JamSpacing.Large),
            verticalArrangement = Arrangement.spacedBy(JamSpacing.Small),
        ) {
            val fields = address.fields
            Text(fields.label, style = MaterialTheme.typography.titleMedium)
            if (fields.isDefault)
                Text(
                    stringResource(R.string.address_default),
                    color = MaterialTheme.colorScheme.primary,
                )
            AddressSummary(address)
            TextButton(onClick = onEdit, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.address_edit))
            }
            TextButton(
                onClick = onDefault,
                enabled = enabled && !fields.isDefault,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.address_make_default))
            }
            TextButton(
                onClick = onDelete,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                colors =
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.address_delete))
            }
        }
    }
}

@Composable
private fun AddressSummary(address: CustomerAddress) {
    val f = address.fields
    AddressDetails(
        recipient = f.recipient,
        street = f.street,
        exteriorNumber = f.exteriorNumber,
        interiorNumber = f.interiorNumber,
        neighborhood = f.neighborhood,
        municipality = f.municipality,
        state = f.state,
        postalCode = f.postalCode,
    )
}

@Composable
fun AddressFormScreen(
    state: AddressUiState,
    onChange: (AddressField, String) -> Unit,
    onDefaultChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    onReload: () -> Unit,
    onKeepDraft: () -> Unit,
    onUseServer: () -> Unit,
    onBack: () -> Unit,
    onSelectSettlement: (PostalSettlement) -> Unit = {},
    onNeighborhoodNotListed: (Boolean) -> Unit = {},
    onRetryPostal: () -> Unit = {},
) {
    var discard by remember { mutableStateOf(false) }
    fun leave() {
        if (!state.isWriting) {
            if (state.dirty) discard = true else onBack()
        }
    }
    BackHandler { leave() }
    val remaining = rememberRetrySeconds(state.retryAtMillis)
    RefreshableContent(
        isRefreshing = state.isLoading || state.postalStatus == PostalStatus.LOADING,
        onRefresh = {
            if (
                !state.needsRead &&
                    state.postalActive &&
                    state.postalStatus in setOf(PostalStatus.MANUAL, PostalStatus.NOT_FOUND)
            )
                onRetryPostal()
            else onReload()
        },
        enabled = !state.isBusy && remaining == 0L,
    ) {
        AuthForm(
            title =
                stringResource(
                    if (state.stage == AddressStage.EDIT) R.string.address_edit
                    else R.string.address_create,
                ),
            subtitle = stringResource(R.string.address_form_subtitle),
            feedbackKey = state.error ?: state.needsReview,
            onBack = ::leave,
            backEnabled = !state.isWriting,
            feedback = {
                AuthFeedback(error = state.error, remainingSeconds = remaining)

                if (state.needsReview) {
                    Text(
                        stringResource(
                            if (state.stage == AddressStage.CREATE) R.string.address_review_create
                            else R.string.profile_review_required,
                        ),
                    )
                    if (state.stage == AddressStage.EDIT)
                        state.item?.address?.let { AddressSummary(it) }
                    else
                        state.book?.items?.forEach {
                            Text(it.fields.label)
                            AddressSummary(it)
                        }
                    TextButton(onClick = onKeepDraft, enabled = !state.isBusy) {
                        Text(stringResource(R.string.profile_keep_draft))
                    }
                    if (state.stage == AddressStage.EDIT)
                        TextButton(onClick = onUseServer, enabled = !state.isBusy) {
                            Text(stringResource(R.string.profile_use_server))
                        }
                }
            },
            action = {
                PrimaryButton(
                    stringResource(
                        if (state.isWriting) R.string.profile_saving else R.string.address_save,
                    ),
                    onSave,
                    enabled = state.canSave && remaining == 0L,
                    loading = state.isWriting,
                )
            },
        ) {
            if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            val orderedFields =
                listOf(
                    AddressField.LABEL,
                    AddressField.RECIPIENT,
                    AddressField.STREET,
                    AddressField.EXTERIOR_NUMBER,
                    AddressField.INTERIOR_NUMBER,
                    AddressField.POSTAL_CODE,
                    AddressField.STATE,
                    AddressField.MUNICIPALITY,
                    AddressField.NEIGHBORHOOD,
                )
            for (field in orderedFields) {
                val catalogNeighborhood =
                    field == AddressField.NEIGHBORHOOD && state.postalStatus == PostalStatus.FOUND
                if (catalogNeighborhood && !state.neighborhoodNotListed) {
                    PostalNeighborhoodSelector(state, onSelectSettlement)
                } else {
                    val geographic =
                        field in
                            setOf(
                                AddressField.STATE,
                                AddressField.MUNICIPALITY,
                                AddressField.NEIGHBORHOOD,
                            )
                    AuthField(
                        state.values[field].orEmpty(),
                        { onChange(field, it) },
                        stringResource(field.labelResource()),
                        enabled =
                            !state.isBusy &&
                                (!geographic ||
                                    state.postalStatus == PostalStatus.MANUAL ||
                                    (field == AddressField.NEIGHBORHOOD &&
                                        state.neighborhoodNotListed)),
                        maxLength = field.limit,
                        digitsOnly = field == AddressField.POSTAL_CODE,
                        keyboardType =
                            if (field == AddressField.POSTAL_CODE) KeyboardType.Number
                            else KeyboardType.Text,
                        acceptsInput = { AddressValidator.allowsInput(field, it) },
                        error =
                            if (state.invalidField == field)
                                when (field) {
                                    AddressField.RECIPIENT ->
                                        stringResource(R.string.profile_validation_name)
                                    AddressField.STATE ->
                                        stringResource(R.string.input_letters_hint)
                                    AddressField.POSTAL_CODE ->
                                        stringResource(R.string.address_postal_hint)
                                    AddressField.EXTERIOR_NUMBER,
                                    AddressField.INTERIOR_NUMBER ->
                                        stringResource(R.string.address_number_hint)
                                    else ->
                                        pluralStringResource(
                                            R.plurals.address_field_invalid,
                                            field.limit,
                                            stringResource(field.labelResource()),
                                            field.limit,
                                        )
                                }
                            else null,
                        onDone =
                            if (field == AddressField.NEIGHBORHOOD)
                                ({ if (state.canSave && remaining == 0L) onSave() })
                            else null,
                    )
                }
                if (field == AddressField.POSTAL_CODE) PostalLookupFeedback(state)
                if (catalogNeighborhood) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier.fillMaxWidth()
                                .toggleable(
                                    value = state.neighborhoodNotListed,
                                    enabled = !state.isBusy,
                                    role = Role.Checkbox,
                                    onValueChange = onNeighborhoodNotListed,
                                ),
                    ) {
                        Checkbox(
                            checked = state.neighborhoodNotListed,
                            onCheckedChange = null,
                            enabled = !state.isBusy,
                        )
                        Text(
                            stringResource(R.string.address_postal_not_listed),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(JamSpacing.Small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.address_default), modifier = Modifier.weight(1f))
                Switch(
                    checked = state.isDefault,
                    onCheckedChange = onDefaultChange,
                    enabled = !state.isBusy,
                )
            }
        }
    }
    if (discard)
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text(stringResource(R.string.profile_discard_title)) },
            text = { Text(stringResource(R.string.address_discard_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        discard = false
                        onBack()
                    },
                ) {
                    Text(stringResource(R.string.profile_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { discard = false }) {
                    Text(stringResource(R.string.profile_keep_editing))
                }
            },
        )
}

@Composable
private fun PostalLookupFeedback(state: AddressUiState) {
    if (!state.postalActive) return
    when (state.postalStatus) {
        PostalStatus.LOADING -> {
            Text(
                stringResource(R.string.address_postal_loading),
                style = MaterialTheme.typography.bodySmall,
            )
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        PostalStatus.MANUAL,
        PostalStatus.NOT_FOUND -> {
            Text(
                stringResource(
                    if (state.postalStatus == PostalStatus.MANUAL) R.string.address_postal_manual
                    else R.string.address_postal_not_found,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        else -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostalNeighborhoodSelector(
    state: AddressUiState,
    onSelect: (PostalSettlement) -> Unit,
) {
    var expanded by remember(state.values[AddressField.POSTAL_CODE]) { mutableStateOf(false) }
    val enabled = !state.isBusy
    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = it },
    ) {
        OutlinedTextField(
            value = state.values[AddressField.NEIGHBORHOOD].orEmpty(),
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(stringResource(R.string.address_neighborhood)) },
            placeholder = { Text(stringResource(R.string.address_postal_choose)) },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled)
            },
            isError = state.invalidField == AddressField.NEIGHBORHOOD,
            singleLine = true,
            modifier =
                Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled)
                    .fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = jamFieldColors(),
        )
        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 320.dp),
        ) {
            for (settlement in state.postalSettlements) DropdownMenuItem(
                text = { Text("${settlement.neighborhood} · ${settlement.municipality}") },
                onClick = {
                    expanded = false
                    onSelect(settlement)
                },
            )
        }
    }
}

@StringRes
private fun AddressField.labelResource(): Int =
    when (this) {
        AddressField.LABEL -> R.string.address_label
        AddressField.RECIPIENT -> R.string.address_recipient
        AddressField.STREET -> R.string.address_street
        AddressField.EXTERIOR_NUMBER -> R.string.address_exterior
        AddressField.INTERIOR_NUMBER -> R.string.address_interior
        AddressField.NEIGHBORHOOD -> R.string.address_neighborhood
        AddressField.MUNICIPALITY -> R.string.address_municipality
        AddressField.STATE -> R.string.address_state
        AddressField.POSTAL_CODE -> R.string.address_postal
    }
