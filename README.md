# NetPulse

Lightweight, low-battery Android app (Android 8.0+ / API 26–35) designed to keep mobile internet responsive and stable on weak or flaky networks — with **Auto-Connect** and **Manual** modes, zero ads, and zero third-party VPN rerouting.

## What It Actually Does

1. **Local Fast DNS Tunnel (`VpnService` DNS-only split route)**
   - Routes **only** the virtual DNS address (`10.10.0.1/32`) through the TUN interface.
   - Regular app traffic (YouTube, WhatsApp, games, downloads) stays directly on Wi-Fi / Mobile Data with **zero throughput penalty**.
   - Built-in **LRU DNS Cache** (30s–5m TTL clamping) gives instant (`<1 ms`) repeat lookups on weak links.
   - Automatic **Primary → Secondary fallback** (1.5s timeout) prevents apps from freezing when a resolver drops packets.
   - Built-in presets: **Cloudflare** (`1.1.1.1`), **Google** (`8.8.8.8`), **Quad9** (`9.9.9.9`), **AdGuard DNS** (`94.140.14.14`), plus **Custom IPv4 DNS**.

2. **DNS Speed Tester (UDP 53)**
   - Probes each DNS server on your current carrier/Wi-Fi and sorts by lowest latency.

3. **Event-Driven Low-Battery Watchdog**
   - Uses `ConnectivityManager.NetworkCallback` instead of heavy background polling.
   - Tracks connection type (`5G / 4G LTE / 3G / 2G / Wi-Fi`), signal strength (`dBm`), TCP ping latency, and packet loss.
   - Includes **English / Roman Urdu** diagnostics toggle in Settings.

4. **Auto-Connect & Manual Modes**
   - Toggle **Auto-Connect** right on the dashboard to auto-start Fast DNS when network returns or after reboot (once VPN permission is approved once).
   - Or use the central power button manually anytime.

5. **Quick Recovery Tools**
   - One-tap shortcuts to Mobile Network, Wi-Fi, Private DNS, Data Saver, and OEM Battery Optimization settings (helpful for Xiaomi / Oppo / Vivo / Realme / Samsung).

## Honest Limitations (Android Security)
- No Android app can physically boost cell tower signal strength or bypass carrier congestion.
- Non-rooted Android apps cannot silently toggle Airplane Mode on/off.
- If Android **Private DNS** is set to Strict hostname mode (port 853 DoT), it bypasses port 53 UDP. NetPulse detects this and shows a quick tip banner.

## Build Instructions
Requires JDK 17+ and Android SDK 35:

```bash
gradle testDebugUnitTest assembleDebug
```

Debug APK output:
`app/build/outputs/apk/debug/app-debug.apk`
