package laundry.ui.view;

import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.MachineType;

/**
 * A drawing of one machine: a front-loading washer, a tumble dryer or a payment kiosk.
 *
 * <p>The drawing only shows the real machine state from the latest {@link MachineSnapshot}: the
 * drum turns, the clothes tumble and the card goes in only while a customer is really using the
 * machine, and every progress ring or bar is the real fraction of the cycle that has passed.
 * Between snapshots the animation is redrawn by the stage's animation timer (on the JavaFX thread).
 */
final class MachineArt extends Region {

    // Same colours as app.css (Canvas drawing cannot read CSS variables).
    private static final Color WASH = Color.web("#2B63A8");
    private static final Color WASH_BG = Color.web("#EEF4FC");
    private static final Color DRY = Color.web("#AE4C13");
    private static final Color DRY_BG = Color.web("#FDF2EA");
    private static final Color PAY = Color.web("#6941A8");
    private static final Color FAIL = Color.web("#E00000");
    private static final Color FAIL_BG = Color.web("#FFE9E9");
    private static final Color OFF = Color.web("#3D3D3D");
    private static final Color FREE = Color.web("#1D7A33");
    private static final Color BODY = Color.web("#F8F9FA");
    private static final Color PANEL = Color.web("#ECEFF2");
    private static final Color LINE = Color.web("#D3D8DE");
    private static final Color RING = Color.web("#C9D0D8");
    private static final Color SCREEN = Color.web("#22303F");
    private static final Color[] CLOTHES = {
        Color.web("#7C9CC4"), Color.web("#C98B8B"), Color.web("#8FB39A"), Color.web("#D4B26A")
    };

    private final MachineType type;
    private final Canvas canvas = new Canvas();
    private MachineSnapshot machine;
    private boolean dirty = true;

    MachineArt(MachineType type) {
        this.type = type;
        getChildren().add(canvas);
        setMinHeight(type == MachineType.PAYMENT ? 96 : 70);
        setPrefHeight(type == MachineType.PAYMENT ? 100 : 110);
    }

    void update(MachineSnapshot snapshot) {
        machine = snapshot;
        dirty = true;
    }

    /** Redraws if the machine is moving (in use or resetting) or its state changed. */
    void animate(long now) {
        boolean moving = machine != null
                && (machine.status() == MachineStatus.BUSY || machine.status() == MachineStatus.FAILED);
        if (moving || dirty) {
            draw(now / 1e9);
            dirty = false;
        }
    }

    @Override
    protected void layoutChildren() {
        double w = Math.floor(getWidth());
        double h = Math.floor(getHeight());
        if (canvas.getWidth() != w || canvas.getHeight() != h) {
            canvas.setWidth(w);
            canvas.setHeight(h);
            dirty = true;
            draw(System.nanoTime() / 1e9);
        }
    }

    private void draw(double seconds) {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        if (w < 40 || h < 40 || machine == null) {
            return;
        }
        switch (type) {
            case WASHER -> drawWasher(g, w, h, seconds);
            case DRYER -> drawDryer(g, w, h, seconds);
            case PAYMENT -> drawKiosk(g, w, h, seconds);
        }
    }

    private MachineStatus status() {
        return machine.status();
    }

    private boolean busy() {
        return status() == MachineStatus.BUSY;
    }

    private boolean failed() {
        return status() == MachineStatus.FAILED;
    }

    private boolean off() {
        return status() == MachineStatus.OUT_OF_SERVICE || status() == MachineStatus.BROKEN_DOWN;
    }

    /** Front-loading washer: control strip, round door, water and a turning drum, progress ring. */
    private void drawWasher(GraphicsContext g, double w, double h, double t) {
        double bodyW = Math.min(w - 4, h * 0.95);
        double x = (w - bodyW) / 2;
        cabinet(g, x, 2, bodyW, h - 4, WASH);

        // control strip: detergent drawer and a dial
        double strip = Math.max(10, h * 0.13);
        g.setFill(PANEL);
        g.fillRoundRect(x + 5, 6, bodyW - 10, strip, 6, 6);
        g.setFill(LINE);
        g.fillRoundRect(x + 9, 9, bodyW * 0.28, strip - 6, 4, 4);
        g.setFill(busy() ? WASH : off() ? OFF : failed() ? FAIL : FREE);
        double dot = Math.min(strip - 6, 7);
        g.fillOval(x + bodyW - 12 - dot, 6 + (strip - dot) / 2, dot, dot);

        // door
        double top = 10 + strip;
        double cx = x + bodyW / 2;
        double cy = top + (h - 4 - top) / 2;
        double r = Math.max(10, Math.min(bodyW, h - 4 - top) * 0.36);
        g.setFill(RING);
        g.fillOval(cx - r, cy - r, 2 * r, 2 * r);
        double glass = r * 0.78;
        g.setFill(failed() ? FAIL_BG : busy() ? WASH_BG : off() ? Color.WHITE : Color.web("#F1F4F7"));
        g.fillOval(cx - glass, cy - glass, 2 * glass, 2 * glass);

        if (busy()) {
            // spin faster in the last fifth of the cycle, like a real spin cycle
            double speed = machine.progress() > 0.8 ? 9.0 : 2.4;
            double angle = t * speed;
            g.save();
            clipCircle(g, cx, cy, glass);
            // water with a moving surface
            g.setFill(Color.color(WASH.getRed(), WASH.getGreen(), WASH.getBlue(), 0.28));
            g.beginPath();
            double level = cy + glass * 0.05;
            g.moveTo(cx - glass, level);
            for (double px = -glass; px <= glass; px += 3) {
                g.lineTo(cx + px, level + Math.sin(px / glass * 4 + t * 5) * glass * 0.07);
            }
            g.lineTo(cx + glass, cy + glass);
            g.lineTo(cx - glass, cy + glass);
            g.closePath();
            g.fill();
            // clothes turning with the drum
            for (int i = 0; i < 3; i++) {
                double a = angle + i * 2.1;
                double px = cx + Math.cos(a) * glass * 0.45;
                double py = cy + Math.sin(a) * glass * 0.45;
                g.setFill(CLOTHES[i]);
                g.fillOval(px - glass * 0.22, py - glass * 0.15, glass * 0.44, glass * 0.30);
            }
            g.restore();
            // drum baffles
            g.setStroke(Color.color(WASH.getRed(), WASH.getGreen(), WASH.getBlue(), 0.55));
            g.setLineWidth(2);
            g.setLineCap(StrokeLineCap.ROUND);
            for (int i = 0; i < 3; i++) {
                double a = angle + i * 2 * Math.PI / 3;
                g.strokeLine(cx + Math.cos(a) * glass * 0.72, cy + Math.sin(a) * glass * 0.72,
                        cx + Math.cos(a) * glass * 0.95, cy + Math.sin(a) * glass * 0.95);
            }
        }
        progressRing(g, cx, cy, r + 3.5, WASH);
    }

    /** Tumble dryer: control panel, rectangular window with tumbling clothes, heat bar, vent. */
    private void drawDryer(GraphicsContext g, double w, double h, double t) {
        double bodyW = Math.min(w - 4, h * 0.9);
        double x = (w - bodyW) / 2;
        cabinet(g, x, 2, bodyW, h - 4, DRY);

        // control panel: dial and two buttons
        double panel = Math.max(10, h * 0.12);
        g.setFill(PANEL);
        g.fillRoundRect(x + 5, 6, bodyW - 10, panel, 6, 6);
        double knob = Math.min(panel - 4, 10);
        g.setFill(LINE);
        g.fillOval(x + 10, 6 + (panel - knob) / 2, knob, knob);
        g.fillRoundRect(x + 14 + knob, 6 + panel / 2 - 2, bodyW * 0.18, 4, 3, 3);
        g.setFill(busy() ? DRY : off() ? OFF : failed() ? FAIL : FREE);
        double dot = Math.min(panel - 6, 7);
        g.fillOval(x + bodyW - 12 - dot, 6 + (panel - dot) / 2, dot, dot);

        // rectangular window
        double top = 12 + panel;
        double barSpace = 22;
        double winW = bodyW * 0.74;
        double winH = Math.max(18, (h - 4 - top - barSpace) * 0.86);
        double wx = x + (bodyW - winW) / 2;
        double wy = top + 2;
        g.setFill(RING);
        g.fillRoundRect(wx - 4, wy - 4, winW + 8, winH + 8, 14, 14);
        g.setFill(failed() ? FAIL_BG : busy() ? DRY_BG : off() ? Color.WHITE : Color.web("#F4F1EE"));
        g.fillRoundRect(wx, wy, winW, winH, 10, 10);

        if (busy()) {
            g.save();
            g.beginPath();
            g.rect(wx, wy, winW, winH);
            g.closePath();
            g.clip();
            // clothes tumbling: they rise with the drum and drop back down
            for (int i = 0; i < 4; i++) {
                double phase = t * 1.6 + i * 1.55;
                double px = wx + winW * (0.5 + 0.34 * Math.cos(phase));
                double py = wy + winH * (0.55 + 0.30 * Math.sin(phase));
                double size = Math.min(winW, winH) * 0.24;
                g.save();
                g.translate(px, py);
                g.rotate(Math.toDegrees(phase * 0.8));
                g.setFill(CLOTHES[i]);
                g.fillRoundRect(-size / 2, -size / 3, size, size * 0.66, 5, 5);
                g.restore();
            }
            // warm air: thin wavy lines near the top of the window
            g.setStroke(Color.color(DRY.getRed(), DRY.getGreen(), DRY.getBlue(), 0.35));
            g.setLineWidth(1.4);
            for (int line = 0; line < 3; line++) {
                double lx = wx + winW * (0.25 + line * 0.25);
                g.beginPath();
                for (double dy = 0; dy <= winH * 0.3; dy += 2) {
                    double yy = wy + 4 + dy;
                    double xx = lx + Math.sin(dy / 4 + t * 4 + line) * 2.5;
                    if (dy == 0) {
                        g.moveTo(xx, yy);
                    } else {
                        g.lineTo(xx, yy);
                    }
                }
                g.stroke();
            }
            g.restore();
        }

        // heat / progress bar under the window
        double by = wy + winH + 10;
        bar(g, wx, by, winW, 6, DRY);
        // vent grille
        g.setStroke(LINE);
        g.setLineWidth(1);
        for (int i = 0; i < 3; i++) {
            double vy = by + 13 + i * 3.5;
            if (vy < h - 6) {
                g.strokeLine(x + bodyW * 0.32, vy, x + bodyW * 0.68, vy);
            }
        }
    }

    /** Payment kiosk: screen, keypad and card slot; the card goes in while the customer pays. */
    private void drawKiosk(GraphicsContext g, double w, double h, double t) {
        double bodyW = Math.min(w - 4, h * 1.1);
        double x = (w - bodyW) / 2;
        cabinet(g, x, 2, bodyW, h - 4, PAY);

        // screen
        double sx = x + 8;
        double sy = 8;
        double sw = bodyW - 16;
        double sh = Math.max(30, (h - 4) * 0.52);
        g.setFill(off() ? Color.web("#5C6670") : failed() ? Color.web("#3A1416") : SCREEN);
        g.fillRoundRect(sx, sy, sw, sh, 8, 8);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        double scx = sx + sw / 2;
        if (off()) {
            text(g, status() == MachineStatus.BROKEN_DOWN ? "Out of order" : "Out of service",
                    scx, sy + sh / 2, Color.WHITE, 12, true);
        } else if (failed()) {
            text(g, "Payment error", scx, sy + sh / 2 - 7, Color.web("#FF8A8A"), 12, true);
            text(g, "please try again", scx, sy + sh / 2 + 9, Color.web("#E6B3B3"), 10, false);
        } else if (busy()) {
            text(g, machine.customerId(), scx, sy + sh * 0.3, Color.WHITE, 12, true);
            int dots = 1 + (int) (t * 3) % 3;
            text(g, "Processing" + ".".repeat(dots), scx, sy + sh * 0.55, Color.web("#B9C3CF"), 10, false);
            double barW = sw - 24;
            g.setFill(Color.web("#3A4757"));
            g.fillRoundRect(sx + 12, sy + sh - 12, barW, 5, 5, 5);
            g.setFill(Color.web("#A898E0"));
            g.fillRoundRect(sx + 12, sy + sh - 12, barW * machine.progress(), 5, 5, 5);
        } else {
            text(g, "Ready", scx, sy + sh / 2 - 7, Color.web("#9FE0B4"), 12, true);
            text(g, "insert card to pay", scx, sy + sh / 2 + 9, Color.web("#B9C3CF"), 10, false);
        }

        // keypad
        double ky = sy + sh + 6;
        double slotY = h - 14;
        double keySize = Math.max(3, Math.min(9, (slotY - ky - 10) / 3 - 2));
        double kx = scx - (3 * keySize + 2 * 3) / 2;
        g.setFill(LINE);
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                g.fillRoundRect(kx + col * (keySize + 3), ky + row * (keySize + 3), keySize, keySize, 2, 2);
            }
        }

        // card slot, with the customer's card going in while paying
        double slotW = bodyW * 0.36;
        double slotX = scx - slotW / 2;
        if (busy()) {
            double inserted = Math.min(1.0, machine.progress() * 4);   // card slides in at the start
            double cardH = 14;
            double cardY = slotY - cardH + 2 + inserted * (cardH - 5);
            g.setFill(PAY);
            g.fillRoundRect(slotX + slotW * 0.15, cardY, slotW * 0.7, cardH, 3, 3);
        }
        g.setFill(OFF);
        g.fillRoundRect(slotX, slotY, slotW, 4, 3, 3);
    }

    private void cabinet(GraphicsContext g, double x, double y, double w, double h, Color accent) {
        g.setFill(failed() ? FAIL_BG : BODY);
        g.fillRoundRect(x, y, w, h, 12, 12);
        g.setStroke(failed() ? FAIL : busy() ? accent : off() ? OFF : LINE);
        g.setLineWidth(busy() || failed() || off() ? 1.6 : 1);
        g.strokeRoundRect(x, y, w, h, 12, 12);
    }

    /** Ring around the washer door: cycle progress when busy, reset countdown when failed. */
    private void progressRing(GraphicsContext g, double cx, double cy, double r, Color accent) {
        if (!busy() && !failed()) {
            return;
        }
        g.setStroke(Color.web("#E4E8ED"));
        g.setLineWidth(3.5);
        g.strokeOval(cx - r, cy - r, 2 * r, 2 * r);
        g.setStroke(failed() ? FAIL : accent);
        g.setLineCap(StrokeLineCap.ROUND);
        g.strokeArc(cx - r, cy - r, 2 * r, 2 * r, 90, -360 * machine.progress(), ArcType.OPEN);
    }

    /** Horizontal progress bar (dryer heat bar): cycle when busy, reset countdown when failed. */
    private void bar(GraphicsContext g, double x, double y, double w, double h, Color accent) {
        g.setFill(Color.web("#E9E3DD"));
        g.fillRoundRect(x, y, w, h, h, h);
        if (busy() || failed()) {
            g.setFill(failed() ? FAIL : accent);
            g.fillRoundRect(x, y, w * machine.progress(), h, h, h);
        }
    }

    private static void clipCircle(GraphicsContext g, double cx, double cy, double r) {
        g.beginPath();
        g.arc(cx, cy, r, r, 0, 360);
        g.closePath();
        g.clip();
    }

    private static void text(GraphicsContext g, String text, double x, double y, Color colour, double size,
                             boolean strong) {
        g.setFill(colour);
        g.setFont(Font.font(strong ? "Inter SemiBold" : "Inter", size));
        g.fillText(text, x, y);
    }
}
