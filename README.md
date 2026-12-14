# Kindesk (version 0.6 – Scheduled meetings)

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
| Control a Windows computer after its owner clicks Allow | Tap to click | Full mouse + keyboard |
| Schedule meetings (fixed link to send in advance, repeat daily / weekdays / weekly, reminder 10 min before) | Yes (notification) | Yes (while the app is open) |
| Meeting history and reports (attendance, time, chats; summary of the last 30 days; export) | Yes (share as CSV) | Yes (save CSV for Excel) |
| Optional account: same schedule and history on phone and PC, end-to-end locked | Yes | Yes |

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
- **Kindesk.apk** for Android (uninstall the old version first).
- **Kindesk-Windows.zip** → unzip → **Kindesk.exe**.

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

## Limits of version 0.6
- An internet connection (mobile data or Wi-Fi) is needed on every device.
- Windows cannot send its camera yet (it can see everyone else's).
- Invite links open the app on Android; on Windows, paste the link into Join.
- Over the internet, everything passes through the server, so speed depends on the server and your connection.
- Up to 50 people per meeting; with many people, pictures update 2–3 times a second.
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
