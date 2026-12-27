# VoxCall 1.1 for Android

VoxCall handles cellular calls as the default Phone app on Android 10 or newer. The web simulator has separate settings and cannot take real calls. This is a signed development build for personal testing.

## Set up an Android 14 phone

1. Install **VoxCall-Android-1.1.apk** over the earlier VoxCall APK. Open the installed app. Keep the original system Phone app installed.
2. Tap **Choose Phone app**. Select **VoxCall**, then tap **Set as default**. If the chooser stays closed, tap **Open Default apps → Phone app → VoxCall**. If Settings still omits VoxCall, check that you opened the APK in the same personal profile as your SIM and that the device allows changing the default dialer. The app cannot assign itself this role.
3. Check **Settings → Android settings** in VoxCall. Confirm **Default Phone app · VoxCall**. Android can grant microphone, notifications, contacts and outgoing call access together with the role. Grant any missing microphone or notification access with **Allow**. Contacts let the app announce saved names. Enable lock-screen calls if required.
4. Under **Settings → Voice & announcements**, select **Language**. Use **Play a sample** and **Test a command**. For Telugu, Hindi, Tamil or Kannada, follow the voice setup below.
5. Turn on **Listen during active calls** and **Start answered calls on speaker**. For hands-free control during a connected call, open **Hands-free access**. Review the Android disclosure and enable **VoxCall hands-free controls** under installed or downloaded accessibility services if you need that feature. The optional service cannot read the screen or tap apps. Some phones restrict accessibility for downloaded APKs. Keep manual call controls available.
6. Turn on the **Assistant** switch. Wait for **Ready · microphone idle**, then leave VoxCall in the background. If Android stops the service or the phone restarts, open VoxCall and turn it on again.
7. Use a second phone to test a regular call. Keep the phone away from your ear. After the announcement say your answer phrase, check the loudspeaker, and test mute and hang-up. Never use an emergency number for testing.

## Voice setup

The interface stays in English. Voice language changes caller announcements, suggested commands and digit pronunciation. Each language keeps its own phrases, in-call prefix and spoken answer code. Existing English preferences stay in place.

- **Announcements** need an installed local voice for the selected language. If the sample is unavailable, open **Voice settings** and install that language through the Android text-to-speech engine. Return to VoxCall to check again. When a voice is missing, the app skips the announcement so you can still answer. Silent mode, vibrate, Do Not Disturb and a second incoming call can also suppress speech.
- **English commands** use the bundled Vosk model. For the other four languages, **Check voice & teach phrases** checks the phone’s on-device speech engine on Android 13 and newer. If Android offers a download, install the speech pack, then open the check again. Test each phrase. Engine support varies, including whether the engine accepts supplied audio.
- **Teach your phrases** works offline without a recognition pack. Tap **Teach** beside each desired command and repeat the displayed phrase twice in a quiet room. Pause for the second prompt. Include your prefix and spoken code when prompted. Once you teach the first command, **only the taught commands** work in that language. Start with Answer, Decline, Mute, Unmute, Speaker on and Speaker off. With an in-call prefix, also teach **Decline in call**. Use **Relearn** if necessary. Test from the same distance you expect to use during calls. Noise or competing speech can cause missed or incorrect matches.
- Choose **Use Android speech** to return to a compatible installed pack or **Delete patterns** to erase that language’s saved examples. A phrase change clears its previous patterns. Voice tests never operate a call and stop when a real call arrives.

| Language | Answer | Decline or end | Mute | Unmute |
| --- | --- | --- | --- | --- |
| English | answer it | decline or reject it | mute | unmute |
| తెలుగు · Telugu | కాల్ ఎత్తు | వద్దు | మ్యూట్ చేయి | అన్‌మ్యూట్ చేయి |
| हिन्दी · Hindi | फ़ोन उठाओ | मना करो | म्यूट करो | अनम्यूट करो |
| தமிழ் · Tamil | அழைப்பை எடு | வேண்டாம் | மியூட் செய் | அன்மியூட் செய் |
| ಕನ್ನಡ · Kannada | ಕರೆ ಸ್ವೀಕರಿಸು | ಬೇಡ | ಮ್ಯೂಟ್ ಮಾಡು | ಅನ್‌ಮ್ಯೂಟ್ ಮಾಡು |

## Commands and privacy

While ringing, say **quiet** to silence the ringtone, **answer it** to answer on speaker, or **decline** to reject. Once connected say **on speaker**, **off speaker**, **mute**, **unmute**, **hold call**, **resume call**, **end call**, **decline** or **reject it**. Decline also hangs up a held call. Route and hold options depend on your phone and carrier.

Choose **Settings → Edit commands and code** to replace any phrase, including changing **off speaker** to **off**. Both default English decline phrases are replaced when you customize Decline. Use different phrases for actions that can happen at the same time. For an in-call prefix of **hey phone**, say **hey phone mute**. For a code of **27**, say **answer it two seven**.

Nearby voices and the other caller on speaker can trigger actions. Use a distinctive in-call prefix, avoid short common words and never reuse a PIN or password. Phrase matching cannot confirm who spoke. The spoken code is stored in private settings. Taught commands store acoustic patterns on your device. Raw audio is used in memory and discarded. The app has no Internet permission.

## During a call

- Expand the VoxCall notifications for **Assistant off/on**, **Mute/Unmute**, speaker and end-call controls. Switching off the assistant stops speech features and keeps the call connected.
- The microphone opens for ringing, enabled in-call controls or an explicit voice test. The assistant switches to the connected commands after pickup. It retries temporary microphone errors and checks for audio returning when Android blocks input. Try **Retry microphone** on the call screen if needed.
- **Mic blocked** means the system is supplying silence or refusing the microphone. Check hands-free access. Some phones block input even with access enabled. Muting can silence both the caller’s audio input and the assistant. If that happens, tap **Unmute** in the notification or on the call screen. Listening can resume once Android restores input.
- Keep call notifications enabled. To restore your old Phone app, turn off the assistant, go to **Settings → Choose Phone app** and select your preferred dialer under Android Default apps. Disable the optional accessibility service if you no longer need it.
- Recent calls are local to VoxCall, limited to 50 entries. Clear them from **Recents**. Disabling history stops new entries. Android handles emergency calling through its preinstalled dialer.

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

- For local language packs see [Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer), [audio input for recognition](https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_AUDIO_SOURCE) and [Android text-to-speech](https://developer.android.com/reference/android/speech/tts/TextToSpeech). The custom phrase matcher compares two local examples with band-limited dynamic time warping.

