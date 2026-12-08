package com.example.data.sync.cloud

import com.example.data.crdt.CrdtJsonCodec

/**
 * Request signing for the self-hosted Bonton Cloudflare Worker (auth v2).
 *
 * The auth token is derived from the group secret with a dedicated HMAC label, so it is
 * cryptographically independent from the AES-256-GCM key used for end-to-end encryption
 * (`SHA-256("onda-e2ee-v1:" + secret)`). The Worker stores only this token, which lets it
 * reject requests from anyone outside the group without being able to read the ledger.
 *
 * Must stay byte-for-byte compatible with `cloudflare-worker/src/index.ts`.
 */
object CloudflareRequestSigner {

    private const val AUTH_TOKEN_LABEL = "bonton-worker-auth-v1"

    fun deriveAuthToken(groupSecret: String): String =
        CrdtJsonCodec.hmacSha256Hex(groupSecret, AUTH_TOKEN_LABEL)

    fun canonicalString(method: String, path: String, timestamp: String, rawBody: String): String =
        "${method.uppercase()}\n$path\n$timestamp\n${CrdtJsonCodec.sha256Hex(rawBody)}"

    fun sign(authToken: String, method: String, path: String, timestamp: String, rawBody: String): String =
        CrdtJsonCodec.hmacSha256Hex(authToken, canonicalString(method, path, timestamp, rawBody))

    fun syncPath(groupId: String): String = "/v1/groups/$groupId/sync"
}
