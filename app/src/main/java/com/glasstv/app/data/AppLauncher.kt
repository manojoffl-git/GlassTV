package com.glasstv.app.data

import android.content.Context
import android.content.Intent

/**
 * Launches official streaming apps on the phone (package names checked via PackageManager).
 */
object AppLauncher {

    fun launchProvider(context: Context, provider: StreamingProvider): Result<String> {
        val pm = context.packageManager
        for (pkg in provider.candidatePackages) {
            val intent = pm.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return Result.success("Opened ${provider.displayName} ($pkg)")
            }
        }
        return Result.failure(
            IllegalStateException("${provider.displayName} app not found on this phone")
        )
    }

    fun launchYouTube(context: Context): Result<String> {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage("com.google.android.youtube")
            ?: return Result.failure(IllegalStateException("YouTube app not found on this phone"))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return Result.success("Opened YouTube")
    }
}
