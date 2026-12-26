# Google Play Store Publishing Checklist — NetPulse (v1.1.0)

This project is already updated for **Google Play requirements (2026)**:
- `compileSdk = 36` & `targetSdk = 36` (**Android 16**)
- Restricted `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` permission **removed**
- Standalone in-app **`VpnService` Prominent Disclosure & Consent dialog** (English + Roman Urdu)
- Pure Kotlin (zero native `.so` libraries → ready for **16 KB page size** requirement)
- Automated **`.aab` (Android App Bundle)** + `.apk` builds via GitHub Actions

---

## 1. Enable Free Privacy Policy URL (GitHub Pages)
1. Go to **GitHub Repo → Settings → Pages**.
2. Source: **Deploy from a branch** → Branch: `main` → Folder: **`/docs`** → **Save**.
3. Your live Privacy Policy URL will be:
   `https://faisalrashed143-tech.github.io/NetPulse/`

## 2. Create a Private Release Upload Keystore (Run on PC once)
Google Play requires an `.aab` signed with **your own private key** (not the default debug key):

```bash
keytool -genkeypair -v -keystore netpulse-upload.jks -alias netpulse -keyalg RSA -keysize 2048 -validity 10000
```

Keep `netpulse-upload.jks` and passwords backed up safely (never commit `.jks` to GitHub!).

To let **GitHub Actions** sign your Play Store `.aab` automatically, add these 4 secrets under **Repo → Settings → Secrets and variables → Actions**:
- `RELEASE_KEYSTORE_BASE64`: base64 contents of `netpulse-upload.jks` (`base64 -w0 netpulse-upload.jks`)
- `RELEASE_STORE_PASSWORD`: your keystore password
- `RELEASE_KEY_ALIAS`: `netpulse`
- `RELEASE_KEY_PASSWORD`: your key password

Once added, push a tag (e.g. `v1.1.1`) and download the signed **`NetPulse-release.aab`** from GitHub Releases!

## 3. Google Play Console Declarations (Copy-Paste Ready)

### A. `VpnService` Policy Declaration
- **Core functionality:** Local DNS-only optimization (`10.10.0.1/32` split route, UDP port 53 only) for faster lookup responsiveness and primary/secondary DNS fallback on unstable mobile networks.
- **Remote VPN server?** **No.** Regular app traffic bypasses the tunnel completely.
- **Data collected / monetized via VPN?** **No.** Zero logging, zero ads, zero traffic redirection.
- **In-app prominent disclosure:** Shown before requesting `VpnService.prepare()` with explicit **I Agree & Continue** consent.

### B. `FOREGROUND_SERVICE_SPECIAL_USE` Justification
> Keeps the user-initiated local DNS-only `VpnService` tunnel active with a silent persistent notification and quick Disconnect action, ensuring reliable DNS caching and automatic secondary DNS fallback across weak mobile network handoffs.

### C. Data Safety Form
- Does your app collect or share any user data types? **No.**
- Does your app use encryption / local-only processing? **Yes (no data sent to developer servers).**

### D. Honest Store Listing Text (Avoid Policy Rejection)
- **Title:** `NetPulse: Fast DNS & Net Monitor`
- **Short description:** `Local Fast DNS cache, ping test & low-battery network stability monitor.`
- **Important:** Do **not** claim "signal booster", "double 4G/5G speed", or "hack tower signal".

## 4. Store Assets Needed
- App icon: `512 × 512` PNG
- Feature graphic: `1024 × 500` PNG
- Phone screenshots: at least 2 screenshots (main dashboard, DNS speed test, settings)

## 5. Personal Developer Account Testing Rule
- New personal Google Play Console accounts must run a **Closed Test** with at least **12 real testers opted in continuously for 14 days** before applying for Production access.
