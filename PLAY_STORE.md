# Kindesk: publishing kit (Google Play, Windows, iPhone)

Everything Kindesk needs for the stores, ready to copy. Steps marked **(you)** need your accounts.

## 1. Before the first upload

| Step | Status |
|---|---|
| App targets Android 16 (API 36), the level Google Play requires for new apps | Done (build workflow) |
| Play Store file: `Kindesk-PlayStore.aab` in every GitHub Release | Done |
| Fixed signing key so updates install over old versions | **(you)** add the 4 secrets from `KINDESK-SIGNING-KEY-README.txt` to GitHub, then run the build again |
| Privacy policy web page | Done: `https://trustlink-relay.onrender.com/privacy` (after the server is deployed) |
| Account deletion web page (required for apps with accounts) | Done: `https://trustlink-relay.onrender.com/delete-account` |
| Store graphics | Done: `store/app-icon-512.png`, `store/feature-graphic-1024x500.png` |
| Phone screenshots (2–8) | **(you)** take them on a real phone: home, meeting, Get help, Allow screen |
| Google Play developer account | **(you)** one-time US$25 at play.google.com/console |

## 2. Store listing

**App name:** Kindesk – Meetings & Remote Help

**Short description (max 80 characters):**
Free private meetings, screen sharing and safe remote help for family.

**Short description, Hindi:** मुफ़्त निजी मीटिंग, स्क्रीन शेयर और परिवार के लिए सुरक्षित रिमोट मदद।

**Short description, Marathi:** मोफत खाजगी मीटिंग, स्क्रीन शेअर आणि कुटुंबासाठी सुरक्षित रिमोट मदत.

**Full description:**

Kindesk is a free, private meeting and remote-help app made in India.

• Meetings like Zoom: voice, screen sharing, camera, chat, raise hand, polls, whiteboard, breakout rooms and live captions.
• Join with a link or code, on mobile data or any Wi-Fi. No address, no sign-up needed to join.
• Remote help: a family member can help you by controlling your phone, only after you tap Allow. A red bar with Stop stays on screen the whole time.
• Safe by design: banking, UPI and password screens are hidden and cannot be touched by a helper; a scam warning appears before you allow anyone; report and remove in one tap.
• Big meetings and webinars, scheduled meetings with reminders, attendance reports and private meeting notes.
• Private: everything is locked with the meeting code before it leaves your phone. The Kindesk server cannot see your screen, voice or chat. No ads, no tracking.
• English, हिंदी and मराठी.

Never allow anyone who calls saying they are from a bank, police, a courier or a phone company. Report cyber fraud: 1930.

**Category:** Communication · **Contact email:** (your email) · **Privacy policy URL:** `https://trustlink-relay.onrender.com/privacy`

## 3. App content answers (Play Console → App content)

| Question | Answer |
|---|---|
| Ads | No ads |
| Target audience | 18 and over (do not select children's age groups) |
| Content rating | Communication app; users can talk and share; no violence or gambling |
| Government / financial / health app | No |
| Account deletion URL | `https://trustlink-relay.onrender.com/delete-account` (also in the app: Account → Delete my account) |

**Data safety form:**

| Data | Collected? | Notes to enter |
|---|---|---|
| Email address | No | The email never leaves the phone; only a one-way number made from it is sent |
| Name (display name in meetings) | Yes, not stored on the server | Shared with people in the same meeting only; encrypted in transit |
| Audio, photos/video (camera, screen) | Yes, not stored | Shared live with meeting members only, end-to-end encrypted; never saved on the server |
| Messages (chat) | Yes, not stored | Shared with meeting members only, end-to-end encrypted |
| App activity: meeting history, schedule | Optional (account) | Encrypted on the phone before upload; the server cannot read it |
| Location, contacts, files, SMS | No | Not accessed |
| Data encrypted in transit | Yes | |
| Users can request deletion | Yes | In the app and on the deletion web page |
| Data shared with third parties | No | |

## 4. Sensitive permissions: declarations to submit

**Accessibility API (Kindesk remote help).** Google asks why the app uses it, plus a short video.

> Kindesk uses the Accessibility API only for remote help that the phone's owner starts. When a family member or
> other helper the owner chose asks to control the phone, Kindesk shows the helper's name and the owner must tap
> Allow (with a scam warning and a 3-second wait). The service then performs the helper's taps, swipes and typing,
> shows a red "<name> is controlling your phone – Stop" bar over every app, and detects banking, payment and
> password screens to hide them and block input there. It does not collect, store or share screen content or
> personal data, and it does not act without the owner's permission for each session.
>
> isAccessibilityTool: false. The service is off until the user switches it on under Settings → Accessibility.

**Video for the declaration (record on a phone, 30–60 seconds):** Get help → code → helper taps Control →
Allow dialog with warning → helper taps on the phone → red bar → Stop → "Was this someone you know?".

**Foreground service types:**
- `mediaProjection`: screen sharing the user starts with Android's own "Start now" prompt; a notification with Stop shows while sharing.
- `microphone`: meeting voice while the Mic button is on.
- `camera`: meeting camera while the Camera button is on.

## 5. Release steps (you)

1. Add the signing secrets to GitHub (section 1) and run the build.
2. Play Console → Create app → fill sections 2–4.
3. Testing → **Internal testing** → upload `Kindesk-PlayStore.aab` from the newest GitHub Release → add your own
   Gmail as a tester → install from the Play link and try everything.
4. New personal developer accounts must run a **closed test with at least 12 testers for 14 days** before
   production: invite family, friends and colleagues.
5. Production → Create release → upload the same `.aab` → Send for review.

## 6. Windows

- `Kindesk-Setup.exe` (installer with Start menu and desktop shortcut) and `Kindesk-Windows.zip` are in each Release.
- Windows SmartScreen shows "unknown publisher" until the installer is signed with a code-signing certificate
  (paid, about ₹15,000–30,000 a year). Users can click **More info → Run anyway** meanwhile.
- Microsoft Store listing is possible later with the same installer.

## 7. iPhone and iPad

- **Now:** iPhone users join in Safari at `https://trustlink-relay.onrender.com/web` and can tap
  **Share → Add to Home Screen** to get a Kindesk icon. Camera, microphone, chat and polls work; iPhones cannot share
  their screen from a browser.
- **A real App Store app** needs a separate iOS app (Swift), a Mac with Xcode and an Apple Developer account
  (US$99 a year). Remote control of iPhones is not allowed by Apple for any app, so iPhones can only be helped by
  watching their shared screen.
