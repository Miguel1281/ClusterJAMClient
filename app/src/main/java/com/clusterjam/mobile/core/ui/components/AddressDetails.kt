package com.clusterjam.mobile.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.clusterjam.mobile.R
import com.clusterjam.mobile.core.ui.theme.JamSpacing

@Composable
fun LabeledDetail(label: String, value: String) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("$label: ") }
            append(value)
        },
        style = MaterialTheme.typography.bodySmall,
    )
}

/** The country remains part of the API contract, without a country field in the UI. */
@Composable
fun AddressDetails(
    recipient: String,
    street: String,
    exteriorNumber: String,
    interiorNumber: String?,
    neighborhood: String,
    municipality: String,
    state: String,
    postalCode: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(JamSpacing.ExtraSmall)) {
        LabeledDetail(stringResource(R.string.address_recipient), recipient)
        LabeledDetail(stringResource(R.string.address_street), street)
        LabeledDetail(stringResource(R.string.address_exterior), exteriorNumber)
        interiorNumber?.takeIf(String::isNotBlank)?.let {
            LabeledDetail(stringResource(R.string.address_interior_label), it)
        }
        LabeledDetail(stringResource(R.string.address_neighborhood), neighborhood)
        LabeledDetail(stringResource(R.string.address_municipality), municipality)
        LabeledDetail(stringResource(R.string.address_state), state)
        LabeledDetail(stringResource(R.string.address_postal), postalCode)
    }
}
