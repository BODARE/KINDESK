# Kindesk – Privacy Policy

Version 1.0 · Last updated: 28 December 2026

Kindesk is published by **Trivon Group India Pvt Ltd** ("we"). Kindesk lets one phone or computer show its screen
live to another, hold meetings, and let a person you trust help you. We built it so that your data stays yours.
This policy covers the Kindesk apps for Android and Windows, the browser page and the Kindesk server.

**In short:** screens, voices, cameras, chat and files are locked on your device and never stored by us. We do
not sell data, show ads or use trackers. The only things our server keeps are: an optional locked account box,
your plan, anonymous usage counts (you can switch these off), and short-lived locked Scam Radar alerts. AI
features, which you choose to use, send their text or document to our AI provider to make the answer.

## 1. What is shared
Only a live picture of your screen, and only after you tap **Start sharing** and then Android's own
**Start now** button. The helper can send pointer positions, which appear as a dot on your screen.
In a meeting, your voice is sent only while your **Mic** button is on, and your camera picture only while
your **Camera** button is on. Nothing else is sent.

## 2. Who can see it
Only phones that type your one-time session code: one helper, or a whole class. You always see how many people are watching. The code itself is never sent over the network.
It is used to lock (encrypt) every picture with 128-bit AES-GCM encryption. A phone without the code
cannot join, and cannot read anything it might capture from the network.

## 3. Where your data goes
- **Same Wi-Fi:** directly from device to device. Nothing goes to the internet.
- **Different networks (4G, other Wi-Fi):** through the **Kindesk internet server**. The server only passes
  along data that is already locked with the room code. It never receives the code (only a one-way "room
  number" made from it), so it cannot see screens, cameras or voices, and cannot send control commands.
  It stores nothing and keeps no recordings.
- The app contains **no third-party libraries, no advertising, no ads SDKs and no trackers**. We never sell data
  or use it for ads. The only other company that can receive anything is our AI provider, and only when you use an
  AI feature (section 4b).

## 4. What is stored
Screens, cameras, voices and chat text are **never stored**: each picture is shown and then discarded.

**On your own device only**, Kindesk keeps:
- your **scheduled meetings** (title, time, length, repeat, note, meeting code);
- your **meeting history**: meeting name, start and end time, the names of the people who were there with the
  time each was first and last seen, and the number of chat messages, raised hands and polls. Never what was said,
  shown or written.

You can delete one meeting, one history entry or all history at any time. History is limited to the last 500 meetings.

## 4a. Optional Kindesk account
You do not need an account. If you sign in, your schedule and history stay the same on your phone and computer:
- Your **email and password never leave your device.** The server receives only a one-way number made from the
  email and a sign-in key made from the password (PBKDF2, 120,000 rounds), which it hashes again with its own salt.
- Your schedule and history are **locked on your device** with a second key made from your password
  (AES-256-GCM) before they are uploaded. The server stores a locked box it cannot open.
- The server keeps no emails, names, IP addresses or meeting content. Sign-ins expire after 90 days.
- Because nobody else can open your data, **a forgotten password cannot be reset.** Your data stays on your devices;
  make a new account to sync again.
- **Delete my account** (in the app, needs your password) removes the account and its locked box from the server.
The viewer's screen blocks screenshots and recent-apps previews of the shared picture.
App backup is switched off.

## 4b. AI features (only when you use them)
Kindesk's AI tools (AI minutes, Ask AI, translated captions and the document reader) are optional. When you use
one, the text it needs (meeting-note text, your question, the caption to translate) or the document you picked
is sent over an encrypted connection to the Kindesk server, which passes it to our AI provider,
**Sarvam AI** (India), to make the answer. The answer comes back to you. Kindesk does not store this text, the
document or the answer on its server; it only counts how many AI credits were used. AI answers can be wrong:
check names, numbers and anything important.

## 4c. Usage counts and problem reports ("Help improve Kindesk")
To find bugs and to know which phones need fixes, the app sends counts to the Kindesk server when it opens:
- a **random app id** (made on your device, not your name, number, email or Google id);
- the app version, Android or Windows version, phone brand and model, app language and your plan;
- how many times features were used (for example "chat 3", "meeting 25 minutes"), and how remote help went on
  this phone (asked, worked, refused, switch off, stopped by the phone's battery saver, private screen).

These are **counts only**: never what was said, shown, typed or sent, never who you met, never room codes,
contacts or location. If you have an account, your plan is linked to your account number. Switch this off any
time in **Profile → Help improve Kindesk**; counts collected before stay as totals. On our current server these
counts are deleted whenever the server restarts; on a paid server they are kept for up to 24 months.

## 4d. Scam Radar family alerts
If you turn on Scam Radar, a warning (for example "someone asked to control this phone during a call") can be sent
to people in your Kindesk circle. The alert is locked on your phone with your circle's private code, so the
server cannot read it or tell whom it is for. It waits on the server for at most 24 hours, and is deleted as soon
as it is picked up.

## 4e. Plans and payments
Your plan (Free, Care, Pro, Institution), its end date and your AI credits are stored on the server with your app
id or account number. When paid plans open in the app, payments will be made through **Google Play** (and its
payment options). We will not see your card or UPI details. For an Institution plan bought directly from us, we
keep the organisation name, contact email and the invoice, as Indian tax law requires.

## 5. What is never touched
Your files, photos, contacts, messages, SMS/OTPs, call logs and location.
The app does not ask for these permissions. The microphone and camera are used only in meetings, only while you turn them on. Banking and UPI apps that protect their screens appear black.

## Recording and captions
- **Recording** happens only on the Windows computer of a host or co-host who presses **Record**. The video is
  saved on that computer only (in *Videos → Kindesk recordings*); nothing is uploaded. Everyone in the meeting
  sees a **REC** notice while recording is on. Only record people who agree to it.
- **Captions** are made on the speaker's own phone with Android's on-device speech recognition (Android 13+),
  only while their microphone and captions are on. No sound is sent anywhere for captions; only the caption text
  goes to the people in the same meeting room.
- **Breakout rooms:** screens, cameras, voices, chat and captions stay inside each room.

## Joining from a web browser
- The browser page locks everything with the meeting code inside your browser, just like the apps; the code is in
  the part of the link after `#`, which browsers never send to the server.
- Your browser asks before using the camera, microphone or screen, and they are used only while you turn them on.
- The browser page is delivered by the Kindesk server. If you need the strongest protection, use the apps, which
  do not depend on a page from the server.

## Webinars and meeting notes
- **Webinar:** attendees cannot talk, share or show a camera; their questions go only to the host and panelists.
  Attendees see the speakers and a count, not each other's names.
- **Meeting notes** are made only on the device of the host or co-host who turns them on, and everyone sees
  **NOTES**. They contain final live captions and public chat (never private messages), with a summary worked out on
  that device. No cloud service or AI company receives them. They are saved in that person's History and can be
  deleted there.

## 6. Permissions the app asks for, and why
| Permission | Why |
|---|---|
| Screen capture (asked every time) | To show your screen to the helper |
| Network (Internet) | To send the encrypted picture to the other phone on your Wi-Fi/hotspot |
| Notifications | To show "Kindesk is sharing your screen" with a Stop button |
| Display over other apps (optional) | To show the helper's pointer dot |
| Microphone (meetings only) | To send your voice while your Mic button is on |
| Camera (meetings only) | To send your camera picture while your Camera button is on |
| Run at startup | So reminders for scheduled meetings still work after the phone restarts |
| Kindesk remote help (Accessibility service, optional) | Only for remote help: see section 7 |
| Run in background (foreground service) | To keep screen sharing, the microphone and camera running during a meeting or help, always with a notification |

## 7. Remote control (remote help)
A phone or a Windows computer can be controlled only after its owner taps **Allow**, only by the one person
they allowed, and a red bar with **Stop** stays on its screen the whole time. Control ends automatically if
either side leaves or screen sharing stops.

On Android phones:
- Control needs the **Kindesk remote help** switch under Settings → Accessibility, which only the owner can turn
  on. Kindesk uses it only to carry out the allowed helper's taps, swipes and typing, to show the red bar, and to
  notice banking, payment and password screens. It does not read or keep messages or screen content.
- The **Allow** button waits 3 seconds and shows a scam warning, so nobody is rushed.
- On **banking, UPI and payment apps, and any screen with a password or PIN box**, the shared picture is covered
  and the helper's taps and typing are ignored. Kindesk never types into password boxes.
- After **Stop**, the owner is asked whether the helper was genuine. **Report and remove** takes them out of the
  session and notes it in History. To report fraud in India, call **1930** or visit **cybercrime.gov.in**.

## 8. You stay in control
Android shows a notification for the whole session. Tap **Stop sharing** in the notification or in the app
at any time. A new code is made for every session, so old codes stop working. In a class, viewers can
only watch: they cannot point at or control your screen.

## 9. Safety tip
Only share your code with someone you know and trust. Never share it with a caller who says they are
from a bank, the police, a telecom company or a government office.

## 10. Children
Kindesk is not made for children under 13. Children may use it in a class run by their school or with a parent.
We do not knowingly collect any personal information from children.

## 11. Deleting your data
- **On your device:** Profile → Delete everything on this phone, or uninstall the app.
- **Your account:** in the app, Profile → Delete my account, or on the web at
  https://kindesk.onrender.com/delete-account. This removes your account and its locked box from the server at once.
- **Usage counts:** switch off Help improve Kindesk. To remove past counts for your app id, write to us.

## 12. Security
All screens, voices, cameras, chat and files are locked with AES-GCM before they leave your device. Connections to
the server use HTTPS. Account passwords never leave your device. No system is perfect: if we learn of a breach that
affects you, we will tell you and the authorities as Indian law requires.

## 13. Changes
If we change this policy, the new version and date appear here and in the app before the change takes effect.

## 14. Contact and grievance officer
Trivon Group India Pvt Ltd · Email: the support email shown on the Kindesk Play Store listing. As required by Indian law, our Grievance Officer will reply within 30 days. To report fraud in India,
call **1930** or visit **cybercrime.gov.in**.
