package app.kindesk;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Writes this person's meeting history while they are in a meeting: when it started and
 * ended, who was there (names only), and how many chats, raised hands and polls there were.
 * Kept on this device; synced, locked, only if the person signed in. Used on Android and Windows.
 */
final class MeetingLog {

    private final File folder;
    private final Planner planner;
    private final Planner.Visit visit;
    private final Set<Integer> handsUp = new HashSet<>();
    private final Set<Integer> pollsSeen = new HashSet<>();
    private volatile List<String> lastNames = new ArrayList<>();
    private long lastSave;
    private boolean ended;

    private MeetingLog(File folder, String code, boolean host) {
        this.folder = folder;
        this.planner = Planner.open(folder);
        this.visit = planner.startVisit(code, host);
        Planner.saveShared();
    }

    /** Never fails: if history cannot be written the meeting still works. */
    static MeetingLog start(File folder, String code, boolean host) {
        try {
            return new MeetingLog(folder, code, host);
        } catch (RuntimeException e) {
            return null;
        }
    }

    synchronized void roster(List<Room.Person> people) {
        if (ended) return;
        List<String> names = new ArrayList<>();
        for (Room.Person p : people) {
            names.add(p.name);
            if (p.hand && handsUp.add(p.id)) visit.hands++;
            if (!p.hand) handsUp.remove(p.id);
        }
        lastNames = names;
        planner.seen(visit, names);
        saveNowAndThen();
    }

    synchronized void chat() {
        if (!ended) visit.chats++;
    }

    synchronized void poll(Room.Poll p) {
        if (!ended && p != null && pollsSeen.add(p.id)) visit.polls++;
    }

    synchronized void recording(boolean on) {
        if (!ended && on) visit.recorded = true;
    }

    /** The meeting ended for this person: save, and sync if signed in. */
    void end() {
        synchronized (this) {
            if (ended) return;
            ended = true;
            planner.endVisit(visit, lastNames);
        }
        Planner.saveShared();
        Account.syncSoon(folder, planner, null);
    }

    private void saveNowAndThen() {
        long now = System.currentTimeMillis();
        if (now - lastSave > 60_000L) {
            lastSave = now;
            Thread t = new Thread(Planner::saveShared, "kindesk-save");
            t.setDaemon(true);
            t.start();
        }
    }
}
