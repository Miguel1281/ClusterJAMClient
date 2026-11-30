package com.clusterjam.mobile.features.catalog.domain.formatting

object MxnPriceFormatter {
    fun format(cents: Long, currency: String = "MXN"): String {
        val negative = cents < 0L
        val pesos = kotlin.math.abs(cents / 100L)
        val remainder = kotlin.math.abs(cents % 100L)
        val pesosText = formatThousands(pesos)
        val remainderText = remainder.toString().padStart(2, '0')
        val sign = if (negative) "-" else ""
        val unit = currency.ifBlank { "MXN" }
        return "$sign$$pesosText.$remainderText $unit"
    }

    private fun formatThousands(value: Long): String {
        val raw = value.toString()
        if (raw.length <= 3) return raw
        val builder = StringBuilder(raw.length + raw.length / 3)
        val firstGroup = raw.length % 3
        if (firstGroup > 0) {
            builder.append(raw, 0, firstGroup)
        }
        var index = firstGroup
        while (index < raw.length) {
            if (builder.isNotEmpty()) builder.append(',')
            builder.append(raw, index, index + 3)
            index += 3
        }
        return builder.toString()
    }
}
