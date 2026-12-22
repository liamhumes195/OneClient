package org.polyfrost.oneclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.polyfrost.oneclient.api.BundleService.UserUpdate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class UserModUpdater {
    private static final Logger LOG = LoggerFactory.getLogger("UserModUpdater");
    public static final Duration CHECK_BUDGET = Duration.ofSeconds(8);
    private static final String USER_AGENT = "liamhumes195/OneClient-Neo/0.1.0";
    static final String LOADER = "neoforge";
    private static final String DISABLED = ".disabled";
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    private final String api;

    public UserModUpdater() {
        this("https://api.modrinth.com");
    }

    UserModUpdater(String api) {
        this.api = api;
    }

    public Check check(List<Jar> jars, String mcVersion, Map<String, String> declined, List<UserUpdate> previous, Duration budget) {
        if (jars.isEmpty()) return new Check(List.of(), true);
        long deadline = System.nanoTime() + budget.toNanos();
        try {
            JsonArray hashes = new JsonArray();
            jars.forEach(j -> hashes.add(j.sha1()));
            JsonObject body = new JsonObject();
            body.add("hashes", hashes);
            body.addProperty("algorithm", "sha1");
            CompletableFuture<JsonElement> installedCall = post("/v2/version_files", body.deepCopy(), budget);
            JsonArray loaders = new JsonArray();
            loaders.add(LOADER);
            JsonArray gameVersions = new JsonArray();
            gameVersions.add(mcVersion);
            body.add("loaders", loaders);
            body.add("game_versions", gameVersions);
            JsonObject latestByHash = await(post("/v2/version_files/update", body, budget), deadline).getAsJsonObject();
            JsonObject installedByHash = await(installedCall, deadline).getAsJsonObject();

            List<Offer> offers = new ArrayList<>();
            Set<String> offered = new HashSet<>();
            List<Jar> ordered = jars.stream().sorted(Comparator.comparing((Jar j) -> j.path().endsWith(DISABLED))).toList();
            for (Jar jar : ordered) {
                if (!offered.add(jar.sha1())) continue;
                JsonObject installed = object(installedByHash, jar.sha1());
                JsonObject latest = object(latestByHash, jar.sha1());
                if (installed == null || latest == null) continue;
                String latestId = latest.get("id").getAsString();
                if (latestId.equals(installed.get("id").getAsString()) || latestId.equals(declined.get(jar.sha1()))) continue;
                if (!newer(installed, latest)) continue;
                offers.add(new Offer(jar, installed, latest));
            }
            Map<String, String> titles = titles(offers, deadline);

            List<UserUpdate> updates = new ArrayList<>();
            for (Offer o : offers) {
                String project = o.latest().get("project_id").getAsString();
                updates.add(new UserUpdate(o.jar().sha1(), o.jar().path(), "modrinth", project,
                    titles.getOrDefault(project, baseName(o.jar().path())),
                    o.installed().get("version_number").getAsString(),
                    o.latest().get("version_number").getAsString(),
                    o.latest().get("id").getAsString()));
            }
            return new Check(updates, true);
        } catch (Exception e) {
            LOG.debug("User mod update check skipped, Modrinth unreachable", e);
            Set<String> present = new HashSet<>();
            jars.forEach(j -> present.add(j.sha1()));
            return new Check(previous.stream().filter(u -> present.contains(u.hash())).toList(), false);
        }
    }

    private static boolean newer(JsonObject installed, JsonObject latest) {
        JsonElement from = installed.get("date_published");
        if (from == null || from.isJsonNull()) return true;
        return Instant.parse(latest.get("date_published").getAsString()).isAfter(Instant.parse(from.getAsString()));
    }

    private Map<String, String> titles(List<Offer> offers, long deadline) {
        Map<String, String> titles = new HashMap<>();
        if (offers.isEmpty()) return titles;
        try {
            JsonArray ids = new JsonArray();
            offers.stream().map(o -> o.latest().get("project_id").getAsString()).distinct().forEach(ids::add);
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(api + "/v2/projects?ids="
                + URLEncoder.encode(ids.toString(), StandardCharsets.UTF_8)));
            for (JsonElement p : await(sendAsync(request, remaining(deadline)), deadline).getAsJsonArray()) {
                titles.put(p.getAsJsonObject().get("id").getAsString(), p.getAsJsonObject().get("title").getAsString());
            }
        } catch (Exception e) {
            LOG.debug("Could not read project titles", e);
        }
        return titles;
    }

    private CompletableFuture<JsonElement> post(String path, JsonObject body, Duration timeout) {
        return sendAsync(HttpRequest.newBuilder(URI.create(api + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString())), timeout);
    }

    private static CompletableFuture<JsonElement> sendAsync(HttpRequest.Builder request, Duration timeout) {
        return HTTP.sendAsync(request.timeout(timeout).header("User-Agent", USER_AGENT).build(), HttpResponse.BodyHandlers.ofString())
            .thenApply(r -> {
                if (r.statusCode() != 200) throw new IllegalStateException("HTTP " + r.statusCode() + " from " + r.uri());
                return JsonParser.parseString(r.body());
            });
    }

    private static JsonElement await(CompletableFuture<JsonElement> future, long deadline) throws Exception {
        try {
            return future.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } finally {
            future.cancel(true);
        }
    }

    private static Duration remaining(long deadline) {
        return Duration.ofNanos(Math.max(1_000_000, deadline - System.nanoTime()));
    }

    private static JsonObject object(JsonObject parent, String key) {
        JsonElement e = parent.get(key);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }

    private static String baseName(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.endsWith(DISABLED)) name = name.substring(0, name.length() - DISABLED.length());
        return name.endsWith(".jar") ? name.substring(0, name.length() - 4) : name;
    }

    static String sha1(Path path) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    public record Jar(String path, String sha1) {
    }

    public record Check(List<UserUpdate> updates, boolean reached) {
    }

    private record Offer(Jar jar, JsonObject installed, JsonObject latest) {
    }
}
