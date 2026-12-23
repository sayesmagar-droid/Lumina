# Lumina – a Spotify-style music player for Android

A free, offline music player for **music stored on your phone**, built with Kotlin, Jetpack Compose
and Media3 (ExoPlayer). Optimized for the Samsung Galaxy S22 and modern Android (10+).

It recreates the look of the reference screenshot: blurred artwork background that follows the cover,
glass buttons, a big cover with a glass title pill, a karaoke-style lyrics area — and a **physical
swipeable album card** (swipe left = next, right = previous, with finger tracking and spring physics).

No account, no internet permission, no ads. Lumina is **not** connected to Spotify in any way.

---------------------------------------------------------------------------------------------------

## 1. What you need

* A computer (Windows, Mac or Linux) with about 10 GB free disk space
* **Android Studio** (latest stable version) – free: https://developer.android.com/studio
* Your Galaxy S22 and its USB cable (or a way to copy a file to the phone: Google Drive, e-mail, USB…)

## 2. Open the project

1. Unzip `Lumina.zip`. You get a folder called **Lumina**.
2. Start Android Studio → **Open** (on the welcome screen) → choose the **Lumina** folder (the one that contains
   `settings.gradle.kts`) → **OK**. If asked, click **Trust Project**.
3. Wait. The first time, Android Studio downloads Gradle and the libraries. A progress bar at the bottom shows
   "Gradle sync / Indexing". This can take 5–15 minutes. Wait until it says it finished.
4. If you see **"Failed to find Platform SDK … platforms;android-36"** or a yellow bar saying a package is missing,
   click the blue **Install missing SDK package(s)** link, accept the licence and press **Finish**.
   (Or: *Tools → SDK Manager → SDK Platforms →* tick **Android 16 ("Baklava") API 36** → *Apply*.)
5. If Android Studio offers to **upgrade the Android Gradle Plugin**, click **Remind me later** – the project
   already works with the versions it contains.

> Gradle settings you do **not** need to change: everything is already set in `app/build.gradle.kts`,
> `gradle/libs.versions.toml` and `gradle/wrapper/gradle-wrapper.properties`
> (AGP 8.13.2 · Gradle 8.13 · Kotlin 2.2.21 · Compose BOM 2025.12.00 · Media3 1.9.4 · minSdk 29 · targetSdk 36).
> `gradle.properties` already limits memory use so it also works on a laptop with 8 GB of RAM.

## 3. Build the APK

**Debug APK (easiest):**

1. Menu **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
2. When a "APK(s) generated successfully" bubble appears, click **locate**.
   The file is `app/build/outputs/apk/debug/app-debug.apk`.

**Release-style APK (smoother animations – recommended for daily use):**

1. Menu **Build → Select Build Variant…** (or the *Build Variants* tab on the left edge) and set `app` to **release**.
2. **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
3. The file is `app/build/outputs/apk/release/app-release.apk`.
   It is signed automatically with the debug key, so it installs without any extra setup.

Debug builds are slower because Compose runs extra checks. For the real 60 FPS feeling use the **release** APK.

## 4. Install on the Galaxy S22

**Option A – copy the APK (no cable settings needed)**

1. Send `app-debug.apk` (or `app-release.apk`) to the phone: USB cable (*File transfer*), Google Drive, e-mail…
2. On the phone open **My Files** (or Downloads) and tap the APK.
3. If Android says *"For your security, your phone is not allowed to install unknown apps from this source"*:
   tap **Settings**, switch on **Allow from this source**, go back and tap **Install**.
4. If *Play Protect* shows a warning, tap **More details → Install anyway**. (The app is just not published on Google Play.)

**Option B – run directly from Android Studio**

1. On the phone: **Settings → About phone → Software information** → tap **Build number** 7 times (developer mode).
2. **Settings → Developer options → USB debugging** → on.
3. Plug the phone in, accept *"Allow USB debugging?"* on the phone.
4. In Android Studio choose your phone in the device drop-down at the top and press the green **Run ▶** button.

## 5. First start and permissions

1. Open **Lumina**. It asks for permission to **access music and audio** – tap **Allow**. (This is how it finds the
   songs on the phone.) Android 13+ also asks to **send notifications** – tap **Allow** so the playback controls
   show in the notification shade and on the lock screen.
2. If you tapped *Don't allow*: **Settings → Apps → Lumina → Permissions** → *Music and audio* → **Allow** (and
   *Notifications* → Allow). Then open Lumina and press the refresh button.
3. Songs appear in the **Songs** tab. Tap one to play it – the Now Playing screen opens.
4. **Picking music by hand:** press the **+** button (top right of the library) and choose audio files. This works even
   without the music permission.
5. Only *music* is listed (no ringtones, nothing shorter than 30 seconds).

## 6. Using the player

| Do this | What happens |
|---|---|
| Swipe the cover **left** / **right** | Next / previous song. The card follows your finger, the next cover scales up behind it, the colors, title, lyrics and progress bar change with it. |
| Swipe a little and let go | The card springs back, the song does **not** change. |
| **Next / Previous** buttons | The same animation as a finished swipe. |
| Drag the progress bar | Seek. Tap anywhere on the bar to jump. |
| **Heart** | Favorite (saved). Favorites tab = "Liked songs". |
| Shuffle / Repeat | Shuffle re-orders the queue (what you see is what plays). Repeat: off → all → one. |
| `⋯` (top right) | Queue, favorite, playlist, lyrics, **sleep timer**, **playback speed**. |
| Lyrics **expand** button | Full-screen lyrics with mini controls. |
| Down arrow / back gesture | Back to the library; a mini player stays at the bottom. |

**Lyrics:** Lumina does not download lyrics. Open `⋯ → Add or edit lyrics` and paste text or press **Open file…**
to load a `.lrc` or `.txt` file you own. `.lrc` files (lines like `[01:23.45] some words`) scroll and highlight
in time with the music, word by word.

**Queue:** drag the `≡` handle to re-order, tap `×` to remove, tap a row to jump to that song.

---------------------------------------------------------------------------------------------------

## 7. Architecture (why it does not reload when the song changes)

```
 Compose screens ──observe──►  PlayerController  ◄──commands──┐
 (UI only draws)              (StateFlow<PlayerUiState>)       │  MediaController (Media3)
        ▲                              │                       ▼
        │                              └────────────►  PlaybackService  (foreground service)
   DeckState                                           ExoPlayer + MediaSession
 (one number: offset)                                  → notification, lock screen, headset buttons
```

* **PlaybackService** owns ExoPlayer inside a Media3 `MediaSessionService`. Music keeps playing when the app is
  minimized or the screen is locked. The UI never touches ExoPlayer.
* **PlayerController** (app-wide singleton) connects to that session and publishes one immutable `PlayerUiState`.
  Screens can be created and destroyed freely; playback is not affected.
* **The queue is stored in playback order.** "Next" is always `index + 1`, "previous" is `index - 1`.
  Shuffle simply re-orders the queue around the song that is playing (without interrupting it). That is why the
  swipe neighbours, the queue list and the player can never disagree.
* **DeckState** is the heart of the swipe. A single float, `offset`, is written by the finger (1:1, with
  rubber-band resistance past the edge) or by a spring animation. Every moving part — cover cards, title text,
  lyrics, background blend, progress bar, time labels, heart — only *reads* that float inside `graphicsLayer` /
  `drawBehind` blocks, so a swipe causes **no recomposition** and stays at 60 FPS.
* **Commit order:** release → spring animation → swap cards and reset `offset = 0` in one state change
  (nothing visibly moves, so there is no flash) → only then the player is told to skip.
  If the player changes song by itself (notification button, song ended, tap in the queue) the same animation is
  played from the player's side.
* **ArtworkStore** decodes covers off the main thread, caches them, pre-computes a tiny blurred copy and a color
  palette (Palette API). The background is that tiny blurred bitmap scaled up — a cheap, GPU-free blur —
  cross-faded with the next song's while you swipe. Songs without a cover get a generated gradient cover.

### Folder map

```
Lumina/
├─ settings.gradle.kts, build.gradle.kts, gradle.properties
├─ gradle/libs.versions.toml            all library versions in one place
├─ gradle/wrapper/…                     Gradle 8.13 wrapper
└─ app/
   ├─ build.gradle.kts                  Android + Compose + Media3 setup
   └─ src/main/
      ├─ AndroidManifest.xml            permissions + the playback service
      ├─ res/                           theme, launcher icon, notification icon
      └─ java/com/lumina/player/
         ├─ LuminaApp.kt, MainActivity.kt
         ├─ data/       Models, Prefs (favorites/playlists/session), MusicLibrary (scan + import),
         │              ArtworkStore (covers, blur, colors), Lyrics (LRC parser + store)
         ├─ playback/   PlaybackService (ExoPlayer + MediaSession), PlayerController, PlayerUiState
         └─ ui/
            ├─ Theme.kt, Icons.kt, Components.kt (glass look, buttons, sheets), Dialogs.kt, LuminaRoot.kt
            ├─ player/  DeckState (swipe physics), ArtworkDeck (cards, backdrop, gestures),
            │           NowPlayingScreen, LyricsUi, QueueSheet, PlayerSheets
            └─ library/ LibraryScreen
```

## 8. If something goes wrong

| Problem | Fix |
|---|---|
| Sync fails: *"SDK location not found"* | Android Studio → **File → Settings → Languages & Frameworks → Android SDK** and note the path; or just restart Studio and sync again. |
| *"Could not resolve …"* / network errors | Check your internet connection / proxy, then **File → Sync Project with Gradle Files**. |
| *"Unsupported class file major version"* | **File → Settings → Build Tools → Gradle → Gradle JDK** → choose **jbr-21** (or any 17+). |
| Studio runs out of memory | Close other programs; in `gradle.properties` you can raise `org.gradle.jvmargs=-Xmx2048m` to `-Xmx3072m` if you have RAM to spare. |
| Build error in the code | Copy the red error text from the **Build** tab and send it back — it is usually a one-line fix. |
| "App not installed" | Uninstall an older copy of Lumina first (debug and release use the same key here, so this is rare). |
| No songs appear | Allow the music permission (section 5) and press the refresh button, or add files with **+**. |
| No notification controls | Allow notifications for Lumina in the phone's settings. |

Enjoy the music!
