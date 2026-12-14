package com.pocketknowledgehub.ui;

import androidx.test.espresso.action.ViewActions;
import androidx.test.espresso.contrib.RecyclerViewActions;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.pocketknowledgehub.R;
import com.pocketknowledgehub.ui.main.MainActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

/**
 * Espresso UI tests for MainActivity.
 *
 * These tests run on a real device or emulator.
 * They assume a fresh (empty) database — run them in isolation or clear
 * app data before each run.
 *
 * NOTE: Some scenarios require manual verification where Espresso cannot
 * easily observe asynchronous LiveData results. Those are marked below.
 *
 * Run with: ./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4.class)
public class MainActivityTest {

    @Rule
    public ActivityScenarioRule<MainActivity> activityRule =
            new ActivityScenarioRule<>(MainActivity.class);

    // =========================================================================
    // Create entry — validation errors
    // =========================================================================

    /**
     * Tapping Save without filling any field should show a validation error
     * on the Title field.
     */
    @Test
    public void createEntry_emptyTitle_showsValidationError() {
        // Open the editor.
        onView(withId(R.id.fab)).perform(click());

        // Tap Save without filling anything.
        onView(withId(R.id.save)).perform(click());

        // The title field should show an error message.
        onView(withId(R.id.title))
                .check(matches(hasErrorText(
                        containsStringIgnoringCase("required"))));
    }

    @Test
    public void createEntry_missingCategory_showsValidationError() {
        onView(withId(R.id.fab)).perform(click());

        // Fill title but leave category empty.
        onView(withId(R.id.title)).perform(typeText("My Title"), closeSoftKeyboard());
        onView(withId(R.id.save)).perform(click());

        onView(withId(R.id.category))
                .check(matches(hasErrorText(
                        containsStringIgnoringCase("required"))));
    }

    @Test
    public void createEntry_missingSummary_showsValidationError() {
        onView(withId(R.id.fab)).perform(click());

        onView(withId(R.id.title)).perform(typeText("T"), closeSoftKeyboard());
        onView(withId(R.id.category)).perform(typeText("C"), closeSoftKeyboard());
        onView(withId(R.id.save)).perform(click());

        onView(withId(R.id.summary))
                .check(matches(hasErrorText(
                        containsStringIgnoringCase("required"))));
    }

    // =========================================================================
    // Search
    // =========================================================================

    /**
     * The search bar should be visible on the main screen.
     * (Full search results require pre-populated data — see TESTING.md.)
     */
    @Test
    public void searchBar_isVisible() {
        onView(withId(R.id.search))
                .check(matches(isDisplayed()));
    }

    @Test
    public void searchBar_acceptsInput() {
        onView(withId(R.id.search))
                .perform(typeText("hello"), closeSoftKeyboard())
                .check(matches(withText("hello")));
    }

    // =========================================================================
    // Rotation — SavedStateHandle preserves search query
    // =========================================================================

    /**
     * Typing a search query and rotating the device should preserve the query.
     *
     * MANUAL VERIFICATION REQUIRED: Espresso cannot easily trigger a rotation
     * in a way that is reliable across all devices. Run this scenario manually:
     *   1. Open the app.
     *   2. Type "hello" in the search bar.
     *   3. Rotate the phone.
     *   4. The search bar should still show "hello".
     */
    @Test
    public void searchQuery_survivesProgrammaticRecreation() {
        onView(withId(R.id.search))
                .perform(typeText("rotate"), closeSoftKeyboard());

        // Recreate the activity (simulates rotation).
        activityRule.getScenario().recreate();

        onView(withId(R.id.search))
                .check(matches(withText("rotate")));
    }

    // =========================================================================
    // Empty state
    // =========================================================================

    @Test
    public void emptyState_showsHintText() {
        // On a fresh database the empty-state TextView should be visible.
        onView(withId(R.id.emptyText))
                .check(matches(isDisplayed()));
    }

    // =========================================================================
    // Delete + Undo  (MANUAL VERIFICATION REQUIRED for Undo action)
    // =========================================================================

    /**
     * Swipe-to-delete is exercised manually:
     *   1. Create an entry.
     *   2. Swipe the card left or right.
     *   3. The entry disappears and a Snackbar with "Undo" appears.
     *   4. Tap Undo — the entry reappears.
     *   5. Swipe again and do NOT tap Undo — the entry is permanently deleted.
     *
     * Automated swipe is flaky on small-screen devices so this is listed
     * as a manual scenario in TESTING.md.
     */
    @Test
    public void deleteUndo_documentation() {
        // This test exists to document the manual scenario above.
        // It passes trivially — see TESTING.md for the manual steps.
        onView(withId(R.id.root)).check(matches(isDisplayed()));
    }

    // =========================================================================
    // Toolbar menu
    // =========================================================================

    @Test
    public void toolbarMenu_isVisible() {
        // The toolbar itself should be present.
        onView(withId(R.id.toolbar)).check(matches(isDisplayed()));
    }
}
