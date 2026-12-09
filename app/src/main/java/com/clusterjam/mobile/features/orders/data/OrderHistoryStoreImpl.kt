package com.clusterjam.mobile.features.orders.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.clusterjam.mobile.features.orders.domain.OrderHistoryStore
import com.clusterjam.mobile.features.orders.domain.TrackedOrderRef
import com.clusterjam.mobile.features.orders.domain.isValidOrderUuid
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Stores only lightweight per-user order identifiers (orderId, optional folio, timestamp) so the
 * customer can revisit orders placed on this device. Never persists contact details, addresses,
 * prices, tokens or signed URLs.
 */
class OrderHistoryStoreImpl internal constructor(createPreferences: () -> SharedPreferences) :
    OrderHistoryStore {
    constructor(
        context: Context,
    ) : this(
        {
            val application = context.applicationContext
            val key =
                MasterKey.Builder(application).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSharedPreferences.create(
                application,
                "cluster_jam_orders_history",
                key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        },
    )

    private val preferences: SharedPreferences? by lazy {
        try {
            createPreferences()
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    override fun list(userId: String): List<TrackedOrderRef> {
        val prefs = preferences ?: return emptyList()
        val key = storageKey(userId) ?: return emptyList()
        val raw = prefs.getString(key, null) ?: return emptyList()
        return parse(raw)
    }

    @Synchronized
    override fun record(userId: String, ref: TrackedOrderRef) {
        if (!isValidOrderUuid(ref.orderId)) return
        val prefs = preferences ?: return
        val key = storageKey(userId) ?: return
        val normalizedId = ref.orderId.lowercase()
        val existing = list(userId).filterNot { it.orderId.equals(normalizedId, ignoreCase = true) }
        val updated =
            (listOf(ref.copy(orderId = normalizedId)) + existing)
                .sortedByDescending { it.addedAtMillis }
                .take(MAX_TRACKED_ORDERS)
        try {
            prefs.edit().putString(key, serialize(updated)).apply()
        } catch (_: Exception) {
            // Best-effort local index; never fail checkout on local history persistence.
        }
    }

    @Synchronized
    override fun clear(userId: String) {
        val prefs = preferences ?: return
        val key = storageKey(userId) ?: return
        try {
            prefs.edit().remove(key).apply()
        } catch (_: Exception) {
            // Ignore cleanup errors.
        }
    }

    private fun storageKey(userId: String): String? {
        val normalized = userId.trim().lowercase()
        return if (isValidOrderUuid(normalized)) "orders_$normalized" else null
    }

    private fun serialize(items: List<TrackedOrderRef>): String {
        val array = JsonArray()
        items.forEach { item ->
            array.add(
                JsonObject().apply {
                    addProperty("orderId", item.orderId)
                    item.folio?.takeIf { it.isNotBlank() }?.let { addProperty("folio", it) }
                    addProperty("addedAtMillis", item.addedAtMillis)
                },
            )
        }
        return array.toString()
    }

    private fun parse(raw: String): List<TrackedOrderRef> =
        try {
            JsonParser.parseString(raw)
                .asJsonArray
                .mapNotNull { element ->
                    val obj =
                        element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    val id =
                        obj.get("orderId")?.asString?.takeIf(::isValidOrderUuid)?.lowercase()
                            ?: return@mapNotNull null
                    val folio = obj.get("folio")?.takeUnless { it.isJsonNull }?.asString
                    val addedAt = obj.get("addedAtMillis")?.asLong ?: 0L
                    TrackedOrderRef(orderId = id, folio = folio, addedAtMillis = addedAt)
                }
                .distinctBy { it.orderId }
                .sortedByDescending { it.addedAtMillis }
                .take(MAX_TRACKED_ORDERS)
        } catch (_: Exception) {
            emptyList()
        }

    companion object {
        private const val MAX_TRACKED_ORDERS = 50
    }
}
