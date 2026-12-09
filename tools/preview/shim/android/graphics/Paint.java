// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package android.graphics;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;

/** Preview shim: the subset of Paint the chart uses, measured with AWT fonts. */
public class Paint {
    public static final int ANTI_ALIAS_FLAG = 1;
    public enum Style { FILL, STROKE, FILL_AND_STROKE }
    public enum Cap { BUTT, ROUND, SQUARE }
    public enum Join { MITER, ROUND, BEVEL }
    public enum Align { LEFT, CENTER, RIGHT }
    public static class FontMetrics { public float top, ascent, descent, bottom, leading; }

    static final FontRenderContext FRC = new FontRenderContext(new AffineTransform(), true, true);
    static String family = "Roboto";

    int color = 0xff000000;
    Style style = Style.FILL;
    Cap cap = Cap.BUTT;
    Join join = Join.MITER;
    Align align = Align.LEFT;
    float strokeWidth = 0, textSize = 12;
    Typeface typeface = Typeface.DEFAULT;
    PathEffect effect;

    public Paint() {}
    public Paint(int flags) {}
    public void setColor(int c) { color = c; }
    public int getColor() { return color; }
    public void setAlpha(int a) { color = (color & 0x00ffffff) | (a & 255) << 24; }
    public void setStyle(Style s) { style = s; }
    public void setStrokeCap(Cap c) { cap = c; }
    public void setStrokeJoin(Join j) { join = j; }
    public void setStrokeWidth(float w) { strokeWidth = w; }
    public void setTextSize(float s) { textSize = s; }
    public void setTextAlign(Align a) { align = a; }
    public void setTypeface(Typeface t) { typeface = t == null ? Typeface.DEFAULT : t; }
    public PathEffect setPathEffect(PathEffect e) { effect = e; return e; }

    Font font() { return new Font(family, typeface.bold ? Font.BOLD : Font.PLAIN, 1).deriveFont(textSize); }

    public float measureText(String s) { return (float) font().getStringBounds(s, FRC).getWidth(); }

    public FontMetrics getFontMetrics() {
        java.awt.font.LineMetrics lm = font().getLineMetrics("Hg", FRC);
        FontMetrics m = new FontMetrics();
        m.ascent = -lm.getAscent();
        m.descent = lm.getDescent();
        m.top = m.ascent;
        m.bottom = m.descent;
        m.leading = lm.getLeading();
        return m;
    }
}
