package app.kindesk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.List;

/**
 * Lines and "tap here" rings on a shared screen. Sits on top of the picture of someone's screen (or, on the
 * sharing phone itself, on top of every app). While drawing is on, a finger draws instead of controlling.
 */
final class PointerView extends View {

    static final int[] COLORS = {0xFFFF3B30, 0xFFFFD60A, 0xFF13C2B3, 0xFFFFFFFF};

    private final ImageView target; // null: the whole view is the screen
    private final int owner;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float fadeMs;
    boolean drawing;
    int color;

    private List<Float> segment;
    private long downAt;
    private float downX;
    private float downY;
    private long lastSent;
    private boolean moved;

    PointerView(Context c, ImageView target, int owner, float fadeMs) {
        super(c);
        this.target = target;
        this.owner = owner;
        this.fadeMs = fadeMs;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        ring.setStyle(Paint.Style.STROKE);
    }

    /** Where the screen picture really is inside this view (the picture keeps its shape). */
    private RectF screenRect() {
        if (target == null) return new RectF(0, 0, getWidth(), getHeight());
        Drawable d = target.getDrawable();
        float vw = target.getWidth();
        float vh = target.getHeight();
        if (d == null || d.getIntrinsicWidth() <= 0 || d.getIntrinsicHeight() <= 0 || vw <= 0 || vh <= 0) {
            return new RectF(0, 0, getWidth(), getHeight());
        }
        float dw = d.getIntrinsicWidth();
        float dh = d.getIntrinsicHeight();
        float scale = Math.min(vw / dw, vh / dh);
        float w = dw * scale;
        float h = dh * scale;
        float left = target.getLeft() - getLeft() + (vw - w) / 2;
        float top = target.getTop() - getTop() + (vh - h) / 2;
        return new RectF(left, top, left + w, top + h);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!drawing) return false;
        MeetingSession s = MeetingSession.current;
        if (s == null) return false;
        RectF r = screenRect();
        float x = Math.max(0, Math.min(1, (e.getX() - r.left) / Math.max(1, r.width())));
        float y = Math.max(0, Math.min(1, (e.getY() - r.top) / Math.max(1, r.height())));
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                segment = new ArrayList<>();
                segment.add(x);
                segment.add(y);
                downAt = System.currentTimeMillis();
                downX = e.getX();
                downY = e.getY();
                moved = false;
                lastSent = downAt;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (segment == null) return true;
                if (Math.hypot(e.getX() - downX, e.getY() - downY) > 12) moved = true;
                segment.add(x);
                segment.add(y);
                long now = System.currentTimeMillis();
                if (moved && (now - lastSent > 90 || segment.size() >= 2 * Room.MAX_POINTER_POINTS - 2)) {
                    flush(s, false);
                    lastSent = now;
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (segment == null) return true;
                if (!moved && System.currentTimeMillis() - downAt < 600) {
                    s.sendMark(owner, Room.PT_TAP, color, new float[] {x, y});
                } else {
                    segment.add(x);
                    segment.add(y);
                    flush(s, true);
                }
                segment = null;
                invalidate();
                return true;
            default:
                return true;
        }
    }

    /** Sends the line drawn so far; the next piece starts where this one ended so it looks continuous. */
    private void flush(MeetingSession s, boolean last) {
        if (segment == null || segment.size() < 4) return;
        float[] pts = new float[segment.size()];
        for (int i = 0; i < pts.length; i++) pts[i] = segment.get(i);
        s.sendMark(owner, Room.PT_STROKE, color, pts);
        float lx = segment.get(segment.size() - 2);
        float ly = segment.get(segment.size() - 1);
        segment.clear();
        if (!last) {
            segment.add(lx);
            segment.add(ly);
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        MeetingSession s = MeetingSession.current;
        if (s == null) return;
        List<MeetingSession.Mark> list = s.marksFor(owner);
        if (list.isEmpty()) return;
        RectF r = screenRect();
        long now = System.currentTimeMillis();
        float unit = Math.max(r.width(), r.height()) / 100f;
        boolean alive = false;
        for (MeetingSession.Mark m : list) {
            long age = now - m.at;
            // Mine show at once; others' fade sooner on a phone (the shared picture already shows them).
            float life = m.from == s.myId ? Math.min(fadeMs, 1500) + 1000 : fadeMs;
            if (age > life) continue;
            alive = true;
            int a = age < life - 800 ? 255 : (int) (255 * (life - age) / 800f);
            int col = COLORS[Math.floorMod(m.color, COLORS.length)];
            if (m.kind == Room.PT_TAP && m.pts.length >= 2) {
                float cx = r.left + m.pts[0] * r.width();
                float cy = r.top + m.pts[1] * r.height();
                float pulse = (age % 900) / 900f;
                ring.setColor(col);
                ring.setAlpha(a);
                ring.setStrokeWidth(unit * 0.9f);
                c.drawCircle(cx, cy, unit * (3.5f + 1.5f * pulse), ring);
                ring.setAlpha((int) (a * (1 - pulse)));
                c.drawCircle(cx, cy, unit * (5f + 5f * pulse), ring);
            } else if (m.pts.length >= 4) {
                Path p = new Path();
                p.moveTo(r.left + m.pts[0] * r.width(), r.top + m.pts[1] * r.height());
                for (int i = 2; i + 1 < m.pts.length; i += 2) {
                    p.lineTo(r.left + m.pts[i] * r.width(), r.top + m.pts[i + 1] * r.height());
                }
                line.setColor(col);
                line.setAlpha(a);
                line.setStrokeWidth(unit * 0.8f);
                c.drawPath(p, line);
            }
        }
        if (segment != null && segment.size() >= 4) {
            Path p = new Path();
            p.moveTo(r.left + segment.get(0) * r.width(), r.top + segment.get(1) * r.height());
            for (int i = 2; i + 1 < segment.size(); i += 2) {
                p.lineTo(r.left + segment.get(i) * r.width(), r.top + segment.get(i + 1) * r.height());
            }
            line.setColor(COLORS[Math.floorMod(color, COLORS.length)]);
            line.setAlpha(255);
            line.setStrokeWidth(unit * 0.8f);
            c.drawPath(p, line);
        }
        if (alive) postInvalidateOnAnimation();
    }
}
