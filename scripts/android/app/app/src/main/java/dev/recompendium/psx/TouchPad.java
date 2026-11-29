package dev.recompendium.psx;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

/**
 * DualShock de toque desenhado por cima do jogo: dois analógicos, D-pad, △○×□, L1/L2/R1/R2,
 * Select e Start. Cada dedo fica com o controle que tocou primeiro (o analógico segue o dedo).
 * O estado inteiro vai para o runtime como um gamepad virtual do SDL (GameActivity.nativeSetPad).
 * Some quando um controle físico é usado e volta no próximo toque.
 */
final class TouchPad extends View {
    // botões do SDL_GamepadButton
    private static final int SOUTH = 0, EAST = 1, WEST = 2, NORTH = 3, BACK = 4, START = 6,
            LSHOULDER = 9, RSHOULDER = 10, UP = 11, DOWN = 12, LEFT = 13, RIGHT = 14;
    private static final int C_LSTICK = 100, C_RSTICK = 101, C_DPAD = 102, C_L2 = 103, C_R2 = 104;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] owner = new int[16];        // controle de cada ponteiro (-1 = nada)
    private final float[] px = new float[16], py = new float[16];
    private int buttons, lt, rt, lx, ly, rx, ry, sent = -1;
    private boolean visible = true;

    TouchPad(Context c) {
        super(c);
        java.util.Arrays.fill(owner, -1);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(3f);
        line.setColor(0xB0FFFFFF);
        text.setColor(0xD0FFFFFF);
        text.setTextAlign(Paint.Align.CENTER);
        setFocusable(false);
    }

    private float u() { return Math.min(getWidth(), getHeight()) / 10f; } // mesmo tamanho em retrato e paisagem
    private float lsx() { return 2.3f * u(); }
    private float rsx() { return getWidth() - 2.3f * u(); }
    private boolean portrait() { return getHeight() > getWidth(); }
    // retrato: o jogo fica no meio da tela, então a fileira D-pad/△○×□ desce para não cobri-lo
    private float sy() { return getHeight() - (portrait() ? 2.0f : 2.4f) * u(); }
    private float dpy() { return getHeight() - (portrait() ? 5.3f : 6.3f) * u(); }

    /** controle sob o ponto: botão do SDL, ou C_* */
    private int hit(float x, float y) {
        float u = u(), w = getWidth(), h = getHeight();
        if (y < 1.4f * u) {
            if (x < 2.3f * u) return C_L2;
            if (x < 4.6f * u) return LSHOULDER;
            if (x > w - 2.3f * u) return C_R2;
            if (x > w - 4.6f * u) return RSHOULDER;
        }
        if (selectRect().contains(x, y)) return BACK;
        if (startRect().contains(x, y)) return START;
        if (dist(x, y, lsx(), sy()) < 2.2f * u) return C_LSTICK;
        if (dist(x, y, rsx(), sy()) < 2.2f * u) return C_RSTICK;
        if (dist(x, y, lsx(), dpy()) < 2.2f * u) return C_DPAD;
        float fx = rsx(), fy = dpy(), s = 1.15f * u;
        int[] face = { NORTH, EAST, SOUTH, WEST };
        float[][] at = { { fx, fy - s }, { fx + s, fy }, { fx, fy + s }, { fx - s, fy } };
        int best = -1; float bd = 0.95f * u;
        for (int i = 0; i < 4; i++) { float d = dist(x, y, at[i][0], at[i][1]); if (d < bd) { bd = d; best = face[i]; } }
        return best;
    }

    // paisagem: embaixo, no meio; retrato: entre o D-pad e △○×□, um sobre o outro (embaixo ficam os analógicos)
    private RectF selectRect() {
        float u = u(), w = getWidth(), h = getHeight();
        if (h > w) return new RectF(w / 2 - 1.05f * u, dpy() - 1.0f * u, w / 2 + 1.05f * u, dpy() - 0.2f * u);
        return new RectF(w / 2 - 2.6f * u, h - 1.1f * u, w / 2 - 0.4f * u, h - 0.4f * u);
    }

    private RectF startRect() {
        float u = u(), w = getWidth(), h = getHeight();
        if (h > w) return new RectF(w / 2 - 1.05f * u, dpy() + 0.2f * u, w / 2 + 1.05f * u, dpy() + 1.0f * u);
        return new RectF(w / 2 + 0.4f * u, h - 1.1f * u, w / 2 + 2.6f * u, h - 0.4f * u);
    }

    private static float dist(float ax, float ay, float bx, float by) { return (float) Math.hypot(ax - bx, ay - by); }
    private static int axis(float d, float r) { return (int) Math.max(-32767, Math.min(32767, d / r * 32767)); }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!visible) { visible = true; invalidate(); }
        int a = e.getActionMasked(), idx = e.getActionIndex();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) {
            int id = e.getPointerId(idx);
            if (id < 16) owner[id] = hit(e.getX(idx), e.getY(idx));
        } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) {
            int id = e.getPointerId(idx);
            if (id < 16) owner[id] = -1;
        } else if (a == MotionEvent.ACTION_CANCEL) {
            java.util.Arrays.fill(owner, -1);
        }
        for (int i = 0; i < e.getPointerCount(); i++) {
            int id = e.getPointerId(i);
            if (id < 16) { px[id] = e.getX(i); py[id] = e.getY(i); }
        }
        recompute();
        return true;
    }

    /** controle físico ligado: esconde o desenho (o toque continua funcionando) */
    void hideForController() { if (visible) { visible = false; postInvalidate(); } }

    static boolean isController(InputDevice d) {
        return d != null && ((d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (d.getSources() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK);
    }

    private void recompute() {
        buttons = lt = rt = lx = ly = rx = ry = 0;
        float r = 1.6f * u();
        for (int id = 0; id < 16; id++) {
            int c = owner[id];
            if (c < 0) continue;
            float x = px[id], y = py[id];
            if (c == C_LSTICK) { lx = axis(x - lsx(), r); ly = axis(y - sy(), r); }
            else if (c == C_RSTICK) { rx = axis(x - rsx(), r); ry = axis(y - sy(), r); }
            else if (c == C_L2) lt = 32767;
            else if (c == C_R2) rt = 32767;
            else if (c == C_DPAD) {
                float dx = x - lsx(), dy = y - dpy(), dead = 0.35f * u();
                if (dx > dead) buttons |= 1 << RIGHT;
                if (dx < -dead) buttons |= 1 << LEFT;
                if (dy < -dead) buttons |= 1 << UP;
                if (dy > dead) buttons |= 1 << DOWN;
            } else buttons |= 1 << c;
        }
        int key = buttons ^ (lx * 31) ^ (ly * 131) ^ (rx * 1031) ^ (ry * 10037) ^ (lt << 3) ^ (rt << 5);
        if (key != sent) {
            sent = key;
            GameActivity.nativeSetPad(buttons, lx, ly, rx, ry, lt, rt);
        }
        invalidate();
    }

    private void button(Canvas c, float x, float y, float r, boolean on, String label) {
        fill.setColor(on ? 0x90FFFFFF : 0x30FFFFFF);
        c.drawCircle(x, y, r, fill);
        c.drawCircle(x, y, r, line);
        c.drawText(label, x, y + text.getTextSize() * 0.35f, text);
    }

    private void pill(Canvas c, RectF rect, boolean on, String label) {
        fill.setColor(on ? 0x90FFFFFF : 0x30FFFFFF);
        c.drawRoundRect(rect, rect.height() / 2, rect.height() / 2, fill);
        c.drawRoundRect(rect, rect.height() / 2, rect.height() / 2, line);
        c.drawText(label, rect.centerX(), rect.centerY() + text.getTextSize() * 0.35f, text);
    }

    private void stick(Canvas c, float cx, float cy, int ax, int ay) {
        float r = 1.6f * u();
        fill.setColor(0x24FFFFFF);
        c.drawCircle(cx, cy, r, fill);
        c.drawCircle(cx, cy, r, line);
        fill.setColor(0x70FFFFFF);
        c.drawCircle(cx + ax / 32767f * r, cy + ay / 32767f * r, 0.6f * r, fill);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!visible) return;
        float u = u(), w = getWidth(), h = getHeight();
        text.setTextSize(0.42f * u);
        stick(c, lsx(), sy(), lx, ly);
        stick(c, rsx(), sy(), rx, ry);
        float a = 0.55f * u, x0 = lsx(), y0 = dpy();
        int[] dir = { UP, RIGHT, DOWN, LEFT };
        float[][] off = { { 0, -1.05f }, { 1.05f, 0 }, { 0, 1.05f }, { -1.05f, 0 } };
        for (int i = 0; i < 4; i++) {
            float cx = x0 + off[i][0] * u, cy = y0 + off[i][1] * u;
            fill.setColor((buttons & (1 << dir[i])) != 0 ? 0x90FFFFFF : 0x30FFFFFF);
            RectF rect = new RectF(cx - a, cy - a, cx + a, cy + a);
            c.drawRoundRect(rect, 8, 8, fill);
            c.drawRoundRect(rect, 8, 8, line);
        }
        float fx = rsx(), fy = dpy(), s = 1.15f * u, br = 0.55f * u;
        button(c, fx, fy - s, br, (buttons & (1 << NORTH)) != 0, "△");
        button(c, fx + s, fy, br, (buttons & (1 << EAST)) != 0, "○");
        button(c, fx, fy + s, br, (buttons & (1 << SOUTH)) != 0, "×");
        button(c, fx - s, fy, br, (buttons & (1 << WEST)) != 0, "□");
        pill(c, new RectF(0.2f * u, 0.3f * u, 2.1f * u, 1.1f * u), lt != 0, "L2");
        pill(c, new RectF(2.5f * u, 0.3f * u, 4.4f * u, 1.1f * u), (buttons & (1 << LSHOULDER)) != 0, "L1");
        pill(c, new RectF(w - 4.4f * u, 0.3f * u, w - 2.5f * u, 1.1f * u), (buttons & (1 << RSHOULDER)) != 0, "R1");
        pill(c, new RectF(w - 2.1f * u, 0.3f * u, w - 0.2f * u, 1.1f * u), rt != 0, "R2");
        pill(c, selectRect(), (buttons & (1 << BACK)) != 0, "SELECT");
        pill(c, startRect(), (buttons & (1 << START)) != 0, "START");
    }
}
