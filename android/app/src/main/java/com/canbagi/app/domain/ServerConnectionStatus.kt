package com.canbagi.app.domain

enum class ServerReachability {
    NOT_CONFIGURED,
    UNREACHABLE,
    REACHABLE,
    UPLOADING
}

/**
 * Faz 11 G9(a) — İnternet durumu ile sunucu erişilebilirliğini kesin olarak ayırır.
 */
object ServerStatusFormatter {
    fun formatNearbyNetworkAndServerStatus(
        isInternetAvailable: Boolean,
        serverUrl: String,
        reachability: ServerReachability,
        pendingCount: Int
    ): String {
        val statusHead = when {
            !isInternetAvailable -> "İnternet yok — kayıtlar telefonda saklanıyor"
            serverUrl.isBlank() || reachability == ServerReachability.NOT_CONFIGURED -> "İnternet var, sunucu ayarlı değil"
            reachability == ServerReachability.UPLOADING -> "Gönderiliyor"
            reachability == ServerReachability.UNREACHABLE -> "İnternet var, sunucu yok (Sunucuya ulaşılamıyor)"
            else -> "İnternet var — kayıtlar gönderiliyor"
        }
        return "$statusHead · Bekleyen: $pendingCount"
    }
}
