package app.kindesk;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Simple line icons drawn in code, so the app needs no image files or libraries for them. */
final class Icon extends View {

    static final int VIDEO = 1;
    static final int JOIN = 2;
    static final int HELP = 3;
    static final int VIEW = 4;
    static final int SHARE = 5;
    static final int CALENDAR = 6;
    static final int SHIELD = 7;
    static final int GLOBE = 8;
    static final int HOME = 9;
    static final int PEOPLE = 10;
    static final int USER = 11;
    static final int MIC = 12;
    static final int MIC_OFF = 13;
    static final int CAM_OFF = 14;
    static final int HAND = 15;
    static final int MORE = 16;
    static final int END_CALL = 17;
    static final int CHAT = 18;
    static final int LINK = 19;
    static final int SPEAKER = 20;
    static final int EARPIECE = 21;
    static final int HEADPHONES = 22;
    static final int BLUETOOTH = 23;

    private final int kind;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    Icon(Context c, int kind, int color) {
        super(c);
        this.kind = kind;
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight()) / 24f; // drawn on a 24 x 24 grid
        float ox = (getWidth() - 24 * s) / 2f;
        float oy = (getHeight() - 24 * s) / 2f;
        c.save();
        c.translate(ox, oy);
        c.scale(s, s);
        paint.setStrokeWidth(2f);
        path.reset();
        switch (kind) {
            case VIDEO:
                r.set(2, 6, 15, 18);
                c.drawRoundRect(r, 2.5f, 2.5f, paint);
                path.moveTo(15, 10.5f);
                path.lineTo(22, 7);
                path.lineTo(22, 17);
                path.lineTo(15, 13.5f);
                c.drawPath(path, paint);
                break;
            case JOIN:
                path.moveTo(14, 3);
                path.lineTo(19, 3);
                path.quadTo(21, 3, 21, 5);
                path.lineTo(21, 19);
                path.quadTo(21, 21, 19, 21);
                path.lineTo(14, 21);
                path.moveTo(3, 12);
                path.lineTo(15, 12);
                path.moveTo(11, 8);
                path.lineTo(15, 12);
                path.lineTo(11, 16);
                c.drawPath(path, paint);
                break;
            case HELP: // a phone with a heart
                r.set(5, 2, 19, 22);
                c.drawRoundRect(r, 3, 3, paint);
                path.moveTo(12, 15.5f);
                path.cubicTo(7.5f, 12.5f, 8.5f, 8, 10.5f, 8.5f);
                path.cubicTo(11.3f, 8.7f, 12, 9.5f, 12, 10);
                path.cubicTo(12, 9.5f, 12.7f, 8.7f, 13.5f, 8.5f);
                path.cubicTo(15.5f, 8, 16.5f, 12.5f, 12, 15.5f);
                c.drawPath(path, paint);
                break;
            case VIEW: // an eye
                path.moveTo(2, 12);
                path.quadTo(12, 2, 22, 12);
                path.quadTo(12, 22, 2, 12);
                c.drawPath(path, paint);
                c.drawCircle(12, 12, 3, paint);
                break;
            case SHARE: // a screen with an arrow going up
                r.set(2, 3, 22, 16);
                c.drawRoundRect(r, 2, 2, paint);
                path.moveTo(8, 21);
                path.lineTo(16, 21);
                path.moveTo(12, 16);
                path.lineTo(12, 21);
                path.moveTo(12, 13);
                path.lineTo(12, 6.5f);
                path.moveTo(9, 9.5f);
                path.lineTo(12, 6.5f);
                path.lineTo(15, 9.5f);
                c.drawPath(path, paint);
                break;
            case CALENDAR:
                r.set(3, 5, 21, 21);
                c.drawRoundRect(r, 2.5f, 2.5f, paint);
                path.moveTo(3, 10);
                path.lineTo(21, 10);
                path.moveTo(8, 3);
                path.lineTo(8, 7);
                path.moveTo(16, 3);
                path.lineTo(16, 7);
                c.drawPath(path, paint);
                break;
            case SHIELD:
                path.moveTo(12, 2.5f);
                path.lineTo(20, 5.5f);
                path.lineTo(20, 11);
                path.cubicTo(20, 16, 16.5f, 19.5f, 12, 21.5f);
                path.cubicTo(7.5f, 19.5f, 4, 16, 4, 11);
                path.lineTo(4, 5.5f);
                path.close();
                path.moveTo(8.5f, 12);
                path.lineTo(11, 14.5f);
                path.lineTo(15.5f, 9.5f);
                c.drawPath(path, paint);
                break;
            case GLOBE:
                c.drawCircle(12, 12, 9.5f, paint);
                path.moveTo(2.5f, 12);
                path.lineTo(21.5f, 12);
                path.moveTo(12, 2.5f);
                path.quadTo(5, 12, 12, 21.5f);
                path.moveTo(12, 2.5f);
                path.quadTo(19, 12, 12, 21.5f);
                c.drawPath(path, paint);
                break;
            case HOME:
                path.moveTo(3, 11);
                path.lineTo(12, 4);
                path.lineTo(21, 11);
                path.lineTo(21, 20);
                path.lineTo(15, 20);
                path.lineTo(15, 14);
                path.lineTo(9, 14);
                path.lineTo(9, 20);
                path.lineTo(3, 20);
                path.close();
                c.drawPath(path, paint);
                break;
            case PEOPLE:
                c.drawCircle(9, 8, 3.5f, paint);
                c.drawCircle(17, 9, 2.5f, paint);
                path.moveTo(2.5f, 20);
                path.cubicTo(3.3f, 16, 6, 14, 9, 14);
                path.cubicTo(12, 14, 14.7f, 16, 15.5f, 20);
                path.moveTo(15, 14.5f);
                path.cubicTo(18, 14.5f, 20.5f, 16, 21.5f, 19.5f);
                c.drawPath(path, paint);
                break;
            case USER:
                c.drawCircle(12, 8, 4, paint);
                path.moveTo(4, 21);
                path.cubicTo(5, 16.5f, 8.5f, 14.5f, 12, 14.5f);
                path.cubicTo(15.5f, 14.5f, 19, 16.5f, 20, 21);
                c.drawPath(path, paint);
                break;
            case MIC:
            case MIC_OFF:
                r.set(9, 2, 15, 14);
                c.drawRoundRect(r, 3, 3, paint);
                path.moveTo(5.5f, 11);
                path.cubicTo(5.5f, 15, 8.5f, 17.5f, 12, 17.5f);
                path.cubicTo(15.5f, 17.5f, 18.5f, 15, 18.5f, 11);
                path.moveTo(12, 17.5f);
                path.lineTo(12, 21.5f);
                if (kind == MIC_OFF) {
                    path.moveTo(3, 3);
                    path.lineTo(21, 21);
                }
                c.drawPath(path, paint);
                break;
            case CAM_OFF:
                r.set(2, 6, 15, 18);
                c.drawRoundRect(r, 2.5f, 2.5f, paint);
                path.moveTo(15, 10.5f);
                path.lineTo(22, 7);
                path.lineTo(22, 17);
                path.lineTo(15, 13.5f);
                path.moveTo(2, 2);
                path.lineTo(22, 22);
                c.drawPath(path, paint);
                break;
            case HAND:
                path.moveTo(7, 12);
                path.lineTo(7, 6);
                path.moveTo(10, 11);
                path.lineTo(10, 3.5f);
                path.moveTo(13, 11);
                path.lineTo(13, 4);
                path.moveTo(16, 12);
                path.lineTo(16, 6.5f);
                path.moveTo(7, 12);
                path.cubicTo(7, 18, 9, 21.5f, 12.5f, 21.5f);
                path.cubicTo(16, 21.5f, 18.5f, 19, 19.5f, 15);
                path.lineTo(20.5f, 11);
                path.moveTo(16, 12);
                path.lineTo(16, 14);
                c.drawPath(path, paint);
                break;
            case MORE:
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(5, 12, 2, paint);
                c.drawCircle(12, 12, 2, paint);
                c.drawCircle(19, 12, 2, paint);
                paint.setStyle(Paint.Style.STROKE);
                break;
            case END_CALL:
                path.moveTo(2.5f, 14.5f);
                path.cubicTo(7.5f, 9.5f, 16.5f, 9.5f, 21.5f, 14.5f);
                path.lineTo(19, 17);
                path.lineTo(16, 15.2f);
                path.lineTo(16, 12.8f);
                path.cubicTo(13.4f, 12, 10.6f, 12, 8, 12.8f);
                path.lineTo(8, 15.2f);
                path.lineTo(5, 17);
                path.close();
                c.drawPath(path, paint);
                break;
            case CHAT:
                path.moveTo(4, 5);
                path.lineTo(20, 5);
                path.lineTo(20, 16);
                path.lineTo(10, 16);
                path.lineTo(5, 20);
                path.lineTo(5, 16);
                path.lineTo(4, 16);
                path.close();
                c.drawPath(path, paint);
                break;
            case SPEAKER: // loudspeaker with sound waves
                path.moveTo(3, 9.5f);
                path.lineTo(7, 9.5f);
                path.lineTo(12, 5);
                path.lineTo(12, 19);
                path.lineTo(7, 14.5f);
                path.lineTo(3, 14.5f);
                path.close();
                c.drawPath(path, paint);
                r.set(10, 8.5f, 17, 15.5f);
                c.drawArc(r, -55, 110, false, paint);
                r.set(9, 5, 21, 19);
                c.drawArc(r, -55, 110, false, paint);
                break;
            case EARPIECE: // the phone held to the ear
                r.set(7, 2.5f, 17, 21.5f);
                c.drawRoundRect(r, 2.5f, 2.5f, paint);
                path.moveTo(10.5f, 5.5f);
                path.lineTo(13.5f, 5.5f);
                path.moveTo(11, 18.5f);
                path.lineTo(13, 18.5f);
                c.drawPath(path, paint);
                break;
            case HEADPHONES: // earbuds / headphones
                r.set(4, 4, 20, 20);
                c.drawArc(r, 180, 180, false, paint);
                r.set(3, 12.5f, 7.5f, 20.5f);
                c.drawRoundRect(r, 2, 2, paint);
                r.set(16.5f, 12.5f, 21, 20.5f);
                c.drawRoundRect(r, 2, 2, paint);
                break;
            case BLUETOOTH:
                path.moveTo(7, 7.5f);
                path.lineTo(16.5f, 16.5f);
                path.lineTo(12, 21);
                path.lineTo(12, 3);
                path.lineTo(16.5f, 7.5f);
                path.lineTo(7, 16.5f);
                c.drawPath(path, paint);
                break;
            case LINK:
                path.moveTo(10, 14);
                path.lineTo(14, 10);
                c.drawPath(path, paint);
                r.set(3, 11, 12, 20);
                c.drawRoundRect(r, 4.5f, 4.5f, paint);
                r.set(12, 4, 21, 13);
                c.drawRoundRect(r, 4.5f, 4.5f, paint);
                break;
            default:
                break;
        }
        c.restore();
    }
}
