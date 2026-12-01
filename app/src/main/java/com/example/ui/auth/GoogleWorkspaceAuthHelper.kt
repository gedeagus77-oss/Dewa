package com.example.ui.auth

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

object GoogleWorkspaceAuthHelper {
    private const val TAG = "WorkspaceAuth"

    private val WORKSPACE_SCOPES = listOf(
        Scope("https://www.googleapis.com/auth/spreadsheets"),
        Scope("https://www.googleapis.com/auth/drive.file")
    )

    sealed interface AuthCheckResult {
        data class Authorized(val accessToken: String) : AuthCheckResult
        data class NeedsConsent(val pendingIntent: PendingIntent) : AuthCheckResult
        data class Failed(val message: String) : AuthCheckResult
    }

    suspend fun authorizeWorkspace(context: Context): AuthCheckResult {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(WORKSPACE_SCOPES)
                .build()
            val result: AuthorizationResult = Identity.getAuthorizationClient(context)
                .authorize(request)
                .await()

            when {
                result.hasResolution() && result.pendingIntent != null -> {
                    AuthCheckResult.NeedsConsent(result.pendingIntent!!)
                }
                !result.accessToken.isNullOrBlank() -> {
                    AuthCheckResult.Authorized(result.accessToken!!)
                }
                else -> {
                    AuthCheckResult.Failed("Token akses Google Sheets tidak tersedia.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Workspace authorization check failed", e)
            AuthCheckResult.Failed(e.localizedMessage ?: "Gagal mengotorisasi akun Google untuk Sheets & Drive.")
        }
    }

    suspend fun silentRefreshToken(context: Context): String? {
        return when (val res = authorizeWorkspace(context)) {
            is AuthCheckResult.Authorized -> res.accessToken
            else -> null
        }
    }

    fun extractTokenFromIntent(context: Context, data: Intent?): Result<String> {
        return try {
            val result = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                Result.success(token)
            } else {
                Result.failure(IllegalStateException("Izin tidak menghasilkan token akses Google."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
