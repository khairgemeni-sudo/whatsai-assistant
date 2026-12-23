package com.whatsai.assistant.pipeline

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

enum class NetworkSpeedTier {
    FAST,
    WEAK,
    OFFLINE
}

/**
 * Inspects real-time Android network quality (`downstreamBandwidthKbps` & `upstreamBandwidthKbps`)
 * so that in [com.whatsai.assistant.data.ImageSendStrategy.AUTO_SMART] mode:
 * - On **Fast Wi-Fi / 4G / 5G** (`upstream >= 1,200 Kbps` and `downstream >= 3,000 Kbps`): sends the image directly.
 * - On **Weak / Slow 2G / 3G / Congested Wi-Fi**: extracts the Arabic+English question text locally in-app
 *   and sends 1-2 KB of text instead of uploading a heavy image!
 */
object NetworkSpeedChecker {

    fun detectSpeedTier(context: Context): NetworkSpeedTier {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return NetworkSpeedTier.OFFLINE
            val caps = cm.getNetworkCapabilities(network) ?: return NetworkSpeedTier.OFFLINE

            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return NetworkSpeedTier.OFFLINE
            }

            val upKbps = caps.linkUpstreamBandwidthKbps
            val downKbps = caps.linkDownstreamBandwidthKbps

            // Upstream matters most when uploading WhatsApp/Camera photos!
            if (upKbps in 1..1199 || downKbps in 1..2999) {
                NetworkSpeedTier.WEAK
            } else {
                NetworkSpeedTier.FAST
            }
        }.getOrDefault(NetworkSpeedTier.FAST)
    }
}
