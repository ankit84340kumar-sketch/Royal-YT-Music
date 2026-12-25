package com.royalyt.music.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.royalyt.music.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface GoogleSignInOutcome {
    data class Success(
        val uid: String,
        val email: String,
        val displayName: String,
        val photoUrl: String
    ) : GoogleSignInOutcome

    data object Cancelled : GoogleSignInOutcome
    data class NoCredentials(val message: String) : GoogleSignInOutcome
    data class Error(val message: String) : GoogleSignInOutcome
}

private const val TAG = "Auth"

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

object GoogleCredentialAuthHelper {

    fun currentFirebaseUserSnapshot(): GoogleSignInOutcome.Success? {
        val user = try {
            Firebase.auth.currentUser
        } catch (_: Exception) {
            null
        } ?: return null
        return user.toSuccessOutcome()
    }

    /**
     * Interactive Google Sign-In via Jetpack Credential Manager (`GetSignInWithGoogleOption`).
     * Immediately opens Android's native account chooser sheet listing all Google emails on the
     * device so tapping an account logs the user in directly via Firebase Auth.
     */
    suspend fun signInInteractiveWithGooglePicker(context: Context): GoogleSignInOutcome {
        val activity = context.findActivity()
            ?: return GoogleSignInOutcome.Error("Unable to open Google account picker from this screen")

        val clientId = try {
            context.getString(R.string.default_web_client_id).trim()
        } catch (_: Exception) {
            ""
        }
        if (clientId.isEmpty()) {
            return GoogleSignInOutcome.Error("Google Sign-In configuration missing")
        }

        val credentialManager = CredentialManager.create(context)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val result = credentialManager.getCredential(activity, request)
            val cred = result.credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                val user = authResult.user ?: Firebase.auth.currentUser
                if (user != null) {
                    user.toSuccessOutcome()
                } else {
                    GoogleSignInOutcome.Error("Firebase authentication returned no user profile")
                }
            } else {
                GoogleSignInOutcome.Error("Unexpected credential type received from Google")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
            GoogleSignInOutcome.Cancelled
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google accounts available in Credential Manager: ${e.message}", e)
            GoogleSignInOutcome.NoCredentials(
                "No Google account found on this device. Add a Google account in device settings or sign in via Google Web."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            GoogleSignInOutcome.Error(e.localizedMessage ?: "Google Sign-In failed")
        }
    }

    /**
     * Silent auto sign-in using `GetGoogleIdOption` (`filterByAuthorizedAccounts = true`)
     * on a separate single-option request.
     */
    suspend fun attemptSilentGoogleSignIn(context: Context): GoogleSignInOutcome.Success? {
        currentFirebaseUserSnapshot()?.let { return it }
        val activity = context.findActivity() ?: return null
        val clientId = try {
            context.getString(R.string.default_web_client_id).trim()
        } catch (_: Exception) {
            ""
        }
        if (clientId.isEmpty()) return null

        val credentialManager = CredentialManager.create(context)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authResult = Firebase.auth
                    .signInWithCredential(GoogleAuthProvider.getCredential(token, null))
                    .await()
                (authResult.user ?: Firebase.auth.currentUser)?.toSuccessOutcome()
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Silent Google Sign-In unavailable: ${e.message}")
            null
        }
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            try {
                CredentialManager.create(context)
                    .clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                try {
                    Firebase.auth.signOut()
                } catch (e: Exception) {
                    Log.w(TAG, "Firebase signOut warning: ${e.message}")
                }
            }
        }
    }

    private fun FirebaseUser.toSuccessOutcome(): GoogleSignInOutcome.Success {
        val cleanEmail = email.orEmpty().trim()
        val fallbackName = if (cleanEmail.contains("@")) {
            cleanEmail.substringBefore("@").replaceFirstChar { it.uppercase() }
        } else {
            "Google User"
        }
        return GoogleSignInOutcome.Success(
            uid = uid,
            email = cleanEmail,
            displayName = displayName.orEmpty().trim().ifBlank { fallbackName },
            photoUrl = photoUrl?.toString().orEmpty().trim()
        )
    }
}
