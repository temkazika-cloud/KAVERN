package com.pocketbrain.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** A request-time network check: callers decide independently for every external tool stage. */
internal object NetworkState {
    fun hasValidatedInternet(context: Context): Boolean = runCatching {
        val manager = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)
}
