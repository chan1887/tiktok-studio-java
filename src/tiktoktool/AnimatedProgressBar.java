package tiktoktool;

import javax.swing.JComponent;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * Custom-painted dark-theme Swing progress bar with smooth percentage easing,
 * rotating neon spinner, animated diagonal processing stripes, active shimmer highlight,
 * indeterminate sweeping pill, and deterministic animation test hooks.
 */
public class AnimatedProgressBar extends JComponent {

    private static final long serialVersionUID = 1L;

    private static final int TIMER_INTERVAL_MS = 33;
    private static final double EASING_FACTOR = 0.25;
    private static final double SNAP_THRESHOLD = 0.15;
    private static final double SHIMMER_STEP = 0.035;
    private static final double SPINNER_STEP_DEG = 14.0;
    private static final double STRIPE_PERIOD = 24.0;
    private static final double STRIPE_STEP = 2.0;

    private static final Color TRACK_BG = new Color(15, 23, 42);
    private static final Color TRACK_BORDER = new Color(51, 65, 85);
    private static final Color FILL_CYAN = new Color(6, 182, 212);
    private static final Color FILL_BLUE = new Color(37, 99, 235);
    private static final Color FILL_MAGENTA = new Color(219, 39, 119);
    private static final Color COMPLETED_START = new Color(16, 185, 129);
    private static final Color COMPLETED_END = new Color(34, 197, 94);
    private static final Color TEXT_TRACK = new Color(226, 232, 240);
    private static final Color TEXT_BRIGHT = Color.WHITE;

    private final Timer timer;

    private boolean active;
    private boolean indeterminate;
    private double targetPercent;
    private double displayedPercent;
    private double shimmerPhase;
    private double spinnerAngle;
    private double stripeOffset;
    private int tickCount;
    private String statusText = "Ready";

    public AnimatedProgressBar() {
        setPreferredSize(new Dimension(360, 32));
        setMinimumSize(new Dimension(180, 28));
        setFont(new Font("Segoe UI", Font.BOLD, 12));
        setOpaque(false);

        this.timer = new Timer(TIMER_INTERVAL_MS, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stepAnimation();
            }
        });
        this.timer.setCoalesce(true);
    }

    public void setProgressState(boolean active, boolean indeterminate, double targetPercent, String statusText) {
        boolean wasActive = this.active;
        this.active = active;
        this.indeterminate = indeterminate || (!active && targetPercent < 0.0) || (active && targetPercent < 0.0);
        this.targetPercent = this.indeterminate ? -1.0 : clampPercent(targetPercent);
        this.statusText = (statusText == null || statusText.trim().isEmpty()) ? "Ready" : statusText.trim();

        if (!active) {
            this.indeterminate = false;
            this.targetPercent = clampPercent(targetPercent);
            this.displayedPercent = this.targetPercent;
            stopTimerOnly();
        } else {
            if (!wasActive) {
                this.displayedPercent = 0.0;
            }
            if (!timer.isRunning()) {
                timer.start();
            }
        }
        repaint();
    }

    public void stepAnimation() {
        shimmerPhase = (shimmerPhase + SHIMMER_STEP) % 1.0;
        spinnerAngle = (spinnerAngle - SPINNER_STEP_DEG + 360.0) % 360.0;
        stripeOffset = (stripeOffset + STRIPE_STEP) % STRIPE_PERIOD;
        tickCount = (tickCount + 1) % 10000;

        if (!indeterminate) {
            double target = Math.max(0.0, targetPercent);
            double diff = target - displayedPercent;
            if (Math.abs(diff) <= SNAP_THRESHOLD) {
                displayedPercent = target;
            } else {
                displayedPercent = clampPercent(displayedPercent + diff * EASING_FACTOR);
            }
        }
        repaint();
    }

    public void stopAnimation() {
        this.active = false;
        stopTimerOnly();
        repaint();
    }

    private void stopTimerOnly() {
        if (timer.isRunning()) {
            timer.stop();
        }
    }

    public boolean isAnimating() {
        return timer.isRunning();
    }

    public boolean isActive() {
        return active;
    }

    public boolean isIndeterminateMode() {
        return indeterminate;
    }

    public double getDisplayedPercent() {
        return displayedPercent;
    }

    public double getTargetPercent() {
        return targetPercent;
    }

    public String getStatusText() {
        return statusText;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        int w = getWidth();
        int h = getHeight();
        if (w <= 2 || h <= 2) {
            return;
        }

        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            float arc = Math.min(14f, h - 2f);
            RoundRectangle2D track = new RoundRectangle2D.Double(0.5, 0.5, w - 1.0, h - 1.0, arc, arc);

            // Track background
            g2.setColor(TRACK_BG);
            g2.fill(track);

            Shape oldClip = g2.getClip();
            g2.clip(track);

            double fillStartX = 0.0;
            double fillWidth = 0.0;
            boolean showSweepPill = indeterminate || (active && displayedPercent < 1.0);

            if (showSweepPill) {
                double pillWidth = Math.max(64.0, (w - 2.0) * 0.30);
                double triangle = shimmerPhase <= 0.5
                        ? (shimmerPhase * 2.0)
                        : (2.0 - shimmerPhase * 2.0);
                double eased = triangle * triangle * (3.0 - 2.0 * triangle);
                fillStartX = 1.0 + eased * Math.max(0.0, (w - 2.0) - pillWidth);
                fillWidth = pillWidth;

                // Subtle soft glow behind pill
                g2.setColor(new Color(56, 189, 248, 35));
                g2.fill(new RoundRectangle2D.Double(
                        fillStartX - 8.0, 0.0, fillWidth + 16.0, h, arc, arc));

                LinearGradientPaint lgp = new LinearGradientPaint(
                        (float) fillStartX, 0f,
                        (float) (fillStartX + fillWidth), 0f,
                        new float[]{0.0f, 0.5f, 1.0f},
                        new Color[]{FILL_CYAN, FILL_BLUE, FILL_MAGENTA});
                g2.setPaint(lgp);
                RoundRectangle2D pill = new RoundRectangle2D.Double(
                        fillStartX, 1.0, fillWidth, h - 2.0, arc, arc);
                g2.fill(pill);
                paintDiagonalStripes(g2, fillStartX, fillWidth, h - 2.0);
            } else {
                double pct = clampPercent(displayedPercent);
                fillWidth = (w - 2.0) * (pct / 100.0);
                if (fillWidth > 0.5) {
                    boolean completed = !active && pct >= 99.9;
                    if (completed) {
                        GradientPaint gp = new GradientPaint(
                                0f, 0f, COMPLETED_START,
                                (float) Math.max(fillWidth, 1.0), 0f, COMPLETED_END);
                        g2.setPaint(gp);
                    } else {
                        LinearGradientPaint lgp = new LinearGradientPaint(
                                1f, 0f,
                                (float) Math.max(w - 1.0, 2.0), 0f,
                                new float[]{0.0f, 0.55f, 1.0f},
                                new Color[]{FILL_CYAN, FILL_BLUE, FILL_MAGENTA});
                        g2.setPaint(lgp);
                    }
                    g2.fill(new RoundRectangle2D.Double(1.0, 1.0, fillWidth, h - 2.0, arc, arc));

                    if (active && fillWidth > 8.0) {
                        paintDiagonalStripes(g2, 1.0, fillWidth, h - 2.0);
                        if (fillWidth > 16.0) {
                            paintShimmer(g2, 1.0, fillWidth, h - 2.0);
                        }
                    }
                }
            }

            // Rotating spinner indicator on left when actively processing
            int leftInset = 10;
            if (active && h >= 18) {
                int spinnerSize = Math.min(16, h - 10);
                double sx = leftInset;
                double sy = (h - spinnerSize) / 2.0;
                paintSpinner(g2, sx, sy, spinnerSize);
                leftInset += spinnerSize + 8;
            }

            // High-contrast centered status text with subtle shadow for crisp readability
            String text = statusText == null ? "" : statusText;
            g2.setFont(getFont());
            FontMetrics fm = g2.getFontMetrics();
            int textWidth = fm.stringWidth(text);
            int textX = Math.max(leftInset, (w - textWidth) / 2);
            int textY = ((h - fm.getHeight()) / 2) + fm.getAscent();

            g2.setColor(new Color(0, 0, 0, 140));
            g2.drawString(text, textX + 1, textY + 1);
            g2.setColor(active || fillWidth > 0.5 ? TEXT_BRIGHT : TEXT_TRACK);
            g2.drawString(text, textX, textY);

            g2.setClip(oldClip);

            // Track border (subtle pulsing cyan highlight while processing)
            if (active) {
                double pulse = 0.5 + 0.5 * Math.sin(shimmerPhase * Math.PI * 2.0);
                int alpha = 110 + (int) Math.round(120.0 * pulse);
                g2.setColor(new Color(56, 189, 248, Math.min(255, alpha)));
            } else {
                g2.setColor(TRACK_BORDER);
            }
            g2.draw(track);
        } finally {
            g2.dispose();
        }
    }

    private void paintSpinner(Graphics2D g2, double x, double y, int size) {
        Stroke prevStroke = g2.getStroke();
        g2.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setColor(new Color(255, 255, 255, 55));
        g2.draw(new Ellipse2D.Double(x, y, size, size));

        g2.setColor(Color.WHITE);
        g2.draw(new Arc2D.Double(x, y, size, size, spinnerAngle, 105.0, Arc2D.OPEN));
        g2.setStroke(prevStroke);
    }

    private void paintDiagonalStripes(Graphics2D g2, double startX, double fillWidth, double height) {
        Shape prevClip = g2.getClip();
        g2.clipRect((int) Math.floor(startX), 1, (int) Math.ceil(fillWidth), (int) Math.ceil(height));
        g2.setColor(new Color(255, 255, 255, 28));

        double stripeW = STRIPE_PERIOD * 0.45;
        double skew = height * 0.65;
        double begin = startX - STRIPE_PERIOD - skew + stripeOffset;
        double end = startX + fillWidth + STRIPE_PERIOD + skew;

        for (double x = begin; x < end; x += STRIPE_PERIOD) {
            Path2D.Double band = new Path2D.Double();
            band.moveTo(x, height + 1.0);
            band.lineTo(x + stripeW, height + 1.0);
            band.lineTo(x + stripeW + skew, 1.0);
            band.lineTo(x + skew, 1.0);
            band.closePath();
            g2.fill(band);
        }
        g2.setClip(prevClip);
    }

    private void paintShimmer(Graphics2D g2, double startX, double fillWidth, double height) {
        double bandWidth = Math.max(44.0, fillWidth * 0.28);
        double travel = fillWidth + bandWidth;
        double bandCenter = startX - bandWidth * 0.5 + shimmerPhase * travel;
        float x1 = (float) (bandCenter - bandWidth * 0.5);
        float x2 = (float) (bandCenter + bandWidth * 0.5);

        double drawX1 = Math.max(startX, x1);
        double drawX2 = Math.min(startX + fillWidth, x2);
        if (drawX2 <= drawX1) {
            return;
        }

        Paint prev = g2.getPaint();
        GradientPaint shimmer = new GradientPaint(
                x1, 0f, new Color(255, 255, 255, 0),
                (x1 + x2) * 0.5f, 0f, new Color(255, 255, 255, 110),
                true);
        g2.setPaint(shimmer);
        g2.fillRect((int) Math.floor(drawX1), 1, (int) Math.ceil(drawX2 - drawX1), (int) height);
        g2.setPaint(prev);
    }

    private static double clampPercent(double value) {
        if (!Double.isFinite(value) || value < 0.0) {
            return 0.0;
        }
        if (value > 100.0) {
            return 100.0;
        }
        return value;
    }
}
