package com.clusterjam.mobile.core.network

import android.util.Log
import com.clusterjam.mobile.BuildConfig
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class NetworkModule {
    val retrofit: Retrofit by lazy {
        createRetrofit(
            BuildConfig.API_BASE_URL,
            logRequests = BuildConfig.DEBUG,
            protectedRequest = { isProtectedAuthRequest(it, BuildConfig.API_BASE_URL) },
        )
    }

    val profileRetrofit: Retrofit by lazy {
        createRetrofit(
            BuildConfig.API_BASE_URL,
            logRequests = BuildConfig.DEBUG,
            protectedRequest = { isProtectedProfileRequest(it, BuildConfig.API_BASE_URL) },
        )
    }

    val catalogRetrofit: Retrofit by lazy {
        createRetrofit(
            BuildConfig.API_BASE_URL,
            logRequests = BuildConfig.DEBUG,
            protectedRequest = { isProtectedCatalogRequest(it, BuildConfig.API_BASE_URL) },
        )
    }

    val paymentsRetrofit: Retrofit by lazy {
        createRetrofit(
            BuildConfig.API_BASE_URL,
            logRequests = false,
            protectedRequest = { isProtectedPaymentsRequest(it, BuildConfig.API_BASE_URL) },
        )
    }

    val personalizationRetrofit: Retrofit by lazy {
        createRetrofit(
            BuildConfig.API_BASE_URL,
            logRequests = false,
            protectedRequest = { isProtectedPersonalizationRequest(it, BuildConfig.API_BASE_URL) },
        )
    }

    val ordersRetrofit: Retrofit by lazy {
        createRetrofit(
            BuildConfig.API_BASE_URL,
            logRequests = false,
            protectedRequest = { isProtectedOrdersRequest(it, BuildConfig.API_BASE_URL) },
        )
    }

    val ordersWebSocketClient: OkHttpClient by lazy {
        createOrdersWebSocketClient(BuildConfig.API_BASE_URL)
    }

    val imageOkHttpClient: OkHttpClient by lazy {
        createImageOkHttpClient(requireHttps = true, logRequests = BuildConfig.DEBUG)
    }
}

internal fun createOrdersWebSocketClient(baseUrl: String): OkHttpClient =
    OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .pingInterval(30, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            if (
                request.header("Authorization") == null ||
                    !isProtectedOrdersRequest(request, baseUrl) ||
                    request.url.encodedQuery != null
            ) {
                throw IOException("Orders WebSocket requires an authorized order updates route.")
            }
            chain.proceed(request)
        }
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if (
                request.header("Authorization") == null ||
                    !isProtectedOrdersRequest(request, baseUrl) ||
                    request.url.encodedQuery != null
            ) {
                throw IOException("Orders WebSocket requires an authorized order updates route.")
            }
            chain.proceed(request)
        }
        .build()

internal fun createImageOkHttpClient(
    requireHttps: Boolean = true,
    logRequests: Boolean = false,
): OkHttpClient {
    fun validateImageRequest(request: Request) {
        if (request.header("Authorization") != null || request.header("Cookie") != null) {
            throw IOException("External image requests must not carry credentials.")
        }
        if (request.method !in setOf("GET", "HEAD")) {
            throw IOException("External image requests must be read-only.")
        }
        if (requireHttps && request.url.scheme != "https") {
            throw IOException("External image requests require HTTPS.")
        }
    }

    val builder =
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                val request = chain.request()
                validateImageRequest(request)
                chain.proceed(request)
            }
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                validateImageRequest(request)
                chain.proceed(request)
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)

    if (logRequests) {
        builder.addInterceptor(
            Interceptor { chain ->
                val request = chain.request()
                val target = "${request.url.host}${request.url.encodedPath}"
                Log.d("NetworkModule", "--> IMG ${request.method} $target")
                val response = chain.proceed(request)
                Log.d("NetworkModule", "<-- IMG $target: HTTP ${response.code}")
                response
            },
        )
    }

    return builder.build()
}

internal fun createRetrofit(
    baseUrl: String,
    logRequests: Boolean = false,
    protectedRequest: (Request) -> Boolean = { isProtectedApiRequest(it, baseUrl) },
): Retrofit {
    val clientBuilder =
        OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .addNetworkInterceptor { chain ->
                // Recheck each network exchange, including redirects within the same host.
                val request = chain.request()
                if (request.header("Authorization") != null && !protectedRequest(request)) {
                    throw IOException(
                        "Authorization is restricted to the configured protected API.",
                    )
                }
                chain.proceed(request)
            }
            .addInterceptor { chain ->
                val original = chain.request()
                if (original.header("Authorization") != null && !protectedRequest(original)) {
                    throw IOException(
                        "Authorization is restricted to protected operations of the configured API.",
                    )
                }
                val body = original.body
                val request =
                    if (original.method in setOf("POST", "PATCH", "PUT") && body != null) {
                        original
                            .newBuilder()
                            .method(
                                original.method,
                                object : RequestBody() {
                                    override fun contentType() = body.contentType()

                                    override fun contentLength() = body.contentLength()

                                    override fun writeTo(sink: BufferedSink) = body.writeTo(sink)

                                    override fun isOneShot() = true
                                },
                            )
                            .build()
                    } else original
                chain.proceed(request)
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)

    if (logRequests) {
        clientBuilder.addInterceptor(
            Interceptor { chain ->
                val request = chain.request()
                val path = request.url.encodedPath
                Log.d("NetworkModule", "--> ${request.method} $path")
                val response = chain.proceed(request)
                Log.d("NetworkModule", "<-- $path: HTTP ${response.code}")
                response
            },
        )
    }

    val mutationClient = clientBuilder.build()
    // Recover stale pooled connections for reads without replaying a mutation after an I/O failure.
    // newBuilder shares the pool, dispatcher, interceptors and timeouts with the mutation client.
    val readClient = mutationClient.newBuilder().retryOnConnectionFailure(true).build()
    val callFactory = Call.Factory { request ->
        val client = if (request.method in setOf("GET", "HEAD")) readClient else mutationClient
        client.newCall(request)
    }

    return Retrofit.Builder()
        .baseUrl(baseUrl)
        .callFactory(callFactory)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
}
