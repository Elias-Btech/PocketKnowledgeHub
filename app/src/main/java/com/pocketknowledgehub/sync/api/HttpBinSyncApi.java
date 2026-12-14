package com.pocketknowledgehub.sync.api;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pocketknowledgehub.data.entity.KnowledgeEntry;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Pushes entry batches to https://httpbin.org/post as a JSON array.
 *
 * IMPORTANT — demo service notice
 * --------------------------------
 * httpbin.org is a PUBLIC echo service. It reflects the POST body back
 * over HTTPS but does NOT store or process the data in any way.
 * This is NOT a real backup. It is NOT multi-device sync.
 * It is used here only to demonstrate WorkManager + OkHttp integration.
 *
 * How it works
 * ------------
 * httpbin echoes the JSON body under a "json" key in its response.
 * We POST a JSON array; httpbin returns {"json": [...same array...]}.
 * We walk the echo and collect every "id" value that matches what we sent.
 * If at least one sent id appears in the echo, the batch is considered
 * acknowledged.
 *
 * Failure classification
 * ----------------------
 *   IOException, 408, 429, 5xx  → transient → worker returns retry()
 *   Other 4xx / bad echo        → permanent → worker records syncError
 *
 * The base URL is configurable so MockWebServer can be injected in tests.
 */
public class HttpBinSyncApi implements SyncApi {

    private static final String     DEFAULT_URL = "https://httpbin.org/post";
    private static final MediaType  JSON        =
            MediaType.get("application/json; charset=utf-8");

    private final String       baseUrl;
    private final OkHttpClient client;
    private final Gson         gson = new GsonBuilder().create();

    /** Production constructor — connects to the real httpbin endpoint. */
    public HttpBinSyncApi() {
        this(DEFAULT_URL);
    }

    /**
     * Testable constructor.
     *
     * @param baseUrl full POST URL, e.g. "http://localhost:PORT/post"
     */
    public HttpBinSyncApi(String baseUrl) {
        this.baseUrl = baseUrl;
        this.client  = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    @Override
    public BatchResult push(List<KnowledgeEntry> entries) {
        // Build the JSON payload — text fields only, no attachment paths.
        JsonArray payload = new JsonArray();
        for (KnowledgeEntry e : entries) {
            payload.add(toJson(e));
        }

        Request request = new Request.Builder()
                .url(baseUrl)
                .post(RequestBody.create(gson.toJson(payload), JSON))
                .build();

        try (Response response = client.newCall(request).execute()) {
            int code = response.code();

            // Transient status codes — WorkManager will retry with backoff.
            if (code == 408 || code == 429 || code >= 500) {
                return BatchResult.transient_();
            }

            // Permanent non-2xx.
            if (!response.isSuccessful()) {
                return BatchResult.permanent("HTTP " + code);
            }

            // 2xx — verify the echo contains the ids we sent.
            ResponseBody body = response.body();
            if (body == null) return BatchResult.permanent("empty response");

            List<String> confirmed = extractIds(body.string(), entries);
            if (confirmed == null) {
                return BatchResult.permanent("unexpected response format");
            }
            return new BatchResult(confirmed);

        } catch (IOException e) {
            // Network-level failure — transient.
            return BatchResult.transient_();
        }
    }

    // -------------------------------------------------------------------------

    /**
     * Converts one entry to the JSON object sent to the server.
     * Idempotency key: "id" + "localRevision". If the same entry is sent
     * twice with the same localRevision the server receives identical data,
     * so the second upload is a safe no-op.
     */
    private static JsonObject toJson(KnowledgeEntry e) {
        JsonObject o = new JsonObject();
        o.addProperty("id",            e.id);
        o.addProperty("localRevision", e.localRevision);
        o.addProperty("title",         e.title);
        o.addProperty("category",      e.category);
        o.addProperty("tags",          e.tags);
        o.addProperty("summary",       e.summary);
        o.addProperty("detailedNotes", e.detailedNotes);
        o.addProperty("isPinned",      e.isPinned);
        o.addProperty("reviewCount",   e.reviewCount);
        o.addProperty("lastUpdated",   e.lastUpdated);
        // Include deletedAt so the server knows this is a tombstone.
        if (e.deletedAt != null) o.addProperty("deletedAt", e.deletedAt);
        // Attachment paths are intentionally NOT included.
        return o;
    }

    /**
     * httpbin echoes the body under "json". We walk the array and collect
     * every "id" value that matches one of the ids we sent.
     * Returns null if the echo is missing or malformed.
     */
    private List<String> extractIds(String responseBody,
                                     List<KnowledgeEntry> sent) {
        try {
            JsonObject root   = JsonParser.parseString(responseBody).getAsJsonObject();
            JsonElement jsonEl = root.get("json");
            if (jsonEl == null || jsonEl.isJsonNull()) return null;

            List<String> confirmed = new ArrayList<>();
            for (JsonElement el : jsonEl.getAsJsonArray()) {
                JsonElement idEl = el.getAsJsonObject().get("id");
                if (idEl != null && !idEl.isJsonNull()) {
                    confirmed.add(idEl.getAsString());
                }
            }
            // Sanity check: at least one of our sent ids must appear.
            for (KnowledgeEntry e : sent) {
                if (confirmed.contains(e.id)) return confirmed;
            }
            return null; // none of our ids found in the echo
        } catch (Exception e) {
            return null;
        }
    }
}
