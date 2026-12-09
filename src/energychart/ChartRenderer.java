// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package energychart;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.os.Handler;
import android.os.Looper;
import java.util.Map;
import java.util.TimeZone;
import me.jxl.kiosk.plugins.CardRenderer;
import me.jxl.kiosk.plugins.CardSurface;

/**
 * The texture of one Energy prices card. It draws when its data changes, once a minute for the now line, and while
 * a finger is on it; otherwise it costs nothing. Runs on the plugin's card render thread.
 */
final class ChartRenderer implements CardRenderer {
    private static final long TOOLTIP_MS = 4_000;

    private final EnergyHub hub;
    private final CardSurface surface;
    private final Handler handler;
    private final ChartPainter painter = new ChartPainter();
    private final EnergyHub.Listener listener;
    private final Runnable hideTooltip = this::hideTooltip;
    private final Runnable minute = this::minute;
    private ChartOptions options;
    private SourceKey source;
    private float selectX = Float.NaN;
    private boolean failed;

    ChartRenderer(EnergyHub hub, CardSurface surface, Map<String, Object> args) {
        this.hub = hub;
        this.surface = surface;
        Looper looper = Looper.myLooper();
        this.handler = new Handler(looper != null ? looper : Looper.getMainLooper());
        // CardSurface.requestFrame may be called from any thread.
        this.listener = surface::requestFrame;
        onArgs(surface, args);
        scheduleMinute();
    }

    @Override public void onArgs(CardSurface surface, Map<String, Object> args) {
        ChartOptions next = ChartOptions.from(args);
        if (source == null || !source.equals(next.source)) {
            if (source != null) hub.release(source, listener);
            source = next.source;
            hub.acquire(source, listener);
        }
        options = next;
        surface.requestFrame();
    }

    @Override public void onResize(CardSurface surface, int width, int height) { surface.requestFrame(); }

    @Override public void onTouch(CardSurface surface, int action, float x, float y) {
        if (action == CardSurface.TOUCH_DOWN || action == CardSurface.TOUCH_MOVE) {
            handler.removeCallbacks(hideTooltip);
            selectX = x;
        } else {
            handler.removeCallbacks(hideTooltip);
            handler.postDelayed(hideTooltip, TOOLTIP_MS);
        }
        surface.requestFrame();
    }

    @Override public void onFrame(CardSurface surface, long frameTimeNanos) {
        Canvas canvas = surface.lockCanvas();
        if (canvas == null) return;
        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
            long now = System.currentTimeMillis();
            EnergySnapshot data = hub.snapshot(source);
            ChartModel model = new ChartModel(data, options, now, TimeZone.getDefault());
            painter.draw(canvas, surface.width(), surface.height(), surface.density(), options, data, model, selectX);
            failed = false;
        } catch (RuntimeException e) {
            // A drawing bug must not turn the plugin off: say so on the card and in the log, once.
            if (!failed) hub.log("Energy chart draw failed: " + e);
            failed = true;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xff9aa0a6);
            p.setTextSize(12 * surface.density());
            canvas.drawText("Chart error: " + e.getClass().getSimpleName(), 8 * surface.density(), 20 * surface.density(), p);
        } finally {
            surface.unlockCanvasAndPost(canvas);
        }
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(hideTooltip);
        handler.removeCallbacks(minute);
        if (source != null) hub.release(source, listener);
    }

    private void hideTooltip() {
        selectX = Float.NaN;
        surface.requestFrame();
    }

    /** Moves the now line. Frames asked for while the card is off screen wait until it shows. */
    private void minute() {
        surface.requestFrame();
        scheduleMinute();
    }

    private void scheduleMinute() {
        long now = System.currentTimeMillis();
        handler.postDelayed(minute, 60_000 - now % 60_000 + 50);
    }
}
