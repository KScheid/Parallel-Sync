<img src="app/src/main/res/drawable/img_bridgeline_icon.png" alt="Parallel app icon" width="120" />

# Parallel

Two-phone SMS chat, call history, notification history, and remote phone control for Android, with no server to host. Message and notification content is encrypted on your phone before it syncs. Some details, including the phone numbers you text, are not (see [What's encrypted](#whats-encrypted)). Built with Firebase Firestore and Jetpack Compose.

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2FKScheid%2FParallel-Sync">
  <img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="54" />
</a>

## Features

- **Two-Phone SMS Chat:** Dedicated chat threads per phone number. Queue replies from anywhere and send them as regular carrier SMS through the phone that holds your SIM.
- **Notification History Sorted by App:** Captures notifications via Android's `NotificationListenerService`, groups history alphabetically by app, and lets you toggle syncing ON/OFF per app.
- **Flexible Sync Roles:** Configure each device independently as **Send Only**, **Receive Only**, or **Two-Way Sync**.
- **Remote Device Control:** View live battery, charging, network, and ringer status; remotely trigger SMS inbox sync, ring the phone to locate it, or switch ringer modes (`Normal`, `Vibrate`, `Silent`).
- **AES-256-GCM Encryption + Password Manager Support:** Generate a high-entropy key, save it to your device's default password manager, and autofill it on your second phone.
- **System Dark Mode:** Material 3 light & dark themes following Android's system dark mode by default.

## What's encrypted

Parallel encrypts the items below with AES-256-GCM on your phone, using a key made from your passphrase. The app doesn't send the passphrase to Firebase, but it's saved in the app's data on your phone, so Android's own backup may include it.

**Encrypted before it syncs:**

- Message text and chat previews
- Contact names
- Notification titles and text
- Names and phone numbers in call history

**Not encrypted by the app:**

- The phone numbers in your text chats
- Which app each notification came from
- When messages, calls and notifications happened, plus call type and length
- Device details such as phone name, model, battery level and network type
- Remote commands and their results

Firebase still protects the unencrypted items in transit and at rest, and the included Firestore rules limit them to your own account. But whoever runs the Firebase project can see them. Texts also travel over the carrier network as normal SMS, which is not end-to-end encrypted.

## Built with AI

This app was built with AI tools:

- **Google AI Studio (Gemini):** the Android app itself.
- **Claude (Anthropic):** the app icon, the automated build and release setup, and parts of this README.

I made Parallel for my own phones, but you're welcome to use it if it's useful to you. A few things to know first:

- It's a personal project, provided as is, with no promise of support or updates.
- The code hasn't had an independent security review. Parallel can read and send SMS and read your notifications, so look through the code and decide whether you're comfortable with that.
- The APKs in **Releases** sync through my Firebase project. To keep everything under your own control, build the app with your own Firebase project.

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
