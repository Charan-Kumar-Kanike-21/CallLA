# VoxCall — Android phone app and web simulator

**For real phone calls**, use the [native Android app](android/README.md). It uses Android Telecom, offline command recognition, caller announcements and in-call notifications. It requires Android 10 or newer and the default Phone role. Configure voice phrases separately in the Android app.

**For simulation**, open the web app. It announces callers and listens for a customizable spoken command (`answer it` or `answer it <code>`) inside the browser.

## What Works Directly in the Browser / Installed PWA
- **Installable on Mobile**: Includes `manifest.webmanifest`, offline-caching `sw.js`, and 192x192 / 512x512 icons.
- **Saved Contact Caller Announcement**: Matches incoming numbers against saved contacts (normalized across country codes/formatting) and announces `"Incoming call from <Name>"` using `SpeechSynthesis`.
- **Unknown Caller Announcement**: For unsaved numbers, extracts the last two digits and announces `"Last two digits <d1> <d2>, unknown user"`.
- **Voice commands** use `SpeechRecognition` or `webkitSpeechRecognition`. The default commands are `answer it`, `reject it`, and `quiet`. To change a phrase or add a spoken code, open **Settings** and choose **Save settings**.
- **Extra Features**:
  - Phone contact import via Android Chrome Contact Picker API (`navigator.contacts.select`), `.vcf` vCard file import, and manual contact management.
  - Voice decline command (`reject it`), voice mute (`quiet`), repeat announcement settings, speech rate/voice selection, Wake Lock toggle, and Call Log history.

## Trying VoxCall

Use the **Assistant on/off** switch beside **Call assistant** to control voice features. It starts on and remembers your choice. Switching off stops the microphone, chimes, and spoken announcements immediately. Manual controls still work. The microphone stays off in standby.

1. In **Assistant**, enter a number, open the dial pad, or choose **Saved contact** or **Unknown caller**.
2. When the call rings, use the buttons or say a command. **Test microphone** checks spoken commands without starting a call.
3. To repeat a simulation, open **History** and select the call button next to an entry.

In **Settings**, enable **Keep screen awake during calls** to request a wake lock while the assistant handles a call. The app releases it when the call ends or you switch the assistant off. An unanswered call launched by the Android bridge expires after 60 seconds to stop unattended listening. Refreshing the page doesn’t replay it.

The moon button switches to dark mode. The browser stores the theme, contacts, settings (including the optional spoken code), and the last 50 calls locally. Use a unique spoken code and avoid reusing a password or PIN. The interface works offline after the first successful load. Voice recognition may require a network connection.

## Important Mobile OS & Browser Limitation
Standard mobile web browsers (Android Chrome, iOS Safari) and PWAs **cannot natively intercept cellular phone calls or tap the OS Answer button** due to operating system security restrictions:
- **On Android**, the native app receives calls directly through `InCallService`. The optional `?incoming=%CALL_NUMBER%&autostart=1` browser automation in **Bridge** is for announcements and simulations only. Avoid enabling both paths for the same call.
- **On iOS**, Apple does not permit third-party apps or websites to read cellular caller IDs or programmatically answer cellular calls.

## Running & Installing on Mobile
PWAs and the Microphone (`SpeechRecognition`) require **HTTPS** (or `localhost` on the same machine):
1. Serve this folder over HTTPS (e.g., GitHub Pages, Netlify, Vercel, or an HTTPS tunnel) or test locally with:
   ```powershell
   python -m http.server 8080
   ```
2. Open the HTTPS URL on your mobile browser and tap **Install App** (Android Chrome) or **Share → Add to Home Screen** (iOS Safari).

The bundled Inter typeface is distributed under the [SIL Open Font License](./fonts/OFL.txt).
