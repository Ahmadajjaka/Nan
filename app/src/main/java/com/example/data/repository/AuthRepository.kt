package com.example.data.repository

import android.content.Context
import com.example.data.local.StoreMemberEntity
import com.example.data.remote.AuthManager
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.remote.MembershipResolution
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Repository coordinating Firebase Google Sign-In state and store membership resolution.
 * Uses CredentialManager Google Sign-In exclusively per provisioned Firebase Auth configuration.
 */
class AuthRepository(
    private val authManager: AuthManager,
    private val syncRepository: FirestoreSyncRepository
) {
    val currentUser: FirebaseUser?
        get() = authManager.currentUser

    fun observeAuthState(): Flow<FirebaseUser?> = authManager.observeAuthState()

    suspend fun attemptAutoSignIn(scope: CoroutineScope): Boolean =
        suspendCancellableCoroutine { cont ->
            authManager.attemptAutoSignIn(
                scope = scope,
                onAuthSuccess = {
                    if (cont.isActive) cont.resume(true)
                },
                onUnauthenticated = {
                    if (cont.isActive) cont.resume(false)
                }
            )
        }

    suspend fun signInWithGoogle(
        activityContext: Context,
        scope: CoroutineScope
    ): Result<FirebaseUser?> = suspendCancellableCoroutine { cont ->
        authManager.onGoogleSignInClicked(
            activityContext = activityContext,
            scope = scope,
            onAuthSuccess = {
                if (cont.isActive) cont.resume(Result.success(authManager.currentUser))
            },
            onAuthError = { message ->
                if (cont.isActive) cont.resume(Result.failure(IllegalStateException(message)))
            },
            onAuthCancelled = {
                if (cont.isActive) cont.resume(Result.success(null))
            }
        )
    }

    suspend fun resolveMembership(user: FirebaseUser): MembershipResolution =
        syncRepository.resolveOrBootstrapMembership(user)

    suspend fun joinWithInviteCode(code: String): Result<StoreMemberEntity> =
        syncRepository.joinStoreWithInviteCode(code)

    suspend fun signOut(scope: CoroutineScope) {
        suspendCancellableCoroutine { cont ->
            authManager.signOut(scope) {
                if (cont.isActive) cont.resume(Unit)
            }
        }
    }
}
