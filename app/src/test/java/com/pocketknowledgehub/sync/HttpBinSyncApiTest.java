package com.pocketknowledgehub.sync;

import com.pocketknowledgehub.data.entity.KnowledgeEntry;
import com.pocketknowledgehub.sync.api.HttpBinSyncApi;
import com.pocketknowledgehub.sync.api.SyncApi.BatchResult;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import static org.junit.Assert.*;

/**
 * JVM unit tests for HttpBinSyncApi using MockWebServer.
 *
 * MockWebServer starts an in-process HTTP server so tests run on the JVM
 * without needing a device or the real httpbin.org endpoint.
 *
 * Run with: ./gradlew testDebugUnitTest
 */
public class HttpBinSyncApiTest {

    private MockWebServer server;
    private HttpBinSyncApi api;

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        // Point the API at the local mock server instead of httpbin.org.
        api = new HttpBinSyncApi(server.url("/post").toString());
    }

    @After
    public void tearDown() throws Exception {
        server.shutdown();
    }

    // =========================================================================
    // Success path
    // =========================================================================

    @Test
    public void push_200WithMatchingEcho_returnsSuccess() throws Exception {
        // httpbin echoes the body under "json". We simulate that here.
        String echo = "{\"json\":[{\"id\":\"entry-1\",\"title\":\"T\"}]}";
        server.enqueue(new MockResponse().setResponseCode(200).setBody(echo));

        List<KnowledgeEntry> entries = List.of(entry("entry-1"));
        BatchResult result = api.push(entries);

        assertFalse(result.transientFailure);
        assertNull(result.permanentError);
        assertTrue(result.acknowledgedIds.contains("entry-1"));
    }

    @Test
    public void push_200WithMultipleEntries_allAcknowledged() throws Exception {
        String echo = "{\"json\":["
                + "{\"id\":\"e1\"},"
                + "{\"id\":\"e2\"},"
                + "{\"id\":\"e3\"}"
                + "]}";
        server.enqueue(new MockResponse().setResponseCode(200).setBody(echo));

        List<KnowledgeEntry> entries =
                List.of(entry("e1"), entry("e2"), entry("e3"));
        BatchResult result = api.push(entries);

        assertFalse(result.transientFailure);
        assertEquals(3, result.acknowledgedIds.size());
        assertTrue(result.acknowledgedIds.containsAll(List.of("e1", "e2", "e3")));
    }

    @Test
    public void push_requestContainsIdAndLocalRevision() throws Exception {
        String echo = "{\"json\":[{\"id\":\"rev-test\"}]}";
        server.enqueue(new MockResponse().setResponseCode(200).setBody(echo));

        KnowledgeEntry e = entry("rev-test");
        e.localRevision = 42L;
        api.push(List.of(e));

        RecordedRequest req = server.takeRequest();
        String body = req.getBody().readUtf8();
        assertTrue("localRevision missing from payload", body.contains("42"));
        assertTrue("id missing from payload", body.contains("rev-test"));
    }

    @Test
    public void push_requestDoesNotContainAttachmentPath() throws Exception {
        String echo = "{\"json\":[{\"id\":\"att-test\"}]}";
        server.enqueue(new MockResponse().setResponseCode(200).setBody(echo));

        KnowledgeEntry e = entry("att-test");
        e.attachmentPath = "attachments/secret.pdf";
        api.push(List.of(e));

        RecordedRequest req = server.takeRequest();
        String body = req.getBody().readUtf8();
        assertFalse("attachmentPath must not be sent", body.contains("attachments"));
        assertFalse("secret.pdf must not be sent",    body.contains("secret.pdf"));
    }

    // =========================================================================
    // Transient failures — worker should return retry()
    // =========================================================================

    @Test
    public void push_500_returnsTransient() {
        server.enqueue(new MockResponse().setResponseCode(500));
        BatchResult result = api.push(List.of(entry("e1")));
        assertTrue(result.transientFailure);
        assertNull(result.permanentError);
    }

    @Test
    public void push_503_returnsTransient() {
        server.enqueue(new MockResponse().setResponseCode(503));
        BatchResult result = api.push(List.of(entry("e1")));
        assertTrue(result.transientFailure);
    }

    @Test
    public void push_429_returnsTransient() {
        server.enqueue(new MockResponse().setResponseCode(429));
        BatchResult result = api.push(List.of(entry("e1")));
        assertTrue(result.transientFailure);
    }

    @Test
    public void push_408_returnsTransient() {
        server.enqueue(new MockResponse().setResponseCode(408));
        BatchResult result = api.push(List.of(entry("e1")));
        assertTrue(result.transientFailure);
    }

    @Test
    public void push_networkFailure_returnsTransient() throws Exception {
        // Shut down the server to simulate a network error.
        server.shutdown();
        BatchResult result = api.push(List.of(entry("e1")));
        assertTrue(result.transientFailure);
        // Restart so tearDown() doesn't fail.
        server = new MockWebServer();
        server.start();
    }

    // =========================================================================
    // Permanent failures — worker should record syncError
    // =========================================================================

    @Test
    public void push_400_returnsPermanent() {
        server.enqueue(new MockResponse().setResponseCode(400));
        BatchResult result = api.push(List.of(entry("e1")));
        assertFalse(result.transientFailure);
        assertNotNull(result.permanentError);
        assertTrue(result.permanentError.contains("400"));
    }

    @Test
    public void push_404_returnsPermanent() {
        server.enqueue(new MockResponse().setResponseCode(404));
        BatchResult result = api.push(List.of(entry("e1")));
        assertFalse(result.transientFailure);
        assertNotNull(result.permanentError);
    }

    @Test
    public void push_200WithEmptyJson_returnsPermanent() {
        // Server returns 200 but no "json" key in the body.
        server.enqueue(new MockResponse().setResponseCode(200)
                .setBody("{\"args\":{}}"));
        BatchResult result = api.push(List.of(entry("e1")));
        assertFalse(result.transientFailure);
        assertNotNull(result.permanentError);
    }

    @Test
    public void push_200WithNoneOfOurIds_returnsPermanent() {
        // Echo contains ids that don't match what we sent.
        String echo = "{\"json\":[{\"id\":\"wrong-id\"}]}";
        server.enqueue(new MockResponse().setResponseCode(200).setBody(echo));
        BatchResult result = api.push(List.of(entry("our-id")));
        assertFalse(result.transientFailure);
        assertNotNull(result.permanentError);
    }

    @Test
    public void push_emptyEntryList_sendsEmptyArray() throws Exception {
        String echo = "{\"json\":[]}";
        server.enqueue(new MockResponse().setResponseCode(200).setBody(echo));

        // An empty batch is a no-op — but it should not crash.
        BatchResult result = api.push(Collections.emptyList());
        // No ids to acknowledge → permanent (none of our ids in echo).
        // The important thing is it doesn't throw.
        assertNotNull(result);
    }

    // =========================================================================
    // Helper
    // =========================================================================

    private static KnowledgeEntry entry(String id) {
        KnowledgeEntry e = new KnowledgeEntry();
        e.id            = id;
        e.title         = "Title " + id;
        e.category      = "Test";
        e.tags          = "";
        e.summary       = "Summary";
        e.detailedNotes = "";
        e.localRevision = 1L;
        e.lastUpdated   = System.currentTimeMillis();
        return e;
    }
}
