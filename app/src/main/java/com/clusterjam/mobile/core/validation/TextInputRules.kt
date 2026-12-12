package com.clusterjam.mobile.core.validation

/** Input restrictions shared by typing, paste and form validation. */
object TextInputRules {
    private val personName = Regex("^[\\p{L}\\p{M} '\u2019-]*$")
    private val addressText = Regex("^[\\p{L}\\p{M}\\p{N} .,'\u2019/#()\u00b0\u00ba&-]*$")
    private val addressNumber = Regex("^[A-Za-z0-9 /-]*$")

    fun length(value: String): Int = value.codePointCount(0, value.length)

    fun withinLimit(previous: String, candidate: String, maximum: Int): Boolean =
        length(candidate) <= maximum || length(candidate) < length(previous)

    fun normalizeText(value: String): String = value.trim().replace(Regex(" +"), " ")

    fun allowsName(value: String): Boolean = personName.matches(value)

    fun isName(value: String): Boolean = allowsName(value) && value.any(Char::isLetter)

    fun allowsAddressText(value: String): Boolean = addressText.matches(value)

    fun isAddressText(value: String): Boolean =
        allowsAddressText(value) && value.any(Char::isLetterOrDigit)

    fun allowsAddressNumber(value: String): Boolean = addressNumber.matches(value)

    fun isAddressNumber(value: String): Boolean =
        allowsAddressNumber(value) && value.any(Char::isLetterOrDigit)

    fun digits(value: String): String = value.filter { it in '0'..'9' }
}
