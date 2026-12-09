// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package android.graphics;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Preview shim: draws the chart's calls onto a BufferedImage with Java2D. */
public class Canvas {
    final Graphics2D g;

    public Canvas(BufferedImage image) {
        g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    private void apply(Paint p) {
        g.setColor(new Color(p.color, true));
        int cap = p.cap == Paint.Cap.ROUND ? BasicStroke.CAP_ROUND : p.cap == Paint.Cap.SQUARE ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_BUTT;
        int join = p.join == Paint.Join.ROUND ? BasicStroke.JOIN_ROUND : p.join == Paint.Join.BEVEL ? BasicStroke.JOIN_BEVEL : BasicStroke.JOIN_MITER;
        float w = Math.max(p.strokeWidth, 1f);
        if (p.effect instanceof DashPathEffect) {
            DashPathEffect d = (DashPathEffect) p.effect;
            g.setStroke(new BasicStroke(w, cap, join, 10f, d.intervals, d.phase));
        } else {
            g.setStroke(new BasicStroke(w, cap, join));
        }
    }

    private void paint(java.awt.Shape s, Paint p) {
        apply(p);
        if (p.style != Paint.Style.STROKE) g.fill(s);
        if (p.style != Paint.Style.FILL) g.draw(s);
    }

    public void drawLine(float x0, float y0, float x1, float y1, Paint p) { apply(p); g.draw(new Line2D.Float(x0, y0, x1, y1)); }
    public void drawRect(float l, float t, float r, float b, Paint p) { paint(new Rectangle2D.Float(Math.min(l, r), Math.min(t, b), Math.abs(r - l), Math.abs(b - t)), p); }
    public void drawRect(RectF r, Paint p) { drawRect(r.left, r.top, r.right, r.bottom, p); }
    public void drawRoundRect(RectF r, float rx, float ry, Paint p) { paint(new RoundRectangle2D.Float(r.left, r.top, r.right - r.left, r.bottom - r.top, rx * 2, ry * 2), p); }
    public void drawCircle(float cx, float cy, float r, Paint p) { paint(new Ellipse2D.Float(cx - r, cy - r, 2 * r, 2 * r), p); }
    public void drawPath(Path path, Paint p) { paint(path.p, p); }

    public void drawText(String s, float x, float y, Paint p) {
        g.setColor(new Color(p.color, true));
        g.setFont(p.font());
        float w = p.measureText(s);
        float dx = p.align == Paint.Align.CENTER ? -w / 2 : p.align == Paint.Align.RIGHT ? -w : 0;
        g.drawString(s, x + dx, y);
    }
}
