package com.ikanasinn.stikerin.core.sync

/**
 * Where the backup lives. The app module fills it from build settings (see the README):
 * [issuerUri] is the Authentik provider (`https://<auth-domain>/application/o/stikerin/`),
 * [clientId] the public OAuth client, [apiBaseUrl] the Stikerin API (`https://<api-domain>/`).
 */
data class SyncConfig(
    val issuerUri: String,
    val clientId: String,
    val redirectUri: String,
    val apiBaseUrl: String,
) {
    /** False while the build still has the example values: the backup section then says so. */
    val isConfigured: Boolean
        get() = listOf(issuerUri, clientId, apiBaseUrl).none { it.isBlank() || EXAMPLE_HOST in it }

    companion object {
        /** Scopes the API needs: `stikerin-roles` puts the `roles` claim in the access token. */
        val SCOPES = listOf("openid", "profile", "offline_access", "stikerin-roles")

        const val EXAMPLE_HOST = "example.com"
    }
}
