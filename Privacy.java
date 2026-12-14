package app.kindesk;

/** The privacy promises shown inside the app. Keep in step with PRIVACY_POLICY.md. */
final class Privacy {

    private Privacy() {
    }

    static final String SHORT =
            "Your privacy: only the live picture of your screen is sent, only to phones "
                    + "that have your session code, and only while you are sharing. Nothing is "
                    + "saved, nothing goes to the internet, and no files, photos, contacts or "
                    + "messages are copied.";

    static final String TEXT =
            "Kindesk (version 0.8) – privacy policy\n\n"
                    + "1. What is shared\n"
                    + "Only a live picture of your screen, and only after you tap Start sharing "
                    + "and Android's own \"Start now\" button. The helper can also send pointer "
                    + "positions (a dot on your screen). In a meeting, your voice is sent only while "
                    + "your Mic button is on, and your camera picture only while your Camera button is on. "
                    + "Captions (if you turn them on) are made on your phone; only the text is sent. "
                    + "A host or co-host can record the meeting on their Windows computer; everyone then sees REC. "
                    + "Nothing else is sent.\n\n"
                    + "2. Who can see it\n"
                    + "Only phones that type your one-time session code (one helper, or a whole class). "
                    + "You always see how many people are watching. The code is never "
                    + "sent over the network; it is used to lock (encrypt) every picture with "
                    + "128-bit AES-GCM encryption. A phone without the code cannot join "
                    + "or read anything.\n\n"
                    + "3. Where it goes\n"
                    + "On the same Wi-Fi, directly between devices. When someone joins from another "
                    + "network (4G or other Wi-Fi), through the Kindesk internet server. That server "
                    + "only passes along data that is already locked with the room code; it never "
                    + "receives the code, cannot see screens, cameras or voices, and stores nothing. "
                    + "No data goes to any other company.\n\n"
                    + "4. What is stored\n"
                    + "Screens, voices, cameras and chat text are never stored: they are shown and then discarded. "
                    + "On your own device only, Kindesk keeps your scheduled meetings and a meeting history "
                    + "(meeting name, times, names of the people who were there, and counts of chats, hands and polls). "
                    + "You can delete any item or all history at any time. No analytics, no ads, no tracking.\n\n"
                    + "4b. Meeting notes and webinars\n"
                    + "A host or co-host can take meeting notes; everyone then sees NOTES. Notes hold live captions and "
                    + "public chat (never private messages) with a summary made on that device only, saved in its History. "
                    + "In a webinar, attendees cannot talk, share or show a camera, and their questions go only to the speakers.\n\n"
                    + "4a. Optional account\n"
                    + "Only if you sign in. Your email and password never leave your device: the server gets a "
                    + "one-way number and a key made from them. Your schedule and history are locked on your device "
                    + "with your password (AES-256-GCM) before upload, so the server cannot read them. "
                    + "Because of this, a forgotten password cannot be reset. You can delete your account in the app.\n\n"
                    + "5. What is never touched\n"
                    + "Your files, photos, contacts, messages, SMS/OTPs and location. "
                    + "The app does not even ask for these permissions. The microphone and camera are "
                    + "used only in meetings, only while you turn them on. Banking "
                    + "and UPI apps that protect their screens appear black.\n\n"
                    + "6. Remote control\n"
                    + "A phone or computer can be controlled only after its owner taps Allow, only by that one "
                    + "person, and a red bar with Stop stays on its screen the whole time. On a phone this needs the "
                    + "Kindesk remote help switch in Accessibility settings, which you turn on yourself. Banking, UPI, "
                    + "payment and password screens are covered and cannot be touched by the helper. Never allow "
                    + "anyone who says they are from a bank, police, a courier or a company: call 1930 to report fraud.\n\n"
                    + "7. You stay in control\n"
                    + "Android shows a notification for the whole session. Tap Stop in the "
                    + "notification or the app at any time. A new code is made for every "
                    + "session, so old codes stop working.\n\n"
                    + "8. Safety tip\n"
                    + "Only share your code with someone you know and trust, who is with you or "
                    + "on your home Wi-Fi. Never share it with a caller who says they are from "
                    + "a bank, police or a company.";
}
