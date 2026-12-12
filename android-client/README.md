# Hebrew TTS for Android (via Home Assistant)

An Android **system text-to-speech engine** that sends text to your Home Assistant TTS
entity (the one already connected to your Hebrew/English Wyoming server) and plays the
result. Because it is a real system engine, anything that speaks through Android's
default TTS can use it, including **Select to Speak**, TalkBack and Chrome "read aloud".

Mixed Hebrew + English works because the server detects the language itself.

## How it works

```
Select text -> Android TTS framework -> this app
   1. split text into sentence-sized chunks
   2. POST  <HA>/api/tts_get_url   -> returns the path of the generated audio
   3. GET   <HA><path>             -> audio file saved to a temp file
   4. decode to PCM, delete the temp file, hand the audio to Android
```

While Android plays chunk N, the app is already fetching chunk N+1, so long text
starts quickly. No third-party libraries are used.

## Build (no Android Studio needed): GitHub builds the APK for you

This folder lives inside the main Hebrew TTS repository as `android-client/`.
The build workflow is at the repo root (`.github/workflows/build-android-apk.yml`),
because GitHub only reads workflows from there.

1. Push to `main`. The workflow starts by itself whenever something inside
   `android-client/` changes. You can also open the **Actions** tab, pick
   **Build Android APK** and press **Run workflow**.
2. When the run finishes (a few minutes), open it and download
   **hebrew-tts-android-apk** from the Artifacts section. Unzip it to get `app-debug.apk`.
3. Copy the APK to the phone and install it (allow "install unknown apps" for your
   file manager or browser if asked). Play Protect may warn about apps outside the Play Store.

The APK contains no secrets. Your Home Assistant address and token are typed into the
app on the phone.

If the log shows `Received status code 429` or `403` from `repo.maven.apache.org`, Maven Central
is rate-limiting GitHub's build machines. The project already tries Google's Maven Central
mirror first and the workflow retries 3 times; if it still fails, use **Re-run all jobs**
later (it can take an hour or more to clear).

If the build fails for another reason, open the failed run, copy the red error lines from the log and
send them over so the code can be fixed.

### Alternative: build locally with Android Studio

Open this folder in Android Studio, let Gradle sync, then
**Build > Build Bundle(s) / APK(s) > Build APK(s)**. The APK is at
`app/build/outputs/apk/debug/app-debug.apk`.

## Configure

Open the **Hebrew TTS (Home Assistant)** app and fill in:

| Field | Where to find it |
|---|---|
| Home Assistant URL | e.g. `http://192.168.1.x:8123` (use your https address when away from home) |
| Long-lived token | HA profile page > Security > Long-lived access tokens > Create token |
| TTS entity ID | HA > Settings > Devices & services > Entities, search `tts.` |
| Language code | `he` (change it if HA rejects it; use whatever worked in your curl test) |

Then tap **Test connection**, then **Speak test**. The speak test uses this engine even
if it is not the default yet.

## Make it the default and use Select to Speak

1. Tap **Open system TTS settings** (or go to Settings > System > Languages & input >
   Text-to-speech output) and choose **Hebrew TTS (Home Assistant)** as the preferred engine.
2. Turn on **Select to Speak** in Settings > Accessibility. Menus differ by manufacturer.
3. Select text anywhere and tap play.

## Limitations

- **Speed and pitch are applied on the phone**, not by the voice model, because Home Assistant
  rejects options its TTS entity doesn't declare, so a speed value can't reach the server.
  The app uses its own Speed/Pitch sliders multiplied by Android's speech-rate and pitch
  settings. Values far from 1.0 (roughly below 0.7 or above 1.6) can sound slightly processed.
- **Needs a connection** to Home Assistant. There is no offline fallback.
- **Small gaps or clicks** between chunks are possible because each chunk is a separate MP3.
- **Cleartext HTTP is allowed** so plain `http://` Home Assistant addresses work. Use
  https when connecting over the internet.
- **The token is stored unencrypted** in the app's private storage. Create a dedicated
  token for this app so you can revoke it independently.
- Untested on real hardware at the time it was written. If something fails, check
  Logcat for the tag `HaTts`.
