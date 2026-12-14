# Kindesk (version 1.0)

Private screen sharing, camera, meetings and remote help for **Android phones and Windows computers**,
on the same Wi-Fi **or from any network** (4G, other Wi-Fi). Everything is encrypted with a one-time room code.

## What it can do
| Feature | Android app | Windows app |
|---|---|---|
| Create or join a meeting with a link or code (mobile data or any Wi-Fi) | Yes | Yes |
| See everyone's screens and cameras; gallery and speaker views; active speaker highlight | Yes | Yes (+ side-by-side, full screen) |
| Share screen / camera / voice | Yes / Yes / Yes | Yes / not yet / Yes |
| Chat (everyone or private) | Yes | Yes |
| Raise hand, reactions | Yes | Yes |
| Participants list | Yes | Yes |
| Host and co-host controls: mute, mute all, remove, make co-host, stop sharing, lower hands | Yes | Yes |
| Meeting security: lock meeting, waiting room (admit / deny), chat and share limits | Yes | Yes |
| Polls (host starts, everyone votes, live results) | Yes | Yes |
| Shared whiteboard | Yes | Yes |
| Record the meeting (saved as a video on this computer; everyone sees REC) | Sees REC notice | Yes (host / co-host) |
| Live captions | Makes captions of your speech (Android 13+, on the phone) and shows everyone's | Shows everyone's |
| Breakout rooms (open, auto-split, move people, visit, message all rooms, close) | Yes (host / co-host) | Yes (host / co-host) |
| Control a Windows computer after its owner clicks Allow | Tap, drag, type | Full mouse + keyboard |
| **Remote help on phones:** control another phone (tap, swipe, type, Back/Home/Apps) after its owner taps Allow; red Stop bar; banking/UPI/password screens hidden | Yes (help and be helped) | Yes (help a phone with mouse and keyboard) |
| One helper, many phones: see everyone's phone as tiles and take over one at a time | Yes | Yes |
| Schedule meetings (fixed link to send in advance, repeat daily / weekdays / weekly, reminder 10 min before) | Yes (notification) | Yes (while the app is open) |
| Meeting history and reports (attendance, time, chats; summary of the last 30 days; export) | Yes (share as CSV) | Yes (save CSV for Excel) |
| Optional account: same schedule and history on phone and PC, end-to-end locked | Yes | Yes |
| Join from a web browser with no app (camera, mic, screen share, chat, polls) | Also works in phone browsers | Yes: gives a PC its camera |
| Big meetings: up to 300 people (the server copies each picture to everyone) | Yes | Yes |
| Webinar mode: host and panelists on stage, up to 1,000 watching, questions to the speakers | Yes | Yes |
| Meeting notes: captions and public chat saved on the host's device with a summary (topics, decisions, action items, questions) | Yes | Yes |

## Step 1 (once): start the free Kindesk server on Render
1. Go to **render.com** → sign up with your **GitHub** account (free plan).
2. **New → Blueprint** → choose this repository → **Apply** (builds in about 3–5 minutes).
3. The service is named **trustlink-relay**, so its address should be `https://trustlink-relay.onrender.com`,
   which is already built into the apps: nobody has to type it. Open it in a browser: it should say
   "Kindesk relay is running". (If Render gives a different address, put it in `Room.DEFAULT_SERVER`.)

Free-plan notes: the server sleeps after 15 minutes without use and takes up to a minute to wake up.
The free plan has limited monthly data: fine for testing, not for large classes.
Accounts: the free plan has no permanent disk, so the server forgets accounts when it restarts. The apps notice
this and quietly re-create the account and upload their copy again (every signed-in device keeps all the data).
For a permanent store, use a paid Render plan with a disk and set `KINDESK_DATA` to the disk folder.

## Step 2: get the apps
**Download from GitHub:** https://github.com/BODARE/kinet/releases/latest (newest build; the invite-link page
also sends people without the app here).
- **Kindesk.apk** for Android phones.
- **Kindesk-Setup.exe** for Windows (installs with a Start menu shortcut), or **Kindesk-Windows.zip** → unzip → **Kindesk.exe**.
- **Kindesk-PlayStore.aab** is the file for Google Play.
- **iPhone / iPad:** open `https://trustlink-relay.onrender.com/web` in Safari → Share → Add to Home Screen.

## How to use
Works on **mobile data or any Wi-Fi**: no IP address and no Wi-Fi setup needed.
1. **Create meeting** → the app makes a **meeting link** and a **code**. On a phone the share menu opens so
   you can send the link on WhatsApp, SMS or email. On a PC click **Copy invite link**.
2. **Joining on a phone:** tap the link → **Open in Kindesk app** → you join automatically.
   Or open Kindesk → **Meetings** → paste the link or type the code → **Join meeting**.
3. **Joining on a PC:** open Kindesk → paste the link or type the code → **Join meeting**.
4. In the meeting: **Mic**, **Camera** (phones), **Share screen**, tap a tile to see it big,
   **Request control** for a PC (its owner must click **Allow**).

5. **Schedule, history & account** (home screen): **+ Schedule a meeting** → pick the time → send the invitation.
   At the time, tap **Start** (or the reminder) to open the meeting with the same link. **History** shows who came
   and for how long. **Account** is optional: sign in on your phone and your PC to keep both the same.

6. **No app?** The invite link has **Join in this browser**: type your name and join from Chrome, Edge or
   Firefox on a PC or phone. A PC can turn its webcam on this way.
7. **Big audience:** the host picks **Webinar** (More menu on phones). Make speakers **panelists** from People.
8. **Meeting notes:** a host or co-host picks **Notes**; everyone sees NOTES. Notes and the summary are saved in
   History on that device. Speech is noted when speakers turn on captions.

9. **Get help (family controls this phone):** on the phone that needs help, tap **Get help** on the home screen.
   The first time, switch on **Kindesk remote help** in Accessibility settings (the app shows how). Read the code
   to your helper. The helper joins, opens your screen and taps **Control**; you tap **Allow**. Tap **Stop** on the
   red bar to end it.
10. **Help many phones:** create a meeting, everyone joins and shares their screen; tap a phone's tile and **Control**.

11. **Language:** on the home screen tap **Language** and pick English, हिंदी or मराठी.

**Publishing:** see `PLAY_STORE.md` for the Play Store, Windows installer and iPhone steps.

## Limits of version 1.0
- An internet connection (mobile data or Wi-Fi) is needed on every device.
- Windows cannot send its camera yet (it can see everyone else's).
- Invite links open the app on Android; on Windows, paste the link into Join.
- Over the internet, everything passes through the server, so speed depends on the server and your connection.
- Up to 300 people per meeting and 1,000 in a webinar, but the free server's 5 GB a month is used up quickly by
  big classes: use a paid server (Render Starter or a VPS) for real big meetings.
- The Windows app itself still has no camera: join from the browser on that PC to show the webcam.
- Recording and notes stay on the host's own device (no cloud recording, no cloud AI): this keeps meetings private.
- Remote help on a phone needs its Accessibility switch turned on once; Play Store listing will need Google's
  Accessibility declaration (the GitHub APK works now).
- Windows reminders only appear while Kindesk is open. A forgotten account password cannot be reset (by design).

## Privacy
See `PRIVACY_POLICY.md` (also inside the app). The internet server only passes along locked data and never
sees the room code; nothing is recorded or stored; mic and camera only while you turn them on; computers can
be controlled only after Allow.

## Technical notes
- Plain Java, no third-party libraries. Android: `minSdk 26`, `targetSdk 34`. Windows: Java Swing packaged with
  `jpackage`. Server: `KindeskRelay.java` (WebSocket, `Dockerfile` + `render.yaml`).
- Meetings: one device runs the hub; members connect directly (TCP 47810) or through the relay (WebSocket).
  All meeting messages are AES-GCM sealed with a key derived from the room code; the relay sees only a PBKDF2
  room id and sealed bytes.
- Accounts: `KindeskAccounts.java` on the server (`/api/signup`, `/api/login`, `/api/vault`, `/api/logout`,
  `/api/delete`); `Account.java` and `Planner.java` in the apps. The server stores only an email hash, a salted
  verifier and one AES-GCM-locked box per account.
- Files are kept flat in the repository; the workflow sorts them into folders and builds the APK and the
  Windows app, then attaches both to a Release.
