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

        // Design E: welcome, home, circle, profile
        put("Change photo", "फ़ोटो बदलें", "फोटो बदला");
        put("Add your name", "अपना नाम जोड़ें", "तुमचे नाव जोडा");
        put("Edit profile", "प्रोफ़ाइल बदलें", "प्रोफाइल बदला");
        put("ACCOUNT", "खाता", "खाते");
        put("PRIVACY AND SECURITY", "गोपनीयता और सुरक्षा", "गोपनीयता आणि सुरक्षा");
        put("APP", "ऐप", "ॲप");
        put("Lock Kindesk with my screen lock", "Kindesk को स्क्रीन लॉक से बंद करें", "Kindesk स्क्रीन लॉकने बंद करा");
        put("Ask for your fingerprint, PIN or pattern when Kindesk opens.", "Kindesk खुलने पर फ़िंगरप्रिंट, PIN या पैटर्न माँगें।", "Kindesk उघडताना फिंगरप्रिंट, PIN किंवा पॅटर्न विचारा.");
        put("Set a screen lock in your phone's Settings first.", "पहले फ़ोन की सेटिंग्स में स्क्रीन लॉक लगाएँ।", "आधी फोनच्या सेटिंग्जमध्ये स्क्रीन लॉक लावा.");
        put("How your data is kept safe", "आपका डेटा कैसे सुरक्षित रहता है", "तुमचा डेटा कसा सुरक्षित राहतो");
        put("Delete everything on this phone", "इस फ़ोन से सब कुछ मिटाएँ", "या फोनवरून सर्व काही हटवा");
        put("Choose a photo", "फ़ोटो चुनें", "फोटो निवडा");
        put("Remove photo", "फ़ोटो हटाएँ", "फोटो काढा");
        put("Profile photo", "प्रोफ़ाइल फ़ोटो", "प्रोफाइल फोटो");
        put("No photo app found.", "कोई फ़ोटो ऐप नहीं मिला।", "फोटो ॲप सापडले नाही.");
        put("About me, e.g. Helping my parents with tech", "मेरे बारे में, जैसे माता-पिता की टेक में मदद", "माझ्याबद्दल, उदा. आई-बाबांना टेकमध्ये मदत");
        put("About me", "मेरे बारे में", "माझ्याबद्दल");
        put("Others see only your name in meetings. Your photo and About me stay on this phone.", "मीटिंग में दूसरों को केवल आपका नाम दिखता है। फ़ोटो और 'मेरे बारे में' इसी फ़ोन पर रहते हैं।", "मीटिंगमध्ये इतरांना फक्त तुमचे नाव दिसते. फोटो आणि 'माझ्याबद्दल' याच फोनवर राहतात.");
        put("Save", "सहेजें", "जतन करा");
        put("Delete everything on this phone?", "इस फ़ोन से सब कुछ मिटाएँ?", "या फोनवरून सर्व काही हटवायचे?");
        put("Delete everything", "सब मिटाएँ", "सर्व हटवा");
        put("Everything was deleted from this phone.", "इस फ़ोन से सब कुछ मिटा दिया गया।", "या फोनवरून सर्व काही हटवले.");
        put("Kindesk is locked", "Kindesk लॉक है", "Kindesk लॉक आहे");
        put("Unlock", "अनलॉक", "अनलॉक");
        put("Unlock Kindesk", "Kindesk अनलॉक करें", "Kindesk अनलॉक करा");
        put("Use your fingerprint, PIN or pattern", "फ़िंगरप्रिंट, PIN या पैटर्न इस्तेमाल करें", "फिंगरप्रिंट, PIN किंवा पॅटर्न वापरा");
        put("Could not use that photo.", "वह फ़ोटो इस्तेमाल नहीं हो सकी।", "तो फोटो वापरता आला नाही.");
        put("LIVE", "लाइव", "लाइव्ह");
        put("Not sharing yet", "अभी शेयर नहीं", "अजून शेअर नाही");
        put("Getting help", "मदद ली जा रही है", "मदत घेत आहे");
        put("Sharing your screen", "आपकी स्क्रीन शेयर हो रही है", "तुमची स्क्रीन शेअर होत आहे");
        put("Your helper can see your screen. They can control it only after you tap Allow.", "आपके मददगार आपकी स्क्रीन देख सकते हैं। Allow दबाने के बाद ही वे इसे चला सकते हैं।", "तुमचे मदतनीस तुमची स्क्रीन पाहू शकतात. Allow दाबल्यानंतरच ते ती चालवू शकतात.");
        put("Anyone with this code can watch your screen. Only send it to people you trust.", "इस कोड वाला कोई भी आपकी स्क्रीन देख सकता है। केवल भरोसेमंद लोगों को भेजें।", "हा कोड असलेले कोणीही तुमची स्क्रीन पाहू शकते. फक्त विश्वासू लोकांना पाठवा.");
        put("Your code", "आपका कोड", "तुमचा कोड");
        put("Send link", "लिंक भेजें", "लिंक पाठवा");
        put("Copy code", "कोड कॉपी करें", "कोड कॉपी करा");
        put("Code copied", "कोड कॉपी हो गया", "कोड कॉपी झाला");
        put("{name} is controlling this phone", "{name} यह फ़ोन चला रहे हैं", "{name} हा फोन चालवत आहेत");
        put("Stop at any time. The red bar at the top of your screen does the same.", "कभी भी रोकें। स्क्रीन के ऊपर की लाल पट्टी भी यही करती है।", "कधीही थांबवा. स्क्रीनवरील लाल पट्टीही हेच करते.");
        put("Stop control", "कंट्रोल रोकें", "नियंत्रण थांबवा");
        put("Your helper", "आपके मददगार", "तुमचे मदतनीस");
        put("Who's watching", "कौन देख रहा है", "कोण पाहत आहे");
        put("Waiting for your helper to join with the code…", "मददगार के कोड से जुड़ने का इंतज़ार…", "मदतनीस कोडने येण्याची वाट पाहत आहे…");
        put("Nobody yet. Send the code or the link to someone you trust.", "अभी कोई नहीं। कोड या लिंक किसी भरोसेमंद को भेजें।", "अजून कोणी नाही. कोड किंवा लिंक विश्वासू व्यक्तीला पाठवा.");
        put("on a computer", "कंप्यूटर पर", "कॉम्प्युटरवर");
        put("in a browser", "ब्राउज़र में", "ब्राउझरमध्ये");
        put("on a phone", "फ़ोन पर", "फोनवर");
        put("Controlling", "चला रहे हैं", "चालवत आहेत");
        put("Watching", "देख रहे हैं", "पाहत आहेत");
        put("Banking, UPI and password screens are hidden from viewers automatically.", "बैंकिंग, UPI और पासवर्ड स्क्रीन देखने वालों से अपने आप छिपी रहती हैं।", "बँकिंग, UPI आणि पासवर्ड स्क्रीन पाहणाऱ्यांपासून आपोआप लपतात.");
        put("Talk", "बोलें", "बोला");
        put("End help", "मदद समाप्त", "मदत संपवा");
        put("Stop sharing", "शेयर बंद करें", "शेअर बंद करा");
        put("End help?", "मदद समाप्त करें?", "मदत संपवायची?");
        put("Stop sharing?", "शेयर बंद करें?", "शेअर बंद करायचे?");
        put("Everyone watching will be disconnected.", "देखने वाले सभी लोग डिस्कनेक्ट हो जाएँगे।", "पाहणारे सर्वजण डिस्कनेक्ट होतील.");
        put("Start sharing", "शेयर शुरू करें", "शेअर सुरू करा");
        put("Meeting", "मीटिंग", "मीटिंग");
        put("Invite people", "लोगों को बुलाएँ", "लोकांना बोलवा");
        put("People", "लोग", "लोक");
        put("Webinar", "वेबिनार", "वेबिनार");
        put("Notes on", "नोट्स चालू", "नोट्स सुरू");
        put("Waiting room on", "वेटिंग रूम चालू", "वेटिंग रूम सुरू");
        put("Main room", "मुख्य रूम", "मुख्य रूम");
        put("Breakout room", "ब्रेकआउट रूम", "ब्रेकआउट रूम");
        put("{name} wants to join", "{name} जुड़ना चाहते हैं", "{name} सामील होऊ इच्छितात");
        put("Waiting", "इंतज़ार में", "प्रतीक्षेत");
        put("In the waiting room", "वेटिंग रूम में", "वेटिंग रूममध्ये");
        put("Deny", "मना करें", "नाकारा");
        put("Admit", "अंदर लें", "आत घ्या");
        put("Admit all", "सबको अंदर लें", "सर्वांना आत घ्या");
        put("Asking to join…", "जुड़ने की अनुमति माँग रहे हैं…", "सामील होण्याची परवानगी मागत आहे…");
        put("You'll join the meeting when the host lets you in.", "होस्ट के अंदर लेने पर आप मीटिंग में आ जाएँगे।", "होस्टने आत घेतल्यावर तुम्ही मीटिंगमध्ये याल.");
        put("Cancel", "रद्द करें", "रद्द करा");
        put("You", "आप", "तुम्ही");
        put("Host", "होस्ट", "होस्ट");
        put("Presenting", "प्रस्तुत कर रहे", "सादर करत आहे");
        put("Mute", "म्यूट", "म्यूट");
        put("Unmute", "अनम्यूट", "अनम्यूट");
        put("Stop video", "वीडियो बंद", "व्हिडिओ बंद");
        put("Start video", "वीडियो चालू", "व्हिडिओ सुरू");
        put("Stop share", "शेयर बंद", "शेअर बंद");
        put("Share", "शेयर", "शेअर");
        put("Lower", "हाथ नीचे", "हात खाली");
        put("Raise", "हाथ उठाएँ", "हात वर");
        put("Leave this session?", "यह सत्र छोड़ें?", "हे सत्र सोडायचे?");
        put("You can leave now, or keep it running and come back from the home screen.", "आप अभी छोड़ सकते हैं, या इसे चालू रखकर होम स्क्रीन से वापस आ सकते हैं।", "तुम्ही आता सोडू शकता, किंवा ते चालू ठेवून होम स्क्रीनवरून परत येऊ शकता.");
        put("Keep running", "चालू रखें", "चालू ठेवा");
        put("{name} is running", "{name} चल रहा है", "{name} चालू आहे");
        put("Return", "वापस जाएँ", "परत जा");
        put("Session", "सत्र", "सत्र");
        put("Security screen on {name}'s computer", "{name} के कंप्यूटर पर सुरक्षा स्क्रीन", "{name} च्या कॉम्प्युटरवर सुरक्षा स्क्रीन");
        put("A Windows Yes/No prompt, lock screen or password box is open. No app can see or click it. Ask them to click Yes or unlock.", "Windows का हाँ/नहीं संदेश, लॉक स्क्रीन या पासवर्ड बॉक्स खुला है। कोई ऐप इसे देख या दबा नहीं सकता। उनसे हाँ दबाने या अनलॉक करने को कहें।", "Windows चा होय/नाही संदेश, लॉक स्क्रीन किंवा पासवर्ड बॉक्स उघडा आहे. कोणतेही ॲप ते पाहू किंवा दाबू शकत नाही. त्यांना होय दाबायला किंवा अनलॉक करायला सांगा.");
        put("Kindesk uses Android's Accessibility Service API for one thing only: remote help, so a person you choose can help you use this phone.\n\nWHAT IT DOES\n• Performs the taps, swipes and typing of the helper you allowed.\n• Reads what kind of screen is open, only to find banking, UPI, payment and password screens and hide them from the helper.\n• Shows the red Stop bar over other apps.\n\nWHAT IT DOES NOT DO\n• It does not collect, save or send your screen content, messages or typing to Kindesk or anyone else.\n• It never works by itself: only while you share your screen and after you tap Allow. Never types into password boxes.\n\nYou can switch it off any time in Settings → Accessibility. Tap I agree to open that page.", "Kindesk Android की Accessibility Service API का उपयोग सिर्फ़ एक काम के लिए करता है: रिमोट मदद, ताकि आपका चुना हुआ व्यक्ति इस फ़ोन को चलाने में आपकी मदद कर सके।\n\nयह क्या करता है\n• आपके अनुमति दिए गए मददगार के टैप, स्वाइप और टाइपिंग करता है।\n• सिर्फ़ यह देखता है कि कौन-सी स्क्रीन खुली है, ताकि बैंकिंग, UPI, पेमेंट और पासवर्ड स्क्रीन ढूँढकर मददगार से छिपा सके।\n• दूसरे ऐप्स के ऊपर लाल Stop पट्टी दिखाता है।\n\nयह क्या नहीं करता\n• आपकी स्क्रीन, मैसेज या टाइपिंग को Kindesk या किसी और को इकट्ठा, सेव या भेजता नहीं है।\n• यह अपने आप कभी नहीं चलता: सिर्फ़ जब आप स्क्रीन शेयर करें और Allow दबाएँ। पासवर्ड बॉक्स में कभी टाइप नहीं करता।\n\nआप इसे कभी भी Settings → Accessibility में बंद कर सकते हैं। वह पेज खोलने के लिए मैं सहमत हूँ दबाएँ।", "Kindesk Android ची Accessibility Service API फक्त एकाच कामासाठी वापरतो: रिमोट मदत, म्हणजे तुम्ही निवडलेली व्यक्ती हा फोन वापरण्यात तुम्हाला मदत करू शकेल.\n\nहे काय करते\n• तुम्ही परवानगी दिलेल्या मदतनिसाचे टॅप, स्वाइप आणि टायपिंग करते.\n• फक्त कोणती स्क्रीन उघडी आहे ते पाहते, म्हणजे बँकिंग, UPI, पेमेंट आणि पासवर्ड स्क्रीन शोधून मदतनिसापासून लपवता येतील.\n• इतर ॲप्सवर लाल Stop पट्टी दाखवते.\n\nहे काय करत नाही\n• तुमची स्क्रीन, मेसेज किंवा टायपिंग Kindesk ला किंवा कोणालाही गोळा, सेव्ह किंवा पाठवत नाही.\n• हे स्वतःहून कधीच चालत नाही: फक्त तुम्ही स्क्रीन शेअर करता आणि Allow दाबता तेव्हा. पासवर्ड बॉक्समध्ये कधीच टाइप करत नाही.\n\nतुम्ही हे कधीही Settings → Accessibility मध्ये बंद करू शकता. ते पान उघडण्यासाठी मी सहमत आहे दाबा.");
        put("Kindesk uses the Accessibility service", "Kindesk Accessibility सेवा का उपयोग करता है", "Kindesk Accessibility सेवा वापरतो");
        put("No thanks", "नहीं, धन्यवाद", "नको, धन्यवाद");
        put("I agree", "मैं सहमत हूँ", "मी सहमत आहे");
        put("Payments open soon", "पेमेंट जल्द शुरू होंगे", "पेमेंट लवकरच सुरू होतील");
        put("Phone check", "फ़ोन जाँच", "फोन तपासणी");
        put("Turn these on once so meetings and remote help work smoothly on your {name}. You can change them any time.", "इन्हें एक बार चालू करें ताकि आपके {name} पर मीटिंग और रिमोट मदद ठीक से चलें। आप इन्हें कभी भी बदल सकते हैं।", "हे एकदा चालू करा म्हणजे तुमच्या {name} वर मीटिंग आणि रिमोट मदत नीट चालेल. तुम्ही हे कधीही बदलू शकता.");
        put("Ready for remote help", "रिमोट मदद के लिए तैयार", "रिमोट मदतीसाठी तयार");
        put("{name} things can stop remote help on this phone", "इस फ़ोन पर {name} चीज़ें रिमोट मदद रोक सकती हैं", "या फोनवर {name} गोष्टी रिमोट मदत थांबवू शकतात");
        put("Everything Kindesk needs is on.", "Kindesk को जो चाहिए, सब चालू है।", "Kindesk ला लागणारे सर्व चालू आहे.");
        put("Tap Fix on each one below. It opens the right page for your phone.", "नीचे हर एक पर ठीक करें दबाएँ। यह आपके फ़ोन का सही पेज खोलता है।", "खाली प्रत्येकावर दुरुस्त करा दाबा. हे तुमच्या फोनचे योग्य पान उघडते.");
        put("Fix", "ठीक करें", "दुरुस्त करा");
        put("It is on, but this phone stopped it. Tap Fix \u2192 Kindesk remote help \u2192 switch OFF, then ON again.", "यह चालू है, पर इस फ़ोन ने इसे रोक दिया। ठीक करें \u2192 Kindesk remote help \u2192 बंद करें, फिर दोबारा चालू करें।", "हे चालू आहे, पण या फोनने ते थांबवले. दुरुस्त करा \u2192 Kindesk remote help \u2192 बंद करा, मग पुन्हा चालू करा.");
        put("Battery: let Kindesk run", "बैटरी: Kindesk को चलने दें", "बॅटरी: Kindesk ला चालू राहू द्या");
        put("Otherwise the phone stops Kindesk in the background and taps stop working. On the page that opens: {name}", "नहीं तो फ़ोन पीछे Kindesk को रोक देता है और टैप काम नहीं करते। खुलने वाले पेज पर: {name}", "नाहीतर फोन मागे Kindesk थांबवतो आणि टॅप चालत नाहीत. उघडणाऱ्या पानावर: {name}");
        put("Auto-start", "ऑटो-स्टार्ट", "ऑटो-स्टार्ट");
        put("{name} phones need this so remote help keeps working. On the page that opens: ", "{name} फ़ोन में रिमोट मदद चलती रहे इसके लिए यह ज़रूरी है। खुलने वाले पेज पर: ", "{name} फोनवर रिमोट मदत चालू राहण्यासाठी हे लागते. उघडणाऱ्या पानावर: ");
        put("Mobile data in the background", "पीछे मोबाइल डेटा", "मागे मोबाइल डेटा");
        put("Data saver is blocking Kindesk when you switch apps, so help freezes. Allow Kindesk.", "ऐप बदलने पर डेटा सेवर Kindesk को रोक रहा है, इसलिए मदद रुक जाती है। Kindesk को अनुमति दें।", "ॲप बदलल्यावर डेटा सेव्हर Kindesk अडवतो, म्हणून मदत अडकते. Kindesk ला परवानगी द्या.");
        put("Quick phone check", "जल्दी फ़ोन जाँच", "झटपट फोन तपासणी");
        put("{name} things on this phone can stop remote help (common on {brand} phones). Fix them now so your helper's taps work.", "इस फ़ोन पर {name} चीज़ें रिमोट मदद रोक सकती हैं ({brand} फ़ोन में आम)। अभी ठीक करें ताकि मदद करने वाले के टैप काम करें।", "या फोनवर {name} गोष्टी रिमोट मदत थांबवू शकतात ({brand} फोनवर नेहमीचे). मदत करणाऱ्याचे टॅप चालावेत म्हणून आत्ताच दुरुस्त करा.");
        put("Check now", "अभी जाँचें", "आत्ता तपासा");
        put("Continue anyway", "फिर भी जारी रखें", "तरीही पुढे जा");
        put("Battery saver \u2192 No restrictions.", "बैटरी सेवर \u2192 कोई पाबंदी नहीं।", "बॅटरी सेव्हर \u2192 कोणतीही मर्यादा नाही.");
        put("Battery \u2192 Allow background activity (and Allow foreground activity) \u2192 On.", "बैटरी \u2192 बैकग्राउंड गतिविधि की अनुमति (और फ़ोरग्राउंड गतिविधि) \u2192 चालू।", "बॅटरी \u2192 बॅकग्राउंड क्रिया परवानगी (आणि फोरग्राउंड क्रिया) \u2192 चालू.");
        put("Battery \u2192 Allow high background power consumption \u2192 On.", "बैटरी \u2192 बैकग्राउंड में ज़्यादा बिजली खपत की अनुमति \u2192 चालू।", "बॅटरी \u2192 बॅकग्राउंडमध्ये जास्त वीज वापराची परवानगी \u2192 चालू.");
        put("Battery \u2192 Unrestricted.", "बैटरी \u2192 अप्रतिबंधित।", "बॅटरी \u2192 अमर्यादित.");
        put("Battery \u2192 App launch \u2192 Manage manually \u2192 all On.", "बैटरी \u2192 ऐप लॉन्च \u2192 मैन्युअल रूप से प्रबंधित \u2192 सब चालू।", "बॅटरी \u2192 ॲप लॉन्च \u2192 स्वतः व्यवस्थापित करा \u2192 सर्व चालू.");
        put("Battery \u2192 No restrictions, and remove Kindesk from Phone Master's power saving.", "बैटरी \u2192 कोई पाबंदी नहीं, और Phone Master की बिजली बचत से Kindesk हटाएँ।", "बॅटरी \u2192 कोणतीही मर्यादा नाही, आणि Phone Master च्या वीज बचतीतून Kindesk काढा.");
        put("Battery \u2192 Unrestricted (or Don't optimise).", "बैटरी \u2192 अप्रतिबंधित (या ऑप्टिमाइज़ न करें)।", "बॅटरी \u2192 अमर्यादित (किंवा ऑप्टिमाइझ करू नका).");
        put("Find Kindesk and switch Autostart on.", "Kindesk ढूँढें और Autostart चालू करें।", "Kindesk शोधा आणि Autostart चालू करा.");
        put("Find Kindesk and switch Auto launch (or Allow auto-start) on.", "Kindesk ढूँढें और Auto launch (या ऑटो-स्टार्ट की अनुमति) चालू करें।", "Kindesk शोधा आणि Auto launch (किंवा ऑटो-स्टार्ट परवानगी) चालू करा.");
        put("Find Kindesk and allow Background start / Auto-start.", "Kindesk ढूँढें और बैकग्राउंड स्टार्ट / ऑटो-स्टार्ट की अनुमति दें।", "Kindesk शोधा आणि बॅकग्राउंड स्टार्ट / ऑटो-स्टार्टला परवानगी द्या.");
        put("Never sleeping apps \u2192 + \u2192 add Kindesk.", "कभी न सोने वाले ऐप \u2192 + \u2192 Kindesk जोड़ें।", "कधीही न झोपणारे ॲप्स \u2192 + \u2192 Kindesk जोडा.");
        put("Find Kindesk \u2192 Manage manually \u2192 Auto-launch, Secondary launch and Run in background on.", "Kindesk ढूँढें \u2192 मैन्युअल रूप से प्रबंधित \u2192 ऑटो-लॉन्च, सेकेंडरी लॉन्च और बैकग्राउंड में चलाएँ चालू।", "Kindesk शोधा \u2192 स्वतः व्यवस्थापित करा \u2192 ऑटो-लॉन्च, सेकंडरी लॉन्च आणि बॅकग्राउंडमध्ये चालू.");
        put("Find Kindesk and switch Auto-start on.", "Kindesk ढूँढें और ऑटो-स्टार्ट चालू करें।", "Kindesk शोधा आणि ऑटो-स्टार्ट चालू करा.");
        put("If your phone has Auto-start, switch it on for Kindesk.", "अगर आपके फ़ोन में ऑटो-स्टार्ट है, तो Kindesk के लिए चालू करें।", "तुमच्या फोनमध्ये ऑटो-स्टार्ट असेल तर Kindesk साठी चालू करा.");
        put("Battery settings", "बैटरी सेटिंग्स", "बॅटरी सेटिंग्ज");
        put("Taps are not reaching {name}'s phone", "टैप {name} के फ़ोन तक नहीं पहुँच रहे", "टॅप {name} यांच्या फोनपर्यंत पोहोचत नाहीत");
        put("Their phone stopped Kindesk remote help. They see the fix now: switch it OFF and ON again in Settings, and allow Kindesk in Battery settings.", "उनके फ़ोन ने Kindesk रिमोट हेल्प रोक दी। उन्हें अभी उपाय दिख रहा है: सेटिंग्स में इसे बंद करके फिर चालू करें, और बैटरी सेटिंग्स में Kindesk को अनुमति दें।", "त्यांच्या फोनने Kindesk रिमोट हेल्प थांबवले. त्यांना आता उपाय दिसत आहे: सेटिंग्जमध्ये ते बंद करून पुन्हा चालू करा, आणि बॅटरी सेटिंग्जमध्ये Kindesk ला परवानगी द्या.");
        put("Private screen on {name}'s phone", "{name} के फ़ोन पर निजी स्क्रीन", "{name} यांच्या फोनवर खाजगी स्क्रीन");
        put("A banking, UPI or password screen is open, so taps are paused. They can go back.", "बैंकिंग, UPI या पासवर्ड स्क्रीन खुली है, इसलिए टैप रुके हैं। वे वापस जा सकते हैं।", "बँकिंग, UPI किंवा पासवर्ड स्क्रीन उघडी आहे, म्हणून टॅप थांबले आहेत. ते मागे जाऊ शकतात.");
        put("Asking {name}…", "{name} से पूछ रहे हैं…", "{name} यांना विचारत आहे…");
        put("Tap Ask to control", "Ask to control दबाएँ", "Ask to control दाबा");
        put("A window opens on their phone.", "उनके फ़ोन पर एक विंडो खुलेगी।", "त्यांच्या फोनवर एक विंडो उघडेल.");
        put("{name} is choosing…", "{name} चुन रहे हैं…", "{name} निवडत आहेत…");
        put("Tell them: keep \"Let them control my phone\" and tap Allow control.", "उन्हें बताएँ: \"उन्हें मेरा फ़ोन चलाने दें\" रखें और कंट्रोल दें दबाएँ।", "त्यांना सांगा: \"त्यांना माझा फोन चालवू द्या\" ठेवा आणि कंट्रोल द्या दाबा.");
        put("{name} is switching on remote help", "{name} रिमोट हेल्प चालू कर रहे हैं", "{name} रिमोट हेल्प चालू करत आहेत");
        put("{name} is starting screen sharing", "{name} स्क्रीन शेयरिंग शुरू कर रहे हैं", "{name} स्क्रीन शेअरिंग सुरू करत आहेत");
        put("Tell them: choose \"Entire screen\" if asked, then tap Start now.", "उन्हें बताएँ: पूछे तो \"Entire screen\" चुनें, फिर Start now दबाएँ।", "त्यांना सांगा: विचारल्यास \"Entire screen\" निवडा, मग Start now दाबा.");
        put("{name} is on a phone call", "{name} फ़ोन कॉल पर हैं", "{name} फोन कॉलवर आहेत");
        put("For safety, Allow works after the call ends. Talk inside Kindesk instead.", "सुरक्षा के लिए, कॉल खत्म होने के बाद ही अनुमति काम करेगी। Kindesk में ही बात करें।", "सुरक्षेसाठी, कॉल संपल्यावरच परवानगी चालेल. Kindesk मध्येच बोला.");
        put("{name} did not start sharing", "{name} ने शेयरिंग शुरू नहीं की", "{name} यांनी शेअरिंग सुरू केले नाही");
        put("Ask again and tell them to tap Start now.", "फिर से पूछें और उन्हें Start now दबाने को कहें।", "पुन्हा विचारा आणि त्यांना Start now दाबायला सांगा.");
        put("Waiting for {name} to open Kindesk", "{name} के Kindesk खोलने का इंतज़ार", "{name} Kindesk उघडण्याची वाट");
        put("A notification on their phone asks them to open it.", "उनके फ़ोन पर नोटिफ़िकेशन उन्हें इसे खोलने को कहेगा।", "त्यांच्या फोनवरील नोटिफिकेशन त्यांना ते उघडायला सांगेल.");
        put("{name} said no", "{name} ने मना किया", "{name} यांनी नकार दिला");
        put("You can ask again.", "आप फिर से पूछ सकते हैं।", "तुम्ही पुन्हा विचारू शकता.");
        put("Switch on remote help", "रिमोट हेल्प चालू करें", "रिमोट हेल्प चालू करा");
        put("Allow restricted setting", "Restricted setting की अनुमति दें", "Restricted setting ला परवानगी द्या");
        put("You still tap Allow each time, and banking, UPI and password screens stay hidden.", "फिर भी हर बार आप ही अनुमति देंगे, और बैंकिंग, UPI व पासवर्ड स्क्रीन छिपी रहेंगी।", "तरीही प्रत्येक वेळी तुम्हीच परवानगी द्याल, आणि बँकिंग, UPI व पासवर्ड स्क्रीन लपलेल्या राहतील.");
        put("Let them control my phone", "उन्हें मेरा फ़ोन चलाने दें", "त्यांना माझा फोन चालवू द्या");
        put("They can tap, swipe and type for you, like sitting with your phone. Best when you want them to fix something.", "वे आपके लिए टैप, स्वाइप और टाइप कर सकते हैं, जैसे आपका फ़ोन उनके हाथ में हो। कुछ ठीक करवाना हो तो यही चुनें।", "ते तुमच्यासाठी टॅप, स्वाइप आणि टाइप करू शकतात, जणू तुमचा फोन त्यांच्या हातात आहे. काही दुरुस्त करायचे असल्यास हेच निवडा.");
        put("Tap only, no typing", "सिर्फ़ टैप, टाइपिंग नहीं", "फक्त टॅप, टाइपिंग नाही");
        put("They can open apps and press buttons. Typing stays with you.", "वे ऐप खोल सकते हैं और बटन दबा सकते हैं। टाइपिंग आप ही करेंगे।", "ते ॲप उघडू शकतात आणि बटणे दाबू शकतात. टाइपिंग तुम्हीच कराल.");
        put("Only show my screen", "सिर्फ़ मेरी स्क्रीन दिखाएँ", "फक्त माझी स्क्रीन दाखवा");
        put("They just watch and tell you what to do. You do all the tapping.", "वे सिर्फ़ देखेंगे और बताएँगे क्या करना है। टैप आप ही करेंगे।", "ते फक्त पाहतील आणि काय करायचे ते सांगतील. टॅप तुम्हीच कराल.");
        put("Recommended", "सुझाया गया", "सुचवलेले");
        put("Locked: {name} is not in your family circle.", "बंद: {name} आपके परिवार सर्कल में नहीं हैं।", "बंद: {name} तुमच्या कुटुंब वर्तुळात नाहीत.");
        put("this person", "यह व्यक्ति", "ही व्यक्ती");
        put("Allow control", "कंट्रोल दें", "कंट्रोल द्या");
        put("Allow tapping", "टैप करने दें", "टॅप करू द्या");
        put("Show my screen", "मेरी स्क्रीन दिखाएँ", "माझी स्क्रीन दाखवा");
        put("wants to help you on this phone", "इस फ़ोन पर आपकी मदद करना चाहते हैं", "या फोनवर तुम्हाला मदत करू इच्छितात");
        put("Choose what {name} can do:", "चुनें कि {name} क्या कर सकते हैं:", "{name} काय करू शकतात ते निवडा:");
        put("\uD83D\uDD12 For safety, people outside your family circle can only see your screen.", "\uD83D\uDD12 सुरक्षा के लिए, परिवार सर्कल से बाहर के लोग सिर्फ़ आपकी स्क्रीन देख सकते हैं।", "\uD83D\uDD12 सुरक्षेसाठी, कुटुंब वर्तुळाबाहेरील लोक फक्त तुमची स्क्रीन पाहू शकतात.");
        put("{name} is family: allow control this time", "{name} परिवार से हैं: इस बार कंट्रोल दें", "{name} कुटुंबातील आहेत: या वेळी कंट्रोल द्या");
        put("Next, Android asks to start sharing: tap Start now.", "इसके बाद Android शेयरिंग शुरू करने को पूछेगा: Start now दबाएँ।", "यानंतर Android शेअरिंग सुरू करायला विचारेल: Start now दाबा.");
        put("\u26A0 Allow only people you know. Banks, police, couriers and companies never ask for this. Banking, UPI and password screens stay hidden, and a red Stop bar stays on top.", "\u26A0 सिर्फ़ जान-पहचान वालों को अनुमति दें। बैंक, पुलिस, कूरियर और कंपनियाँ यह कभी नहीं माँगतीं। बैंकिंग, UPI और पासवर्ड स्क्रीन छिपी रहती हैं, और ऊपर लाल Stop पट्टी रहती है।", "\u26A0 फक्त ओळखीच्या लोकांनाच परवानगी द्या. बँक, पोलीस, कुरिअर आणि कंपन्या हे कधीच मागत नाहीत. बँकिंग, UPI आणि पासवर्ड स्क्रीन लपलेल्या राहतात आणि वर लाल Stop पट्टी राहते.");
        put("Is {name} really family or someone you know?", "क्या {name} सच में परिवार या जान-पहचान वाले हैं?", "{name} खरंच कुटुंबातील किंवा ओळखीचे आहेत का?");
        put("Yes, I know them", "हाँ, मैं इन्हें जानता/जानती हूँ", "हो, मी त्यांना ओळखतो/ओळखते");
        put("No", "नहीं", "नाही");
        put("Allow control this time", "इस बार कंट्रोल दें", "या वेळी कंट्रोल द्या");
        put("{name} allowed tapping only: you can press buttons but not type.", "{name} ने सिर्फ़ टैप की अनुमति दी: आप बटन दबा सकते हैं, टाइप नहीं।", "{name} यांनी फक्त टॅपची परवानगी दिली: तुम्ही बटणे दाबू शकता, टाइप नाही.");
        put("{name} gave you full control.", "{name} ने आपको पूरा कंट्रोल दिया।", "{name} यांनी तुम्हाला पूर्ण कंट्रोल दिला.");
        put("Help improve Kindesk", "Kindesk को बेहतर बनाने में मदद करें", "Kindesk सुधारायला मदत करा");
        put("Sends only numbers: minutes used and which tools were used. Never names, codes, screens or messages.", "सिर्फ़ संख्याएँ भेजता है: कितने मिनट और कौन से टूल इस्तेमाल हुए। नाम, कोड, स्क्रीन या मैसेज कभी नहीं।", "फक्त आकडे पाठवते: किती मिनिटे आणि कोणती साधने वापरली. नावे, कोड, स्क्रीन किंवा मेसेज कधीच नाहीत.");
        put("{name} is pointing on your screen. Turn on the Kindesk helper switch to see it on top of your apps.", "{name} आपकी स्क्रीन पर इशारा कर रहे हैं। इसे अपने ऐप्स के ऊपर देखने के लिए Kindesk हेल्पर स्विच चालू करें।", "{name} तुमच्या स्क्रीनवर खूण करत आहेत. ती तुमच्या ॲप्सवर दिसण्यासाठी Kindesk हेल्पर स्विच चालू करा.");
        put("Sent: {name}", "भेजा गया: {name}", "पाठवले: {name}");
        put("Could not send {name}.", "{name} नहीं भेजा जा सका।", "{name} पाठवता आले नाही.");
        put("{name} is sending you a file…", "{name} आपको फ़ाइल भेज रहे हैं…", "{name} तुम्हाला फाइल पाठवत आहेत…");
        put("{name}'s file did not arrive fully. Ask them to send it again.", "{name} की फ़ाइल पूरी नहीं आई। उनसे दोबारा भेजने को कहें।", "{name} यांची फाइल पूर्ण आली नाही. पुन्हा पाठवायला सांगा.");
        put("The screen was shared during a phone call. Please call and check.", "फ़ोन कॉल के दौरान स्क्रीन शेयर की गई। कृपया कॉल करके पूछें।", "फोन कॉल चालू असताना स्क्रीन शेअर केली गेली. कृपया फोन करून विचारा.");
        put("Phone call: your microphone is paused. You stay in the meeting.", "फ़ोन कॉल: आपका माइक रुका है। आप मीटिंग में बने रहेंगे।", "फोन कॉल: तुमचा माइक थांबवला आहे. तुम्ही मीटिंगमध्येच आहात.");
        put("{name} asked to control the phone during a phone call. This is how most scams work.", "{name} ने फ़ोन कॉल के दौरान फ़ोन कंट्रोल माँगा। ज़्यादातर ठगी ऐसे ही होती है।", "{name} यांनी फोन कॉल चालू असताना फोन कंट्रोल मागितला. बहुतेक फसवणूक अशीच होते.");
        put("Someone outside the family ({name}) asked to control the phone.", "परिवार से बाहर के किसी व्यक्ति ({name}) ने फ़ोन कंट्रोल माँगा।", "कुटुंबाबाहेरील कोणीतरी ({name}) फोन कंट्रोल मागितला.");
        put("{name} is teaching: every step is saved for you as a picture guide.", "{name} सिखा रहे हैं: हर कदम आपके लिए फ़ोटो गाइड के रूप में सेव हो रहा है।", "{name} शिकवत आहेत: प्रत्येक पायरी तुमच्यासाठी फोटो-मार्गदर्शक म्हणून जतन होत आहे.");
        put("{name} made a guide for you. Open Kindesk to save it.", "{name} ने आपके लिए गाइड बनाई है। सेव करने के लिए Kindesk खोलें।", "{name} यांनी तुमच्यासाठी मार्गदर्शक बनवले आहे. जतन करण्यासाठी Kindesk उघडा.");
        put("On a phone call · mic paused", "फ़ोन कॉल पर · माइक रुका", "फोन कॉलवर · माइक थांबला");
        put("Data saver", "डेटा सेवर", "डेटा सेव्हर");
        put("Weak network · saving data", "कमज़ोर नेटवर्क · डेटा बचत", "कमकुवत नेटवर्क · डेटा बचत");
        put("Kindesk meeting", "Kindesk मीटिंग", "Kindesk मीटिंग");
        put("Read & explain this screen (AI)", "यह स्क्रीन पढ़ें और समझाएँ (AI)", "ही स्क्रीन वाचा आणि समजावा (AI)");
        put("Send a file", "फ़ाइल भेजें", "फाइल पाठवा");
        put("No picture of the screen yet.", "अभी स्क्रीन की तस्वीर नहीं आई।", "अजून स्क्रीनचे चित्र आले नाही.");
        put("Draw", "बनाएँ", "रेखाटा");
        put("Drawing: tap to stop", "बना रहे हैं: रोकने के लिए टैप करें", "रेखाटत आहात: थांबवण्यासाठी टॅप करा");
        put("Draw a circle or tap once to show \"tap here\". Everyone sees it.", "गोला बनाएँ या एक बार टैप करके \"यहाँ टैप करें\" दिखाएँ। सब देखेंगे।", "वर्तुळ काढा किंवा एकदा टॅप करून \"इथे टॅप करा\" दाखवा. सगळ्यांना दिसेल.");
        put("Still sending {name}: {n}%", "{name} अभी भेजा जा रहा है: {n}%", "{name} अजून पाठवत आहे: {n}%");
        put("No file picker on this phone.", "इस फ़ोन में फ़ाइल चुनने वाला नहीं है।", "या फोनवर फाइल निवडणारे ॲप नाही.");
        put("Could not read this file.", "यह फ़ाइल पढ़ी नहीं जा सकी।", "ही फाइल वाचता आली नाही.");
        put("Files up to 25 MB can be sent.", "25 MB तक की फ़ाइलें भेजी जा सकती हैं।", "25 MB पर्यंतच्या फाइल पाठवता येतात.");
        put("No one else is here yet.", "अभी यहाँ कोई और नहीं है।", "अजून इथे दुसरे कोणी नाही.");
        put("Everyone", "सभी", "सर्वांना");
        put("Send {name} to", "{name} किसे भेजें", "{name} कोणाला पाठवायचे");
        put("Sending {name}…", "{name} भेज रहे हैं…", "{name} पाठवत आहे…");
        put("Careful: this is an app or program file. Scammers send these to take over phones. Delete it unless you asked for it.", "सावधान: यह ऐप या प्रोग्राम फ़ाइल है। ठग फ़ोन पर कब्ज़ा करने के लिए ऐसी फ़ाइलें भेजते हैं। अगर आपने नहीं माँगी तो डिलीट करें।", "सावधान: ही ॲप किंवा प्रोग्राम फाइल आहे. फसवणूक करणारे फोन ताब्यात घेण्यासाठी अशा फाइल पाठवतात. तुम्ही मागितली नसेल तर डिलीट करा.");
        put("{name} sent you a file", "{name} ने आपको फ़ाइल भेजी", "{name} यांनी तुम्हाला फाइल पाठवली");
        put("Save and open", "सेव करें और खोलें", "जतन करा आणि उघडा");
        put("Save anyway", "फिर भी सेव करें", "तरीही जतन करा");
        put("Saving files needs Android 10 or newer.", "फ़ाइल सेव करने के लिए Android 10 या नया चाहिए।", "फाइल जतन करण्यासाठी Android 10 किंवा नवीन लागते.");
        put("Saved in Downloads › Kindesk.", "Downloads › Kindesk में सेव हुआ।", "Downloads › Kindesk मध्ये जतन झाले.");
        put("Open with", "इससे खोलें", "यात उघडा");
        put("Could not save the file.", "फ़ाइल सेव नहीं हो सकी।", "फाइल जतन झाली नाही.");
        put("Question", "सवाल", "प्रश्न");
        put("Answer", "जवाब", "उत्तर");
        put("optional", "वैकल्पिक", "ऐच्छिक");
        put("Right answer is {name}", "सही जवाब {name} है", "बरोबर उत्तर {name} आहे");
        put("Which answer is right?", "कौन सा जवाब सही है?", "कोणते उत्तर बरोबर आहे?");
        put("Seconds to answer", "जवाब के लिए सेकंड", "उत्तरासाठी सेकंद");
        put("Class quiz", "क्लास क्विज़", "वर्ग प्रश्नमंजुषा");
        put("Class quiz: show answers", "क्लास क्विज़: जवाब दिखाएँ", "वर्ग प्रश्नमंजुषा: उत्तरे दाखवा");
        put("Start quiz", "क्विज़ शुरू करें", "प्रश्नमंजुषा सुरू करा");
        put("Write a question, at least 2 answers, and mark the right one (it must not be empty).", "सवाल, कम से कम 2 जवाब लिखें और सही जवाब चुनें (वह खाली न हो)।", "प्रश्न, किमान 2 उत्तरे लिहा आणि बरोबर उत्तर निवडा (ते रिकामे नसावे).");
        put("Answered so far: {name}", "अब तक जवाब दिए: {name}", "आतापर्यंत उत्तरे: {name}");
        put("Right answer: {name}", "सही जवाब: {name}", "बरोबर उत्तर: {name}");
        put("You did not answer.", "आपने जवाब नहीं दिया।", "तुम्ही उत्तर दिले नाही.");
        put("You got it right!", "आपका जवाब सही है!", "तुमचे उत्तर बरोबर!");
        put("Not this time.", "इस बार नहीं।", "या वेळी नाही.");
        put("Top scores", "सबसे ज़्यादा अंक", "सर्वाधिक गुण");
        put("Share results", "नतीजे शेयर करें", "निकाल शेअर करा");
        put("Present", "उपस्थित", "उपस्थित");
        put("Next question", "अगला सवाल", "पुढचा प्रश्न");
        put("Show the answer", "जवाब दिखाएँ", "उत्तर दाखवा");
        put("Answer sent: {name}. Wait for the result…", "जवाब भेजा: {name}। नतीजे का इंतज़ार करें…", "उत्तर पाठवले: {name}. निकालाची वाट पाहा…");
        put("{name} seconds", "{name} सेकंड", "{name} सेकंद");
        put("Time is up", "समय खत्म", "वेळ संपली");
        put("Teach mode: save my steps as a guide", "टीच मोड: मेरे कदम गाइड के रूप में सेव करें", "शिकवा मोड: माझ्या पायऱ्या मार्गदर्शक म्हणून जतन करा");
        put("Teach mode: stop and save guide", "टीच मोड: रोकें और गाइड सेव करें", "शिकवा मोड: थांबवा आणि मार्गदर्शक जतन करा");
        put("Teach mode on: each step you tap is saved on their phone as a picture guide.", "टीच मोड चालू: आपका हर टैप उनके फ़ोन पर फ़ोटो गाइड के रूप में सेव होगा।", "शिकवा मोड चालू: तुमचा प्रत्येक टॅप त्यांच्या फोनवर फोटो-मार्गदर्शक म्हणून जतन होईल.");
        put("Teach mode off. They are asked to save the guide.", "टीच मोड बंद। उनसे गाइड सेव करने को कहा गया है।", "शिकवा मोड बंद. त्यांना मार्गदर्शक जतन करायला विचारले आहे.");
        put("Guide name, e.g. How to pay electricity bill", "गाइड का नाम, जैसे बिजली बिल कैसे भरें", "मार्गदर्शकाचे नाव, उदा. वीज बिल कसे भरायचे");
        put("{name} made a guide for you", "{name} ने आपके लिए गाइड बनाई", "{name} यांनी तुमच्यासाठी मार्गदर्शक बनवले");
        put("{name} steps, with a red circle where to tap. Save it to see it any time.", "{name} कदम, जहाँ टैप करना है वहाँ लाल गोला। कभी भी देखने के लिए सेव करें।", "{name} पायऱ्या, कुठे टॅप करायचे तिथे लाल वर्तुळ. कधीही पाहण्यासाठी जतन करा.");
        put("Save guide", "गाइड सेव करें", "मार्गदर्शक जतन करा");
        put("Guide from {name}", "{name} की गाइड", "{name} यांचे मार्गदर्शक");
        put("Could not open this picture.", "यह तस्वीर खुल नहीं सकी।", "हे चित्र उघडता आले नाही.");
        put("Reading the paper… (about 20 seconds)", "कागज़ पढ़ा जा रहा है… (लगभग 20 सेकंड)", "कागद वाचत आहे… (सुमारे 20 सेकंद)");
        put("Could not read this picture.", "यह तस्वीर पढ़ी नहीं जा सकी।", "हे चित्र वाचता आले नाही.");
        put("What this paper says", "इस कागज़ में क्या लिखा है", "या कागदावर काय लिहिले आहे");
        put("Read aloud", "ज़ोर से पढ़ें", "मोठ्याने वाचा");
        put("Scam Radar: {name}", "स्कैम रडार: {name}", "स्कॅम रडार: {name}");
        put("Call them now and check. Never let anyone share an OTP.", "अभी उन्हें कॉल करके पूछें। किसी को भी OTP न बताने दें।", "आत्ताच त्यांना फोन करून विचारा. कोणालाही OTP सांगू देऊ नका.");
        put("Microphone off", "माइक बंद", "माइक बंद");
        put("Read a paper now", "अभी कागज़ पढ़वाएँ", "आत्ता कागद वाचून घ्या");
        put("Photo of the paper", "कागज़ की फ़ोटो", "कागदाचा फोटो");
        put("No photo picker on this phone.", "इस फ़ोन में फ़ोटो चुनने वाला नहीं है।", "या फोनवर फोटो निवडणारे ॲप नाही.");
        put("Lower my hand", "मेरा हाथ नीचे करें", "माझा हात खाली करा");
        put("Raise my hand", "मेरा हाथ उठाएँ", "माझा हात वर करा");
        put("Hand raised", "हाथ उठाया", "हात वर केला");
        put("Hand lowered", "हाथ नीचे किया", "हात खाली केला");
        put("Flip to back camera", "पीछे का कैमरा", "मागचा कॅमेरा");
        put("Flip to front camera", "सामने का कैमरा", "पुढचा कॅमेरा");
        put("Off", "बंद", "बंद");
        put("Data saver on: smaller pictures, less mobile data.", "डेटा सेवर चालू: छोटी तस्वीरें, कम मोबाइल डेटा।", "डेटा सेव्हर चालू: लहान चित्रे, कमी मोबाइल डेटा.");
        put("Data saver off: full-quality pictures.", "डेटा सेवर बंद: पूरी क्वालिटी की तस्वीरें।", "डेटा सेव्हर बंद: पूर्ण दर्जाची चित्रे.");
        put("Back in the meeting. Microphone on.", "मीटिंग में वापस। माइक चालू।", "मीटिंगमध्ये परत. माइक चालू.");
        put("Back in the meeting.", "मीटिंग में वापस।", "मीटिंगमध्ये परत.");
        put("Delete", "डिलीट करें", "डिलीट करा");
        put("Close", "बंद करें", "बंद करा");
        put("Speaker", "स्पीकर", "स्पीकर");
        put("Phone", "फ़ोन", "फोन");
        put("Bluetooth", "ब्लूटूथ", "ब्लूटूथ");
        put("Earphones", "ईयरफ़ोन", "इअरफोन");
        put("Play sound on", "आवाज़ कहाँ सुनें", "आवाज कुठे ऐकायचा");
        put("Sound on loudspeaker", "आवाज़ स्पीकर पर", "आवाज स्पीकरवर");
        put("Sound on phone earpiece", "आवाज़ फ़ोन के कान वाले स्पीकर पर", "आवाज फोनच्या कानाजवळच्या स्पीकरवर");
        put("Chat", "चैट", "चॅट");
        put("More", "और", "अधिक");
        put("End", "समाप्त", "संपवा");
        put("Leave", "छोड़ें", "बाहेर पडा");
        put("Connecting…", "जुड़ रहे हैं…", "जोडत आहे…");
        put("person", "व्यक्ति", "व्यक्ती");
        put("people", "लोग", "लोक");
        put("Start a meeting", "मीटिंग शुरू करें", "मीटिंग सुरू करा");
        put("Up to 300 people. You get a link to send on WhatsApp.", "300 लोगों तक। WhatsApp पर भेजने के लिए लिंक मिलेगा।", "300 जणांपर्यंत. WhatsApp वर पाठवण्यासाठी लिंक मिळेल.");
        put("Join a meeting", "मीटिंग से जुड़ें", "मीटिंगमध्ये सामील व्हा");
        put("Private by design", "शुरू से निजी", "सुरुवातीपासून खाजगी");
        put("Settings", "सेटिंग्स", "सेटिंग्ज");
        put("History", "इतिहास", "इतिहास");
        put("Account", "खाता", "खाते");
        put("Meetings, reminders, history and your account", "मीटिंग, रिमाइंडर, इतिहास और आपका खाता", "मीटिंग, आठवण, इतिहास आणि तुमचे खाते");
        put("Works on mobile data or any Wi-Fi. Just share the link or the code.", "मोबाइल डेटा या किसी भी Wi-Fi पर चलता है। बस लिंक या कोड भेजें।", "मोबाइल डेटा किंवा कोणत्याही Wi-Fi वर चालते. फक्त लिंक किंवा कोड पाठवा.");
        put("Create meeting", "मीटिंग बनाएँ", "मीटिंग तयार करा");
        put("Paste the link or type the code", "लिंक पेस्ट करें या कोड लिखें", "लिंक पेस्ट करा किंवा कोड लिहा");
        put("Be there for your people,", "अपने लोगों के साथ रहें,", "आपल्या माणसांसोबत राहा,");
        put("from anywhere.", "कहीं से भी।", "कुठूनही.");
        put("Help family on their phone, call, or meet with a link. Free.", "परिवार की फ़ोन पर मदद करें, कॉल करें या लिंक से मिलें। मुफ़्त।", "कुटुंबीयांना फोनवर मदत करा, कॉल करा किंवा लिंकने भेटा. मोफत.");
        put("Create your free account", "अपना मुफ़्त खाता बनाएँ", "तुमचे मोफत खाते तयार करा");
        put("Keeps your circle and meetings the same on your phone and computer.", "आपका सर्कल और मीटिंग फ़ोन व कंप्यूटर पर एक जैसे रहते हैं।", "तुमचे सर्कल आणि मीटिंग फोन व कॉम्प्युटरवर सारखेच राहतात.");
        put("Your name", "आपका नाम", "तुमचे नाव");
        put("Email", "ईमेल", "ईमेल");
        put("Password", "पासवर्ड", "पासवर्ड");
        put("Password (at least 8 characters)", "पासवर्ड (कम से कम 8 अक्षर)", "पासवर्ड (किमान 8 अक्षरे)");
        put("Sign in", "साइन इन", "साइन इन");
        put("Create account", "खाता बनाएँ", "खाते तयार करा");
        put("Create a free account", "मुफ़्त खाता बनाएँ", "मोफत खाते तयार करा");
        put("I already have an account", "मेरा खाता पहले से है", "माझे खाते आधीच आहे");
        put("Forgot password?", "पासवर्ड भूल गए?", "पासवर्ड विसरलात?");
        put("Skip for now", "अभी छोड़ें", "आत्ता वगळा");
        put("Your password never leaves this phone.", "आपका पासवर्ड इस फ़ोन से बाहर नहीं जाता।", "तुमचा पासवर्ड या फोनबाहेर जात नाही.");
        put("Show", "दिखाएँ", "दाखवा");
        put("Hide", "छिपाएँ", "लपवा");
        put("Please wait…", "कृपया रुकें…", "कृपया थांबा…");
        put("Type your name.", "अपना नाम लिखें।", "तुमचे नाव लिहा.");
        put("Type a valid email address.", "सही ईमेल पता लिखें।", "योग्य ईमेल पत्ता लिहा.");
        put("The password needs at least 8 characters.", "पासवर्ड में कम से कम 8 अक्षर चाहिए।", "पासवर्डमध्ये किमान 8 अक्षरे हवीत.");
        put("Papa", "पापा", "बाबा");
        put("Mummy", "मम्मी", "आई");
        put("Didi", "दीदी", "ताई");
        put("You", "आप", "तुम्ही");
        put("Good morning", "सुप्रभात", "शुभ सकाळ");
        put("Good afternoon", "नमस्ते", "नमस्कार");
        put("Good evening", "शुभ संध्या", "शुभ संध्याकाळ");
        put("Welcome", "स्वागत है", "स्वागत आहे");
        put("YOUR CIRCLE", "आपका सर्कल", "तुमचे सर्कल");
        put("Your circle", "आपका सर्कल", "तुमचे सर्कल");
        put("In your circle", "आपके सर्कल में", "तुमच्या सर्कलमध्ये");
        put("Help {name}", "{name} की मदद करें", "{name} ला मदत करा");
        put("Call", "कॉल", "कॉल");
        put("Add your family", "अपने परिवार को जोड़ें", "तुमचे कुटुंब जोडा");
        put("Add someone", "किसी को जोड़ें", "कोणाला तरी जोडा");
        put("Add", "जोड़ें", "जोडा");
        put("New meeting", "नई मीटिंग", "नवीन मीटिंग");
        put("Join with code", "कोड से जुड़ें", "कोडने सामील व्हा");
        put("Share screen", "स्क्रीन दिखाएँ", "स्क्रीन दाखवा");
        put("Schedule", "शेड्यूल", "वेळापत्रक");
        put("I need help on this phone", "मुझे इस फ़ोन पर मदद चाहिए", "मला या फोनवर मदत हवी आहे");
        put("Nothing happens until you tap Allow. Banking screens stay hidden.", "जब तक आप Allow नहीं दबाते, कुछ नहीं होता। बैंकिंग स्क्रीन छिपी रहती हैं।", "तुम्ही Allow दाबेपर्यंत काहीही होत नाही. बँकिंग स्क्रीन लपलेल्या राहतात.");
        put("Connect", "जोड़ें", "जोडा");
        put("Send a message", "संदेश भेजें", "संदेश पाठवा");
        put("Not now", "अभी नहीं", "आत्ता नाही");
        put("Who should help you?", "कौन आपकी मदद करे?", "तुम्हाला कोणी मदत करावी?");
        put("Someone else (show a code)", "कोई और (कोड दिखाएँ)", "दुसरे कोणी (कोड दाखवा)");
        put("Add to your circle", "अपने सर्कल में जोड़ें", "तुमच्या सर्कलमध्ये जोडा");
        put("Name, e.g. Papa", "नाम, जैसे पापा", "नाव, उदा. बाबा");
        put("Create & send code", "कोड बनाएँ और भेजें", "कोड तयार करून पाठवा");
        put("I have a code", "मेरे पास कोड है", "माझ्याकडे कोड आहे");
        put("Their name", "उनका नाम", "त्यांचे नाव");
        put("Code they sent you", "उन्होंने भेजा कोड", "त्यांनी पाठवलेला कोड");
        put("Send code", "कोड भेजें", "कोड पाठवा");
        put("What can they do?", "वे क्या कर सकते हैं?", "ते काय करू शकतात?");
        put("Full control", "पूरा कंट्रोल", "पूर्ण नियंत्रण");
        put("Tap, swipe and type. Best for filling forms.", "टैप, स्वाइप और टाइप। फ़ॉर्म भरने के लिए सबसे अच्छा।",
                "टॅप, स्वाइप आणि टाइप. फॉर्म भरण्यासाठी उत्तम.");
        put("Tap and swipe only", "सिर्फ़ टैप और स्वाइप", "फक्त टॅप आणि स्वाइप");
        put("They can open apps and press buttons, but not type.", "वे ऐप खोल सकते हैं और बटन दबा सकते हैं, पर टाइप नहीं कर सकते।",
                "ते ॲप उघडू शकतात आणि बटणे दाबू शकतात, पण टाइप करू शकत नाहीत.");
        put("Watch only", "सिर्फ़ देखना", "फक्त पाहणे");
        put("They only see your screen and guide you by voice.", "वे सिर्फ़ आपकी स्क्रीन देखते हैं और बोलकर बताते हैं।",
                "ते फक्त तुमची स्क्रीन पाहतात आणि बोलून मार्गदर्शन करतात.");
        put("Change access", "एक्सेस बदलें", "ॲक्सेस बदला");
        put("Access", "एक्सेस", "ॲक्सेस");
        put("Change", "बदलें", "बदला");
        put("Connection dropped. Reconnecting…", "कनेक्शन टूट गया। फिर से जोड़ रहे हैं…", "कनेक्शन तुटले. पुन्हा जोडत आहोत…");
        put("Control many phones", "कई फ़ोन एक साथ चलाएँ", "अनेक फोन एकत्र चालवा");
        put("Fleet code", "Fleet कोड", "Fleet कोड");
        put("Joined", "जुड़े", "जोडलेले");
        put("Allowed", "अनुमति दी", "परवानगी दिली");
        put("Asked", "पूछा", "विचारले");
        put("Not yet", "अभी नहीं", "अजून नाही");
        put("Ask all phones for control", "सभी फ़ोन से कंट्रोल माँगें", "सर्व फोनकडे नियंत्रण मागा");
        put("All phones asked", "सभी फ़ोन से पूछ लिया", "सर्व फोनना विचारले");
        put("Same tap on all phones", "सभी फ़ोन पर एक जैसा टैप", "सर्व फोनवर एकच टॅप");
        put("Phones", "फ़ोन", "फोन");
        put("No phones yet", "अभी कोई फ़ोन नहीं", "अजून एकही फोन नाही");
        put("This phone is in a Fleet", "यह फ़ोन Fleet में है", "हा फोन Fleet मध्ये आहे");
        put("Waiting for the controller to ask", "कंट्रोल करने वाले के पूछने का इंतज़ार", "नियंत्रकाने विचारण्याची वाट");
        put("Good to know", "जानने लायक", "हे लक्षात ठेवा");
        put("End Fleet", "Fleet बंद करें", "Fleet बंद करा");
        put("Leave Fleet", "Fleet छोड़ें", "Fleet सोडा");
        put("Waiting for {name} to tap Allow…", "{name} के Allow दबाने का इंतज़ार…", "{name} ने परवानगी देण्याची वाट…");
        put("You can see the screen now. Taps work after they allow.", "अभी आप स्क्रीन देख सकते हैं। अनुमति मिलने के बाद टैप काम करेंगे।",
                "आता तुम्ही स्क्रीन पाहू शकता. परवानगी मिळाल्यावर टॅप काम करतील.");
        put("Ask to control", "कंट्रोल माँगें", "नियंत्रण मागा");
        put("Keyboard", "कीबोर्ड", "कीबोर्ड");
        put("Type here: it appears on their phone", "यहाँ टाइप करें: उनके फ़ोन पर आएगा", "इथे टाइप करा: त्यांच्या फोनवर येईल");
        put("First tap the box on their screen, then type here.", "पहले उनकी स्क्रीन पर बॉक्स टैप करें, फिर यहाँ टाइप करें।",
                "आधी त्यांच्या स्क्रीनवरील बॉक्सवर टॅप करा, मग इथे टाइप करा.");
        put("Connecting to {name}'s screen…", "{name} की स्क्रीन से जुड़ रहे हैं…", "{name} च्या स्क्रीनशी जोडत आहोत…");
        put("Watching", "देख रहे हैं", "पाहत आहात");
        put("Remote help", "रिमोट मदद", "रिमोट मदत");
        put("Get help on this phone", "इस फ़ोन पर मदद लें", "या फोनवर मदत घ्या");
        put("Someone you trust sees your screen and can tap on it, only after you tap Allow.",
                "आपका भरोसेमंद व्यक्ति आपकी स्क्रीन देखता है और आपके Allow दबाने के बाद ही टैप कर सकता है।",
                "तुमच्या विश्वासातील व्यक्ती तुमची स्क्रीन पाहते आणि तुम्ही परवानगी दिल्यावरच टॅप करू शकते.");
        put("Help someone", "किसी की मदद करें", "कोणाला तरी मदत करा");
        put("Their phone opens full screen on yours. Tap on it to help, like sitting next to them.",
                "उनका फ़ोन आपके फ़ोन पर पूरी स्क्रीन में खुलता है। उस पर टैप करके मदद करें, जैसे पास बैठे हों।",
                "त्यांचा फोन तुमच्या फोनवर पूर्ण स्क्रीनवर उघडतो. त्यावर टॅप करून मदत करा, जणू शेजारी बसला आहात.");
        put("Many phones at once? Use Kindesk Fleet.", "एक साथ कई फ़ोन? Kindesk Fleet इस्तेमाल करें।",
                "एकाच वेळी अनेक फोन? Kindesk Fleet वापरा.");
        put("Who do you want to help?", "आप किसकी मदद करना चाहते हैं?", "तुम्हाला कोणाला मदत करायची आहे?");
        put("Someone else (type their code)", "कोई और (उनका कोड टाइप करें)", "दुसरे कोणी (त्यांचा कोड टाइप करा)");
        put("Hang up first", "पहले कॉल काटें", "आधी कॉल बंद करा");
        put("\u26A0 You are on a phone call. Scammers call and ask people to allow control. Hang up first. If this is really your family, talk inside Kindesk instead.",
                "\u26A0 आप फ़ोन कॉल पर हैं। ठग कॉल करके कंट्रोल की अनुमति माँगते हैं। पहले कॉल काटें। अगर सच में आपका परिवार है, तो Kindesk के अंदर ही बात करें।",
                "\u26A0 तुम्ही फोन कॉलवर आहात. फसवणूक करणारे कॉल करून नियंत्रणाची परवानगी मागतात. आधी कॉल बंद करा. खरंच तुमचं कुटुंब असेल, तर Kindesk मध्येच बोला.");
        put("This person is not in your circle, so they can only watch. To let them tap and type, add them to your circle first.",
                "यह व्यक्ति आपके सर्कल में नहीं है, इसलिए वे सिर्फ़ देख सकते हैं। टैप और टाइप करने देने के लिए पहले उन्हें सर्कल में जोड़ें।",
                "ही व्यक्ती तुमच्या वर्तुळात नाही, म्हणून ती फक्त पाहू शकते. टॅप आणि टाइप करू देण्यासाठी आधी तिला वर्तुळात जोडा.");
        put("Let people outside my circle control this phone", "सर्कल के बाहर के लोगों को इस फ़ोन का कंट्रोल दें",
                "वर्तुळाबाहेरील लोकांना हा फोन नियंत्रित करू द्या");
        put("Are you sure?", "क्या आप पक्का चाहते हैं?", "तुम्हाला खात्री आहे?");
        put("Keep it off", "बंद ही रखें", "बंदच ठेवा");
        put("Trust this Fleet", "इस Fleet पर भरोसा करें", "या Fleet वर विश्वास ठेवा");
        put("Trust this Fleet?", "इस Fleet पर भरोसा करें?", "या Fleet वर विश्वास ठेवायचा?");
        put("The controller can only watch for now", "अभी कंट्रोल करने वाला सिर्फ़ देख सकता है", "सध्या नियंत्रक फक्त पाहू शकतो");
        put("You trusted this Fleet for this session.", "आपने इस सत्र के लिए इस Fleet पर भरोसा किया।",
                "तुम्ही या सत्रासाठी या Fleet वर विश्वास ठेवला.");
        put("Smart", "स्मार्ट", "स्मार्ट");
        put("Same button by its name. Any phone models.", "नाम से वही बटन। किसी भी मॉडल के फ़ोन।",
                "नावाने तेच बटण. कोणत्याही मॉडेलचे फोन.");
        put("Exact spot", "बिल्कुल वही जगह", "अगदी तीच जागा");
        put("Same place on the screen. Same model phones only.", "स्क्रीन पर वही जगह। सिर्फ़ एक जैसे मॉडल के फ़ोन।",
                "स्क्रीनवर तीच जागा. फक्त एकाच मॉडेलचे फोन.");
        put("Do on all phones", "सभी फ़ोन पर करें", "सर्व फोनवर करा");
        put("Tap a button", "बटन दबाएँ", "बटण दाबा");
        put("Open an app", "ऐप खोलें", "ॲप उघडा");
        put("Open a link", "लिंक खोलें", "लिंक उघडा");
        put("Type", "टाइप करें", "टाइप करा");
        put("Not found", "नहीं मिला", "सापडले नाही");
        put("Tap on all", "सभी पर दबाएँ", "सर्वांवर दाबा");
        put("Open on all", "सभी पर खोलें", "सर्वांवर उघडा");
        // Kindesk Tools
        put("Kindesk Tools", "Kindesk टूल्स", "Kindesk टूल्स");
        put("Switch on the tools you need. All free during the launch.", "जो टूल चाहिए उसे चालू करें। लॉन्च के दौरान सब मुफ़्त।",
                "हवी ती टूल्स चालू करा. लॉन्चच्या काळात सर्व मोफत.");
        put("See all tools", "सभी टूल देखें", "सर्व टूल्स पाहा");
        put("Task tracker", "काम सूची", "कामांची यादी");
        put("Meeting pack", "मीटिंग पैक", "मीटिंग पॅक");
        put("Smart notes", "स्मार्ट नोट्स", "स्मार्ट नोट्स");
        put("Live translation", "लाइव अनुवाद", "थेट भाषांतर");
        put("Ask your meetings", "अपनी मीटिंग से पूछें", "तुमच्या मीटिंगला विचारा");
        put("Guide maker", "गाइड मेकर", "मार्गदर्शक तयार करा");
        put("Pointer and draw", "पॉइंटर और ड्रॉ", "पॉइंटर आणि रेखाटन");
        put("Phone Doctor", "फ़ोन डॉक्टर", "फोन डॉक्टर");
        put("Call guard", "कॉल गार्ड", "कॉल गार्ड");
        put("Teach mode", "सिखाने वाला मोड", "शिकवणी मोड");
        put("Scam Radar family alert", "स्कैम रडार परिवार अलर्ट", "फसवणूक रडार कुटुंब सूचना");
        put("Document reader", "दस्तावेज़ रीडर", "कागदपत्र वाचक");
        put("Setup recipes", "सेटअप रेसिपी", "सेटअप रेसिपी");
        put("Class quiz and attendance", "क्लास क्विज़ और हाज़िरी", "वर्ग प्रश्नमंजुषा आणि हजेरी");
        put("Coming soon", "जल्द आ रहा है", "लवकरच येत आहे");
        put("Tell me first", "मुझे पहले बताएँ", "मला आधी सांगा");
        put("Always on", "हमेशा चालू", "नेहमी चालू");
        put("Share meeting pack", "मीटिंग पैक भेजें", "मीटिंग पॅक पाठवा");
        put("Send the meeting pack?", "मीटिंग पैक भेजें?", "मीटिंग पॅक पाठवायचा?");
        put("Add task", "काम जोड़ें", "काम जोडा");
        put("Share list", "सूची भेजें", "यादी पाठवा");
        put("Start a guide", "गाइड शुरू करें", "मार्गदर्शक सुरू करा");
        put("Finish and share", "पूरा करें और भेजें", "पूर्ण करा आणि पाठवा");
        put("Record", "रिकॉर्ड करें", "रेकॉर्ड करा");
        put("Stop and save", "रोकें और सहेजें", "थांबवा आणि जतन करा");
        put("Run a recipe", "रेसिपी चलाएँ", "रेसिपी चालवा");
        put("Battery", "बैटरी", "बॅटरी");
        put("Storage", "स्टोरेज", "स्टोरेज");
        put("Internet", "इंटरनेट", "इंटरनेट");
        put("Airplane mode", "हवाई जहाज़ मोड", "विमान मोड");
        put("Sound", "आवाज़", "आवाज");
        put("Check again", "फिर जाँचें", "पुन्हा तपासा");
        // AI mode and plans
        put("AI minutes", "AI मिनट्स", "AI इतिवृत्त");
        put("Translate captions", "कैप्शन का अनुवाद", "कॅप्शनचे भाषांतर");
        put("Ask about this meeting", "इस मीटिंग के बारे में पूछें", "या मीटिंगबद्दल विचारा");
        put("Ask your meeting", "अपनी मीटिंग से पूछें", "तुमच्या मीटिंगला विचारा");
        put("AI is writing the minutes…", "AI मिनट्स लिख रहा है…", "AI इतिवृत्त लिहित आहे…");
        put("Looking through the meeting…", "मीटिंग में खोज रहे हैं…", "मीटिंगमध्ये शोधत आहे…");
        put("AI can make mistakes. Check names and numbers.", "AI से गलती हो सकती है। नाम और आँकड़े जाँच लें।",
                "AI कडून चूक होऊ शकते. नावे आणि आकडे तपासा.");
        put("Kindesk Plans", "Kindesk प्लान", "Kindesk प्लॅन");
        put("Your plan", "आपका प्लान", "तुमचा प्लॅन");
        put("Launch offer", "लॉन्च ऑफ़र", "लॉन्च ऑफर");
        put("AI credits this month", "इस महीने के AI क्रेडिट", "या महिन्याचे AI क्रेडिट");
        put("See plans and recharge", "प्लान और रिचार्ज देखें", "प्लॅन आणि रिचार्ज पाहा");
        put("Upgrade", "अपग्रेड करें", "अपग्रेड करा");
        put("Premium · free in the launch offer", "प्रीमियम · लॉन्च ऑफ़र में मुफ़्त", "प्रीमियम · लॉन्च ऑफरमध्ये मोफत");
        put("Free", "मुफ़्त", "मोफत");
        put("RECHARGE WITH KINS", "Kins से रिचार्ज करें", "Kins ने रिचार्ज करा");
        put("month", "महीना", "महिना");
        put("year", "साल", "वर्ष");
        put("Share & See", "दिखाएँ और देखें", "दाखवा आणि पाहा");
        put("Show my screen", "मेरी स्क्रीन दिखाएँ", "माझी स्क्रीन दाखवा");
        put("See a screen", "स्क्रीन देखें", "स्क्रीन पाहा");
        put("Kindesk gives you a code. Send it, and others see your screen.",
                "Kindesk आपको एक कोड देगा। उसे भेजें, और दूसरे आपकी स्क्रीन देखेंगे।",
                "Kindesk तुम्हाला एक कोड देईल. तो पाठवा, आणि इतर तुमची स्क्रीन पाहतील.");
        put("Type the code someone sent you to see their screen or join their meeting.",
                "किसी के भेजे कोड को टाइप करें, उनकी स्क्रीन देखने या मीटिंग में जुड़ने के लिए।",
                "कोणी पाठवलेला कोड टाइप करा, त्यांची स्क्रीन पाहण्यासाठी किंवा मीटिंगमध्ये जाण्यासाठी.");
        put("Send code again", "कोड फिर भेजें", "कोड पुन्हा पाठवा");
        put("Rename", "नाम बदलें", "नाव बदला");
        put("Remove from circle", "सर्कल से हटाएँ", "सर्कलमधून काढा");
        put("Remove", "हटाएँ", "काढा");
        put("Join meeting", "मीटिंग से जुड़ें", "मीटिंगमध्ये सामील व्हा");
        put("Join", "जुड़ें", "सामील व्हा");
        put("Home", "होम", "होम");
        put("Circle", "सर्कल", "सर्कल");
        put("Meetings", "मीटिंग", "मीटिंग");
        put("Profile", "प्रोफ़ाइल", "प्रोफाइल");
        put("Change my name", "मेरा नाम बदलें", "माझे नाव बदला");
        put("Account and sync", "खाता और सिंक", "खाते आणि सिंक");
        put("Check for updates", "अपडेट देखें", "अपडेट तपासा");
        put("Sign out", "साइन आउट", "साइन आउट");
        put("Sign in or create account", "साइन इन करें या खाता बनाएँ", "साइन इन करा किंवा खाते तयार करा");
        put("Not signed in", "साइन इन नहीं", "साइन इन केलेले नाही");
        put("Last used", "आख़िरी बार", "शेवटचा वापर");
        put("Waiting for {name}", "{name} का इंतज़ार", "{name} ची वाट पाहत आहे");
        put("Send a reminder", "याद दिलाएँ", "आठवण करून द्या");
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
        // Get ready page and Kindesk Fleet
        put("Get Kindesk ready", "Kindesk तैयार करें", "Kindesk तयार करा");
        put("Turn these on once so meetings and remote help work smoothly. You can change them any time.",
                "इन्हें एक बार चालू करें ताकि मीटिंग और रिमोट मदद आसानी से चलें। आप इन्हें कभी भी बदल सकते हैं।",
                "मीटिंग आणि रिमोट मदत नीट चालावी म्हणून हे एकदा चालू करा. तुम्ही हे कधीही बदलू शकता.");
        put("Remote help switch", "रिमोट मदद स्विच", "रिमोट मदत स्विच");
        put("Microphone", "माइक्रोफ़ोन", "मायक्रोफोन");
        put("Notifications", "सूचनाएँ", "सूचना");
        put("Show Stop button over other apps", "दूसरे ऐप्स पर रोकें बटन दिखाएँ", "इतर ॲप्सवर थांबवा बटण दाखवा");
        put("Screen sharing", "स्क्रीन शेयर करना", "स्क्रीन शेअर करणे");
        put("Turn on", "चालू करें", "चालू करा");
        put("On", "चालू", "चालू");
        put("Done", "हो गया", "झाले");
        put("I'll do this later", "मैं यह बाद में करूँगा", "मी हे नंतर करेन");
        put("App permissions (remote help, mic, camera)", "ऐप अनुमतियाँ (रिमोट मदद, माइक, कैमरा)",
                "ॲप परवानग्या (रिमोट मदत, माइक, कॅमेरा)");
        put("Share and allow", "शेयर करें और अनुमति दें", "शेअर करा आणि परवानगी द्या");
        put("Kindesk Fleet · control many phones", "Kindesk Fleet · कई फ़ोन एक साथ चलाएँ",
                "Kindesk Fleet · अनेक फोन एकत्र चालवा");
        put("Kindesk Fleet is ready", "Kindesk Fleet तैयार है", "Kindesk Fleet तयार आहे");
        put("Send code", "कोड भेजें", "कोड पाठवा");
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
