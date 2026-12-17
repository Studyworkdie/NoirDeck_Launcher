# NoirDeck Launcher

Android launcher prototype for Motorola Edge 50 Fusion / Android 16.

## Build a test APK with GitHub Actions
1. Create a GitHub repository and upload the contents of this folder (including `.github`).
2. Open the repository's **Actions** tab.
3. Run **Build NoirDeck APK** (or push to `main`).
4. Open the completed workflow run and download the `NoirDeck-debug-apk` artifact.
5. Extract `app-debug.apk` and install it on the phone. Android may ask you to allow installation from the browser/files app.
6. Press Home and select **NoirDeck** as the default Home app.

## Prototype limitations
This is an installable launcher prototype with a dark editorial dashboard and an app index. Weather, news and market panels are visual placeholders and do not yet fetch live data. The debug APK is intended for local testing, not Play Store distribution.
