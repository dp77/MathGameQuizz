package com.math.game.quizz.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.math.game.quizz.BuildConfig

/** Sign in with Google through Android's Credential Manager. No Firebase involved. */
object GoogleSignIn {
    val isConfigured: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    sealed interface Result {
        data class Success(val idToken: String) : Result
        data object Cancelled : Result
        data class Failed(val message: String) : Result
    }

    /**
     * Shows Google's account picker and returns an ID token for the backend to check.
     * [activityContext] must be an Activity context (LocalContext inside Compose is one).
     */
    suspend fun requestIdToken(activityContext: Context): Result {
        if (!isConfigured) return Result.Failed("Google sign-in isn't set up in this build")
        val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_WEB_CLIENT_ID).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val credential = CredentialManager.create(activityContext).getCredential(activityContext, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                Result.Success(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                Result.Failed("Google didn't return an account")
            }
        } catch (_: GetCredentialCancellationException) {
            Result.Cancelled
        } catch (_: NoCredentialException) {
            Result.Failed("No Google account is available on this phone")
        } catch (_: GoogleIdTokenParsingException) {
            Result.Failed("Google sign-in failed. Try again.")
        } catch (e: GetCredentialException) {
            Result.Failed(e.message ?: "Google sign-in failed. Try again.")
        }
    }
}
