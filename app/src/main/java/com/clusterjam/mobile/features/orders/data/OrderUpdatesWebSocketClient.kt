package com.clusterjam.mobile.features.orders.data

import com.clusterjam.mobile.core.network.SessionAccess
import com.clusterjam.mobile.features.orders.domain.OrderUpdateNotice
import com.clusterjam.mobile.features.orders.domain.OrderUpdatesClient
import com.clusterjam.mobile.features.orders.domain.isValidOrderUuid
import com.google.gson.JsonParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * Advisory read-only WebSocket client for `/api/v1/orders/{orderId}/updates`. Never sends
 * application text/binary frames; callers always recover authoritative state via REST.
 */
class OrderUpdatesWebSocketClient(
    private val client: OkHttpClient,
    private val session: SessionAccess,
    private val baseUrl: String,
) : OrderUpdatesClient {
    override fun observeOrder(orderId: String): Flow<OrderUpdateNotice> = callbackFlow {
        if (!isValidOrderUuid(orderId)) {
            close()
            return@callbackFlow
        }
        val normalizedOrderId = orderId.lowercase()
        val endpoint = buildUpdatesUrl(baseUrl, normalizedOrderId)
        var currentSocket: WebSocket? = null

        val runner = launch {
            var backoffMillis = INITIAL_BACKOFF_MILLIS
            while (isActive) {
                val closedSignal = CompletableDeferred<Boolean>()
                val opened =
                    session.openWebSocket(
                        client = client,
                        request = { authorization ->
                            Request.Builder()
                                .url(endpoint)
                                .header("Authorization", authorization)
                                .build()
                        },
                        listener =
                            object : WebSocketListener() {
                                override fun onOpen(webSocket: WebSocket, response: Response) {
                                    backoffMillis = INITIAL_BACKOFF_MILLIS
                                }

                                override fun onMessage(webSocket: WebSocket, text: String) {
                                    parseOrderUpdatedFrame(text, normalizedOrderId)?.let { notice ->
                                        trySend(notice)
                                    }
                                }

                                override fun onClosing(
                                    webSocket: WebSocket,
                                    code: Int,
                                    reason: String,
                                ) {
                                    webSocket.close(1000, null)
                                    closedSignal.complete(shouldReconnect(code))
                                }

                                override fun onClosed(
                                    webSocket: WebSocket,
                                    code: Int,
                                    reason: String,
                                ) {
                                    closedSignal.complete(shouldReconnect(code))
                                }

                                override fun onFailure(
                                    webSocket: WebSocket,
                                    t: Throwable,
                                    response: Response?,
                                ) {
                                    val code = response?.code
                                    val retryable = code == null || code >= 500
                                    closedSignal.complete(retryable)
                                }
                            },
                    )
                val socket = opened.getOrNull()
                if (socket == null) {
                    delay(backoffMillis)
                    backoffMillis = (backoffMillis * 2).coerceAtMost(MAX_BACKOFF_MILLIS)
                    continue
                }
                currentSocket = socket
                val shouldRetry = closedSignal.await()
                currentSocket = null
                if (!shouldRetry || !isActive) break
                delay(backoffMillis)
                backoffMillis = (backoffMillis * 2).coerceAtMost(MAX_BACKOFF_MILLIS)
            }
            close()
        }

        awaitClose {
            runner.cancel()
            currentSocket?.close(1000, null)
            currentSocket = null
        }
    }

    companion object {
        private const val INITIAL_BACKOFF_MILLIS = 2_000L
        private const val MAX_BACKOFF_MILLIS = 15_000L

        internal fun buildUpdatesUrl(baseUrl: String, orderId: String): String {
            val base = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
            return "${base}api/v1/orders/$orderId/updates"
        }

        internal fun shouldReconnect(closeCode: Int): Boolean =
            closeCode !in setOf(1000, 1008, 1009)

        internal fun parseOrderUpdatedFrame(
            raw: String,
            expectedOrderId: String,
        ): OrderUpdateNotice? {
            return try {
                val root = JsonParser.parseString(raw).asJsonObject
                val eventType = root.get("eventType")?.asString ?: return null
                if (eventType != "orders.order.updated.v1") return null
                val schemaVersion = root.get("schemaVersion")?.asInt ?: return null
                if (schemaVersion != 1) return null
                val eventId =
                    root.get("eventId")?.asString?.takeIf(::isValidOrderUuid) ?: return null
                val aggregateId =
                    root.get("aggregateId")?.asString?.takeIf(::isValidOrderUuid)?.lowercase()
                        ?: return null
                if (aggregateId != expectedOrderId.lowercase()) return null
                val version = root.get("aggregateVersion")?.asInt ?: return null
                if (version < 0) return null
                val orderUrl =
                    root.getAsJsonObject("data")?.get("orderUrl")?.asString?.takeIf {
                        it.startsWith("/api/v1/orders/")
                    } ?: return null
                OrderUpdateNotice(
                    eventId = eventId.lowercase(),
                    orderId = aggregateId,
                    aggregateVersion = version,
                    orderUrl = orderUrl,
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
