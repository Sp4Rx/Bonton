package com.example

import com.example.data.crdt.CrdtJsonCodec
import com.example.data.sync.cloud.CloudflareApiFactory
import com.example.data.sync.cloud.CloudflareRequestSigner
import com.example.data.sync.cloud.CloudflareSyncRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudflareRequestSignerTest {

    /** Same vector is asserted in cloudflare-worker/test/worker.test.ts. */
    @Test
    fun matchesWorkerCrossLanguageVector() {
        val token = CloudflareRequestSigner.deriveAuthToken("secret")
        assertEquals("932b79efff3114d9a0233e4950bbdb733c0d89c35de6115986bf8c257c1197c8", token)
        val sig = CloudflareRequestSigner.sign(token, "POST", "/v1/groups/g1/sync", "1700000000000", "{}")
        assertEquals("7b2fe4e01fb08b35398e5766649b4e2b2cf2f96628486b25ab9cf5c401b50549", sig)
    }

    @Test
    fun authTokenIsIndependentFromSecretHashAndChangesWithSecret() {
        val secret = "a1b2c3d4"
        val token = CloudflareRequestSigner.deriveAuthToken(secret)
        assertNotEquals(CrdtJsonCodec.sha256Hex(secret), token)
        assertNotEquals(CrdtJsonCodec.sha256Hex("onda-e2ee-v1:$secret"), token)
        assertNotEquals(token, CloudflareRequestSigner.deriveAuthToken("a1b2c3d5"))
        assertTrue(Regex("^[0-9a-f]{64}$").matches(token))
    }

    @Test
    fun signatureCoversBodyAndTimestamp() {
        val token = CloudflareRequestSigner.deriveAuthToken("secret")
        val path = CloudflareRequestSigner.syncPath("g1")
        val base = CloudflareRequestSigner.sign(token, "POST", path, "1", "{\"a\":1}")
        assertNotEquals(base, CloudflareRequestSigner.sign(token, "POST", path, "2", "{\"a\":1}"))
        assertNotEquals(base, CloudflareRequestSigner.sign(token, "POST", path, "1", "{\"a\":2}"))
    }

    @Test
    fun serializedSyncRequestIncludesAuthToken() {
        val raw = CloudflareApiFactory.serializeSyncRequest(
            CloudflareSyncRequest(
                groupId = "g1",
                deviceNodeId = "nd_1",
                sinceSeq = 0L,
                groupSecretHash = "h",
                authToken = "t",
                ops = emptyList()
            )
        )
        assertTrue(raw.contains("\"authToken\":\"t\""))
        assertTrue(raw.contains("\"groupId\":\"g1\""))
    }
}
