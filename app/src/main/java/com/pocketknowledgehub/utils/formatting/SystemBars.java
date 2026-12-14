package com.pocketknowledgehub.utils.formatting;

import android.view.View;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Helper for edge-to-edge layouts.
 *
 * Android 15+ enables edge-to-edge by default, which means the app draws
 * behind the status bar and navigation bar. Without inset handling, content
 * is hidden under those bars.
 *
 * Usage — call once in every Activity after setContentView():
 *
 *   SystemBars.applyInsets(findViewById(R.id.root));
 *
 * This pads the root view so its content is always visible, regardless of
 * screen size, orientation, or whether the navigation bar is gesture-based
 * or button-based.
 */
public final class SystemBars {

    /**
     * Registers an insets listener on {@code root} that applies padding equal
     * to the system bars + display cutout + IME (on-screen keyboard).
     *
     * The listener fires every time the insets change (e.g. when the keyboard
     * appears or the user switches between gesture and button navigation).
     *
     * @param root  the outermost view in the activity layout (android:id="@+id/root").
     */
    public static void applyInsets(View root) {
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout()
                    | WindowInsetsCompat.Type.ime()
            );
            view.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return windowInsets; // return unchanged so child views also receive insets
        });
    }

    // Utility class — no instances needed.
    private SystemBars() { }
}
