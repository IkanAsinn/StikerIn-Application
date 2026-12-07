package com.ikanasinn.stikerin.core.sync.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.ikanasinn.stikerin.core.sync.SyncConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import org.json.JSONException
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The signed-in account, if any. [subject] is the identity provider's id of the user. */
data class Account(val subject: String?)

/** The refresh token was revoked or expired: the user has to sign in again. */
class SignedOutException : IOException("Signed out")

/**
 * Sign-in with the user's Authentik account (OpenID Connect, authorization code + PKCE through
 * AppAuth). Tokens never leave this class except as the access token for one API call.
 */
interface AuthRepository {
    /** null when signed out. */
    val account: StateFlow<Account?>

    /** The intent that opens the sign-in page; its result goes to [completeSignIn]. */
    suspend fun createSignInIntent(): Intent

    /** Finishes sign-in with the result of [createSignInIntent]'s activity. Returns false if it failed. */
    suspend fun completeSignIn(result: Intent?): Boolean

    /** A valid access token, refreshed when needed. Throws [SignedOutException] when signed out. */
    suspend fun accessToken(forceRefresh: Boolean = false): String

    suspend fun signOut()
}

class AppAuthRepository(
    private val context: Context,
    private val config: SyncConfig,
    private val store: AuthStateStore,
) : AuthRepository {
    /** One token refresh at a time (a refresh may rotate the refresh token). */
    private val refreshMutex = Mutex()

    /** Guards [state] and [generation]; held only for quick reads and saves, never across a network call. */
    private val lock = Any()
    private var state: AuthState? = store.read()?.let(::deserialize)?.takeIf { it.isAuthorized }

    /** Bumped on every sign-in and sign-out, so a refresh that finishes afterwards saves nothing. */
    private var generation = 0L

    private val _account = MutableStateFlow(state?.let(::accountOf))
    override val account: StateFlow<Account?> = _account.asStateFlow()

    override suspend fun createSignInIntent(): Intent {
        val configuration = fetchConfiguration()
        val request = AuthorizationRequest.Builder(
            configuration,
            config.clientId,
            ResponseTypeValues.CODE,
            Uri.parse(config.redirectUri),
        ).setScopes(SyncConfig.SCOPES).build()
        val service = AuthorizationService(context)
        try {
            return service.getAuthorizationRequestIntent(request)
        } finally {
            service.dispose()
        }
    }

    override suspend fun completeSignIn(result: Intent?): Boolean {
        if (result == null) return false
        val response = AuthorizationResponse.fromIntent(result) ?: return false
        val authState = AuthState(response, AuthorizationException.fromIntent(result))
        val service = AuthorizationService(context)
        try {
            val token = suspendCancellableCoroutine { continuation ->
                service.performTokenRequest(response.createTokenExchangeRequest()) { tokenResponse, exception ->
                    authState.update(tokenResponse, exception)
                    continuation.resume(tokenResponse != null)
                }
            }
            if (!token) return false
        } finally {
            service.dispose()
        }
        synchronized(lock) {
            generation++
            save(authState)
        }
        return true
    }

    override suspend fun accessToken(forceRefresh: Boolean): String = refreshMutex.withLock {
        val (authState, startedIn) = synchronized(lock) { (state ?: throw SignedOutException()) to generation }
        if (forceRefresh) authState.needsTokenRefresh = true
        val service = AuthorizationService(context)
        try {
            val token = suspendCancellableCoroutine { continuation ->
                authState.performActionWithFreshTokens(service) { accessToken, _, exception ->
                    when {
                        accessToken != null -> continuation.resume(accessToken)
                        exception != null && exception.isRevokedGrant() -> continuation.resumeWithException(SignedOutException())
                        else -> continuation.resumeWithException(IOException("Token refresh failed", exception))
                    }
                }
            }
            synchronized(lock) {
                // Signed out (or in again) while refreshing: this token belongs to nobody now.
                if (generation != startedIn) throw SignedOutException()
                // A refresh may have rotated the refresh token.
                save(authState)
            }
            token
        } catch (e: SignedOutException) {
            synchronized(lock) { if (generation == startedIn) save(null) }
            throw e
        } finally {
            service.dispose()
        }
    }

    /** Immediate, even while a token refresh is waiting for the network. */
    override suspend fun signOut() {
        synchronized(lock) {
            generation++
            save(null)
        }
    }

    private fun save(authState: AuthState?) {
        state = authState
        store.write(authState?.jsonSerializeString())
        _account.value = authState?.let(::accountOf)
    }

    private suspend fun fetchConfiguration(): AuthorizationServiceConfiguration =
        suspendCancellableCoroutine { continuation ->
            AuthorizationServiceConfiguration.fetchFromIssuer(Uri.parse(config.issuerUri)) { configuration, exception ->
                if (configuration != null) {
                    continuation.resume(configuration)
                } else {
                    continuation.resumeWithException(IOException("Discovery failed", exception))
                }
            }
        }

    private fun accountOf(authState: AuthState) = Account(subject = authState.parsedIdToken?.subject)

    private fun AuthorizationException.isRevokedGrant(): Boolean =
        type == AuthorizationException.TYPE_OAUTH_TOKEN_ERROR

    private fun deserialize(json: String): AuthState? = try {
        AuthState.jsonDeserialize(json)
    } catch (e: JSONException) {
        null
    }
}
