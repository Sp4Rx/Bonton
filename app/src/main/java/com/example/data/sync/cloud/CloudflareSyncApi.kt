package com.example.data.sync.cloud

import com.example.data.crdt.CrdtJsonCodec
import com.example.data.crdt.WireLedgerOp
import com.squareup.moshi.JsonClass
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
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
    /** Derived request-signing token; lets the Worker register the group on first sync. */
    val authToken: String? = null,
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

    /**
     * The body is sent pre-serialized so the exact bytes that were signed are the bytes sent.
     */
    @POST("v1/groups/{groupId}/sync")
    suspend fun syncGroupBatch(
        @Path("groupId") groupId: String,
        @Header("X-Bonton-Timestamp") timestampHeader: String,
        @Header("X-Bonton-Signature") signatureHeader: String,
        @Body body: RequestBody
    ): Response<CloudflareSyncResponse>
}

object CloudflareApiFactory {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val syncRequestAdapter by lazy { CrdtJsonCodec.moshi.adapter(CloudflareSyncRequest::class.java) }

    fun serializeSyncRequest(request: CloudflareSyncRequest): String = syncRequestAdapter.toJson(request)

    fun jsonBody(raw: String): RequestBody = raw.toRequestBody(jsonMediaType)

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
