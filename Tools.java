package app.kindesk;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Kindesk Tools: extra tools people switch on, like plugins. Each one belongs to a module, says what work it
 * saves and for whom, and has a price. Everything is free during the launch; later some cost Kins.
 * Ready tools work today; the others are shown as coming soon so people know what is on the way.
 */
final class Tools {

    static final String TASKS = "tasks";
    static final String PACK = "pack";
    static final String NOTES = "notes";
    static final String AI_MINUTES = "aiminutes";
    static final String TRANSLATE = "translate";
    static final String ASK = "ask";
    static final String GUIDE = "guide";
    static final String DOCTOR = "doctor";
    static final String RECIPES = "recipes";
    static final String CALL_GUARD = "callguard";

    static final class Tool {
        final String id;
        final String module;
        final String name;
        final String does;
        final String forWho;
        final String plan;      // "Free", "Kindesk Care" or "Kindesk Pro"
        final boolean premium;  // costs us money (AI, servers) or is for businesses
        final boolean ready;

        Tool(String id, String module, String name, String does, String forWho, String plan, boolean ready) {
            this.id = id;
            this.module = module;
            this.name = name;
            this.does = does;
            this.forWho = forWho;
            this.plan = plan;
            this.premium = !"Free".equals(plan);
            this.ready = ready;
        }
    }

    static final String[] MODULES = {"Meetings", "Share & See", "Remote help", "Kindesk Fleet"};

    static final Tool[] ALL = {
            // Meetings
            new Tool(AI_MINUTES, "Meetings", "AI minutes",
                    "AI writes the minutes in Marathi, Hindi or English: summary, decisions, action items, questions.",
                    "Offices, committees, college staff", "Kindesk Pro", true),
            new Tool(TRANSLATE, "Meetings", "Live translation",
                    "Captions of what others say, translated into your language as they speak.",
                    "Mixed-language teams and classes", "Kindesk Pro", true),
            new Tool(ASK, "Meetings", "Ask your meeting",
                    "Ask \"What price did we agree?\" and get the answer from what was said.",
                    "Business owners, sales teams", "Kindesk Pro", true),
            new Tool(TASKS, "Meetings", "Task tracker",
                    "Note who does what by when, during the meeting. Nothing agreed gets forgotten.",
                    "Offices, teams, college staff", "Free", true),
            new Tool(PACK, "Meetings", "Meeting pack",
                    "When the meeting ends: people, time, tasks, notes and AI minutes in one message for WhatsApp.",
                    "Managers, teachers, committees", "Free", true),
            new Tool(NOTES, "Meetings", "Smart notes",
                    "Writes notes from live captions on this phone and picks out decisions and action items.",
                    "Anyone who hates writing minutes", "Free", true),
            // Share & See
            new Tool(GUIDE, "Share & See", "Guide maker",
                    "Show something once while sharing; get step-by-step pictures to send to 100 people.",
                    "Trainers, HR, teachers, shops", "Free", true),
            new Tool("pointer", "Share & See", "Pointer and draw",
                    "Draw a circle or show \"tap here\" on the shared screen. On a helped phone it shows on top of "
                            + "their apps.", "Helpers, teachers, sales demos", "Free", true),
            // Remote help
            new Tool(DOCTOR, "Remote help", "Phone Doctor",
                    "Battery, storage, mobile data, Wi-Fi and sound of the other phone in one look, with one-tap fixes.",
                    "Children helping parents, mobile shops", "Free", true),
            new Tool(CALL_GUARD, "Remote help", "Call guard",
                    "No one can be allowed to control the phone during a phone call: how screen-sharing scams work.",
                    "Every family", "Free", true),
            new Tool("guides", "Remote help", "Teach mode",
                    "Help once: every step you tap is saved on Papa's phone as numbered pictures with a red circle "
                            + "where to tap. Next time he follows the guide alone.",
                    "Parents learning their phone", "Free", true),
            new Tool("scamradar", "Remote help", "Scam Radar family alert",
                    "If someone outside the family asks to control Papa's phone, or the screen is shared during a "
                            + "phone call, everyone in his circle gets an alert. Locked: the server can't read it.",
                    "Children living away from parents", "Free", true),
            new Tool("docreader", "Remote help", "Document reader",
                    "A photo of a bill, letter or form (or the shared screen) is read and explained in Marathi, Hindi "
                            + "or English, read aloud, with a warning first if it looks like a scam.",
                    "Parents, form filling, bills", "Kindesk Care", true),
            // Fleet
            new Tool(RECIPES, "Kindesk Fleet", "Setup recipes",
                    "Do a setup once and save it as a recipe; next time run it on every phone with one tap.",
                    "Colleges, CSC centres, companies", "Kindesk Pro", true),
            new Tool("classquiz", "Kindesk Fleet", "Class quiz and attendance",
                    "A live quiz on every student's phone with a timer, points for speed and a top-10 board. Share "
                            + "results and who was present in one tap.",
                    "Schools, colleges, trainers", "Kindesk Pro", true),
    };

    static Tool find(String id) {
        for (Tool t : ALL) if (t.id.equals(id)) return t;
        return null;
    }

    /** Switched on, and allowed by the plan (Premium tools: launch offer or a paid plan). */
    static boolean usable(Context c, String id) {
        Tool t = find(id);
        if (t == null || !on(c, id)) return false;
        return !t.premium || Plans.premium(c);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("kindesk", Context.MODE_PRIVATE);
    }

    /** Ready tools are on until the person turns them off in the Tools page. */
    static boolean on(Context c, String id) {
        if (c == null) return true;
        return prefs(c).getBoolean("tool_" + id, true);
    }

    static void set(Context c, String id, boolean on) {
        prefs(c).edit().putBoolean("tool_" + id, on).apply();
    }

    /** Coming-soon tools the person asked to hear about first. */
    static boolean wanted(Context c, String id) {
        return prefs(c).getBoolean("want_" + id, false);
    }

    static void want(Context c, String id) {
        prefs(c).edit().putBoolean("want_" + id, true).apply();
    }

    private Tools() {
    }
}
