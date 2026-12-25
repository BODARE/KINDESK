package app.kindesk;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.speech.tts.TextToSpeech;
import android.util.Base64;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Locale;

/**
 * Document reader: a photo of a bill, letter or form (or the screen being shared) is read by Sarvam Vision and
 * explained simply in Marathi, Hindi or English, with a warning first if it looks like a scam. Can be read aloud.
 */
final class DocReader {

    private static TextToSpeech tts;

    private DocReader() {
    }

    static String lang() {
        String l = Lang.current();
        return l == null ? "en" : l;
    }

    /** A picture from the gallery or camera (from a picker). */
    static void explainUri(Activity a, String server, Uri uri) {
        new Thread(() -> {
            Bitmap b = null;
            try (InputStream in = a.getContentResolver().openInputStream(uri)) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 1;
                b = BitmapFactory.decodeStream(in, null, o);
            } catch (Exception ignored) {
                // Shown below.
            }
            Bitmap pic = b;
            a.runOnUiThread(() -> {
                if (pic == null) {
                    new AlertDialog.Builder(a).setMessage(Lang.t("Could not open this picture.")).setPositiveButton(
                            Lang.t("OK"), null).show();
                } else {
                    explain(a, server, pic);
                }
            });
        }, "kindesk-doc-open").start();
    }

    static void explain(Activity a, String server, Bitmap picture) {
        Usage.count(a, "doc_reader");
        AlertDialog wait = new AlertDialog.Builder(a)
                .setMessage(Lang.t("Reading the paper… (about 20 seconds)"))
                .setCancelable(false)
                .show();
        new Thread(() -> {
            String[] r;
            try {
                int w = picture.getWidth();
                int h = picture.getHeight();
                float scale = Math.min(1f, 1600f / Math.max(w, h));
                Bitmap small = scale < 1 ? Bitmap.createScaledBitmap(picture, Math.round(w * scale),
                        Math.round(h * scale), true) : picture;
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                small.compress(Bitmap.CompressFormat.JPEG, 82, jpeg);
                r = Plans.doc(a, server, lang(), Base64.encodeToString(jpeg.toByteArray(), Base64.NO_WRAP));
            } catch (RuntimeException e) {
                r = new String[] {"error", Lang.t("Could not read this picture.")};
            }
            String[] res = r;
            a.runOnUiThread(() -> {
                wait.dismiss();
                if (!"ok".equals(res[0])) {
                    new AlertDialog.Builder(a).setTitle(Lang.t("Document reader")).setMessage(res[1])
                            .setPositiveButton(Lang.t("OK"), null).show();
                    return;
                }
                show(a, res[1]);
            });
        }, "kindesk-doc").start();
    }

    private static void show(Activity a, String text) {
        TextView tv = Ui.text(a, text, 16, 0xFF1B1740, false);
        tv.setTextIsSelectable(true);
        int p = Ui.dp(a, 20);
        tv.setPadding(p, p / 2, p, p / 2);
        ScrollView sv = new ScrollView(a);
        sv.addView(tv);
        new AlertDialog.Builder(a)
                .setTitle(Lang.t("What this paper says"))
                .setView(sv)
                .setPositiveButton(Lang.t("Read aloud"), (d, w) -> speak(a, text))
                .setNeutralButton(Lang.t("Share"), (d, w) -> {
                    android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(android.content.Intent.EXTRA_TEXT, text);
                    a.startActivity(android.content.Intent.createChooser(send, Lang.t("Share")));
                })
                .setNegativeButton(Lang.t("Close"), null)
                .show();
    }

    /** Reads text aloud with the phone's own voice (Marathi / Hindi if the phone has them). */
    static void speak(Activity a, String text) {
        String clean = text.replaceAll("[*#_>`]", " ");
        if (tts != null) {
            tts.stop();
            say(clean);
            return;
        }
        tts = new TextToSpeech(a.getApplicationContext(), status -> {
            if (status != TextToSpeech.SUCCESS) return;
            String l = lang();
            Locale loc = l.startsWith("mr") ? new Locale("mr", "IN") : l.startsWith("hi") ? new Locale("hi", "IN")
                    : new Locale("en", "IN");
            int ok = tts.setLanguage(loc);
            if (ok < 0) tts.setLanguage(new Locale("hi", "IN"));
            tts.setSpeechRate(0.9f);
            say(clean);
        });
    }

    private static void say(String text) {
        // The phone's voice reads up to about 4,000 letters at a time.
        int i = 0;
        boolean first = true;
        while (i < text.length()) {
            int end = Math.min(text.length(), i + 3500);
            tts.speak(text.substring(i, end), first ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null,
                    "kindesk-" + i);
            first = false;
            i = end;
        }
    }
}
