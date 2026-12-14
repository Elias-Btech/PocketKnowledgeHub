package com.pocketknowledgehub.utils.validation;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

/**
 * JVM unit tests for ValidationUtils.
 *
 * These run on the host machine (no Android device needed) because
 * ValidationUtils has no Android dependencies — it only uses plain Java.
 *
 * Run from Android Studio: right-click the class → Run, or from the terminal:
 *   ./gradlew testDebugUnitTest
 */
public class ValidationUtilsTest {

    // -------------------------------------------------------------------------
    // Required-field checks
    // -------------------------------------------------------------------------

    @Test
    public void nullTitle_returnsTitle() {
        assertEquals(
            ValidationUtils.Result.TITLE_EMPTY,
            ValidationUtils.validate(null, "Cat", "Sum", "")
        );
    }

    @Test
    public void blankTitle_returnsTitle() {
        assertEquals(
            ValidationUtils.Result.TITLE_EMPTY,
            ValidationUtils.validate("   ", "Cat", "Sum", "")
        );
    }

    @Test
    public void nullCategory_returnsCategory() {
        assertEquals(
            ValidationUtils.Result.CATEGORY_EMPTY,
            ValidationUtils.validate("Title", null, "Sum", "")
        );
    }

    @Test
    public void blankCategory_returnsCategory() {
        assertEquals(
            ValidationUtils.Result.CATEGORY_EMPTY,
            ValidationUtils.validate("Title", "", "Sum", "")
        );
    }

    @Test
    public void nullSummary_returnsSummary() {
        assertEquals(
            ValidationUtils.Result.SUMMARY_EMPTY,
            ValidationUtils.validate("Title", "Cat", null, "")
        );
    }

    @Test
    public void blankSummary_returnsSummary() {
        assertEquals(
            ValidationUtils.Result.SUMMARY_EMPTY,
            ValidationUtils.validate("Title", "Cat", "  ", "")
        );
    }

    // -------------------------------------------------------------------------
    // Notes length check
    // -------------------------------------------------------------------------

    @Test
    public void notesAtLimit_returnsOk() {
        // Exactly 50 000 characters must be accepted.
        String notes = repeat("a", ValidationUtils.MAX_NOTES_LENGTH);
        assertEquals(
            ValidationUtils.Result.OK,
            ValidationUtils.validate("T", "C", "S", notes)
        );
    }

    @Test
    public void notesOverLimit_returnsTooLong() {
        // 50 001 characters must be rejected.
        String notes = repeat("a", ValidationUtils.MAX_NOTES_LENGTH + 1);
        assertEquals(
            ValidationUtils.Result.NOTES_TOO_LONG,
            ValidationUtils.validate("T", "C", "S", notes)
        );
    }

    @Test
    public void nullNotes_returnsOk() {
        // Notes are optional — null is fine.
        assertEquals(
            ValidationUtils.Result.OK,
            ValidationUtils.validate("Title", "Cat", "Sum", null)
        );
    }

    // -------------------------------------------------------------------------
    // All-valid path
    // -------------------------------------------------------------------------

    @Test
    public void allValid_returnsOk() {
        assertEquals(
            ValidationUtils.Result.OK,
            ValidationUtils.validate("Title", "Science", "A short summary.", "Some notes.")
        );
    }

    // -------------------------------------------------------------------------
    // Helper
    // -------------------------------------------------------------------------

    /** Builds a string by repeating ch exactly count times. */
    private static String repeat(String ch, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) sb.append(ch);
        return sb.toString();
    }
}
