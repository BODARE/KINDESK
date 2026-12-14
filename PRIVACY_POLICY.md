# Kindesk – Privacy Policy

Version 0.8 (test version: remote help on phones) · Last updated: 14 December 2026

Kindesk lets one phone show its screen live to another phone, so that a person you trust can help you.
We built it so that your data stays yours.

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
- The app contains **no third-party libraries, no analytics, no ads and no trackers**. No data goes to any
  other company.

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

## 10. Contact
[Your name / email for privacy questions]
