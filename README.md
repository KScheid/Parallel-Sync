# Parallel

Serverless, end-to-end encrypted two-phone SMS chat, per-app notification history, and remote phone control for Android—powered by Firebase Firestore and Jetpack Compose.

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22com.aistudio.bridgeline.kxvmqr%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2FKScheid%2FParallel-%22%2C%22author%22%3A%22KScheid%22%2C%22name%22%3A%22Parallel%22%7D">
  <img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="54" />
</a>

> **Using a Private Repo with Obtainium?** You can keep this repository private. Create a **Fine-grained Personal Access Token** in GitHub (**Settings → Developer settings → Personal access tokens**) with **Contents: Read-only** access for `Parallel-`, paste it into Obtainium under **Settings → Source-specific → GitHub Personal Access Token**, and then tap the badge above.

## Features

- **Encrypted Two-Phone SMS Chat:** Dedicated chat threads per phone number. Queue encrypted replies from anywhere and transmit real carrier SMS through your SIM-hosting phone.
- **Notification History Sorted by App:** Captures notifications via Android's `NotificationListenerService`, groups history alphabetically by app, and lets you toggle syncing ON/OFF per app.
- **Flexible Sync Roles:** Configure each device independently as **Send Only**, **Receive Only**, or **Two-Way Sync**.
- **Remote Device Control:** View live battery, charging, network, and ringer status; remotely trigger SMS inbox sync, ring the phone to locate it, or switch ringer modes (`Normal`, `Vibrate`, `Silent`).
- **AES-256-GCM Encryption + Password Manager Support:** Generate a high-entropy key, save it to your device's default password manager, and autofill it on your second phone.
- **System Dark Mode:** Material 3 light & dark themes following Android's system dark mode by default.

## Installation (Sideload / Obtainium)

Because direct SMS reading/sending permissions are restricted from standard Google Play distribution, install Parallel by sideloading the APK from **Releases** (or tracking this repo with **Obtainium**):

1. Download the newest `Parallel-v<version>.apk` from the **Releases** page (or tap **Get it on Obtainium** above).
2. Install the APK on both phones.
3. Sign in with the same **Google account** on both phones.
4. On the first phone, generate or enter an encryption key (and save it to your password manager). On the second phone, fill the exact same key from your password manager.
5. Grant **SMS**, **Notification Access**, and **Notifications** permissions on the device hosting your SIM.

## Building APKs on GitHub Actions

This repository includes `.github/workflows/build-apk.yml`, which builds the APK and publishes a new numbered release (`v1.0.<run number>`) on every push to `main`. Release notes are made from the commit messages since the previous release.

To build by hand, use **Actions → Build Parallel APK → Run workflow**. Don't use **Re-run jobs** on an old run: it rebuilds that run's old code.

Before running the workflow, add these two **Repository Secrets** in **Settings → Secrets and variables → Actions**:

- `DEBUG_KEYSTORE_BASE64`: Base64-encoded debug signing keystore (keeps the SHA-1 consistent for Google Sign-In).
- `GOOGLE_SERVICES_JSON`: Your Firebase `app/google-services.json` configuration.

Under **Settings → Actions → General → Workflow permissions**, ensure **Read and write permissions** is enabled.
