package org.polyfrost.oneclient;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.polyfrost.oneclient.UserModUpdater.Check;
import org.polyfrost.oneclient.UserModUpdater.Jar;
import org.polyfrost.oneclient.api.BundleService.UserUpdate;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserModUpdaterTest {
    private static final Duration BUDGET = Duration.ofSeconds(8);
    private static final Jar SODIUM = new Jar("mods/sodium.jar", "aaaa");

    private final Map<String, String> routes = new HashMap<>();
    private final Map<String, String> posted = new HashMap<>();
    private final Map<String, byte[]> files = new HashMap<>();
    private HttpServer server;
    private String base;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            posted.put(path, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = files.containsKey(path) ? files.get(path)
                : routes.containsKey(path) ? routes.get(path).getBytes(StandardCharsets.UTF_8) : null;
            exchange.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : body.length);
            if (body != null) exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static String version(String id, String number, String date, String sha1, String url, String filename) {
        return """
            {"id":"%s","project_id":"P","version_number":"%s","date_published":"%s",
             "files":[{"hashes":{"sha1":"%s"},"url":"%s","filename":"%s","primary":true}]}"""
            .formatted(id, number, date, sha1, url, filename);
    }

    private void serve(String installed, String latest) {
        routes.put("/v2/version_files", "{\"aaaa\":" + installed + "}");
        routes.put("/v2/version_files/update", "{\"aaaa\":" + latest + "}");
        routes.put("/v2/projects", "[{\"id\":\"P\",\"title\":\"Sodium\"}]");
    }

    private Check check(Map<String, String> declined, List<UserUpdate> previous) {
        return new UserModUpdater(base).check(List.of(SODIUM), "1.21.1", declined, previous, BUDGET);
    }

    @Test
    void offersANewerVersion() {
        serve(version("v1", "1.0", "2026-01-01T00:00:00Z", "aaaa", "", "s1.jar"),
            version("v2", "2.0", "2026-02-01T00:00:00Z", "bbbb", "", "s2.jar"));

        Check check = check(Map.of(), List.of());

        assertTrue(check.reached());
        assertEquals(List.of(new UserUpdate("aaaa", "mods/sodium.jar", "modrinth", "P", "Sodium", "1.0", "2.0", "v2")),
            check.updates());
        JsonObject sent = JsonParser.parseString(posted.get("/v2/version_files/update")).getAsJsonObject();
        assertEquals("[\"" + UserModUpdater.LOADER + "\"]", sent.get("loaders").toString());
        assertEquals("[\"1.21.1\"]", sent.get("game_versions").toString());
    }

    @Test
    void offersAnIdenticalBackupOnlyOnceForTheActiveJar() {
        serve(version("v1", "1.0", "2026-01-01T00:00:00Z", "aaaa", "", "s1.jar"),
            version("v2", "2.0", "2026-02-01T00:00:00Z", "bbbb", "", "s2.jar"));
        List<Jar> jars = List.of(new Jar("mods/sodium.jar.disabled", "aaaa"), SODIUM);

        List<UserUpdate> updates = new UserModUpdater(base).check(jars, "1.21.1", Map.of(), List.of(), BUDGET).updates();

        assertEquals(1, updates.size());
        assertEquals("mods/sodium.jar", updates.get(0).path());
    }

    @Test
    void doesNotOfferTheSameOrAnOlderVersion() {
        String installed = version("v1", "1.0", "2026-02-01T00:00:00Z", "aaaa", "", "s1.jar");
        serve(installed, installed);
        assertEquals(List.of(), check(Map.of(), List.of()).updates());

        serve(installed, version("v0", "0.9", "2026-01-01T00:00:00Z", "cccc", "", "s0.jar"));
        assertEquals(List.of(), check(Map.of(), List.of()).updates());

        serve(installed, version("v9", "1.0-hotfix", "2026-02-01T00:00:00Z", "dddd", "", "s9.jar"));
        assertEquals(List.of(), check(Map.of(), List.of()).updates(), "same publish time is not newer");
    }

    @Test
    void skipsADeclinedVersionButOffersANewerOne() {
        String installed = version("v1", "1.0", "2026-01-01T00:00:00Z", "aaaa", "", "s1.jar");
        serve(installed, version("v2", "2.0", "2026-02-01T00:00:00Z", "bbbb", "", "s2.jar"));
        assertEquals(List.of(), check(Map.of("aaaa", "v2"), List.of()).updates());

        serve(installed, version("v3", "3.0", "2026-03-01T00:00:00Z", "eeee", "", "s3.jar"));
        List<UserUpdate> updates = check(Map.of("aaaa", "v2"), List.of()).updates();
        assertEquals(1, updates.size());
        assertEquals("v3", updates.get(0).toVersionId());
    }

    @Test
    void unreachableProviderKeepsPreviousResults() throws IOException {
        UserUpdate known = new UserUpdate("aaaa", "mods/sodium.jar", "modrinth", "P", "Sodium", "1.0", "2.0", "v2");
        UserUpdate gone = new UserUpdate("ffff", "mods/removed.jar", "modrinth", "Q", "Gone", "1.0", "2.0", "w2");
        server.stop(0);

        Check check = check(Map.of(), List.of(known, gone));

        assertFalse(check.reached());
        assertEquals(List.of(known), check.updates(), "a jar no longer in mods/ drops out");
    }

    @Test
    void serverErrorCountsAsUnreachable() {
        Check check = check(Map.of(), List.of());
        assertFalse(check.reached());
    }

    @Test
    void parsesRecordedModrinthResponses() throws IOException {
        routes.put("/v2/version_files", resource("version_files.json"));
        routes.put("/v2/version_files/update", resource("update.json"));
        routes.put("/v2/projects", resource("projects.json"));
        Jar jar = new Jar("mods/sodium-fabric-0.6.13+mc1.21.1.jar", "928a2598178c3a58b0638bab842f467d2e49251a");

        Check check = new UserModUpdater(base).check(List.of(jar), "1.21.1", Map.of(), List.of(), BUDGET);

        assertEquals(List.of(new UserUpdate(jar.sha1(), jar.path(), "modrinth", "AANobbMI", "Sodium",
            "mc1.21.1-0.6.13-fabric", "mc1.21.1-0.8.15-fabric", "P6SEPTir")), check.updates());
    }

    private static String resource(String name) throws IOException {
        try (InputStream in = UserModUpdaterTest.class.getResourceAsStream("/usermods/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
