package app.kindesk;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Kindesk in English, Hindi and Marathi.
 *
 * Every text is written in English in the code and looked up here. A text with no translation
 * stays in English. "{name}" and "{code}" are filled in by the caller.
 */
final class Lang {

    static final String[] CODES = {"en", "hi", "mr"};
    static final String[] NAMES = {"English", "हिंदी", "मराठी"};

    private static volatile String current = "en";
    private static final Map<String, String[]> T = new HashMap<>(); // English -> {Hindi, Marathi}

    private Lang() {
    }

    /** Reads the chosen language, or picks Hindi/Marathi when the phone itself is set to it. */
    static void init(Context c) {
        SharedPreferences p = c.getSharedPreferences("kindesk", Context.MODE_PRIVATE);
        String saved = p.getString("lang", "");
        if (saved == null || saved.isEmpty()) {
            String phone = Locale.getDefault().getLanguage();
            saved = "hi".equals(phone) || "mr".equals(phone) ? phone : "en";
        }
        current = saved;
    }

    static void set(Context c, String code) {
        current = code;
        c.getSharedPreferences("kindesk", Context.MODE_PRIVATE).edit().putString("lang", code).apply();
    }

    static String current() {
        return current;
    }

    static String currentName() {
        for (int i = 0; i < CODES.length; i++) {
            if (CODES[i].equals(current)) return NAMES[i];
        }
        return NAMES[0];
    }

    /** The text in the chosen language. */
    static String t(String english) {
        String[] tr = T.get(english);
        if (tr == null || "en".equals(current)) return english;
        String s = "hi".equals(current) ? tr[0] : "mr".equals(current) ? tr[1] : null;
        return s == null ? english : s;
    }

    static String t(String english, String name) {
        return t(english).replace("{name}", name == null ? "" : name);
    }

    private static void put(String en, String hi, String mr) {
        T.put(en, new String[]{hi, mr});
    }

    static {
        // Home screen
        put("Secure collaboration across every device", "हर डिवाइस पर सुरक्षित मीटिंग और मदद",
                "प्रत्येक डिव्हाइसवर सुरक्षित मीटिंग आणि मदत");
        put("Meetings: create or join", "मीटिंग: बनाएँ या जुड़ें", "मीटिंग: तयार करा किंवा सामील व्हा");
        put("Get help (family controls this phone)", "मदद लें (परिवार यह फ़ोन चलाए)",
                "मदत घ्या (कुटुंबीय हा फोन चालवतील)");
        put("Schedule, history & account", "शेड्यूल, इतिहास और खाता", "वेळापत्रक, इतिहास आणि खाते");
        put("Share my screen", "मेरी स्क्रीन दिखाएँ", "माझी स्क्रीन दाखवा");
        put("View another phone", "दूसरा फ़ोन देखें", "दुसरा फोन पहा");
        put("Read the full privacy policy", "पूरी गोपनीयता नीति पढ़ें", "संपूर्ण गोपनीयता धोरण वाचा");
        put("Privacy policy", "गोपनीयता नीति", "गोपनीयता धोरण");
        put("Language", "भाषा", "भाषा");
        put("OK", "ठीक है", "ठीक आहे");

        // Meeting setup
        put("Kindesk Meetings", "Kindesk मीटिंग", "Kindesk मीटिंग");
        put("Works on mobile data or any Wi-Fi. No address needed: just share the link or the code.",
                "मोबाइल डेटा या किसी भी Wi-Fi पर चलता है। कोई पता नहीं चाहिए: बस लिंक या कोड भेजें।",
                "मोबाइल डेटा किंवा कोणत्याही Wi-Fi वर चालते. कोणताही पत्ता लागत नाही: फक्त लिंक किंवा कोड पाठवा.");
        put("YOUR NAME", "आपका नाम", "तुमचे नाव");
        put("Your name", "आपका नाम", "तुमचे नाव");
        put("Create meeting", "मीटिंग बनाएँ", "मीटिंग तयार करा");
        put("JOIN A MEETING", "मीटिंग में जुड़ें", "मीटिंगमध्ये सामील व्हा");
        put("Paste the link or type the code", "लिंक पेस्ट करें या कोड लिखें", "लिंक पेस्ट करा किंवा कोड टाइप करा");
        put("Join meeting", "मीटिंग में जुड़ें", "मीटिंगमध्ये सामील व्हा");
        put("Settings", "सेटिंग्स", "सेटिंग्ज");

        // Meeting buttons
        put("Mic on", "माइक चालू", "माइक सुरू");
        put("Mic off", "माइक बंद", "माइक बंद");
        put("Share", "स्क्रीन दिखाएँ", "स्क्रीन दाखवा");
        put("Stop share", "दिखाना रोकें", "दाखवणे थांबवा");
        put("Camera", "कैमरा", "कॅमेरा");
        put("Cam on", "कैमरा चालू", "कॅमेरा सुरू");
        put("Leave", "छोड़ें", "बाहेर पडा");
        put("End", "समाप्त करें", "संपवा");
        put("All screens", "सभी स्क्रीन", "सर्व स्क्रीन");
        put("Control", "नियंत्रण लें", "नियंत्रण घ्या");
        put("Stop control", "नियंत्रण रोकें", "नियंत्रण थांबवा");
        put("Back", "पीछे", "मागे");
        put("Home", "होम", "होम");
        put("Apps", "ऐप्स", "अ‍ॅप्स");
        put("Type…", "टाइप…", "टाइप…");

        // Updates
        put("Check for updates", "अपडेट देखें", "अपडेट तपासा");
        put("New Kindesk version", "Kindesk का नया संस्करण", "Kindesk ची नवी आवृत्ती");
        put("A newer version is ready. Update now? Your meetings, history and settings stay.",
                "नया संस्करण तैयार है। अभी अपडेट करें? आपकी मीटिंग, इतिहास और सेटिंग्स बनी रहेंगी।",
                "नवी आवृत्ती तयार आहे. आता अपडेट करायचे? तुमच्या मीटिंग, इतिहास आणि सेटिंग्ज तशाच राहतील.");
        put("Update", "अपडेट करें", "अपडेट करा");
        put("Later", "बाद में", "नंतर");
        put("Allow updates", "अपडेट की अनुमति दें", "अपडेटला परवानगी द्या");
        put("Android needs your permission once so Kindesk can install its own updates. Switch on \"Allow from this "
                        + "source\", then come back and tap Update again.",
                "Kindesk अपने अपडेट इंस्टॉल कर सके, इसके लिए Android को एक बार आपकी अनुमति चाहिए। \"Allow from this "
                        + "source\" चालू करें, फिर वापस आकर दोबारा \"अपडेट करें\" दबाएँ।",
                "Kindesk ला स्वतःचे अपडेट इंस्टॉल करता यावेत म्हणून Android ला एकदा तुमची परवानगी हवी. \"Allow from this "
                        + "source\" सुरू करा, मग परत येऊन पुन्हा \"अपडेट करा\" दाबा.");
        put("Downloading the update…", "अपडेट डाउनलोड हो रहा है…", "अपडेट डाउनलोड होत आहे…");

        // Share and view (any network)
        put("Share this code", "यह कोड बताएँ", "हा कोड सांगा");
        put("On the other phone: open Kindesk, tap View another phone and type this code. Works on mobile data or any Wi-Fi.",
                "दूसरे फ़ोन पर: Kindesk खोलें, \"दूसरा फ़ोन देखें\" दबाएँ और यह कोड लिखें। मोबाइल डेटा या किसी भी Wi-Fi पर चलता है।",
                "दुसऱ्या फोनवर: Kindesk उघडा, \"दुसरा फोन पहा\" दाबा आणि हा कोड टाइप करा. मोबाइल डेटा किंवा कोणत्याही Wi-Fi वर चालते.");
        put("Type the code shown on the other phone.", "दूसरे फ़ोन पर दिखा कोड लिखें।", "दुसऱ्या फोनवर दिसणारा कोड टाइप करा.");

        // Get help
        put("Type your name first, then tap Get help again.",
                "पहले अपना नाम लिखें, फिर दोबारा \"मदद लें\" दबाएँ।",
                "आधी तुमचे नाव लिहा, मग पुन्हा \"मदत घ्या\" दाबा.");
        put("Read this code to your helper", "यह कोड अपने मददगार को पढ़कर सुनाएँ",
                "हा कोड तुमच्या मदतनीसाला वाचून सांगा");
        put("They open Kindesk, tap Join and type it. When they ask to control your phone, you will see their name "
                        + "and can tap Allow.\n\nOnly give this code to family or someone you know well. A bank, police or "
                        + "company will never ask for it.",
                "वे Kindesk खोलें, Join दबाएँ और यह कोड लिखें। जब वे आपका फ़ोन चलाने की अनुमति माँगेंगे, आपको उनका नाम "
                        + "दिखेगा और आप \"अनुमति दें\" दबा सकते हैं।\n\nयह कोड सिर्फ़ परिवार या किसी भरोसेमंद व्यक्ति को दें। "
                        + "बैंक, पुलिस या कोई कंपनी यह कोड कभी नहीं माँगती।",
                "त्यांनी Kindesk उघडून Join दाबावे आणि हा कोड टाइप करावा. ते तुमचा फोन चालवण्याची परवानगी मागतील तेव्हा "
                        + "तुम्हाला त्यांचे नाव दिसेल आणि तुम्ही \"परवानगी द्या\" दाबू शकता.\n\nहा कोड फक्त कुटुंबीयांना किंवा "
                        + "ओळखीच्या व्यक्तीलाच द्या. बँक, पोलीस किंवा कोणतीही कंपनी हा कोड कधीच मागत नाही.");
        put("Send link", "लिंक भेजें", "लिंक पाठवा");
        put("Switch on remote help (one time)", "रिमोट मदद चालू करें (सिर्फ़ एक बार)",
                "रिमोट मदत सुरू करा (फक्त एकदा)");
        put("{name} wants to help by controlling this phone.", "{name} यह फ़ोन चलाकर आपकी मदद करना चाहते हैं।",
                "{name} हा फोन चालवून तुम्हाला मदत करू इच्छितात.");
        put("Android needs one switch so a helper can tap and type for you:\n\n1. Tap Open settings.\n"
                        + "2. Tap Installed apps (or Downloaded apps).\n3. Tap Kindesk remote help and switch it on.\n"
                        + "4. Come back to Kindesk.\n\nYour helper can still only control the phone after you tap Allow each "
                        + "time, and banking, UPI and password screens stay hidden from them.",
                "मददगार आपके लिए टैप और टाइप कर सके, इसके लिए Android में एक स्विच चालू करना होगा:\n\n"
                        + "1. \"सेटिंग्स खोलें\" दबाएँ।\n2. \"Installed apps\" (या \"Downloaded apps\") दबाएँ।\n"
                        + "3. \"Kindesk remote help\" दबाकर उसे चालू करें।\n4. Kindesk पर वापस आएँ।\n\n"
                        + "फिर भी मददगार हर बार आपके \"अनुमति दें\" दबाने के बाद ही फ़ोन चला सकेगा, और बैंक, UPI व "
                        + "पासवर्ड वाली स्क्रीन उससे छिपी रहेंगी।",
                "मदतनीसाला तुमच्यासाठी टॅप आणि टाइप करता यावे म्हणून Android मध्ये एक स्विच सुरू करावा लागेल:\n\n"
                        + "1. \"सेटिंग्ज उघडा\" दाबा.\n2. \"Installed apps\" (किंवा \"Downloaded apps\") दाबा.\n"
                        + "3. \"Kindesk remote help\" दाबून ते सुरू करा.\n4. Kindesk मध्ये परत या.\n\n"
                        + "तरीही मदतनीस प्रत्येक वेळी तुम्ही \"परवानगी द्या\" दाबल्यानंतरच फोन चालवू शकेल, आणि बँक, "
                        + "UPI व पासवर्डच्या स्क्रीन त्याच्यापासून लपवलेल्या राहतील.");
        put("Open settings", "सेटिंग्स खोलें", "सेटिंग्ज उघडा");
        put("Not now", "अभी नहीं", "आता नको");

        // Allow / refuse
        put("{name} wants to control this phone", "{name} यह फ़ोन चलाना चाहते हैं", "{name} हा फोन चालवू इच्छितात");
        put("If you allow, {name} can see your screen and tap, swipe and type on it. A red bar with Stop stays on top "
                        + "while they help.\n\n⚠ Never allow someone who called you saying they are from a bank, police, "
                        + "a courier, a phone company or the government. That is a scam.\n\nBanking, UPI and password "
                        + "screens stay hidden from them.",
                "अनुमति देने पर {name} आपकी स्क्रीन देख सकेंगे और उस पर टैप, स्वाइप और टाइप कर सकेंगे। मदद के दौरान "
                        + "ऊपर \"रोकें\" बटन वाली लाल पट्टी दिखती रहेगी।\n\n⚠ अगर किसी ने फ़ोन करके खुद को बैंक, पुलिस, "
                        + "कूरियर, मोबाइल कंपनी या सरकार से बताया है, तो कभी अनुमति न दें। यह धोखाधड़ी है।\n\nबैंक, UPI और "
                        + "पासवर्ड वाली स्क्रीन उनसे छिपी रहेंगी।",
                "परवानगी दिल्यास {name} तुमची स्क्रीन पाहू शकतील आणि त्यावर टॅप, स्वाइप व टाइप करू शकतील. मदत सुरू "
                        + "असताना वर \"थांबवा\" बटण असलेली लाल पट्टी दिसत राहील.\n\n⚠ कोणी फोन करून स्वतःला बँक, पोलीस, "
                        + "कुरिअर, मोबाइल कंपनी किंवा सरकारकडून असल्याचे सांगत असेल, तर कधीही परवानगी देऊ नका. ही फसवणूक "
                        + "आहे.\n\nबँक, UPI आणि पासवर्डच्या स्क्रीन त्यांच्यापासून लपवलेल्या राहतील.");
        put("Allow", "अनुमति दें", "परवानगी द्या");
        put("Don't allow", "अनुमति न दें", "परवानगी देऊ नका");
        put("Control stopped", "नियंत्रण रोक दिया गया", "नियंत्रण थांबवले");
        put("Was {name} someone you know?\n\nIf they said they were from a bank, police, a courier or a company, it is "
                        + "likely a scam. Report it and call the cyber fraud helpline 1930 or visit cybercrime.gov.in. If "
                        + "money was taken, call your bank at once.",
                "क्या {name} आपके जान-पहचान वाले थे?\n\nअगर उन्होंने खुद को बैंक, पुलिस, कूरियर या किसी कंपनी से बताया "
                        + "था, तो यह शायद धोखाधड़ी है। इसकी रिपोर्ट करें और साइबर फ्रॉड हेल्पलाइन 1930 पर कॉल करें या "
                        + "cybercrime.gov.in पर जाएँ। अगर पैसे कट गए हैं, तो तुरंत अपने बैंक को फ़ोन करें।",
                "{name} तुमच्या ओळखीचे होते का?\n\nत्यांनी स्वतःला बँक, पोलीस, कुरिअर किंवा एखाद्या कंपनीकडून "
                        + "असल्याचे सांगितले असेल, तर ही बहुधा फसवणूक आहे. तक्रार करा आणि सायबर फसवणूक हेल्पलाइन 1930 वर "
                        + "कॉल करा किंवा cybercrime.gov.in ला भेट द्या. पैसे गेले असतील तर लगेच तुमच्या बँकेला फोन करा.");
        put("Yes, all fine", "हाँ, सब ठीक है", "होय, सर्व ठीक आहे");
        put("Report and remove", "रिपोर्ट करें और हटाएँ", "तक्रार करा आणि काढून टाका");
        put("Removed. Call 1930 to report cyber fraud.",
                "हटा दिया गया। साइबर धोखाधड़ी की रिपोर्ट के लिए 1930 पर कॉल करें।",
                "काढून टाकले. सायबर फसवणुकीची तक्रार करण्यासाठी 1930 वर कॉल करा.");

        // Red bar and covered screen
        put("{name} is controlling your phone", "{name} आपका फ़ोन चला रहे हैं", "{name} तुमचा फोन चालवत आहेत");
        put("Private screen: {name} cannot see or touch it now", "निजी स्क्रीन: {name} इसे अभी देख या छू नहीं सकते",
                "खाजगी स्क्रीन: {name} ही आत्ता पाहू किंवा वापरू शकत नाहीत");
        put("Stop", "रोकें", "थांबवा");
        put("Private screen hidden", "निजी स्क्रीन छिपाई गई", "खाजगी स्क्रीन लपवली");
        put("Banking, UPI or a password is open", "बैंक, UPI या पासवर्ड खुला है", "बँक, UPI किंवा पासवर्ड उघडा आहे");
    }
}
