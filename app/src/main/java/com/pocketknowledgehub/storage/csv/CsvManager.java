package com.pocketknowledgehub.storage.csv;

import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.model.ImportResult;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes the app's CSV export format.
 *
 * Format
 * ------
 * UTF-8, no BOM on write.  On read, a leading UTF-8 BOM (\uFEFF) is stripped.
 * First row: header with column names.
 * Subsequent rows: one entry per row.
 * Quoting: RFC 4180 — fields that contain a comma, double-quote, CR or LF are
 * wrapped in double-quotes; embedded double-quotes are doubled ("").
 *
 * Formula-safe export
 * -------------------
 * Fields whose value starts with =, +, -, or @ are prefixed with a single
 * quote ' so spreadsheet apps (Excel, LibreOffice) do not interpret them as
 * formulae.  On import the prefix is stripped automatically if present.
 *
 * Columns exported (order is fixed; parser uses the header row so order does
 * not matter on import):
 *   id, title, category, tags, summary, detailedNotes,
 *   isPinned, reviewCount, createdAt, lastUpdated
 *
 * Attachments and sync columns are excluded (same policy as JsonManager).
 *
 * All methods are synchronous — call on a background thread.
 */
public class CsvManager {

    private static final String[] HEADERS = {
            "id", "title", "category", "tags", "summary", "detailedNotes",
            "isPinned", "reviewCount", "createdAt", "lastUpdated"
    };

    // Characters that trigger formula-injection in spreadsheets.
    private static final String FORMULA_CHARS = "=+-@";

    private CsvManager() { }

    // =========================================================================
    // Export
    // =========================================================================

    /**
     * Writes all entries to {@code out} as UTF-8 CSV.
     * The stream is not closed by this method.
     */
    public static void write(List<KnowledgeEntry> entries, OutputStream out)
            throws IOException {
        // PrintWriter with auto-flush disabled — we flush once at the end.
        try (PrintWriter pw = new PrintWriter(
                new OutputStreamWriter(out, StandardCharsets.UTF_8))) {

            pw.println(joinRow(HEADERS));

            for (KnowledgeEntry e : entries) {
                String[] row = {
                        safe(e.id),
                        safe(e.title),
                        safe(e.category),
                        safe(e.tags),
                        safe(e.summary),
                        safe(e.detailedNotes),
                        e.isPinned ? "1" : "0",
                        String.valueOf(e.reviewCount),
                        String.valueOf(e.createdAt),
                        String.valueOf(e.lastUpdated)
                };
                pw.println(joinRow(row));
            }
        }
    }

    // =========================================================================
    // Import — parse result
    // =========================================================================

    /**
     * Parses a CSV export file from {@code in}.
     *
     * Returns a list of KnowledgeEntry objects (attachment / sync fields at
     * defaults) plus counts for records that failed to parse.
     * The caller (TransferRepository) applies the newer-wins merge rule.
     */
    public static class ParseResult {
        public final List<KnowledgeEntry> entries;
        public final int parseFailed;

        ParseResult(List<KnowledgeEntry> entries, int parseFailed) {
            this.entries     = entries;
            this.parseFailed = parseFailed;
        }
    }

    /**
     * Parses a CSV stream into KnowledgeEntry objects.
     * Tolerant: a bad row increments parseFailed but does not stop the parse.
     *
     * @throws IOException if the stream cannot be read
     */
    public static ParseResult read(InputStream in) throws IOException {
        List<KnowledgeEntry> entries    = new ArrayList<>();
        int                  parseFailed = 0;

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {

            // ---- Read header ------------------------------------------------
            String headerLine = br.readLine();
            if (headerLine == null) return new ParseResult(entries, 0);

            // Strip UTF-8 BOM if present (Excel sometimes writes it).
            if (headerLine.startsWith("\uFEFF")) {
                headerLine = headerLine.substring(1);
            }

            List<String> headers = parseLine(headerLine);

            // Build column-index map (case-insensitive, trims whitespace).
            int iId     = colIndex(headers, "id");
            int iTitle  = colIndex(headers, "title");
            int iCat    = colIndex(headers, "category");
            int iTags   = colIndex(headers, "tags");
            int iSum    = colIndex(headers, "summary");
            int iNotes  = colIndex(headers, "detailedNotes");
            int iPin    = colIndex(headers, "isPinned");
            int iRev    = colIndex(headers, "reviewCount");
            int iCre    = colIndex(headers, "createdAt");
            int iUpd    = colIndex(headers, "lastUpdated");

            // ---- Read data rows --------------------------------------------
            String line;
            while ((line = readLogicalLine(br)) != null) {
                if (line.trim().isEmpty()) continue;
                try {
                    List<String> cells = parseLine(line);
                    String id = unformula(cell(cells, iId));
                    if (id.isEmpty()) { parseFailed++; continue; }

                    KnowledgeEntry e = new KnowledgeEntry();
                    e.id            = id;
                    e.title         = unformula(cell(cells, iTitle));
                    e.category      = unformula(cell(cells, iCat));
                    e.tags          = unformula(cell(cells, iTags));
                    e.summary       = unformula(cell(cells, iSum));
                    e.detailedNotes = unformula(cell(cells, iNotes));
                    e.isPinned      = "1".equals(cell(cells, iPin).trim());
                    e.reviewCount   = parseInt(cell(cells, iRev), 0);
                    e.createdAt     = parseLong(cell(cells, iCre), 0L);
                    e.lastUpdated   = parseLong(cell(cells, iUpd), 0L);
                    // Sync fields reset on import.
                    e.isSynced      = false;
                    e.syncError     = null;
                    e.localRevision = 0;
                    entries.add(e);
                } catch (Exception ex) {
                    parseFailed++;
                }
            }
        }
        return new ParseResult(entries, parseFailed);
    }

    // =========================================================================
    // RFC 4180 write helpers
    // =========================================================================

    /** Joins an array of field values into one CSV row. */
    static String joinRow(String[] fields) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(quoteField(fields[i] == null ? "" : fields[i]));
        }
        return sb.toString();
    }

    /**
     * Wraps the value in double-quotes if it contains a comma, double-quote,
     * CR or LF (RFC 4180 §2.6).  Embedded double-quotes are doubled.
     */
    public static String quoteField(String value) {
        if (value.indexOf(',')  >= 0 ||
            value.indexOf('"')  >= 0 ||
            value.indexOf('\r') >= 0 ||
            value.indexOf('\n') >= 0) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }

    /**
     * Formula-safe: prefix with ' if the value starts with a formula trigger
     * character.  Null-safe.
     */
    static String safe(String value) {
        if (value == null || value.isEmpty()) return "";
        if (FORMULA_CHARS.indexOf(value.charAt(0)) >= 0) {
            return "'" + value;
        }
        return value;
    }

    // =========================================================================
    // RFC 4180 parse helpers
    // =========================================================================

    /**
     * Reads a "logical line" — a CSV row that may span multiple physical lines
     * when a field is quoted and contains embedded newlines.
     */
    private static String readLogicalLine(BufferedReader br) throws IOException {
        String line = br.readLine();
        if (line == null) return null;

        // Count unescaped double-quotes. An odd count means the row continues.
        while (countUnescapedQuotes(line) % 2 != 0) {
            String next = br.readLine();
            if (next == null) break; // EOF inside a quoted field — accept as-is
            line = line + "\n" + next;
        }
        return line;
    }

    private static int countUnescapedQuotes(String s) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '"') {
                // Skip doubled quotes ("") — they represent a literal quote.
                if (i + 1 < s.length() && s.charAt(i + 1) == '"') {
                    i++; // skip both
                } else {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Splits one RFC 4180 row into individual field values.
     * Handles:
     *   • Unquoted fields
     *   • Quoted fields (may contain commas, newlines, doubled double-quotes)
     */
    static List<String> parseLine(String line) {
        List<String> fields = new ArrayList<>();
        int i = 0;
        int len = line.length();

        while (i <= len) {
            if (i == len) {
                fields.add("");   // trailing comma → empty last field
                break;
            }
            char c = line.charAt(i);
            if (c == '"') {
                // Quoted field
                StringBuilder sb = new StringBuilder();
                i++; // skip opening quote
                while (i < len) {
                    char ch = line.charAt(i);
                    if (ch == '"') {
                        if (i + 1 < len && line.charAt(i + 1) == '"') {
                            sb.append('"'); i += 2; // doubled quote → literal "
                        } else {
                            i++; break; // closing quote
                        }
                    } else {
                        sb.append(ch); i++;
                    }
                }
                fields.add(sb.toString());
                // Skip the comma after the closing quote (if present).
                if (i < len && line.charAt(i) == ',') i++;
            } else {
                // Unquoted field — read until comma or end of line.
                int start = i;
                while (i < len && line.charAt(i) != ',') i++;
                fields.add(line.substring(start, i));
                if (i < len) i++; // skip comma
            }
        }
        return fields;
    }

    // =========================================================================
    // Small utilities
    // =========================================================================

    private static int colIndex(List<String> headers, String name) {
        for (int i = 0; i < headers.size(); i++) {
            if (name.equalsIgnoreCase(headers.get(i).trim())) return i;
        }
        return -1;
    }

    private static String cell(List<String> cells, int index) {
        if (index < 0 || index >= cells.size()) return "";
        String v = cells.get(index);
        return v == null ? "" : v;
    }

    /** Strips the formula-safe ' prefix added during export. */
    private static String unformula(String value) {
        if (value != null && value.length() > 1 && value.charAt(0) == '\'') {
            return value.substring(1);
        }
        return value == null ? "" : value;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }

    private static long parseLong(String s, long def) {
        try { return Long.parseLong(s.trim()); }
        catch (NumberFormatException e) { return def; }
    }
}
