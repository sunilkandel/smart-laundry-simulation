package laundry.ui.view;

import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import laundry.model.MachineSnapshot;
import laundry.model.MachineStatus;
import laundry.model.MachineType;

/**
 * A simple drawing of one machine: a washer with a round door, a dryer with a square window, or a
 * payment kiosk with a screen.
 *
 * <p>The drawing only shows the real machine state from the latest {@link MachineSnapshot}. The time
 * a customer has used so far is traced around the machine's own outline (a ring around the washer
 * door, a line around the dryer window and the kiosk screen), and each machine moves the way it
 * would in a real laundromat: the washer drum sways back and forth and then spins fast at the end,
 * warm air rises in the dryer, and the customer's card goes into the kiosk. After a fault the same
 * outline counts down the reset in red.
 */
final class MachineArt extends Region {

    // Same colours as app.css (Canvas drawing cannot read CSS variables).
    private static final Color WASH = Color.web("#2B63A8");
    private static final Color DRY = Color.web("#AE4C13");
    private static final Color PAY = Color.web("#6941A8");
    private static final Color FAIL = Color.web("#E00000");
    private static final Color OFF = Color.web("#3D3D3D");
    private static final Color FREE = Color.web("#1D7A33");
    private static final Color BODY = Color.web("#F8F9FA");
    private static final Color LINE = Color.web("#D3D8DE");
    private static final Color TRACK = Color.web("#E4E8ED");
    private static final Color FRAME = Color.web("#C9D0D8");
    private static final Color GLASS = Color.web("#F1F4F7");
    private static final Color SCREEN = Color.web("#22303F");

    private final MachineType type;
    private final Canvas canvas = new Canvas();
    private MachineSnapshot machine;
    private boolean dirty = true;

    MachineArt(MachineType type) {
        this.type = type;
        getChildren().add(canvas);
        setMinHeight(type == MachineType.PAYMENT ? 80 : 70);
        setPrefHeight(type == MachineType.PAYMENT ? 86 : 110);
    }

    void update(MachineSnapshot snapshot) {
        machine = snapshot;
        dirty = true;
    }

    /** Redraws if the machine is moving (in use or resetting) or its state changed. */
    void animate(long now) {
        boolean moving = machine != null && (busy() || failed());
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
            case PAYMENT -> drawKiosk(g, w, h);
        }
    }

    private boolean busy() {
        return machine.status() == MachineStatus.BUSY;
    }

    private boolean failed() {
        return machine.status() == MachineStatus.FAILED;
    }

    private boolean off() {
        return machine.status() == MachineStatus.OUT_OF_SERVICE || machine.status() == MachineStatus.BROKEN_DOWN;
    }

    /** Washer: round door with turning drum blades; the time used is a ring around the door. */
    private void drawWasher(GraphicsContext g, double w, double h, double t) {
        double size = Math.min(w - 4, h - 4);
        double x = (w - size) / 2;
        double y = (h - size) / 2;
        cabinet(g, x, y, size, size, WASH);
        statusLight(g, x + size - 12, y + 8);

        double cx = x + size / 2;
        double cy = y + size / 2 + 3;
        double r = size * 0.33;
        g.setFill(FRAME);
        g.fillOval(cx - r, cy - r, 2 * r, 2 * r);
        double glass = r * 0.78;
        g.setFill(windowFill(WASH));
        g.fillOval(cx - glass, cy - glass, 2 * glass, 2 * glass);
        if (busy()) {
            // Like a real washer: the drum sways back and forth while washing, and spins fast for
            // the last fifth of the cycle (the spin cycle).
            double angle = machine.progress() < 0.8 ? 1.3 * Math.sin(t * 2.4) : t * 12;
            blades(g, cx, cy, glass, angle, WASH);
        }

        // ring around the door: track, then the part of the cycle already used
        double ring = r + 4;
        if (busy() || failed()) {
            g.setStroke(TRACK);
            g.setLineWidth(3.5);
            g.strokeOval(cx - ring, cy - ring, 2 * ring, 2 * ring);
            g.setStroke(failed() ? FAIL : WASH);
            g.setLineCap(StrokeLineCap.ROUND);
            g.strokeArc(cx - ring, cy - ring, 2 * ring, 2 * ring, 90, -360 * machine.progress(), ArcType.OPEN);
        }
    }

    /** Dryer: square window with turning drum blades; the time used is traced around the window. */
    private void drawDryer(GraphicsContext g, double w, double h, double t) {
        double size = Math.min(w - 4, h - 4);
        double x = (w - size) / 2;
        double y = (h - size) / 2;
        cabinet(g, x, y, size, size, DRY);
        statusLight(g, x + size - 12, y + 8);

        double win = size * 0.58;
        double wx = x + (size - win) / 2;
        double wy = y + (size - win) / 2 + 3;
        g.setFill(FRAME);
        g.fillRoundRect(wx - 3, wy - 3, win + 6, win + 6, 10, 10);
        g.setFill(windowFill(DRY));
        g.fillRoundRect(wx, wy, win, win, 8, 8);
        if (busy()) {
            heatWaves(g, wx, wy, win, t);
        }
        if (busy() || failed()) {
            traceAround(g, wx - 7, wy - 7, win + 14, win + 14, failed() ? FAIL : DRY);
        }
    }

    /** Kiosk: a screen with a money sign and who is paying; the time used is traced around the screen. */
    private void drawKiosk(GraphicsContext g, double w, double h) {
        double bodyW = Math.min(w - 4, h * 1.6);
        double x = (w - bodyW) / 2;
        cabinet(g, x, 2, bodyW, h - 4, PAY);
        statusLight(g, x + bodyW - 12, 8);

        double sw = bodyW * 0.62;
        double sh = (h - 4) * 0.56;
        double sx = x + (bodyW - sw) / 2;
        double sy = 12;
        g.setFill(off() ? Color.web("#5C6670") : failed() ? Color.web("#3A1416") : SCREEN);
        g.fillRoundRect(sx, sy, sw, sh, 6, 6);
        g.setTextAlign(TextAlignment.CENTER);
        g.setTextBaseline(VPos.CENTER);
        double cx = sx + sw / 2;
        double cy = sy + sh / 2;
        if (off()) {
            text(g, machine.status() == MachineStatus.BROKEN_DOWN ? "Out of order" : "Out of service",
                    cx, cy, Color.WHITE, 11, true);
        } else if (failed()) {
            moneySign(g, cx, cy - sh * 0.14, sh, Color.web("#FF8A8A"));
            text(g, "Payment error", cx, cy + sh * 0.3, Color.web("#FF8A8A"), 10, true);
        } else if (busy()) {
            moneySign(g, cx, cy - sh * 0.14, sh, Color.WHITE);
            text(g, machine.customerId(), cx, cy + sh * 0.3, Color.WHITE, 10, true);
        } else {
            moneySign(g, cx, cy - sh * 0.14, sh, Color.web("#9FE0B4"));
            text(g, "Ready", cx, cy + sh * 0.3, Color.web("#9FE0B4"), 10, true);
        }
        if (busy() || failed()) {
            traceAround(g, sx - 5, sy - 5, sw + 10, sh + 10, failed() ? FAIL : PAY);
        }
        // the customer's card slides into the slot at the start of the payment and stays in
        double slotY = h - 13;
        double slotW = bodyW * 0.3;
        if (busy()) {
            double inserted = Math.min(1.0, machine.progress() * 3);
            double cardH = 12;
            g.setFill(PAY);
            g.fillRoundRect(x + bodyW / 2 - slotW * 0.35, slotY - cardH + 2 + inserted * (cardH - 4),
                    slotW * 0.7, cardH, 3, 3);
        }
        g.setFill(OFF);
        g.fillRoundRect(x + bodyW / 2 - slotW / 2, slotY, slotW, 4, 3, 3);
    }

    /** A coin with a dollar sign, centred on (cx, cy) and sized to the kiosk screen height. */
    private static void moneySign(GraphicsContext g, double cx, double cy, double screenH, Color colour) {
        double r = Math.max(8, screenH * 0.24);
        g.setStroke(colour);
        g.setLineWidth(1.6);
        g.strokeOval(cx - r, cy - r, 2 * r, 2 * r);
        text(g, "$", cx, cy + 0.5, colour, r * 1.35, true);
    }

    private Color windowFill(Color accent) {
        if (failed()) {
            return Color.web("#FFE9E9");
        }
        if (busy()) {
            return Color.color(accent.getRed(), accent.getGreen(), accent.getBlue(), 0.10);
        }
        return off() ? Color.WHITE : GLASS;
    }

    /** Three drum blades around (cx, cy), turned to {@code angle} radians. */
    private static void blades(GraphicsContext g, double cx, double cy, double radius, double angle,
                               Color accent) {
        g.setStroke(accent);
        g.setLineWidth(2.5);
        g.setLineCap(StrokeLineCap.ROUND);
        for (int i = 0; i < 3; i++) {
            double a = angle + i * 2 * Math.PI / 3;
            g.strokeLine(cx + Math.cos(a) * radius * 0.25, cy + Math.sin(a) * radius * 0.25,
                    cx + Math.cos(a) * radius * 0.85, cy + Math.sin(a) * radius * 0.85);
        }
    }

    /** Three wavy lines of warm air rising inside the dryer window. */
    private static void heatWaves(GraphicsContext g, double x, double y, double size, double t) {
        g.setStroke(DRY);
        g.setLineWidth(2);
        g.setLineCap(StrokeLineCap.ROUND);
        double margin = size * 0.16;
        double rise = (t * 0.35) % 1.0;   // the waves drift upwards
        for (int i = 0; i < 3; i++) {
            double lx = x + size * (0.27 + i * 0.23);
            g.beginPath();
            for (double dy = 0; dy <= size - 2 * margin; dy += 2) {
                double yy = y + size - margin - dy;
                double xx = lx + Math.sin((dy / size + rise + i * 0.3) * 2 * Math.PI * 1.5) * size * 0.05;
                if (dy == 0) {
                    g.moveTo(xx, yy);
                } else {
                    g.lineTo(xx, yy);
                }
            }
            g.stroke();
        }
    }

    /**
     * Traces the part of the cycle already used around a rectangle: a light track all the way round,
     * then the used part from the top centre, clockwise.
     */
    private void traceAround(GraphicsContext g, double x, double y, double w, double h, Color colour) {
        g.setLineWidth(3.5);
        g.setLineCap(StrokeLineCap.ROUND);
        g.setLineJoin(StrokeLineJoin.ROUND);
        g.setStroke(TRACK);
        g.strokeRect(x, y, w, h);

        double perimeter = 2 * (w + h);
        double remaining = perimeter * Math.max(0, Math.min(1, machine.progress()));
        // corners, clockwise, starting from the middle of the top edge
        double[][] points = {
            {x + w / 2, y}, {x + w, y}, {x + w, y + h}, {x, y + h}, {x, y}, {x + w / 2, y}
        };
        g.setStroke(colour);
        g.beginPath();
        g.moveTo(points[0][0], points[0][1]);
        for (int i = 1; i < points.length && remaining > 0; i++) {
            double dx = points[i][0] - points[i - 1][0];
            double dy = points[i][1] - points[i - 1][1];
            double length = Math.hypot(dx, dy);
            double part = Math.min(1, remaining / length);
            g.lineTo(points[i - 1][0] + dx * part, points[i - 1][1] + dy * part);
            remaining -= length;
        }
        g.stroke();
    }

    private void cabinet(GraphicsContext g, double x, double y, double w, double h, Color accent) {
        g.setFill(failed() ? Color.web("#FFF5F5") : BODY);
        g.fillRoundRect(x, y, w, h, 12, 12);
        g.setStroke(failed() ? FAIL : busy() ? accent : off() ? OFF : LINE);
        g.setLineWidth(busy() || failed() || off() ? 1.6 : 1);
        g.strokeRoundRect(x, y, w, h, 12, 12);
    }

    private void statusLight(GraphicsContext g, double x, double y) {
        Color colour = failed() ? FAIL : off() ? OFF : busy()
                ? (type == MachineType.WASHER ? WASH : type == MachineType.DRYER ? DRY : PAY) : FREE;
        g.setFill(colour);
        g.fillOval(x - 3.5, y - 3.5, 7, 7);
    }

    private static void text(GraphicsContext g, String text, double x, double y, Color colour, double size,
                             boolean strong) {
        g.setFill(colour);
        g.setFont(Font.font(strong ? "Inter SemiBold" : "Inter", size));
        g.fillText(text, x, y);
    }
}
