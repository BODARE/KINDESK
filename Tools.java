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
        final String price;
        final boolean ready;

        Tool(String id, String module, String name, String does, String forWho, String price, boolean ready) {
            this.id = id;
            this.module = module;
            this.name = name;
            this.does = does;
            this.forWho = forWho;
            this.price = price;
            this.ready = ready;
        }
    }

    static final String[] MODULES = {"Meetings", "Share & See", "Remote help", "Kindesk Fleet"};

    static final Tool[] ALL = {
            // Meetings
            new Tool(TASKS, "Meetings", "Task tracker",
                    "Note who does what by when, during the meeting. Nothing agreed gets forgotten.",
                    "Offices, teams, college staff", "Free", true),
            new Tool(PACK, "Meetings", "Meeting pack",
                    "When the meeting ends: people, time, decisions, tasks and notes in one message, ready for WhatsApp.",
                    "Managers, teachers, committees", "5 Kins a meeting", true),
            new Tool(NOTES, "Meetings", "Smart notes",
                    "Writes notes from live captions and picks out decisions, action items and questions.",
                    "Anyone who hates writing minutes", "Free", true),
            new Tool("translate", "Meetings", "Live translation",
                    "One person speaks Marathi, another reads English captions, and the other way round.",
                    "Mixed-language teams and classes", "Kindesk Pro", false),
            new Tool("ask", "Meetings", "Ask your meetings",
                    "Ask \"What price did we agree last month?\" and get the answer from past meetings.",
                    "Business owners, sales teams", "Kindesk Pro", false),
            // Share & See
            new Tool(GUIDE, "Share & See", "Guide maker",
                    "Show something once while sharing; get step-by-step pictures with your words to send to 100 people.",
                    "Trainers, HR, teachers, shops", "10 Kins a guide", true),
            new Tool("pointer", "Share & See", "Pointer and draw",
                    "Circle and point on the shared screen while you explain.",
                    "Teachers, sales demos", "Free", false),
            // Remote help
            new Tool(DOCTOR, "Remote help", "Phone Doctor",
                    "Battery, storage, mobile data, Wi-Fi and sound of the other phone in one look, with one-tap fixes.",
                    "Children helping parents, mobile shops", "Free", true),
            new Tool(CALL_GUARD, "Remote help", "Call guard",
                    "No one can be allowed to control the phone during a phone call: how screen-sharing scams work.",
                    "Every family", "Free, always", true),
            new Tool("guides", "Remote help", "Teach mode",
                    "Help once; next time arrows and voice guide Papa through the same steps alone.",
                    "Parents learning their phone", "Kindesk Care", false),
            new Tool("scamradar", "Remote help", "Scam Radar family alert",
                    "If a scam-like moment happens on Papa's phone, his son gets an alert at once.",
                    "Children living away from parents", "Kindesk Care", false),
            new Tool("docreader", "Remote help", "Document reader",
                    "Papa shows a paper to the camera; the numbers and names are read clearly for the helper.",
                    "Form filling for parents", "Kindesk Care", false),
            // Fleet
            new Tool(RECIPES, "Kindesk Fleet", "Setup recipes",
                    "Do a setup once and save it as a recipe; next time run it on every phone with one tap.",
                    "Colleges, CSC centres, companies", "Kindesk Pro", true),
            new Tool("classquiz", "Kindesk Fleet", "Class quiz and attendance",
                    "A live quiz on every student's phone, marks and attendance straight into a sheet.",
                    "Schools and colleges", "Kindesk Pro", false),
    };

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
