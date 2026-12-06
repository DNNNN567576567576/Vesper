# Vesper

Vesper is a private pixel-art notebook for Android and Windows. It is dark, purple and a little eerie: your notes live in a living brain, your daily habits are candles, your goals are moons.

There is no account, no server, no ads and no analytics. Everything stays on your device unless you turn on sync, and sync is end-to-end encrypted through your own Google Drive.

## Download

Get both from the [latest release](../../releases/latest).

- **Android:** `Vesper-3.5.7.apk`. Needs Android 8.0 or newer. Open it on your phone and, if asked, allow installing apps from your browser or file manager. A newer version installs over an older one and keeps your data.
- **Windows:** `Vesper-3.5.7.msi`. Run it to install. Windows may show a SmartScreen "unknown publisher" warning because the installer isn't code-signed: click "More info", then "Run anyway".

## What's inside

**Brain** is the heart of the app: one big main brain you can pan and zoom.

- **Notes** grow around it, with a title, text and an optional link. Sort them into groups and move them between brains.
- **Pinned board** under the main brain keeps the notes you want in sight.
- **Search** finds any note and flies the map to it.
- **Share into Vesper** (Android): send text from other apps and pick where to keep it.

Small brains inside it:

- **Tasks:** one lantern per thing to do.
- **Learn:** goals as moons circling the brain; a goal you haven't touched in a while slowly dims.
- **Daily:** one candle per habit. Light it when done; all go dark again at midnight. Stats show how your days went.
- **Bible:** a canvas of cards (people and things) joined by labelled lines, for family trees and stories. It also has a Bible reader: Genesis (KJV) is built in, and the Georgian text is your own copy, not bundled with the app.
- **Vault heart** (Android): backup and restore.

Tabs:

- **Grimoire:** a private feed of text, photos and videos. It stays on the device it was made on and is not synced.
- **Moons:** a moon-phase calendar. Open a day to see which Daily candles you lit, and fix past days if you need to.
- **Alarms** (Android only): one-time or repeating, with a history of the ones that rang.
- **Calc:** a small pixel calculator.

**Daily widget** (Android): a home-screen widget showing your Daily candles and how many are done today. Tap it to open the Daily card.

**Android vs Windows:** Alarms, the widget, backups and share-into-Vesper are Android only. Everything else works on both.

## Sync between phone and PC

Sync is optional and off until you turn it on. Vesper then keeps your phone and PC in step through a hidden app folder in **your own** Google Drive:

- Everything is encrypted on your device with a passphrase you choose before it is uploaded. Neither Google nor anyone else can read it, and the passphrase is never stored or sent anywhere.
- Vesper only gets its own hidden folder (the `drive.appdata` permission) and can't see your other Drive files.
- If two devices edit the same note at once, you get both versions instead of losing one.

## Privacy

Vesper collects nothing and sends nothing to its developer. The only notifications it shows are ringing alarms. See [PRIVACY.md](PRIVACY.md).

## Build from source

You need JDK 17 or newer and the Android SDK.

```sh
./gradlew :app:testDebugUnitTest      # tests
./gradlew :app:assembleDebug          # debug APK in app/build/outputs/apk/debug
./gradlew :desktopApp:run             # run the Windows desktop app
```

A release build (`:app:assembleRelease`) is signed with your own key from `keystore.properties`, which is never committed. Google Drive sync in a self-built app needs your own Google OAuth client.

The code is Kotlin with Compose Multiplatform:

```
shared/       the app itself: UI, database (Room) and the encrypted sync engine
app/          the Android shell: alarms, backups, Google sign-in
desktopApp/   the Windows shell
```

The bundled pixel fonts are used under their open font licenses, see [licenses/](licenses). Vesper's code is under the [MIT license](LICENSE).
