# Screen Recorder: build plan

Status: milestones 1 to 5 are built, apart from the items still open below. The owner confirmed on the real phone
that the first version records Instagram with sound. Everything after that has only been tested on an emulator.
Target phone: Samsung Galaxy M21 (SM-M215F), Android 12, One UI Core 4.1.

## 1. What we are building

A small app that adds a **Screen recorder** button to the quick settings panel.

1. Swipe down and tap **Screen recorder**.
2. A small card slides up over whatever is open, with a few choices (area, sound, quality, countdown).
3. Tap **Start**. Android asks for permission to record. Tap **Start now**.
4. A 3-2-1 countdown shows. The phone is already usable during it, so the right reel can be lined up.
5. Recording runs while the phone works as normal.
6. Stop by tapping the quick settings button again, tapping **Stop** in the notification, or locking the phone.
7. The video is saved as a normal `.mp4` in `Movies/Screen Recorder`. A notification offers **Share**, **Play** and **Delete**.

### Must have

- Quick settings button that starts and stops recording
- Options card before the countdown
- Countdown: off, 3, 5 or 10 seconds (3 is the default)
- Full screen, or a chosen area of the screen
- Sound from the phone itself, not through the microphone
- Optional microphone, for talking over a video
- Normal use of the phone during recording
- Small floating controls next to the chosen area: move, pause, stop, delete
- A large notification with pause, stop and delete
- A list of all recordings in the app, with trim, cut out a piece, share and delete
- MP4 files that WhatsApp, Gallery and other apps open

### Will not have

Internet access, ads, accounts, tracking, payments, rating pop-ups, or live streaming.

## 2. Limits set by Android

These are not bugs, and the app cannot remove them.

| Limit | What it means | What we do |
|---|---|---|
| Android's own permission box appears for every recording | One extra tap each time | Show it before the countdown so it is never in the video. See section 9 for an optional way to skip it. |
| A recording icon and a notification stay visible | The phone always shows that recording is on | Use the notification for Stop. |
| Some apps block screen capture (banking, Netflix) | Those screens record as black | Nothing. This is a protection we will not try to defeat. |
| An app may refuse to share its sound | The video would be silent | Notice the silence, tell the user, and offer the microphone instead. |
| Anything drawn on screen gets recorded | A floating Stop button would be in full-screen videos | No floating button in full-screen mode. |

**Answered on 24 December 2026:** Instagram allows its sound to be recorded on this phone.

## 3. Choices already made

| Topic | Choice | Reason |
|---|---|---|
| Language | Kotlin with ordinary Android views | Small app, and floating windows are simpler this way than with Compose |
| Folder | `screen-recorder/` | Leaves room for more tools in this repository |
| App ID | `com.drachmacollector.screenrecorder` | Must never change, or updates will not install over the old version |
| Oldest Android supported | 11 (API 30) | Covers the phone even if it was never updated to 12 |
| Target and compile version | API 36 | Avoids "built for an older Android" warnings; newer rules are handled by version checks |
| Build tools | Android Gradle Plugin 9.5.x, Gradle 9.6 or newer, JDK 21, Build Tools 36 | Plugin 9.5 needs at least Gradle 9.6.0 and JDK 17. Newest stable versions on 23 December 2026: plugin 9.5.3, Material 1.14.0, Core 1.20.0, Activity 1.13.1. Confirm they build together with API 36 in milestone 0. |
| Libraries | None in the app so far. Test tools only. | Fewer outside parts means more trust. Add Material Components only if the options card needs it. |
| Video | H.264, 30 frames per second, constant pace | Plays everywhere |
| Sound | AAC, 48 kHz, stereo, 128 kbps | Plays everywhere |

Why not `MediaRecorder`, Android's simple recording tool? It cannot record sound played by other apps,
and it cannot crop. We need `MediaCodec` with a small OpenGL step in the middle.

## 4. How it works

```
Quick settings button
        |
   Options card (transparent screen over the current app)
        |
   Android permission box
        |
   Recording service (foreground, with notification)
        |
   Countdown window, then:

   Screen -> VirtualDisplay -> SurfaceTexture -> OpenGL crop and scale -> H.264 --+
                                                                                 +--> temporary MP4
   Phone sound -> AudioRecord --+                                                |
                                +--> mixer -> AAC -------------------------------+
   Microphone  -> AudioRecord --+

   Stop -> cut the untidy ending -> save to Movies/Screen Recorder -> notification
```

### Files to create

```
screen-recorder/
  settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, gradlew
  app/build.gradle.kts
  app/src/main/AndroidManifest.xml
  app/src/main/java/com/drachmacollector/screenrecorder/
    tile/RecordTileService.kt        quick settings button
    ui/HomeActivity.kt               list of recordings
    ui/PanelActivity.kt              options card and permission box
    ui/AreaPickerView.kt             drag-to-choose area
    ui/EditorActivity.kt             play, trim and cut
    ui/TrimBar.kt                    strip with the two handles
    ui/VideoActions.kt               share and delete
    overlay/OverlayWindow.kt         rules for windows that float above other apps
    overlay/CountdownOverlay.kt      3-2-1 window
    overlay/ControlsOverlay.kt       outline and floating controls
    area/Area.kt, BarPlace.kt        crop maths and where the controls fit
    area/Screen.kt                   real size of the screen
    edit/VideoCutter.kt, Part.kt     cutting without re-encoding
    record/RecorderController.kt     single source of truth for the current state
    record/RecorderService.kt        foreground service
    record/Recording.kt              joins the parts below into one recording
    record/GlRenderer.kt             crops and draws at a steady pace
    record/VideoEncoder.kt           H.264
    record/VideoSize.kt              picks a size the phone supports
    record/SoundRecorder.kt          phone sound and AAC
    record/SoundTimeline.kt          keeps sound in step
    record/Mp4Writer.kt              MediaMuxer wrapper
    record/RecordingClock.kt         shared time, without the pauses
    save/SavedVideos.kt              the list of recordings
    save/VideoSaver.kt               writes to Movies/Screen Recorder
    save/RecordingNotifications.kt   recording and saved notifications
    settings/RecorderSettings.kt     remembers the last choices
  app/src/test/                      fast tests, no phone needed
  app/src/androidTest/               emulator tests
.github/workflows/build.yml          builds, tests and publishes the APK
```

### States

`Idle -> AskingPermission -> CountingDown -> Recording <-> Paused -> Saving -> Idle`

`RecorderController` owns the state. The button, card, service and notification only read it and send
requests to it. Any failure must release everything and return to `Idle` with a plain message.

## 5. Technical details that must be right

### Permissions

`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `FOREGROUND_SERVICE_MICROPHONE`,
`RECORD_AUDIO` (Android requires it even for phone sound), `SYSTEM_ALERT_WINDOW` (countdown and area
outline), and `POST_NOTIFICATIONS` (Android 13 and up only).

**Never add `INTERNET`.** The build must fail if the final app contains any permission outside an
allowed list. Check the merged manifest, because libraries can add permissions silently.

### Quick settings button

- When idle, call `startActivityAndCollapse`. Use the `Intent` version below API 34 and the
  `PendingIntent` version from API 34, where the old one throws an error.
- When recording, a tap stops the recording. Do not open the card.
- If the phone is locked, use `unlockAndRun`.
- Do **not** use `ACTIVE_TILE`. We need `onStartListening`, which signals that the panel was opened.
- `requestAddTileService` only exists from Android 13. On this phone the button is added by hand, so
  the home screen must show how.

### Options card

- Transparent activity, empty `taskAffinity`, left out of recent apps. Closing it must return to the
  exact app that was open.
- Order matters: permission box, then start the service, then `startForeground` with the
  `mediaProjection` type, then `getMediaProjection`, then countdown, then `createVirtualDisplay`.
- Start the service while the card is still visible. Android 12 blocks foreground services started
  from the background.
- Use each permission result once, for one `createVirtualDisplay` call. Android 14 enforces this.
- Register the `MediaProjection` callback before creating the display, and stop cleanly on `onStop`.

### Keeping the phone usable

Android 12 blocks touches that pass through another app's window if that window is more than 80 percent
solid. Get this wrong and taps on Instagram silently stop working.

- Countdown: small centred window, `FLAG_NOT_TOUCHABLE` and `FLAG_NOT_FOCUSABLE`, window alpha 0.75.
- Area outline: exactly **one** window with the same flags and alpha 0.75. The limit applies to the
  *combined* opacity of our windows, so stacked windows can break it.
- Remove the countdown before the area outline appears.
- Full-screen mode has no windows at all while recording.
- To check: filter Logcat for `Untrusted touch due to occlusion`. It must never appear.

### Picture

- Record at the real screen size (1080 x 2340), then crop and scale in OpenGL.
- Android only sends a frame when the screen changes. Redraw the latest frame every 33 ms so still
  screens do not produce broken or oddly timed video.
- Output width and height must be even. Ask the encoder with `isSizeSupported`, and step down to 720
  wide if a size is refused.
- 1080 x 2340 is above the H.264 level 4.2 frame size, so let the encoder choose the level, or use 5.0.

| Quality | Output width, full screen | Bitrate | Approximate size |
|---|---|---|---|
| High (default) | 1080 | 8 Mbps | 60 MB per minute |
| Small file | 720 | 4 Mbps | 30 MB per minute |

For smaller areas, scale the bitrate with the number of pixels, with a floor of 2 Mbps.

### Area selection

- Presets: **Full screen**, **No status bar**, **Custom**. Remember the last custom area.
- Custom shows a box with corner and edge handles over the open app. Minimum size is 160 x 160 pixels.
- Use real screen coordinates that include the status bar, navigation bar and camera cutout. A layout
  offset here is the most likely cause of a shifted crop.
- `Area` turns the box into texture coordinates, taking the `SurfaceTexture` matrix and upside-down
  Y axis into account. Unit test all corners, all edges and all four rotations.
- The size is fixed when recording starts, because an MP4 has one frame size. The *position* can still
  move (milestone 5).

### Sound

- `AudioPlaybackCaptureConfiguration` with `USAGE_MEDIA`, `USAGE_GAME` and `USAGE_UNKNOWN`.
- 48 kHz, 16-bit, stereo. The microphone is mono and copied to both sides.
- When mixing, add the samples and clamp them. Never let the numbers wrap around.
- Use `AudioRecord.getTimestamp` with the monotonic clock, the same clock as the video.
- If capture delivers nothing for a while, write silence so sound and picture stay together.
- If phone sound is completely silent for 5 seconds while `AudioManager.isMusicActive()` is true, say so
  in the saved notification: "This app may block sound recording. Try the microphone."

### A clean ending

Opening the notification panel to stop would leave the panel in the last second of the video.

- Note the time whenever `onStartListening` runs during recording.
- If recording is then stopped from the button or notification, cut the end back to 0.3 seconds before
  that time.
- If that signal is missing on Samsung's version of Android, cut a fixed 1.5 seconds.
- Locking the phone also stops and saves, which gives a clean ending on its own.
- Cut by copying samples into a new MP4 without re-encoding. If it fails, save the uncut video.
  Never lose a recording because of trimming.

### Saving

- Record to the app's private folder first, then copy into `MediaStore` with `IS_PENDING` set until
  complete. No storage permission is needed.
- Name: `Recording_2026-12-23_21-05-10.mp4`. Folder: `Movies/Screen Recorder`.
- Need 500 MB free to start. Stop and save when below 300 MB, because the copy needs room too.
- Delete the private copy only after the saved one opens correctly.

## 6. Look and feel

- One card at the bottom of the screen, about a third of its height. No full-screen menus.
- Four rows: Area, Sound, Quality, Countdown. Then one large **Start** button.
- Choices are remembered, so the usual path is button, Start, Start now.
- Follows the phone's light or dark mode. Rounded corners to match One UI. One accent colour: soft red.
- No welcome tour. First-time setup is a single screen with three switches and a short guide.

## 7. Milestones

Each step is at least one commit, pushed to `main` straight away. Example messages are in quotes.

### Milestone 0: an empty app that installs

- [x] Allow `dl.google.com` in the cloud environment. Google's Android tools and libraries come from there.
- [x] Create the project and pin exact versions. "Add an empty screen recorder app"
- [x] Ignore keys, builds and videos in Git. "Keep private files out of the project"
- [x] Build and test on GitHub after each push. "Build the app automatically on GitHub"
- [x] Fail the build on any unexpected permission. "Stop the build if the app asks for internet access"
- [x] Create one permanent signing key, kept outside Git (section 8). "Sign the app so updates install properly"
- [ ] (Set up, waits for the owner to add the two secrets from section 8.) Publish the APK as a GitHub release. "Publish the app file after each build"

**Done when:** the APK installs on the phone, and a second build installs over it without uninstalling.

### Milestone 1: prove the risky parts

- [x] Quick settings button. "Add the quick settings button"
- [x] Permission box and recording service. "Ask Android for permission to record"
- [x] Full-screen video. "Record the full screen to a video file"
- [x] Phone sound. "Record sound from the phone"
- [x] Sound and picture in step. "Keep sound and video in sync"
- [x] Save to the phone. "Save videos to the Movies folder"

**Done when, on the real phone:** a 60-second Instagram reel is recorded with picture and sound, scrolling
works normally throughout, and the file plays in Gallery and sends through WhatsApp.
**Emulator result, 24 December 2026:** colours correct in all four corners, sound present, sound and picture end
58 ms apart. The emulator managed 720 x 1520 at about 16 frames per second because it has no video hardware.
Speed, 1080 quality, Instagram and the button itself still need the real phone.
**If Instagram's sound is blocked:** stop, tell the owner, and make the microphone the fallback before going on.

### Milestone 2: card and countdown

- [x] Options card. "Add the options card"
- [x] Remember choices. "Remember the last used options"
- [x] Countdown. "Add the 3-2-1 countdown before recording"
- [x] Quality choice. "Add a smaller file size option"
- [ ] Microphone choice. "Add an option to record the microphone"

**Done when:** the countdown never appears in a video, and the app underneath can be scrolled during it.

### Milestone 3: stopping, saving and sharing

- [x] Stop from the button, notification or lock key. "Add three easy ways to stop recording"
- [x] Cut the ending. "Remove the notification panel from the end of videos"
- [x] Saved notification. "Add share, play and delete after saving"
- [x] Silent sound warning. "Warn when an app blocks sound recording"

**Done when:** ten recordings stopped from the panel never show the panel at the end.

### Milestone 4: choose an area

- [x] Crop maths and tests. "Add the maths for cropping the screen"
- [x] Cropped video. "Record only part of the screen"
- [x] Area picker. "Let the user drag to choose an area"
- [ ] No status bar preset. "Add an option to hide the status bar"
- [x] Area outline. "Show a thin outline around the recorded area"

**Done when:** the saved picture matches the box to within 2 pixels on every side, and the outline is not in it.

### Added at the owner's request: recordings list and editor

- [x] List of recordings when the app opens, newest first
- [x] Trim: keep only the chosen part
- [x] Cut out: remove a piece from the middle
- [x] Save as a new video, or replace the original
- [x] Share and delete

Edits copy the video without re-encoding, so they are quick and lose no quality. A part can only begin on a
complete picture. New recordings have one every half second, and the handle jumps to the exact spot.

**Emulator results, 24 December 2026:** crop exact to the pixel, no outline in the video, taps reach the app
underneath, a 4 second pause left no gap, sound and picture within 40 ms after pausing and cutting.

### Milestone 5: move and pause

- [x] Move the box while recording, with a small handle outside the area. "Allow the area to be moved while recording"
- [x] If there is no room outside the area, hide the handle and keep the position fixed.
- [x] Pause and resume from the notification. "Add pause and resume"

**Done when:** a recording with three pauses has no gaps, jumps or drift between sound and picture.

### Milestone 6: make it dependable

- [ ] Rotation: resize the display and fit the picture inside the original frame. "Handle turning the phone sideways"
- [ ] Low storage. "Stop safely when storage is nearly full"
- [ ] Phone calls and changing headphones or Bluetooth. "Keep recording when headphones change"
- [ ] Clean up after a crash. "Clean up unfinished recordings"
- [ ] Guide for turning off Samsung battery limits for this app. "Explain how to stop Samsung closing the app"

**Done when:** a 30-minute recording finishes with sound and picture less than 0.1 seconds apart.

### Milestone 7: finish

- [ ] Icon, setup screen, light and dark mode. "Add the app icon and setup screen"
- [ ] How to add the button. "Show how to add the quick settings button"
- [ ] Simple README with install steps. "Add install instructions"
- [ ] Review the whole app and remove unused code. "Tidy up unused code"

## 8. Building, signing and installing

**Building.** GitHub Actions builds the app after each push. It is free for public repositories.

**Signing.** Android only installs an update if it is signed with the same key as the installed version.

1. Claude creates one key and gives it to the owner as a private file. It never goes into Git.
2. The owner adds two secrets under Settings > Secrets and variables > Actions in the GitHub repository:
   `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`. This works from the phone's browser.
3. The owner keeps a backup of the file. If it is lost, the app must be uninstalled once. Saved videos stay.

**Installing on the phone.**

1. Open the repository's Releases page on the phone and download the APK.
2. Open it. When asked, allow the browser to install unknown apps, then go back and tap Install.
3. If Play Protect warns that it does not know the app, choose to install anyway. The warning is expected for a
   home-made app.
4. Open Screen Recorder and turn on the three permissions it shows.
5. Swipe down twice, tap the three dots, tap **Edit buttons**, and drag **Screen recorder** into the panel.

**Google's new install rules.** Google is expanding developer verification to all countries during 2027.
After it reaches this phone, installing or updating an unregistered app will need one of these, all free:

- a limited distribution account, meant for students and hobbyists (up to 50 devices, no government ID)
- Google's "advanced flow" on the phone, a one-time setup with a 24-hour wait
- installing with ADB from a computer

Nothing is needed for now. The app ID and signing key must stay the same so registration stays simple later.

## 9. Optional: skip Android's permission box

With a computer, this may be possible once for this app only:

`adb shell appops set com.drachmacollector.screenrecorder PROJECT_MEDIA allow`

It is a known workaround, not an official feature, and is untested on this phone. The trade-off is that the app
could then record without asking. Undo it by running the same command with `default` instead of `allow`.
The app must work fully without it.

## 10. Testing

**Fast tests on every push:** crop maths, sound mixing, clock and pauses, end trimming times, file names,
state changes, storage limits.

**Emulator tests on GitHub (Android 12):** use the command from section 9 to skip the permission box. Show a
test screen with coloured corners and play a steady tone, then record it. Check
the size, length, frame pace, corner colours, and that sound is present. The cloud workspace cannot run an
emulator itself, so these run only on GitHub.

**Real phone checklist.** Only the owner can do these, and an emulator cannot replace them:

- [ ] Instagram reel, with sound
- [ ] YouTube video, with sound
- [ ] Phone volume at zero: is sound still recorded?
- [ ] Bluetooth earphones connected
- [ ] Scrolling, typing, Back, Home and switching apps while recording
- [ ] Incoming call during recording
- [ ] Custom area over a reel
- [ ] Send a finished video through WhatsApp
- [ ] 30-minute recording, checking heat and battery

## 11. Main risks

| Risk | How likely | Plan |
|---|---|---|
| Taps blocked by our own windows | Medium | Follow the opacity rules in section 5 and check Logcat. |
| Samsung closes the app during long recordings | Medium | Foreground service, plus the battery guide. |
| Samsung does not report the panel opening | Medium | Cut a fixed 1.5 seconds instead. |
| Crop is slightly shifted | Medium | Unit tests and the coloured corner test. |
| Phone slows down while recording | Low | The video encoder is hardware. Offer the 720 option. |

## 12. Open questions for the owner

Work can start with these defaults.

1. **Area while recording.** Default: choose the area first, then be able to move it, but not resize it, while recording.
2. **"Art style" controls.** Default: read as the shape and size of the recorded area.
3. **Android version.** Default: Android 12. Check in Settings > About phone > Software information.

## 13. Sources

- [Media projection](https://developer.android.com/media/grow/media-projection)
- [Capturing video and playback sound](https://developer.android.com/media/platform/av-capture)
- [Quick settings tiles](https://developer.android.com/develop/ui/views/quicksettings-tiles)
- [Android 12 changes, including blocked touches](https://developer.android.com/about/versions/12/behavior-changes-all)
- [Android Gradle Plugin versions](https://developer.android.com/build/releases/gradle-plugin)
- [Android developer verification](https://developer.android.com/developer-verification)
- [Galaxy M21 Android 12 update](https://www.xda-developers.com/samsung-galaxy-m21-one-ui-4-1-android-12-update/)
