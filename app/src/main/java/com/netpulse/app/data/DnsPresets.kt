package com.netpulse.app.data

data class DnsPreset(
    val id: String,
    val name: String,
    val tagline: String,
    val primaryIp: String,
    val secondaryIp: String,
    val latencyMs: Int? = null
)

object DnsPresets {
    const val ID_CLOUDFLARE = "cloudflare"
    const val ID_GOOGLE = "google"
    const val ID_QUAD9 = "quad9"
    const val ID_ADGUARD = "adguard"
    const val ID_CUSTOM = "custom"

    val builtIn: List<DnsPreset> = listOf(
        DnsPreset(
            id = ID_CLOUDFLARE,
            name = "Cloudflare",
            tagline = "Fastest global lookup • Privacy first",
            primaryIp = "1.1.1.1",
            secondaryIp = "1.0.0.1"
        ),
        DnsPreset(
            id = ID_GOOGLE,
            name = "Google DNS",
            tagline = "High reliability on weak carriers",
            primaryIp = "8.8.8.8",
            secondaryIp = "8.8.4.4"
        ),
        DnsPreset(
            id = ID_QUAD9,
            name = "Quad9",
            tagline = "Malware blocking • Clean routing",
            primaryIp = "9.9.9.9",
            secondaryIp = "149.112.112.112"
        ),
        DnsPreset(
            id = ID_ADGUARD,
            name = "AdGuard DNS",
            tagline = "Blocks ads & trackers to save data",
            primaryIp = "94.140.14.14",
            secondaryIp = "94.140.15.15"
        )
    )

    fun resolve(id: String, customPrimary: String, customSecondary: String): DnsPreset {
        if (id == ID_CUSTOM && isValidIpv4(customPrimary)) {
            val sec = if (isValidIpv4(customSecondary)) customSecondary else "1.1.1.1"
            return DnsPreset(
                id = ID_CUSTOM,
                name = "Custom DNS",
                tagline = "User configured resolver",
                primaryIp = customPrimary.trim(),
                secondaryIp = sec.trim()
            )
        }
        return builtIn.firstOrNull { it.id == id } ?: builtIn.first()
    }

    fun isValidIpv4(ip: String): Boolean {
        val trimmed = ip.trim()
        val parts = trimmed.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            if (part.isEmpty() || part.length > 3) return@all false
            if (part.length > 1 && part.startsWith('0')) return@all false
            val num = part.toIntOrNull() ?: return@all false
            num in 0..255
        }
    }
}
