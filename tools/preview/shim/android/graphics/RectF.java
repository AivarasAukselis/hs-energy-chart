// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package android.graphics;

/** Preview shim. */
public class RectF {
    public float left, top, right, bottom;
    public RectF() {}
    public RectF(float l, float t, float r, float b) { set(l, t, r, b); }
    public void set(float l, float t, float r, float b) { left = l; top = t; right = r; bottom = b; }
}
