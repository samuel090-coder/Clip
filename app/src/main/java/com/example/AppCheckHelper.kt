package com.example

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val app = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        } else {
            FirebaseApp.getInstance()
        }
        if (app == null) {
            Log.e(TAG, "FirebaseApp could not initialize — verify app/google-services.json was included in this APK build.")
            return
        }

        val appCheck = FirebaseAppCheck.getInstance()
        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit ensures token is persisted before DebugAppCheckProviderFactory reads it.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            appCheck.installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    appCheck.installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    appCheck.setTokenAutoRefreshEnabled(true)
                    // Warm up the token early so the first AI request has a valid attested token ready.
                    appCheck.getAppCheckToken(false)
                        .addOnSuccessListener {
                            Log.d(TAG, "reCAPTCHA App Check token warmed up.")
                        }
                        .addOnFailureListener { err ->
                            Log.w(TAG, "Initial App Check token warm-up failed: ${err.message}")
                        }
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

/**
 * Forces a fresh App Check token exchange when a cached token is stale or rejected.
 */
suspend fun forceRefreshAppCheckToken(): Boolean = suspendCancellableCoroutine { cont ->
    try {
        FirebaseAppCheck.getInstance().getAppCheckToken(true)
            .addOnSuccessListener { token ->
                val ok = token.token.isNotBlank()
                Log.d(TAG, "Force-refreshed App Check token: success=$ok")
                if (cont.isActive) cont.resume(ok)
            }
            .addOnFailureListener { err ->
                Log.w(TAG, "Force-refresh App Check token failed: ${err.message}")
                if (cont.isActive) cont.resume(false)
            }
    } catch (e: Exception) {
        Log.w(TAG, "Force-refresh App Check token threw", e)
        if (cont.isActive) cont.resume(false)
    }
}
