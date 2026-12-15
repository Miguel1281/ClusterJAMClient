package com.clusterjam.mobile.core.network

import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

private val UUID_SEGMENT =
    Regex("^[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}$")

private val PUBLIC_AUTH_PATHS =
    setOf(
        "sessions",
        "session-renewals",
        "registrations",
        "registrations/email-confirmations",
        "registrations/email-confirmation-requests",
        "password-recovery-requests",
        "password-recoveries",
    )

private val FORBIDDEN_PREFIXES = setOf("admin", "internal")

internal fun isProtectedAuthRequest(request: Request, baseUrl: String): Boolean {
    val suffix = apiV1Suffix(request, baseUrl) ?: return false
    return suffix == listOf("sessions", "current") && request.method in setOf("GET", "DELETE")
}

internal fun isProtectedApiRequest(request: Request, baseUrl: String): Boolean {
    val suffix = apiV1Suffix(request, baseUrl) ?: return false
    if (suffix.isEmpty()) return false
    val lowered = suffix.map { it.lowercase(Locale.ROOT) }
    if (lowered.first() in FORBIDDEN_PREFIXES) return false
    val path = lowered.joinToString("/")
    return path !in PUBLIC_AUTH_PATHS
}

internal fun isProtectedProfileRequest(request: Request, baseUrl: String): Boolean {
    val suffix = apiV1Suffix(request, baseUrl) ?: return false
    if (suffix.size == 3 && suffix.take(2) == listOf("profiles", "postal-codes"))
        return request.method == "GET" && Regex("^[0-9]{5}$").matches(suffix[2])
    if (suffix.take(2) != listOf("profiles", "me")) return false
    val tail = suffix.drop(2)
    return when {
        tail.isEmpty() -> request.method in setOf("GET", "PATCH")
        tail == listOf("addresses") -> request.method in setOf("GET", "POST")
        tail.size == 2 && tail[0] == "addresses" && UUID_SEGMENT.matches(tail[1]) ->
            request.method in setOf("GET", "PATCH", "DELETE")
        else -> false
    }
}

internal fun isProtectedCatalogRequest(request: Request, baseUrl: String): Boolean {
    if (request.method !in setOf("GET", "HEAD")) return false
    val suffix = apiV1Suffix(request, baseUrl) ?: return false
    return when {
        suffix == listOf("catalog", "references") -> true
        suffix == listOf("products") -> true
        suffix.size == 2 && suffix[0] == "products" && UUID_SEGMENT.matches(suffix[1]) -> true
        suffix.size == 7 &&
            suffix[0] == "products" &&
            UUID_SEGMENT.matches(suffix[1]) &&
            suffix[2] == "colors" &&
            isValidSmallPositiveId(suffix[3]) &&
            suffix[4] == "photos" &&
            suffix[5] in setOf("FRONT", "BACK") &&
            suffix[6] == "links" -> true
        else -> false
    }
}

private fun apiV1Suffix(request: Request, baseUrl: String): List<String>? {
    val base = baseUrl.toHttpUrl()
    val url = request.url
    if (url.scheme != base.scheme || url.host != base.host || url.port != base.port) return null
    val prefix = base.pathSegments.filter(String::isNotEmpty) + listOf("api", "v1")
    val segments = url.pathSegments
    if (segments.take(prefix.size) != prefix) return null
    val rawSuffix = segments.drop(prefix.size)
    return if (rawSuffix.lastOrNull() == "") rawSuffix.dropLast(1) else rawSuffix
}

private fun isValidSmallPositiveId(value: String): Boolean {
    val parsed = value.toIntOrNull() ?: return false
    return parsed in 1..32767 && parsed.toString() == value
}

internal fun isProtectedPaymentsRequest(request: Request, baseUrl: String): Boolean {
    if (request.method != "GET") return false
    val suffix = apiV1Suffix(request, baseUrl) ?: return false
    return suffix.size in 2..3 &&
        suffix[0] == "payments" &&
        UUID_SEGMENT.matches(suffix[1]) &&
        (suffix.size == 2 || suffix[2] == "client-secret")
}

internal fun isProtectedPersonalizationRequest(request: Request, baseUrl: String): Boolean {
    val path = apiV1Suffix(request, baseUrl) ?: return false
    val method = request.method
    val resource = path.firstOrNull() ?: return false
    if (path.size == 1)
        return when (resource) {
            "template-options",
            "template-versions",
            "prints" -> method == "GET"
            "designs" -> method in setOf("GET", "POST")
            "files" -> method == "POST"
            else -> false
        }
    if (path == listOf("designs", "source-geometry")) return method == "POST"
    if (path == listOf("designs", "purchase-drafts")) return method == "POST"
    if (!UUID_SEGMENT.matches(path[1])) return false
    return when (resource) {
        "template-versions" -> path.size == 2 && method == "GET"
        "prints" ->
            (path.size == 2 && method == "GET") ||
                (path.size == 6 &&
                    path[2] == "versions" &&
                    UUID_SEGMENT.matches(path[3]) &&
                    path.takeLast(2) == listOf("thumbnail", "download-urls") &&
                    method == "POST")
        "files" ->
            (path.size == 2 && method == "GET") ||
                (path.size == 3 && path[2] == "download-urls" && method == "POST")
        "designs" ->
            when {
                path.size == 2 -> method in setOf("GET", "PUT")
                path.size == 3 && path[2] in setOf("copies", "analyses") -> method == "POST"
                path.size == 3 && path[2] == "previews" -> method == "GET"
                path.size == 5 &&
                    path[2] == "previews" &&
                    path[3] in setOf("FRONT", "BACK") &&
                    path[4] == "download-urls" -> method == "POST"
                else -> false
            }
        else -> false
    }
}

internal fun isProtectedOrdersRequest(request: Request, baseUrl: String): Boolean {
    val path = apiV1Suffix(request, baseUrl) ?: return false
    val method = request.method
    val resource = path.firstOrNull() ?: return false
    return when (resource) {
        "carts" ->
            when {
                path.size == 1 -> method == "POST"
                !UUID_SEGMENT.matches(path[1]) -> false
                path.size == 2 -> method == "GET"
                path.size == 3 && path[2] == "items" -> method == "POST"
                path.size == 3 && path[2] == "quotes" -> method == "POST"
                path.size == 4 && path[2] == "items" && UUID_SEGMENT.matches(path[3]) ->
                    method in setOf("GET", "PUT", "DELETE")
                else -> false
            }
        "quotes" -> path.size == 2 && UUID_SEGMENT.matches(path[1]) && method == "GET"
        "checkouts" -> path.size == 1 && method == "POST"
        "orders" ->
            when {
                path.size == 1 -> method == "GET"
                !UUID_SEGMENT.matches(path[1]) -> false
                path.size == 2 -> method == "GET"
                path.size == 3 && path[2] == "cancellation" -> method == "POST"
                path.size == 3 && path[2] == "updates" -> method == "GET"
                path.size == 5 &&
                    path[2] == "lines" &&
                    UUID_SEGMENT.matches(path[3]) &&
                    path[4] == "previews" -> method == "GET"
                path.size == 7 &&
                    path[2] == "lines" &&
                    UUID_SEGMENT.matches(path[3]) &&
                    path[4] == "artifacts" &&
                    UUID_SEGMENT.matches(path[5]) &&
                    path[6] == "download" -> method == "GET"
                else -> false
            }
        else -> false
    }
}
