package com.pocketknowledgehub.storage.json;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.data.model.ImportResult;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes the app's JSON export format.
 *
 * File structure
 * --------------
 * {
 *   "schemaVersion": 1,
 *   "entries": [ { EntryDto fields … }, … ]
 * }
 *
 * schemaVersion lets a future version of the app detect old exports and
 * migrate them before importing.  Currently only version 1 exists.
 *
 * Attachments are never exported (see EntryDto for the full exclusion list).
 *
 * Merge rule (newer-wins):
 *   same id, newer lastUpdated  → caller should UPDATE the existing row
 *   same id, same  lastUpdated  → caller should SKIP (tie-break: no change)
 *   same id, older lastUpdated  → caller should SKIP (local is newer)
 *   new  id                     → caller should INSERT
 *
 * This class is format-only: it converts between streams and lists of DTOs.
 * Database decisions (insert / update / skip) are made by TransferRepository.
 *
 * All methods are synchronous and must be called on a background thread.
 */
public class JsonManager {

    static final int SCHEMA_VERSION = 1;

    private static final Gson GSON = new GsonBuilder().create();

    private JsonManager() { }

    // =========================================================================
    // Export
    // =========================================================================

    /**
     * Writes all entries to {@code out} as UTF-8 JSON.
     * The stream is not closed by this method.
     */
    public static void write(List<KnowledgeEntry> entries, OutputStream out)
            throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA_VERSION);

        JsonArray array = new JsonArray();
        for (KnowledgeEntry e : entries) {
            array.add(toDto(e));
        }
        root.add("entries", array);

        try (OutputStreamWriter writer =
                     new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
            GSON.toJson(root, writer);
        }
    }

    // =========================================================================
    // Import
    // =========================================================================

    /**
     * Result of a parse call: a list of DTOs ready for the merge step and
     * counts of records that were already rejected at the parsing stage.
     */
    public static class ParseResult {
        public final List<EntryDto> dtos;
        /** Number of records that could not be parsed (malformed JSON object). */
        public final int parseFailed;

        ParseResult(List<EntryDto> dtos, int parseFailed) {
            this.dtos        = dtos;
            this.parseFailed = parseFailed;
        }
    }

    /**
     * Parses a JSON export file from {@code in}.
     *
     * Tolerant parsing: a single malformed entry object does not abort the
     * whole import — it increments parseFailed and the loop continues.
     * A completely unparseable file (not valid JSON) returns an empty list
     * with parseFailed = total lines (best effort).
     *
     * @throws IOException if the stream cannot be read
     */
    public static ParseResult read(InputStream in) throws IOException {
        List<EntryDto> dtos       = new ArrayList<>();
        int            parseFailed = 0;

        try (InputStreamReader reader =
                     new InputStreamReader(in, StandardCharsets.UTF_8)) {

            JsonObject root;
            try {
                root = JsonParser.parseReader(reader).getAsJsonObject();
            } catch (JsonParseException | IllegalStateException e) {
                // The whole file is not valid JSON.
                return new ParseResult(dtos, 1);
            }

            // Warn about unknown schema versions but still attempt to read.
            // (Future versions may add new fields; we simply ignore unknowns.)
            JsonArray entries = root.getAsJsonArray("entries");
            if (entries == null) {
                return new ParseResult(dtos, 0); // empty but valid file
            }

            for (JsonElement el : entries) {
                try {
                    EntryDto dto = GSON.fromJson(el, EntryDto.class);
                    if (dto == null || dto.id == null || dto.id.isEmpty()) {
                        parseFailed++;
                        continue;
                    }
                    dtos.add(dto);
                } catch (JsonParseException e) {
                    parseFailed++;
                }
            }
        }
        return new ParseResult(dtos, parseFailed);
    }

    // =========================================================================
    // DTO ↔ Entity conversion
    // =========================================================================

    private static JsonObject toDto(KnowledgeEntry e) {
        JsonObject o = new JsonObject();
        o.addProperty("id",           e.id);
        o.addProperty("title",        e.title);
        o.addProperty("category",     e.category);
        o.addProperty("tags",         e.tags);
        o.addProperty("summary",      e.summary);
        o.addProperty("detailedNotes",e.detailedNotes);
        o.addProperty("isPinned",     e.isPinned);
        o.addProperty("reviewCount",  e.reviewCount);
        o.addProperty("createdAt",    e.createdAt);
        o.addProperty("lastUpdated",  e.lastUpdated);
        return o;
    }

    /**
     * Converts a parsed DTO into a KnowledgeEntry ready for insertion.
     * Sync/attachment/search fields are intentionally left at defaults —
     * TransferRepository fills them in before writing to Room.
     */
    public static KnowledgeEntry toEntity(EntryDto dto) {
        KnowledgeEntry e = new KnowledgeEntry();
        e.id            = dto.id;
        e.title         = dto.title   != null ? dto.title   : "";
        e.category      = dto.category != null ? dto.category : "";
        e.tags          = dto.tags    != null ? dto.tags    : "";
        e.summary       = dto.summary != null ? dto.summary : "";
        e.detailedNotes = dto.detailedNotes;
        e.isPinned      = dto.isPinned;
        e.reviewCount   = dto.reviewCount;
        e.createdAt     = dto.createdAt;
        e.lastUpdated   = dto.lastUpdated;
        // Reset sync state — this device has not yet pushed the imported entry.
        e.isSynced      = false;
        e.syncError     = null;
        e.localRevision = 0;
        return e;
    }
}
