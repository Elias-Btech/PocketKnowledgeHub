package com.pocketknowledgehub.storage;

import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.storage.csv.CsvManager;
import com.pocketknowledgehub.storage.json.EntryDto;
import com.pocketknowledgehub.storage.json.JsonManager;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/**
 * JVM unit tests for JsonManager and CsvManager.
 *
 * Run with: ./gradlew testDebugUnitTest
 * No Android device needed — these classes use only standard Java I/O.
 */
public class TransferFormatTest {

    // =========================================================================
    // JSON — round-trip
    // =========================================================================

    @Test
    public void json_roundTrip_basicEntry() throws Exception {
        KnowledgeEntry e = entry("id-1", "Title", "Science", "tag1,tag2",
                "Summary", "Notes", true, 3, 1000L, 2000L);

        byte[] bytes = writeJson(List.of(e));
        JsonManager.ParseResult result = JsonManager.read(
                new ByteArrayInputStream(bytes));

        assertEquals(0, result.parseFailed);
        assertEquals(1, result.dtos.size());
        EntryDto dto = result.dtos.get(0);
        assertEquals("id-1",    dto.id);
        assertEquals("Title",   dto.title);
        assertEquals("Science", dto.category);
        assertEquals("tag1,tag2", dto.tags);
        assertTrue(dto.isPinned);
        assertEquals(3,     dto.reviewCount);
        assertEquals(1000L, dto.createdAt);
        assertEquals(2000L, dto.lastUpdated);
    }

    @Test
    public void json_schemaVersion_isPresent() throws Exception {
        byte[] bytes = writeJson(new ArrayList<>());
        String json = new String(bytes, StandardCharsets.UTF_8);
        assertTrue("schemaVersion missing", json.contains("\"schemaVersion\""));
    }

    @Test
    public void json_emptyFile_returnsEmptyList() throws Exception {
        String empty = "{\"schemaVersion\":1,\"entries\":[]}";
        JsonManager.ParseResult r = JsonManager.read(
                new ByteArrayInputStream(empty.getBytes(StandardCharsets.UTF_8)));
        assertEquals(0, r.dtos.size());
        assertEquals(0, r.parseFailed);
    }

    @Test
    public void json_malformedFile_returnsParseFailedOne() throws Exception {
        JsonManager.ParseResult r = JsonManager.read(
                new ByteArrayInputStream("not json".getBytes(StandardCharsets.UTF_8)));
        assertEquals(0, r.dtos.size());
        assertEquals(1, r.parseFailed);
    }

    @Test
    public void json_entryMissingId_countedAsFailed() throws Exception {
        String json = "{\"schemaVersion\":1,\"entries\":[{\"title\":\"No id\"}]}";
        JsonManager.ParseResult r = JsonManager.read(
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        assertEquals(0, r.dtos.size());
        assertEquals(1, r.parseFailed);
    }

    @Test
    public void json_mixedGoodAndBad_correctCounts() throws Exception {
        // Two valid entries and one missing-id entry in the same file.
        String json = "{\"schemaVersion\":1,\"entries\":["
                + "{\"id\":\"a1\",\"title\":\"Good\",\"lastUpdated\":100},"
                + "{\"title\":\"No id\"},"
                + "{\"id\":\"a2\",\"title\":\"Also good\",\"lastUpdated\":200}"
                + "]}";
        JsonManager.ParseResult r = JsonManager.read(
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, r.dtos.size());
        assertEquals(1, r.parseFailed);
    }

    @Test
    public void json_attachmentsNotExported() throws Exception {
        KnowledgeEntry e = entry("id-2", "T", "C", "", "S", "", false, 0, 0, 0);
        e.attachmentPath = "attachments/secret.pdf";
        e.attachmentName = "secret.pdf";

        byte[] bytes = writeJson(List.of(e));
        String json = new String(bytes, StandardCharsets.UTF_8);
        assertFalse("attachmentPath must not appear in export",
                json.contains("attachmentPath"));
        assertFalse("attachmentName must not appear in export",
                json.contains("secret.pdf"));
    }

    // =========================================================================
    // CSV — round-trip
    // =========================================================================

    @Test
    public void csv_roundTrip_basicEntry() throws Exception {
        KnowledgeEntry e = entry("id-3", "CSV Title", "History", "a,b",
                "Short summary", "Long notes", false, 1, 500L, 600L);

        byte[] bytes = writeCsv(List.of(e));
        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(bytes));

        assertEquals(0, r.parseFailed);
        assertEquals(1, r.entries.size());
        KnowledgeEntry got = r.entries.get(0);
        assertEquals("id-3",         got.id);
        assertEquals("CSV Title",    got.title);
        assertEquals("History",      got.category);
        assertEquals("a,b",          got.tags);  // comma inside field survives
        assertEquals("Short summary",got.summary);
        assertFalse(got.isPinned);
        assertEquals(1,    got.reviewCount);
        assertEquals(500L, got.createdAt);
        assertEquals(600L, got.lastUpdated);
    }

    @Test
    public void csv_multilineField_survivesRoundTrip() throws Exception {
        KnowledgeEntry e = entry("id-4", "T", "C", "", "S",
                "Line one\nLine two", false, 0, 0, 0);

        byte[] bytes = writeCsv(List.of(e));
        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(bytes));

        assertEquals(0, r.parseFailed);
        assertEquals(1, r.entries.size());
        assertEquals("Line one\nLine two", r.entries.get(0).detailedNotes);
    }

    @Test
    public void csv_embeddedDoubleQuote_survivesRoundTrip() throws Exception {
        KnowledgeEntry e = entry("id-5", "She said \"hello\"", "C", "", "S",
                "", false, 0, 0, 0);

        byte[] bytes = writeCsv(List.of(e));
        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(bytes));

        assertEquals(1, r.entries.size());
        assertEquals("She said \"hello\"", r.entries.get(0).title);
    }

    @Test
    public void csv_nonEnglishCharacters_survivesRoundTrip() throws Exception {
        KnowledgeEntry e = entry("id-6", "Ärger über Züge",
                "Reise", "straße", "Übersicht", "Notizen auf Äthiopisch: ሰላም",
                false, 0, 0, 0);

        byte[] bytes = writeCsv(List.of(e));
        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(bytes));

        assertEquals(1, r.entries.size());
        assertEquals("Ärger über Züge", r.entries.get(0).title);
        assertEquals("Notizen auf Äthiopisch: ሰላም", r.entries.get(0).detailedNotes);
    }

    @Test
    public void csv_formulaPrefix_strippedOnImport() throws Exception {
        // A title that starts with '=' is formula-safe-prefixed during export.
        KnowledgeEntry e = entry("id-7", "=SUM(A1)", "C", "", "S", "",
                false, 0, 0, 0);

        byte[] bytes = writeCsv(List.of(e));
        String csv = new String(bytes, StandardCharsets.UTF_8);
        // The exported field must have the ' prefix.
        assertTrue("Formula prefix missing in export", csv.contains("'=SUM(A1)"));

        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(bytes));
        // After import the prefix must be stripped.
        assertEquals("=SUM(A1)", r.entries.get(0).title);
    }

    @Test
    public void csv_bomOnRead_isStripped() throws Exception {
        // Some tools write a UTF-8 BOM at the start of CSV files.
        String csvWithBom = "\uFEFFid,title,category,tags,summary,detailedNotes,"
                + "isPinned,reviewCount,createdAt,lastUpdated\n"
                + "id-8,BOM Test,Cat,,Summary,,0,0,0,0\n";
        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(
                        csvWithBom.getBytes(StandardCharsets.UTF_8)));
        assertEquals(1, r.entries.size());
        assertEquals("BOM Test", r.entries.get(0).title);
    }

    @Test
    public void csv_emptyFile_returnsEmpty() throws Exception {
        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(new byte[0]));
        assertEquals(0, r.entries.size());
        assertEquals(0, r.parseFailed);
    }

    @Test
    public void csv_missingId_countedAsFailed() throws Exception {
        String csv = "id,title,category,tags,summary,detailedNotes,"
                + "isPinned,reviewCount,createdAt,lastUpdated\n"
                + ",No id here,Cat,,S,,0,0,0,0\n";
        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
        assertEquals(0, r.entries.size());
        assertEquals(1, r.parseFailed);
    }

    @Test
    public void csv_columnOrderIndependent() throws Exception {
        // Columns in a different order than the writer produces — header
        // determines meaning, not position.
        String csv = "title,id,lastUpdated,createdAt,isPinned,reviewCount,"
                + "summary,detailedNotes,tags,category\n"
                + "Reversed,id-9,999,888,0,2,MySummary,,t1,Math\n";
        CsvManager.ParseResult r = CsvManager.read(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)));
        assertEquals(1, r.entries.size());
        KnowledgeEntry got = r.entries.get(0);
        assertEquals("id-9",      got.id);
        assertEquals("Reversed",  got.title);
        assertEquals("Math",      got.category);
        assertEquals(999L,        got.lastUpdated);
        assertEquals(2,           got.reviewCount);
    }

    // =========================================================================
    // CSV — quoteField / joinRow helpers (white-box)
    // =========================================================================

    @Test public void quoteField_plainValue_unchanged() {
        assertEquals("hello", CsvManager.quoteField("hello"));
    }
    @Test public void quoteField_comma_wrapped() {
        assertEquals("\"one,two\"", CsvManager.quoteField("one,two"));
    }
    @Test public void quoteField_quote_doubled() {
        assertEquals("\"say \"\"hi\"\"\"", CsvManager.quoteField("say \"hi\""));
    }
    @Test public void quoteField_newline_wrapped() {
        assertEquals("\"line1\nline2\"", CsvManager.quoteField("line1\nline2"));
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private static byte[] writeJson(List<KnowledgeEntry> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        JsonManager.write(entries, out);
        return out.toByteArray();
    }

    private static byte[] writeCsv(List<KnowledgeEntry> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CsvManager.write(entries, out);
        return out.toByteArray();
    }

    private static KnowledgeEntry entry(String id, String title, String category,
                                        String tags, String summary, String notes,
                                        boolean pinned, int reviews,
                                        long created, long updated) {
        KnowledgeEntry e = new KnowledgeEntry();
        e.id            = id;
        e.title         = title;
        e.category      = category;
        e.tags          = tags;
        e.summary       = summary;
        e.detailedNotes = notes;
        e.isPinned      = pinned;
        e.reviewCount   = reviews;
        e.createdAt     = created;
        e.lastUpdated   = updated;
        return e;
    }
}
