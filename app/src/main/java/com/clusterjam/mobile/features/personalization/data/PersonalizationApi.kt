package com.clusterjam.mobile.features.personalization.data

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import okhttp3.MultipartBody
import retrofit2.Call
import retrofit2.http.*

interface PersonalizationApi {
    @GET("api/v1/template-options")
    fun templateOptions(
        @Header("Authorization") auth: String,
        @Query("productId") product: String,
        @Query("sizeId") size: Int,
    ): Call<JsonArray>

    @GET("api/v1/template-versions")
    fun templates(
        @Header("Authorization") auth: String,
        @Query("productId") product: String,
        @Query("sizeId") size: Int,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = 20,
    ): Call<JsonObject>

    @GET("api/v1/template-versions/{id}")
    fun template(@Header("Authorization") auth: String, @Path("id") id: String): Call<JsonObject>

    @GET("api/v1/prints")
    fun prints(
        @Header("Authorization") auth: String,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = 20,
    ): Call<JsonObject>

    @POST("api/v1/designs/source-geometry")
    fun sourceGeometry(
        @Header("Authorization") auth: String,
        @Body selection: JsonObject,
    ): Call<JsonObject>

    @GET("api/v1/designs")
    fun designs(
        @Header("Authorization") auth: String,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = 20,
    ): Call<JsonObject>

    @GET("api/v1/designs/{id}")
    fun design(@Header("Authorization") auth: String, @Path("id") id: String): Call<JsonObject>

    @POST("api/v1/designs")
    fun create(@Header("Authorization") auth: String, @Body content: JsonObject): Call<JsonObject>

    @POST("api/v1/designs/purchase-drafts")
    fun createPurchase(
        @Header("Authorization") auth: String,
        @Body content: JsonObject,
    ): Call<JsonObject>

    @PUT("api/v1/designs/{id}")
    fun replace(
        @Header("Authorization") auth: String,
        @Path("id") id: String,
        @Header("If-Match") etag: String,
        @Body content: JsonObject,
    ): Call<JsonObject>

    @POST("api/v1/designs/{id}/copies")
    fun copy(@Header("Authorization") auth: String, @Path("id") id: String): Call<JsonObject>

    @Multipart
    @POST("api/v1/files")
    fun upload(
        @Header("Authorization") auth: String,
        @Part file: MultipartBody.Part,
    ): Call<JsonObject>

    @POST("api/v1/files/{id}/download-urls")
    fun fileImage(@Header("Authorization") auth: String, @Path("id") id: String): Call<JsonObject>

    @POST("api/v1/prints/{id}/versions/{version}/thumbnail/download-urls")
    fun printImage(
        @Header("Authorization") auth: String,
        @Path("id") id: String,
        @Path("version") version: String,
    ): Call<JsonObject>

    @GET("api/v1/designs/{id}/previews")
    fun previews(@Header("Authorization") auth: String, @Path("id") id: String): Call<JsonObject>

    @POST("api/v1/designs/{id}/previews/{side}/download-urls")
    fun previewImage(
        @Header("Authorization") auth: String,
        @Path("id") id: String,
        @Path("side") side: String,
    ): Call<JsonObject>

    @POST("api/v1/designs/{id}/analyses")
    fun analyze(@Header("Authorization") auth: String, @Path("id") id: String): Call<JsonObject>
}
