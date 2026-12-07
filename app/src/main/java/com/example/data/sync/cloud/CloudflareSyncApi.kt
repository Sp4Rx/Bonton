package com.example.data.sync.cloud

import com.example.data.crdt.CrdtJsonCodec
import com.example.data.crdt.WireLedgerOp
import com.squareup.moshi.JsonClass
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class CloudflareHealthResponse(
    val ok: Boolean = false,
    val service: String = "",
    val d1Bound: Boolean = false,
    val serverTimeMs: Long = 0L
)

@JsonClass(generateAdapter = true)
data class CloudflareSyncRequest(
    val groupId: String,
    val deviceNodeId: String,
    val sinceSeq: Long,
    val groupSecretHash: String,
    val ops: List<WireLedgerOp>
)

@JsonClass(generateAdapter = true)
data class CloudflareQuotaMeta(
    val rowsRead: Int = 0,
    val rowsWritten: Int = 0,
    val batchSize: Int = 0
)

@JsonClass(generateAdapter = true)
data class CloudflareSyncResponse(
    val groupId: String,
    val latestSeq: Long,
    val acceptedOpIds: List<String> = emptyList(),
    val remoteOps: List<WireLedgerOp> = emptyList(),
    val quotaMeta: CloudflareQuotaMeta? = null
)

interface CloudflareSyncApi {

    @GET("v1/health")
    suspend fun checkHealth(): Response<CloudflareHealthResponse>

    @POST("v1/groups/{groupId}/sync")
    suspend fun syncGroupBatch(
        @Path("groupId") groupId: String,
        @Header("X-Onda-Group") groupHeader: String,
        @Header("X-Onda-Timestamp") timestampHeader: String,
        @Header("X-Onda-Signature") signatureHeader: String,
        @Body request: CloudflareSyncRequest
    ): Response<CloudflareSyncResponse>
}

object CloudflareApiFactory {

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun create(baseUrl: String): CloudflareSyncApi {
        val sanitized = baseUrl.trim().trimEnd('/') + "/"
        return Retrofit.Builder()
            .baseUrl(sanitized)
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(CrdtJsonCodec.moshi))
            .build()
            .create(CloudflareSyncApi::class.java)
    }
}
