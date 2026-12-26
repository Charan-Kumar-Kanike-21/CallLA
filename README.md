# VoxCall — Mobile-Installable Voice Call Assistant (PWA)

VoxCall is a Progressive Web App (PWA) designed for mobile installation that announces incoming callers by voice and listens for a customizable spoken command (`answer it` or `answer it <secret code>`) to lift the call.

## What Works Directly in the Browser / Installed PWA
- **Installable on Mobile**: Includes `manifest.webmanifest`, offline-caching `sw.js`, and 192x192 / 512x512 icons.
- **Saved Contact Caller Announcement**: Matches incoming numbers against saved contacts (normalized across country codes/formatting) and announces `"Incoming call from <Name>"` using `SpeechSynthesis`.
- **Unknown Caller Announcement**: For unsaved numbers, extracts the last two digits and announces `"Last two digits <d1> <d2>, unknown user"`.
- **Voice Answer Command & Modifiable Secret Code**: Uses `SpeechRecognition` / `webkitSpeechRecognition` to listen for `"answer it"` (when no code is set) or `"answer it <your code>"` (modifiable or clearable anytime in the **Code** tab).
- **Extra Features**:
  - Phone contact import via Android Chrome Contact Picker API (`navigator.contacts.select`), `.vcf` vCard file import, and manual contact management.
  - Voice decline command (`reject it`), voice mute (`quiet`), repeat announcement settings, speech rate/voice selection, Wake Lock toggle, and Call Log history.

## Important Mobile OS & Browser Limitation
Standard mobile web browsers (Android Chrome, iOS Safari) and PWAs **cannot natively intercept cellular phone calls or tap the OS Answer button** due to operating system security restrictions:
- **On Android**, you can pair this PWA with an automation app (like **MacroDroid** or **Tasker**) using the `?incoming=%CALL_NUMBER%&autostart=1` URL trigger shown in the **Bridge** tab, or package the app with **Capacitor** + a native Android `CallScreeningService` / `InCallService` plugin.
- **On iOS**, Apple does not permit third-party apps or websites to read cellular caller IDs or programmatically answer cellular calls.

## Running & Installing on Mobile
PWAs and the Microphone (`SpeechRecognition`) require **HTTPS** (or `localhost` on the same machine):
1. Serve this folder over HTTPS (e.g., GitHub Pages, Netlify, Vercel, or an HTTPS tunnel) or test locally with:
   ```powershell
   python -m http.server 8080
   ```
2. Open the HTTPS URL on your mobile browser and tap **Install App** (Android Chrome) or **Share → Add to Home Screen** (iOS Safari).
