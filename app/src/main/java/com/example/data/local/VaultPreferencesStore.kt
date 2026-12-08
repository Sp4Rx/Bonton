package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.vaultDataStore by preferencesDataStore(name = "onda_vault_prefs")

data class VaultPreferences(
    val deviceNodeId: String,
    val displayName: String,
    val defaultCurrency: String,
    val themeMode: ThemeMode,
    val cloudflareWorkerUrl: String,
    val lastCloudSyncAtMillis: Long,
    val lastCloudStatus: String,
    val hasCompletedOnboarding: Boolean,
    /** This phone owner's UPI ID, shared with groups so friends can pay them directly. */
    val upiId: String = "",
    /** Periodic background backup to the Cloudflare Worker when online. */
    val autoBackupEnabled: Boolean = true
)

class VaultPreferencesStore(private val context: Context) {

    private object Keys {
        val DEVICE_NODE_ID = stringPreferencesKey("device_node_id")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val DEFAULT_CURRENCY = stringPreferencesKey("default_currency")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CLOUDFLARE_WORKER_URL = stringPreferencesKey("cloudflare_worker_url")
        val LAST_CLOUD_SYNC_AT = longPreferencesKey("last_cloud_sync_at")
        val LAST_CLOUD_STATUS = stringPreferencesKey("last_cloud_status")
        val HAS_ONBOARDED = booleanPreferencesKey("has_onboarded")
        val UPI_ID = stringPreferencesKey("upi_id")
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
    }

    val preferencesFlow: Flow<VaultPreferences> = context.vaultDataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val theme = ThemeMode.entries.firstOrNull { it.name == themeStr } ?: ThemeMode.SYSTEM
        VaultPreferences(
            deviceNodeId = prefs[Keys.DEVICE_NODE_ID] ?: "",
            displayName = prefs[Keys.DISPLAY_NAME] ?: "Me",
            defaultCurrency = prefs[Keys.DEFAULT_CURRENCY] ?: "INR",
            themeMode = theme,
            cloudflareWorkerUrl = prefs[Keys.CLOUDFLARE_WORKER_URL] ?: "",
            lastCloudSyncAtMillis = prefs[Keys.LAST_CLOUD_SYNC_AT] ?: 0L,
            lastCloudStatus = prefs[Keys.LAST_CLOUD_STATUS] ?: "Saved safely on this phone",
            hasCompletedOnboarding = prefs[Keys.HAS_ONBOARDED] ?: false,
            upiId = prefs[Keys.UPI_ID] ?: "",
            autoBackupEnabled = prefs[Keys.AUTO_BACKUP_ENABLED] ?: true
        )
    }

    suspend fun ensureDeviceNodeId(): String {
        val existing = context.vaultDataStore.data.first()[Keys.DEVICE_NODE_ID]
        if (!existing.isNullOrBlank()) return existing
        val generated = "nd_" + UUID.randomUUID().toString().replace("-", "").take(12)
        context.vaultDataStore.edit { it[Keys.DEVICE_NODE_ID] = generated }
        return generated
    }

    suspend fun completeOnboarding(displayName: String, currencyCode: String) {
        ensureDeviceNodeId()
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifBlank { "Me" }
            prefs[Keys.DEFAULT_CURRENCY] = currencyCode.uppercase()
            prefs[Keys.HAS_ONBOARDED] = true
        }
    }

    suspend fun updateProfile(displayName: String, currencyCode: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.DISPLAY_NAME] = displayName.trim().ifBlank { "Me" }
            prefs[Keys.DEFAULT_CURRENCY] = currencyCode.uppercase()
        }
    }

    suspend fun updateUpiId(upiId: String) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.UPI_ID] = upiId.trim().lowercase()
        }
    }

    suspend fun updateAutoBackupEnabled(enabled: Boolean) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.AUTO_BACKUP_ENABLED] = enabled
        }
    }

    suspend fun updateThemeMode(mode: ThemeMode) {
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun updateCloudflareWorkerUrl(url: String) {
        val normalized = url.trim().trimEnd('/')
        context.vaultDataStore.edit { prefs ->
            prefs[Keys.CLOUDFLARE_WORKER_URL] = normalized
            if (normalized.isBlank()) {
                prefs[Keys.LAST_CLOUD_STATUS] = "Not configured — local vault active"
            } else {
                prefs[Keys.LAST_CLOUD_STATUS] = "Endpoint saved — ready to sync"
            }
        }
    }

    suspend fun recordCloudSyncResult(timestampMillis: Long, statusMessage: String) {
        context.vaultDataStore.edit { prefs ->
            if (timestampMillis > 0L) {
                prefs[Keys.LAST_CLOUD_SYNC_AT] = timestampMillis
            }
            prefs[Keys.LAST_CLOUD_STATUS] = statusMessage
        }
    }
}
