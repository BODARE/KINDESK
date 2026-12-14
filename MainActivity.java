package app.kindesk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Lang.init(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.PAPER);
        scroll.setFillViewport(true);

        LinearLayout col = Ui.column(this);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_kindesk_full);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 96));
        logoLp.topMargin = Ui.dp(this, 32);
        col.addView(logo, logoLp);

        TextView title = Ui.centered(this, "Kindesk", 36, Ui.INK, true);
        col.addView(title, Ui.wide(this, 16));

        TextView tagline = Ui.centered(this, Lang.t("Secure collaboration across every device"), 17, Ui.MUTED, false);
        col.addView(tagline, Ui.wide(this, 4));

        TextView badge = Ui.centered(this, "Version 1.0", 13, Ui.VIOLET, true);
        col.addView(badge, Ui.wide(this, 8));

        Button meeting = Ui.button(this, Lang.t("Meetings: create or join"), true);
        meeting.setOnClickListener(v -> startActivity(new Intent(this, MeetingActivity.class)));
        col.addView(meeting, Ui.wide(this, 40));

        Button help = Ui.button(this, Lang.t("Get help (family controls this phone)"), false);
        help.setOnClickListener(v -> startActivity(new Intent(this, MeetingActivity.class)
                .putExtra(MeetingActivity.EXTRA_GET_HELP, true)));
        col.addView(help, Ui.wide(this, 12));

        Button plan = Ui.button(this, Lang.t("Schedule, history & account"), false);
        plan.setOnClickListener(v -> startActivity(new Intent(this, PlannerActivity.class)));
        col.addView(plan, Ui.wide(this, 12));

        Button share = Ui.button(this, Lang.t("Share my screen"), false);
        share.setOnClickListener(v -> startActivity(new Intent(this, MeetingActivity.class)
                .putExtra(MeetingActivity.EXTRA_SHARE_SCREEN, true)));
        col.addView(share, Ui.wide(this, 12));

        Button view = Ui.button(this, Lang.t("View another phone"), false);
        view.setOnClickListener(v -> startActivity(new Intent(this, MeetingActivity.class)
                .putExtra(MeetingActivity.EXTRA_VIEW_PHONE, true)));
        col.addView(view, Ui.wide(this, 12));

        TextView privacy = Ui.text(this, Privacy.SHORT, 14, Ui.MUTED, false);
        privacy.setBackground(Ui.card(this));
        int p = Ui.dp(this, 16);
        privacy.setPadding(p, p, p, p);
        col.addView(privacy, Ui.wide(this, 32));

        Button policy = Ui.button(this, Lang.t("Read the full privacy policy"), false);
        policy.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(Lang.t("Privacy policy"))
                .setMessage(Privacy.TEXT)
                .setPositiveButton("OK", null)
                .show());
        col.addView(policy, Ui.wide(this, 12));

        Button lang = Ui.button(this, Lang.t("Language") + ": " + Lang.currentName(), false);
        lang.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(Lang.t("Language"))
                .setItems(Lang.NAMES, (d, which) -> {
                    Lang.set(this, Lang.CODES[which]);
                    recreate();
                })
                .show());
        col.addView(lang, Ui.wide(this, 12));

        if (!Updater.fromPlayStore(this)) {
            Button update = Ui.button(this, Lang.t("Check for updates"), false);
            update.setOnClickListener(v -> Updater.checkSoon(this, true));
            col.addView(update, Ui.wide(this, 12));
        }

        scroll.addView(col);
        setContentView(scroll);
        Ui.fitSystemBars(this, Ui.PAPER);
        ReminderReceiver.schedule(this);
        Updater.checkSoon(this, false); // offers the newest version, if there is one
    }
}
