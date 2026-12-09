// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package android.graphics;

/** Preview shim: the two faces the chart uses. */
public class Typeface {
    public static final Typeface DEFAULT = new Typeface(false);
    public static final Typeface DEFAULT_BOLD = new Typeface(true);
    final boolean bold;
    private Typeface(boolean bold) { this.bold = bold; }
}
