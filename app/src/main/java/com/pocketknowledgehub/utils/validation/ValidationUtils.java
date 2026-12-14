package com.pocketknowledgehub.utils.validation;

/**
 * Stateless field-level validation for KnowledgeEntry.
 *
 * Returning an enum Result (instead of a boolean) lets the UI highlight the
 * exact field that failed without additional string comparisons.
 *
 * Rules (from the spec):
 *   • title    — required (not blank)
 *   • category — required (not blank)
 *   • summary  — required (not blank)
 *   • notes    — optional, but must not exceed MAX_NOTES_LENGTH characters
 */
public final class ValidationUtils {

    /** Maximum character count for the detailedNotes field. */
    public static final int MAX_NOTES_LENGTH = 50_000;

    /** The first failing constraint, or OK when all fields are valid. */
    public enum Result {
        OK,
        TITLE_EMPTY,
        CATEGORY_EMPTY,
        SUMMARY_EMPTY,
        NOTES_TOO_LONG
    }

    /**
     * Validates the four user-editable text fields of a KnowledgeEntry.
     *
     * @param title    entry title (required)
     * @param category category name (required)
     * @param summary  short summary (required)
     * @param notes    detailed notes (optional, max 50 000 chars)
     * @return         {@link Result#OK} if everything is valid, otherwise the
     *                 first failing constraint.
     */
    public static Result validate(String title,
                                  String category,
                                  String summary,
                                  String notes) {
        if (isBlank(title))    return Result.TITLE_EMPTY;
        if (isBlank(category)) return Result.CATEGORY_EMPTY;
        if (isBlank(summary))  return Result.SUMMARY_EMPTY;
        if (notes != null && notes.length() > MAX_NOTES_LENGTH) {
            return Result.NOTES_TOO_LONG;
        }
        return Result.OK;
    }

    /** Returns true when s is null, empty, or contains only whitespace. */
    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    // Utility class — no instances needed.
    private ValidationUtils() { }
}
