package com.clusterjam.mobile.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import retrofit2.Call
import retrofit2.Response

/**
 * Shared by data repositories, never by screens. The factory builds a call without executing it.
 * GET/HEAD and unconditional DELETE may be replayed once after renewal. POST/PATCH/PUT and
 * conditional DELETE are sent at most once.
 */
interface SessionAccess {
    suspend fun <T> execute(request: (authorization: String) -> Call<T>): Result<Response<T>>

    suspend fun openWebSocket(
        client: OkHttpClient,
        request: (authorization: String) -> Request,
        listener: WebSocketListener,
    ): Result<WebSocket> = Result.failure(UnsupportedOperationException())
}
