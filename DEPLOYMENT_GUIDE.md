# LinkAccess — Production Deployment & Device Verification Guide

## 1. Project & Build Artifacts

- **Updated Debug APK**:
  - `app/build/outputs/apk/debug/app-debug.apk`
  - `/LinkAccess.apk` (project root export copy)
  - `/hosting/downloads/LinkAccess.apk` (Firebase Hosting download path)
- **Application ID**: `com.aistudio.linkaccess.mrxkqp`
- **Debug Signing SHA-256**: `E3:02:47:04:6A:46:D0:2A:03:C3:5F:54:80:64:58:77:2D:C5:AA:DC:44:75:A4:F3:4D:E6:67:E9:F7:11:85:C4`
- **Firebase Project**: `gen-lang-client-0332298454`
- **Firestore Named Database**: `ai-studio-android-linkacce-bee30a7b-5f2d-436e-89a2-ed16fbd322b4`

---

## 2. Hosting, App Links, FCM & TURN Cloud Deployment Commands

Because this build container does not have an authenticated `firebase login` owner session or Blaze billing permissions on `gen-lang-client-0332298454`, run these commands once from your authenticated workstation:

```bash
# 1. Authenticate as project owner
firebase login
firebase use gen-lang-client-0332298454

# 2. Enable required GCP APIs (requires Blaze billing plan for Cloud Functions v2)
gcloud services enable \
  firebasehosting.googleapis.com \
  cloudfunctions.googleapis.com \
  cloudbuild.googleapis.com \
  run.googleapis.com \
  eventarc.googleapis.com \
  fcm.googleapis.com \
  --project=gen-lang-client-0332298454

# 3. Install Cloud Functions dependencies
npm --prefix functions install

# 4. Set TURN server secret & URLs outside the APK
# (Matches static-auth-secret in functions/coturn/turnserver.conf.example)
firebase functions:secrets:set TURN_SHARED_SECRET --project=gen-lang-client-0332298454
# In functions/.env or Firebase Console env config:
# TURN_URLS=turn:turn.yourdomain.com:3478,turns:turn.yourdomain.com:5349

# 5. Deploy Hosting (/pair, /downloads/LinkAccess.apk, /.well-known/assetlinks.json),
#    Cloud Functions (onRemoteSessionRequested + getIceServers), and Firestore Rules:
firebase deploy --only hosting,functions,firestore:rules --project=gen-lang-client-0332298454
```

### Deployed Public URLs (Once `firebase deploy` Completes)
- **Public Pairing Landing Page**: `https://gen-lang-client-0332298454.web.app/pair`
- **Public APK Download URL**: `https://gen-lang-client-0332298454.web.app/downloads/LinkAccess.apk`
- **Android App Links Verification**: `https://gen-lang-client-0332298454.web.app/.well-known/assetlinks.json`
- **Authenticated Ephemeral TURN Endpoint**: `https://us-central1-gen-lang-client-0332298454.cloudfunctions.net/getIceServers`

---

## 3. Coturn Server Setup (`functions/coturn/turnserver.conf.example`)

1. Provision an Ubuntu/Debian VPS with public IPv4 (and TLS cert for `turns:` port `5349`).
2. Install `coturn`: `sudo apt-get update && sudo apt-get install -y coturn`
3. Copy `functions/coturn/turnserver.conf.example` to `/etc/turnserver.conf`, set `static-auth-secret` to the exact same value stored in Firebase Secret `TURN_SHARED_SECRET`, and open ports `3478/udp`, `3478/tcp`, `5349/tcp`, and `49152-65535/udp`.
4. LinkAccess clients fetch time-limited 1-hour HMAC-SHA1 TURN credentials automatically via `TurnCredentialProvider`—end users never enter server hosts or secrets.

---

## 4. Two-Phone Physical Testing Checklist

1. **Public Onboarding & APK Install**:
   - Generate a pairing link on Phone A (`https://gen-lang-client-0332298454.web.app/pair?uid=...&req=...&token=...`).
   - Open on Phone B -> toggle English/Urdu -> tap **Download Android Companion APK** -> accept normal Android APK installation.
   - Confirm **Open LinkAccess App** (or verified App Link after Hosting deploy) opens Pairing Approval, or paste fallback code.
2. **Persistent Registration & Reboot**:
   - Approve pairing on Phone B -> confirm Phone B appears as **Trusted** / **Online** on Phone A.
   - Restart LinkAccess and reboot Phone B; verify pairing remains intact without re-pairing.
3. **FCM Request Alerts & Owner Approval**:
   - Background or swipe-kill LinkAccess on Phone B, then tap **Connect Now** on Phone A.
   - Confirm high-priority FCM notification arrives with **Accept** / **Decline** buttons.
   - Tap **Accept** -> confirm OS `MediaProjection` prompt appears (screen capture NEVER starts silently) -> confirm persistent ongoing foreground notification with **Pause** and **Stop Sharing**.
4. **Remote Control & Protected Screens**:
   - Enable **LinkAccess Remote Control** in Android Accessibility Settings -> test taps, swipes, Back/Home/Recents, and text input.
   - Verify Android banking/lock screens stay black (`FLAG_SECURE` respected) and lock screen is never bypassed.
5. **Network Switch & TURN Diagnostics**:
   - Switch Phone B from Wi-Fi to 4G/5G mobile data mid-session -> verify ICE restart / **Retry Connection** recovery and telemetry badge (`Direct LAN`, `STUN P2P`, or `TURN Relay`).
6. **Device Revocation**:
   - Tap **Revoke** in **Settings -> Security & Audit** -> confirm active/paused/requested sessions transition immediately to `ENDED` and screen sharing stops.
