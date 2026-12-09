package com.clusterjam.mobile.features.orders.data

import com.google.gson.JsonObject
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface OrdersApiService {
    @POST("api/v1/carts")
    fun openCart(@Header("Authorization") authorization: String): Call<JsonObject>

    @GET("api/v1/carts/{cartId}")
    fun getCart(
        @Header("Authorization") authorization: String,
        @Path("cartId") cartId: String,
    ): Call<JsonObject>

    @POST("api/v1/carts/{cartId}/items")
    fun addCartItem(
        @Header("Authorization") authorization: String,
        @Path("cartId") cartId: String,
        @Header("If-Match") ifMatch: String,
        @Body body: JsonObject,
    ): Call<JsonObject>

    @PUT("api/v1/carts/{cartId}/items/{itemId}")
    fun updateCartItem(
        @Header("Authorization") authorization: String,
        @Path("cartId") cartId: String,
        @Path("itemId") itemId: String,
        @Header("If-Match") ifMatch: String,
        @Body body: JsonObject,
    ): Call<JsonObject>

    @DELETE("api/v1/carts/{cartId}/items/{itemId}")
    fun removeCartItem(
        @Header("Authorization") authorization: String,
        @Path("cartId") cartId: String,
        @Path("itemId") itemId: String,
        @Header("If-Match") ifMatch: String,
    ): Call<JsonObject>

    @POST("api/v1/carts/{cartId}/quotes")
    fun createQuote(
        @Header("Authorization") authorization: String,
        @Path("cartId") cartId: String,
        @Header("If-Match") ifMatch: String,
        @Body body: JsonObject,
    ): Call<JsonObject>

    @GET("api/v1/quotes/{quoteId}")
    fun getQuote(
        @Header("Authorization") authorization: String,
        @Path("quoteId") quoteId: String,
    ): Call<JsonObject>

    @POST("api/v1/checkouts")
    fun checkout(
        @Header("Authorization") authorization: String,
        @Header("Idempotency-Key") idempotencyKey: String,
        @Body body: JsonObject,
    ): Call<JsonObject>

    @GET("api/v1/orders")
    fun listOrders(
        @Header("Authorization") authorization: String,
        @Query("status") status: String?,
        @Query("page") page: Int,
        @Query("size") size: Int,
    ): Call<JsonObject>

    @GET("api/v1/orders/{orderId}")
    fun getOrder(
        @Header("Authorization") authorization: String,
        @Path("orderId") orderId: String,
    ): Call<JsonObject>

    @POST("api/v1/orders/{orderId}/cancellation")
    fun cancelOrder(
        @Header("Authorization") authorization: String,
        @Path("orderId") orderId: String,
        @Header("If-Match") ifMatch: String,
        @Body body: JsonObject,
    ): Call<JsonObject>

    @GET("api/v1/orders/{orderId}/lines/{lineId}/previews")
    fun getOrderLinePreviews(
        @Header("Authorization") authorization: String,
        @Path("orderId") orderId: String,
        @Path("lineId") lineId: String,
    ): Call<JsonObject>

    @GET("api/v1/orders/{orderId}/lines/{lineId}/artifacts/{artifactId}/download")
    fun getOrderPreviewDownload(
        @Header("Authorization") authorization: String,
        @Path("orderId") orderId: String,
        @Path("lineId") lineId: String,
        @Path("artifactId") artifactId: String,
    ): Call<JsonObject>
}
