package app.kindesk;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Meeting tools with their own small screens: send a file, class quiz, Teach mode guides. */
final class MeetingTools {

    static final int REQUEST_FILE = 61;

    private MeetingTools() {
    }

    // ------------------------------------------------------------------ send a file

    static void pickFile(MeetingActivity a) {
        MeetingSession s = MeetingSession.current;
        if (s != null && s.sendingFile != null) {
            Toast.makeText(a, Lang.t("Still sending {name}: {n}%", s.sendingFile)
                    .replace("{n}", String.valueOf(s.sendingPercent)), Toast.LENGTH_SHORT).show();
            return;
        }
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("*/*");
        pick.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"image/*", "application/pdf", "video/*", "audio/*",
                "text/*", "application/*"});
        try {
            a.startActivityForResult(pick, REQUEST_FILE);
        } catch (RuntimeException e) {
            Toast.makeText(a, Lang.t("No file picker on this phone."), Toast.LENGTH_SHORT).show();
        }
    }

    static void onFilePicked(MeetingActivity a, Uri uri) {
        MeetingSession s = MeetingSession.current;
        if (s == null || uri == null) return;
        String name = "file";
        long size = -1;
        try (Cursor c = a.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0) name = c.getString(ni);
                if (si >= 0) size = c.getLong(si);
            }
        } catch (RuntimeException ignored) {
            // Use the defaults.
        }
        if (size <= 0) {
            Toast.makeText(a, Lang.t("Could not read this file."), Toast.LENGTH_SHORT).show();
            return;
        }
        if (size > Room.MAX_FILE) {
            Toast.makeText(a, Lang.t("Files up to 25 MB can be sent."), Toast.LENGTH_LONG).show();
            return;
        }
        String mime = a.getContentResolver().getType(uri);
        final String fname = name;
        final long fsize = size;
        List<Room.Person> others = new ArrayList<>();
        for (Room.Person p : s.people) if (p.id != s.myId) others.add(p);
        if (others.isEmpty()) {
            Toast.makeText(a, Lang.t("No one else is here yet."), Toast.LENGTH_SHORT).show();
            return;
        }
        if (others.size() == 1) {
            send(a, s, uri, fname, mime, fsize, others.get(0).id, others.get(0).name);
            return;
        }
        String[] names = new String[others.size() + 1];
        names[0] = Lang.t("Everyone");
        for (int i = 0; i < others.size(); i++) names[i + 1] = others.get(i).name;
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("Send {name} to", fname))
                .setItems(names, (d, w) -> send(a, s, uri, fname, mime, fsize, w == 0 ? -1 : others.get(w - 1).id,
                        names[w]))
                .show();
    }

    private static void send(MeetingActivity a, MeetingSession s, Uri uri, String name, String mime, long size,
                             int target, String to) {
        s.sendFile(uri, name, mime, size, target);
        Toast.makeText(a, Lang.t("Sending {name}…", name) + " → " + to, Toast.LENGTH_SHORT).show();
    }

    static String sizeText(long b) {
        if (b < 1024 * 1024) return Math.max(1, b / 1024) + " KB";
        return String.format(java.util.Locale.ROOT, "%.1f MB", b / 1048576.0);
    }

    private static boolean risky(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.endsWith(".apk") || n.endsWith(".apks") || n.endsWith(".xapk") || n.endsWith(".exe") || n.endsWith(".bat")
                || n.endsWith(".msi") || n.endsWith(".scr") || n.endsWith(".js") || n.endsWith(".vbs");
    }

    static void fileArrived(MeetingActivity a, MeetingSession.Incoming f) {
        MeetingSession s = MeetingSession.current;
        String who = s == null ? "" : s.nameOf(f.from);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 20);
        box.setPadding(p, p / 2, p, 0);
        box.addView(Ui.text(a, f.name + "\n" + sizeText(f.size), 15, 0xFF1B1740, true));
        boolean danger = risky(f.name);
        if (danger) {
            box.addView(Ui.text(a, Lang.t("Careful: this is an app or program file. Scammers send these to take over "
                    + "phones. Delete it unless you asked for it."), 14, 0xFFD93A3A, true), Ui.wide(a, 8));
        } else if (f.mime.startsWith("image/") && f.size < 12 * 1024 * 1024) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 4;
            Bitmap b = BitmapFactory.decodeFile(f.file.getPath(), o);
            if (b != null) {
                ImageView iv = new ImageView(a);
                iv.setAdjustViewBounds(true);
                iv.setMaxHeight(Ui.dp(a, 260));
                iv.setImageBitmap(b);
                box.addView(iv, Ui.wide(a, 10));
            }
        }
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("{name} sent you a file", who))
                .setView(box)
                .setPositiveButton(Lang.t(danger ? "Save anyway" : "Save and open"), (d, w) -> save(a, f, !danger))
                .setNegativeButton(Lang.t("Delete"), (d, w) -> f.file.delete())
                .setCancelable(false)
                .show();
    }

    /** Copies the file into Downloads › Kindesk (Android 10+) and opens it with the right app. */
    private static void save(MeetingActivity a, MeetingSession.Incoming f, boolean open) {
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(a, Lang.t("Saving files needs Android 10 or newer."), Toast.LENGTH_LONG).show();
            f.file.delete();
            return;
        }
        try {
            ContentValues cv = new ContentValues();
            cv.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, f.name);
            if (!f.mime.isEmpty()) cv.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, f.mime);
            cv.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "Download/Kindesk");
            Uri u = a.getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (u == null) throw new java.io.IOException("no space");
            try (InputStream in = new FileInputStream(f.file); OutputStream out = a.getContentResolver().openOutputStream(u)) {
                if (out == null) throw new java.io.IOException("no space");
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            f.file.delete();
            Toast.makeText(a, Lang.t("Saved in Downloads › Kindesk."), Toast.LENGTH_LONG).show();
            if (open) {
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(u, f.mime.isEmpty() ? "*/*" : f.mime);
                view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    a.startActivity(Intent.createChooser(view, Lang.t("Open with")));
                } catch (RuntimeException ignored) {
                    // No app for this kind of file.
                }
            }
        } catch (Exception e) {
            Toast.makeText(a, Lang.t("Could not save the file."), Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------------ class quiz

    private static AlertDialog quizDialog;
    private static int quizShownFor = -1;
    private static int quizShownState = -1;

    /** Host: write a question, 2 to 4 answers, mark the right one, choose the time. */
    static void quizSetup(MeetingActivity a, MeetingSession s) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 20);
        box.setPadding(p, p / 2, p, 0);
        EditText q = Ui.input(a, Lang.t("Question"), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.addView(q);
        RadioGroup right = new RadioGroup(a);
        EditText[] opts = new EditText[4];
        String[] letters = {"A", "B", "C", "D"};
        for (int i = 0; i < 4; i++) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            opts[i] = Ui.input(a, Lang.t("Answer") + " " + letters[i] + (i >= 2 ? " (" + Lang.t("optional") + ")" : ""),
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            row.addView(opts[i], new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            box.addView(row, Ui.wide(a, 4));
            RadioButton rb = new RadioButton(a);
            rb.setText(Lang.t("Right answer is {name}", letters[i]));
            rb.setId(100 + i);
            right.addView(rb);
        }
        right.check(100);
        box.addView(Ui.text(a, Lang.t("Which answer is right?"), 14, 0xFF1B1740, true), Ui.wide(a, 10));
        box.addView(right);
        EditText secs = Ui.input(a, Lang.t("Seconds to answer"), InputType.TYPE_CLASS_NUMBER);
        secs.setText("20");
        box.addView(secs, Ui.wide(a, 8));
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("Class quiz"))
                .setView(sv)
                .setNegativeButton(Lang.t("Cancel"), null)
                .setPositiveButton(Lang.t("Start quiz"), (d, w) -> {
                    String question = q.getText().toString().trim();
                    List<String> answers = new ArrayList<>();
                    int correct = right.getCheckedRadioButtonId() - 100;
                    int correctIndex = -1;
                    for (int i = 0; i < 4; i++) {
                        String t = opts[i].getText().toString().trim();
                        if (t.isEmpty()) continue;
                        if (i == correct) correctIndex = answers.size();
                        answers.add(t);
                    }
                    if (question.isEmpty() || answers.size() < 2 || correctIndex < 0) {
                        Toast.makeText(a, Lang.t("Write a question, at least 2 answers, and mark the right one (it "
                                + "must not be empty)."), Toast.LENGTH_LONG).show();
                        return;
                    }
                    int seconds = 20;
                    try {
                        seconds = Math.max(5, Math.min(120, Integer.parseInt(secs.getText().toString().trim())));
                    } catch (RuntimeException ignored) {
                        // 20 seconds.
                    }
                    s.startQuiz(question, answers, correctIndex, seconds);
                })
                .show();
    }

    /** Shows the quiz to everyone: answer buttons, the host's live count, then the results and the top 10. */
    static void showQuiz(MeetingActivity a, MeetingSession s) {
        MeetingSession.Quiz q = s.quiz;
        if (q == null || q.options == null) return;
        boolean host = q.myCorrectOption >= 0;
        int state = q.correct >= 0 ? 2 : (host || q.myAnswer >= 0) ? 1 : 0;
        if (quizDialog != null && quizDialog.isShowing() && quizShownFor == q.id && quizShownState == state) {
            if (host && state == 1) quizDialog.setMessage(Lang.t("Answered so far: {name}", String.valueOf(q.answered)));
            return;
        }
        if (quizDialog != null && quizDialog.isShowing()) quizDialog.dismiss();
        quizShownFor = q.id;
        quizShownState = state;
        String[] letters = {"A", "B", "C", "D"};
        AlertDialog.Builder b = new AlertDialog.Builder(a).setTitle("\uD83E\uDDE0 " + q.question);
        if (state == 2) {
            StringBuilder t = new StringBuilder();
            t.append(Lang.t("Right answer: {name}", letters[q.correct] + ". " + q.options[q.correct])).append("\n\n");
            if (!host) {
                t.append(q.myAnswer < 0 ? Lang.t("You did not answer.") : q.myAnswer == q.correct
                        ? "\u2705 " + Lang.t("You got it right!") : "\u274C " + Lang.t("Not this time.")).append("\n\n");
            }
            if (q.counts != null) {
                for (int i = 0; i < q.counts.length && i < q.options.length; i++) {
                    t.append(letters[i]).append(": ").append(q.counts[i]).append(i == q.correct ? "  \u2713" : "").append('\n');
                }
            }
            if (!q.board.trim().isEmpty()) {
                t.append('\n').append(Lang.t("Top scores")).append('\n');
                int rank = 1;
                for (String line : q.board.split("\n")) {
                    String[] f = line.split("\t");
                    if (f.length == 2) t.append(rank++).append(". ").append(f[0]).append(" — ").append(f[1]).append('\n');
                }
            }
            String result = t.toString();
            b.setMessage(result).setPositiveButton(Lang.t("OK"), null);
            if (host) {
                b.setNeutralButton(Lang.t("Share results"), (d, w) -> {
                    StringBuilder all = new StringBuilder("Kindesk class quiz\n").append(q.question).append("\n\n")
                            .append(result).append("\n").append(Lang.t("Present")).append(" (").append(s.people.size())
                            .append("):\n");
                    for (Room.Person p : s.people) all.append("• ").append(p.name).append('\n');
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT, all.toString());
                    a.startActivity(Intent.createChooser(send, Lang.t("Share results")));
                });
                b.setNegativeButton(Lang.t("Next question"), (d, w) -> quizSetup(a, s));
            }
        } else if (host) {
            b.setMessage(Lang.t("Answered so far: {name}", String.valueOf(q.answered)))
                    .setPositiveButton(Lang.t("Show the answer"), (d, w) -> s.endQuiz())
                    .setCancelable(false);
        } else if (state == 1) {
            b.setMessage(Lang.t("Answer sent: {name}. Wait for the result…", letters[q.myAnswer]))
                    .setPositiveButton(Lang.t("OK"), null);
        } else {
            LinearLayout box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            int p = Ui.dp(a, 16);
            box.setPadding(p, p / 2, p, 0);
            long left = Math.max(0, q.seconds - (System.currentTimeMillis() - q.startedAt) / 1000);
            TextView timer = Ui.text(a, Lang.t("{name} seconds", String.valueOf(left)), 13, 0xFF6B6790, true);
            box.addView(timer);
            int[] colors = {0xFFE5484D, 0xFF1F55B5, 0xFFE2A400, 0xFF13A89A};
            for (int i = 0; i < q.options.length && i < 4; i++) {
                Button opt = Ui.button(a, letters[i] + ".  " + q.options[i], true);
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
                g.setColor(colors[i]);
                g.setCornerRadius(Ui.dp(a, 14));
                opt.setBackground(g);
                opt.setAllCaps(false);
                final int which = i;
                opt.setOnClickListener(v -> {
                    s.answerQuiz(which);
                    showQuiz(a, s);
                });
                box.addView(opt, Ui.wide(a, 8));
            }
            b.setView(box).setCancelable(false);
            Runnable[] tick = new Runnable[1];
            tick[0] = () -> {
                long l = Math.max(0, q.seconds - (System.currentTimeMillis() - q.startedAt) / 1000);
                timer.setText(l > 0 ? Lang.t("{name} seconds", String.valueOf(l)) : Lang.t("Time is up"));
                if (l > 0 && quizDialog != null && quizDialog.isShowing()) timer.postDelayed(tick[0], 1000);
                else if (l == 0 && quizDialog != null && quizDialog.isShowing() && q.myAnswer < 0) {
                    quizDialog.setCancelable(true);
                }
            };
            timer.postDelayed(tick[0], 1000);
        }
        quizDialog = b.show();
    }

    // ------------------------------------------------------------------ Teach mode

    /** On the helper's side: turn Teach mode on or off on the phone being helped. */
    static void toggleTeach(MeetingActivity a, MeetingSession s, int phoneId) {
        boolean on = !s.teachingOn.contains(phoneId);
        if (on) s.teachingOn.add(phoneId);
        else s.teachingOn.remove(phoneId);
        s.sendTeach(phoneId, on);
        Toast.makeText(a, Lang.t(on ? "Teach mode on: each step you tap is saved on their phone as a picture guide."
                : "Teach mode off. They are asked to save the guide."), Toast.LENGTH_LONG).show();
    }

    /** On the helped phone: the helper finished teaching; save the steps as a guide in the gallery. */
    static void teachReady(MeetingActivity a, MeetingSession s, String helper) {
        List<Bitmap> shots = new ArrayList<>(s.guideShots);
        if (shots.isEmpty()) return;
        EditText title = Ui.input(a, Lang.t("Guide name, e.g. How to pay electricity bill"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("{name} made a guide for you", helper))
                .setMessage(Lang.t("{name} steps, with a red circle where to tap. Save it to see it any time.",
                        String.valueOf(shots.size())))
                .setView(title)
                .setNegativeButton(Lang.t("Not now"), (d, w) -> s.guideShots.clear())
                .setPositiveButton(Lang.t("Save guide"), (d, w) -> {
                    String name = title.getText().toString().trim();
                    a.saveGuide(name.isEmpty() ? Lang.t("Guide from {name}", helper) : name, shots);
                    s.guideShots.clear();
                })
                .show();
    }
}
