# VoxCall for Android

VoxCall is a native Android 10+ phone app. Android Telecom delivers incoming calls to the default Phone app. The web simulator is separate and has its own settings. No automation app, web server or account is required for the Android version.

## Set up your phone

1. Install the signed VoxCall APK on your Android phone. This is a development build for testing. If Android presents an install warning, review the source and requested access before proceeding.
2. Open **VoxCall → Set up calling**. Choose **VoxCall** as the default **Phone app**. This changes which app shows real incoming and ongoing calls. Leave your old phone app installed.
3. Allow phone access, microphone and notifications. Contacts are optional and let the app announce saved names. Unknown calls use the final two digits. Hidden numbers get a generic announcement. Enable lock-screen calls if Android offers that option.
4. For touch-free controls after a call connects, review **Hands-free access**. If appropriate, enable **VoxCall hands-free controls** in Android Accessibility. Android may restrict this option for sideloaded apps. If access is unavailable, leave it off and use call buttons.
5. Return to VoxCall and turn **Assistant on**. Wait for **Ready · microphone idle** before leaving the app. The ongoing notification shows that voice control is armed. Reopen VoxCall and turn it on again after a restart or if Android stops the service.
6. Test with another phone while VoxCall is in the background. After the name announcement, say **answer it**. The app requests speakerphone when the call connects. Keep the phone away from your ear when testing.

## Commands

| When | Say | Effect |
| --- | --- | --- |
| Ringing | answer it | Answer the call as audio and request speakerphone |
| Ringing | reject it | Decline the call |
| Ringing | quiet | Silence ringing and the announcement |
| Connected | on speaker | Route the call to the loudspeaker |
| Connected | off speaker | Use a wired headset, earpiece or available Bluetooth device |
| Connected | mute | Mute your outgoing microphone |
| Connected | unmute | Restore your outgoing microphone |
| Connected | hold call | Put the call on hold if supported by the carrier |
| Held | resume call | Resume the call |
| Connected or held | end call | Hang up |

Choose **Settings → Edit commands and code**. For example, replace **off speaker** with **off** and tap **Save**. Use English words the offline model recognizes. Speak digits individually. Set a prefix such as **hey phone** for in-call commands and an optional spoken code after the answer phrase. An answer code of **27** means you say **answer it two seven**. The prefix applies to in-call commands only.

Short phrases can trigger unintentionally. Voice control recognizes phrases, not the identity of a speaker. Nearby people and the other caller on loudspeaker may trigger actions. For greater privacy, use distinctive phrases and switch off listening during sensitive conversations. A spoken code is saved in the app’s private settings. Avoid reusing a PIN or password.

## Controls and limitations

- Expand the call notification or the VoxCall assistant notification for the assistant switch, speaker, mute and call controls. Switching the assistant off stops its voice features without hanging up. Android still routes calls to the default Phone app.
- To return to the original phone app, turn the assistant off and choose **Settings → Default phone app**. Turn off the optional accessibility service in Android Settings as well.
- Caller announcements use the phone’s text-to-speech engine. Check that an English voice is installed. The app respects silent and vibrate modes. During call waiting, the app avoids speaking another caller’s name into the ongoing conversation.
- Android prioritizes call audio. Some devices silence microphone input during calls or while muted even with hands-free access enabled. If a command is missed, use the notification or call screen. Headset routing, call waiting, hold and full-screen notifications depend on available hardware and system policy.
- Keep the call notification channel enabled. Force-stopping the app stops background assistance. The microphone only opens during ringing or supported active or held calls. The local Vosk model does not send audio to a server or write recordings. The optional service cannot read screen contents or perform gestures.
- Recent calls are local to VoxCall, limited to 50 entries. Clear them from **Recents**. Disabling history stops new entries. Web and Android histories are independent.
- Use the system phone app if you need carrier-specific calling features. Android handles emergency calling through its preinstalled dialer. Do not test with emergency numbers.

## Build

Open the `android` directory in Android Studio with JDK 17, Android SDK Platform 36 and Build Tools 36.0.0. On Windows, from that directory run

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

The debug APK appears in `app/build/outputs/apk/debug/`. The first build downloads Gradle, Maven dependencies and the 41 MB Vosk small English 0.15 model. The build checks the model’s SHA-256 before extracting it into generated assets. To prefetch manually, place the original archive at `app/build/vosk-model-small-en-us-0.15.zip`. The Android app itself has no Internet permission.

Use your own protected signing key before distributing a release. Installing an APK signed by a different key generally requires uninstalling the earlier build, which removes its local settings and history. Switch your default Phone app back before uninstalling.

## Architecture and references

- Android binds [InCallService](https://developer.android.com/reference/android/telecom/InCallService) for calls. PhoneService tracks call state, requests speaker routing after activation, and ignores notification actions for expired calls.
- VoiceService runs as an explicitly activated [microphone foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#microphone). HandsFreeAccess is an optional accessibility service for touch-free control during calls, subject to [Android audio input sharing](https://developer.android.com/media/platform/sharing-audio-input#voice_call_ordinary_app).
- Vosk Android 0.3.75, JNA 5.18.1 and [Vosk small US English 0.15](https://alphacephei.com/vosk/models) are used under Apache 2.0. Notices are under `app/src/main/assets/licenses`.

