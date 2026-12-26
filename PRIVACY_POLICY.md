# Privacy Policy — NetPulse

**Effective date:** December 26, 2026  
**Developer:** faisalrashed143-tech  
**Contact / Source:** https://github.com/faisalrashed143-tech/NetPulse

## Overview
NetPulse is a lightweight Android utility designed to monitor network stability and optimize DNS lookup responsiveness on your device. **We do not collect, store, sell, or share any personal data.**

## How `VpnService` Is Used
NetPulse uses Android's built-in `VpnService` API strictly **on your device** as a local DNS-only split tunnel (`10.10.0.1/32`):
- **Only DNS lookup packets (UDP port 53)** are routed through the local tunnel.
- All other network traffic (websites, video streaming, calls, messaging, downloads, games) bypasses the tunnel completely and travels directly over your Wi-Fi or mobile carrier.
- NetPulse does **not** operate remote VPN servers and does **not** reroute or manipulate your app traffic for advertising or monetization.
- DNS queries are forwarded solely to the DNS resolver **you choose** (Cloudflare `1.1.1.1`, Google `8.8.8.8`, Quad9 `9.9.9.9`, AdGuard `94.140.14.14`, or a custom IPv4 DNS address you enter). Those third-party resolvers handle queries under their own privacy policies.
- An optional in-memory LRU DNS cache (maximum 256 records, 30s–5m TTL) stays strictly in your device RAM and is cleared when you disconnect or flush cache.

## Data Collection & Sharing
- **Personal data collected:** None
- **Browsing history or DNS logs stored on disk / servers:** None
- **Analytics, crash trackers, or advertising SDKs:** None
- **Third-party data sharing:** None

## Permissions Explained
- `INTERNET` & `ACCESS_NETWORK_STATE`: Forward DNS queries to your chosen resolver and run lightweight TCP reachability checks.
- `ACCESS_WIFI_STATE`: Read local Wi-Fi signal strength (`dBm`) for display on your device.
- `READ_PHONE_STATE` (optional): Display cellular generation (`5G`, `4G LTE`, `3G`, `2G`). Not used to read phone numbers, IMEI, or call state.
- `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_SPECIAL_USE`: Keep the local DNS tunnel running reliably with a silent persistent notification and Disconnect button.
- `POST_NOTIFICATIONS` (optional, Android 13+): Show the silent connection status notification.
- `RECEIVE_BOOT_COMPLETED`: Restart the local DNS tunnel after reboot only if you enabled **Auto-Connect Mode** and previously accepted the in-app disclosure.

## User Control & Consent
- Before activating `VpnService`, NetPulse displays a standalone in-app disclosure and requires your explicit **I Agree & Continue** consent.
- You can stop the tunnel anytime inside the app or from the persistent notification, or revoke VPN access in Android Settings.
- Uninstalling NetPulse immediately removes all local preferences.

## Changes
Updates to this policy will be published at this repository URL with a revised effective date.
