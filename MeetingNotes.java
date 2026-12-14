package app.kindesk;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Meeting notes made on this device only: what was said (from live captions) and the public chat,
 * plus a short summary worked out here, with no cloud and no AI service.
 *
 * The summary picks out: who spoke most, the main topics (most used words), action items
 * ("will", "need to", "deadline"…), decisions ("agreed", "decided"…) and open questions.
 */
final class MeetingNotes {

    static final int MAX_LINES = 3000;
    static final int MAX_CHARS = 60_000;

    static final class Line {
        final long at;
        final String who;
        final String text;
        final boolean chat;

        Line(long at, String who, String text, boolean chat) {
            this.at = at;
            this.who = who;
            this.text = text;
            this.chat = chat;
        }
    }

    private final List<Line> lines = new ArrayList<>();

    private static final Set<String> STOP = new HashSet<>(Arrays.asList((
            "the a an and or but if then than that this these those there here what which who whom whose when where why how "
                    + "is are was were be been being am do does did done have has had having i you he she it we they me him her us them "
                    + "my your his its our their mine yours ours theirs to of in on at by for with about from into over under up down out "
                    + "off again further once all any both each few more most other some such no nor not only own same so too very can "
                    + "will just should now also yes okay ok yeah hello hi thanks thank please sir madam let lets get got go going gonna "
                    + "like well know think right one two make made need want see say said would could might must shall may much many "
                    + "really actually today tomorrow time thing things everyone everybody something anything nothing")
            .split(" ")));

    private static final String[] ACTION = {"will ", "i'll", "we'll", "need to", "needs to", "have to", "has to", "must ",
        "should ", "todo", "to do", "to-do", "deadline", "by tomorrow", "by monday", "by tuesday", "by wednesday",
        "by thursday", "by friday", "by saturday", "by sunday", "by next", "assign", "follow up", "follow-up", "send ",
        "submit", "prepare", "complete", "finish", "action item"};
    private static final String[] DECISION = {"decided", "decision", "agreed", "agree on", "finalised", "finalized",
        "final ", "approved", "confirmed", "we go with", "let's go with", "settled"};

    synchronized void add(String who, String text, boolean chat) {
        if (text == null) return;
        String t = text.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return;
        if (lines.size() >= MAX_LINES) lines.remove(0);
        lines.add(new Line(System.currentTimeMillis(), who == null ? "Someone" : who, t, chat));
    }

    synchronized boolean isEmpty() {
        return lines.isEmpty();
    }

    synchronized int size() {
        return lines.size();
    }

    /** Summary first, then the full notes. */
    synchronized String render(String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("MEETING NOTES: ").append(title).append('\n');
        sb.append("Made on this device from live captions and the public chat.\n\n");
        sb.append(summary());
        sb.append("\nFULL NOTES\n");
        SimpleDateFormat t = new SimpleDateFormat("HH:mm", Locale.getDefault());
        for (Line l : lines) {
            if (sb.length() > MAX_CHARS) {
                sb.append("… (notes cut here to keep the saved history small)\n");
                break;
            }
            sb.append(t.format(new Date(l.at))).append("  ").append(l.who).append(l.chat ? " (chat): " : ": ")
                    .append(l.text).append('\n');
        }
        return sb.toString();
    }

    synchronized String summary() {
        StringBuilder sb = new StringBuilder("SUMMARY\n");
        if (lines.isEmpty()) return sb.append("Nothing was noted.\n").toString();

        Map<String, Integer> byPerson = new LinkedHashMap<>();
        Map<String, Integer> words = new LinkedHashMap<>();
        List<String> actions = new ArrayList<>();
        List<String> decisions = new ArrayList<>();
        List<String> questions = new ArrayList<>();
        for (Line l : lines) {
            byPerson.merge(l.who, l.text.split(" ").length, Integer::sum);
            for (String w : l.text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}']+")) {
                String x = w.replace("'", "");
                if (x.length() < 4 || STOP.contains(x) || x.matches("\\d+")) continue;
                words.merge(x, 1, Integer::sum);
            }
            String low = " " + l.text.toLowerCase(Locale.ROOT) + " ";
            String said = l.who + ": " + l.text;
            if (l.text.endsWith("?")) addOnce(questions, said);
            else if (containsAny(low, DECISION)) addOnce(decisions, said);
            else if (containsAny(low, ACTION)) addOnce(actions, said);
        }

        long minutes = Math.max(0, (lines.get(lines.size() - 1).at - lines.get(0).at) / 60_000L);
        sb.append("Notes cover ").append(Planner.duration(minutes)).append(", ").append(lines.size())
                .append(" lines from ").append(byPerson.size()).append(byPerson.size() == 1 ? " person" : " people")
                .append(".\n");

        List<Map.Entry<String, Integer>> people = new ArrayList<>(byPerson.entrySet());
        people.sort((a, b) -> b.getValue() - a.getValue());
        sb.append("Spoke most: ");
        for (int i = 0; i < Math.min(3, people.size()); i++) {
            if (i > 0) sb.append(", ");
            sb.append(people.get(i).getKey()).append(" (").append(people.get(i).getValue()).append(" words)");
        }
        sb.append('\n');

        List<Map.Entry<String, Integer>> top = new ArrayList<>(words.entrySet());
        top.sort((a, b) -> b.getValue() - a.getValue());
        List<String> topics = new ArrayList<>();
        for (Map.Entry<String, Integer> e : top) {
            if (e.getValue() < 2 || topics.size() >= 8) break;
            topics.add(e.getKey());
        }
        if (!topics.isEmpty()) sb.append("Main topics: ").append(String.join(", ", topics)).append('\n');

        list(sb, "Decisions", decisions);
        list(sb, "Action items", actions);
        list(sb, "Open questions", questions);
        return sb.toString();
    }

    private static void list(StringBuilder sb, String heading, List<String> items) {
        if (items.isEmpty()) return;
        sb.append('\n').append(heading).append(":\n");
        for (int i = 0; i < Math.min(10, items.size()); i++) sb.append("• ").append(items.get(i)).append('\n');
        if (items.size() > 10) sb.append("• … and ").append(items.size() - 10).append(" more in the full notes\n");
    }

    private static boolean containsAny(String low, String[] keys) {
        for (String k : keys) {
            if (low.contains(k)) return true;
        }
        return false;
    }

    private static void addOnce(List<String> list, String s) {
        if (!list.contains(s)) list.add(s);
    }
}
