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

@Volatile
var isAppCheckTokenReady: Boolean = false
    private set

@Volatile
var lastAppCheckError: String? = null
    private set

@Volatile
var lastAppCheckStatus: String = "initializing"
    private set

fun snapshotAppCheckStatus(): String {
    return when {
        isAppCheckTokenReady -> "OK (ready)"
        !lastAppCheckError.isNullOrBlank() -> "FAILED: $lastAppCheckError"
        else -> lastAppCheckStatus
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val app = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        } else {
            FirebaseApp.getInstance()
        }
        if (app == null) {
            lastAppCheckError = "FirebaseApp failed to initialize (missing google-services.json)."
            lastAppCheckStatus = "firebase_not_init"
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
            lastAppCheckStatus = "debug_provider_installed"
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
                    lastAppCheckStatus = "recaptcha_warming_up"
                    val startMs = System.currentTimeMillis()
                    // Warm up the token early so the first AI request has a valid attested token ready.
                    appCheck.getAppCheckToken(false)
                        .addOnSuccessListener { token ->
                            val elapsed = System.currentTimeMillis() - startMs
                            isAppCheckTokenReady = token.token.isNotBlank()
                            lastAppCheckError = null
                            lastAppCheckStatus = "ready (${elapsed}ms)"
                            Log.d(TAG, "reCAPTCHA App Check token warmed up in ${elapsed}ms.")
                        }
                        .addOnFailureListener { err ->
                            val elapsed = System.currentTimeMillis() - startMs
                            isAppCheckTokenReady = false
                            lastAppCheckError = err.message ?: "reCAPTCHA token fetch failed."
                            lastAppCheckStatus = "failed (${elapsed}ms): ${err.javaClass.simpleName}"
                            Log.w(TAG, "Initial App Check token warm-up failed after ${elapsed}ms: ${err.message}")
                        }
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    lastAppCheckError = "reCAPTCHA site key is blank in firebase_applet_config.xml."
                    lastAppCheckStatus = "missing_site_key"
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                lastAppCheckError = "reCAPTCHA site key resource missing in this APK."
                lastAppCheckStatus = "missing_site_key_res"
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        lastAppCheckError = e.message ?: "Failed to initialize App Check."
        lastAppCheckStatus = "init_exception: ${e.javaClass.simpleName}"
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

/**
 * Forces a fresh App Check token exchange when a cached token is stale or rejected.
 */
suspend fun forceRefreshAppCheckToken(): Boolean = suspendCancellableCoroutine { cont ->
    val startMs = System.currentTimeMillis()
    try {
        FirebaseAppCheck.getInstance().getAppCheckToken(true)
            .addOnSuccessListener { token ->
                val elapsed = System.currentTimeMillis() - startMs
                val ok = token.token.isNotBlank()
                isAppCheckTokenReady = ok
                if (ok) {
                    lastAppCheckError = null
                    lastAppCheckStatus = "refreshed (${elapsed}ms)"
                } else {
                    lastAppCheckStatus = "refresh_blank (${elapsed}ms)"
                }
                Log.d(TAG, "Force-refreshed App Check token: success=$ok (${elapsed}ms)")
                if (cont.isActive) cont.resume(ok)
            }
            .addOnFailureListener { err ->
                val elapsed = System.currentTimeMillis() - startMs
                isAppCheckTokenReady = false
                lastAppCheckError = err.message ?: "reCAPTCHA token refresh failed."
                lastAppCheckStatus = "refresh_failed (${elapsed}ms): ${err.javaClass.simpleName}"
                Log.w(TAG, "Force-refresh App Check token failed after ${elapsed}ms: ${err.message}")
                if (cont.isActive) cont.resume(false)
            }
    } catch (e: Exception) {
        isAppCheckTokenReady = false
        lastAppCheckError = e.message ?: "reCAPTCHA token refresh threw."
        lastAppCheckStatus = "refresh_threw: ${e.javaClass.simpleName}"
        Log.w(TAG, "Force-refresh App Check token threw", e)
        if (cont.isActive) cont.resume(false)
    }
}
