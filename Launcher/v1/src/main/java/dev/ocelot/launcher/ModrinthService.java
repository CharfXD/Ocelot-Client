package dev.ocelot.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ModrinthService {
    private static final String API = "https://api.modrinth.com/v2";
    private static final String USER_AGENT = "OcelotLauncher/1.0 (https://github.com/CharfXD/Ocelot-Client)";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    enum ContentType {
        MOD("Mods", "mod", "mods"),
        RESOURCE_PACK("Texture Packs", "resourcepack", "resourcepacks"),
        SHADER("Shaders", "shader", "shaderpacks");

        final String label;
        final String projectType;
        final String directory;

        ContentType(String label, String projectType, String directory) {
            this.label = label;
            this.projectType = projectType;
            this.directory = directory;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    record Project(String id, String title, String description, String slug, long downloads) {
        @Override
        public String toString() {
            return title + "  (" + downloads + " downloads)";
        }
    }

    List<Project> search(String query, ContentType type) throws IOException, InterruptedException {
        String facets = "[[\"project_type:" + type.projectType + "\"],[\"versions:26.2\"]]";
        String url = API + "/search?query=" + encode(query)
                + "&facets=" + encode(facets) + "&limit=30";
        JsonArray hits = get(url).getAsJsonObject().getAsJsonArray("hits");
        List<Project> projects = new ArrayList<>();
        for (int i = 0; i < hits.size(); i++) {
            JsonObject hit = hits.get(i).getAsJsonObject();
            projects.add(new Project(value(hit, "project_id"), value(hit, "title"),
                    value(hit, "description"), value(hit, "slug"),
                    hit.has("downloads") ? hit.get("downloads").getAsLong() : 0));
        }
        return projects;
    }

    Path install(Project project, ContentType type, Path instanceDirectory)
            throws IOException, InterruptedException {
        JsonArray versions = versionsForProject(project.id(), type);
        if (versions.isEmpty()) {
            throw new IOException("No compatible 26.2 version was found for " + project.title() + ".");
        }
        return installVersion(versions.get(0).getAsJsonObject(), type, instanceDirectory, new HashSet<>());
    }

    private Path installVersion(JsonObject version, ContentType type, Path instanceDirectory,
                                Set<String> installedVersions)
            throws IOException, InterruptedException {
        String versionId = value(version, "id");
        if (versionId.isEmpty() || !installedVersions.add(versionId)) {
            return null;
        }
        if (type == ContentType.MOD && version.has("dependencies")
                && version.get("dependencies").isJsonArray()) {
            for (var dependencyElement : version.getAsJsonArray("dependencies")) {
                JsonObject dependency = dependencyElement.getAsJsonObject();
                if (!dependency.has("dependency_type")
                        || !"required".equals(dependency.get("dependency_type").getAsString())) {
                    continue;
                }
                JsonObject requiredVersion = null;
                if (dependency.has("version_id") && !dependency.get("version_id").isJsonNull()) {
                    requiredVersion = get(API + "/version/" + encodePath(
                            dependency.get("version_id").getAsString())).getAsJsonObject();
                } else if (dependency.has("project_id") && !dependency.get("project_id").isJsonNull()) {
                    JsonArray compatible = versionsForProject(dependency.get("project_id").getAsString(), type);
                    if (!compatible.isEmpty()) {
                        requiredVersion = compatible.get(0).getAsJsonObject();
                    }
                }
                if (requiredVersion == null) {
                    throw new IOException("A required dependency for " + value(version, "name")
                            + " has no compatible Fabric version for Minecraft 26.2.");
                }
                if (!supportsInstance(requiredVersion, type)) {
                    throw new IOException("A required dependency for " + value(version, "name")
                            + " is not compatible with Fabric on Minecraft 26.2.");
                }
                installVersion(requiredVersion, type, instanceDirectory, installedVersions);
            }
        }

        JsonArray files = version.getAsJsonArray("files");
        if (files == null || files.isEmpty()) {
            throw new IOException("Modrinth did not provide a downloadable file for "
                    + value(version, "name") + ".");
        }
        JsonObject file = files.get(0).getAsJsonObject();
        for (var fileElement : files) {
            JsonObject candidate = fileElement.getAsJsonObject();
            if (candidate.has("primary") && candidate.get("primary").getAsBoolean()) {
                file = candidate;
                break;
            }
        }
        String filename = safeFilename(file.get("filename").getAsString());
        Path directory = instanceDirectory.resolve(type.directory).normalize();
        Files.createDirectories(directory);
        Path destination = uniqueDestination(directory, filename, version, file);
        if (!destination.getParent().equals(directory)) {
            throw new IOException("Invalid filename returned by Modrinth.");
        }
        JsonObject hashes = file.has("hashes") && file.get("hashes").isJsonObject()
                ? file.getAsJsonObject("hashes") : null;
        if (Files.isRegularFile(destination) && hashes != null && hashes.has("sha1")
                && MinecraftInstaller.sha1(destination).equalsIgnoreCase(hashes.get("sha1").getAsString())) {
            return destination;
        }
        Path temporary = Files.createTempFile(directory, "modrinth-", ".download");
        try {
            URI downloadUri = URI.create(file.get("url").getAsString());
            if (!"https".equalsIgnoreCase(downloadUri.getScheme())
                    || !"cdn.modrinth.com".equalsIgnoreCase(downloadUri.getHost())) {
                throw new IOException("Modrinth returned an untrusted download URL.");
            }
            download(downloadUri, temporary);
            if (hashes != null && hashes.has("sha1")
                    && !MinecraftInstaller.sha1(temporary).equalsIgnoreCase(hashes.get("sha1").getAsString())) {
                throw new IOException("Downloaded file failed its SHA-1 integrity check.");
            }
            Files.move(temporary, destination);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return destination;
    }

    private static Path uniqueDestination(Path directory, String filename, JsonObject version, JsonObject file)
            throws IOException {
        Path destination = directory.resolve(filename).normalize();
        if (!Files.exists(destination)) {
            return destination;
        }
        JsonObject hashes = file.has("hashes") && file.get("hashes").isJsonObject()
                ? file.getAsJsonObject("hashes") : null;
        if (hashes != null && hashes.has("sha1")
                && MinecraftInstaller.sha1(destination).equalsIgnoreCase(hashes.get("sha1").getAsString())) {
            return destination;
        }
        String versionId = safeFilename(value(version, "id"));
        int extension = filename.lastIndexOf('.');
        String uniqueName = extension > 0
                ? filename.substring(0, extension) + "-" + versionId + filename.substring(extension)
                : filename + "-" + versionId;
        return directory.resolve(uniqueName).normalize();
    }

    private static JsonArray versionsForProject(String projectId, ContentType type)
            throws IOException, InterruptedException {
        String url = API + "/project/" + encodePath(projectId) + "/version?game_versions="
                + encode("[\"26.2\"]");
        if (type == ContentType.MOD) {
            url += "&loaders=" + encode("[\"fabric\"]");
        }
        return get(url).getAsJsonArray();
    }

    private static boolean supportsInstance(JsonObject version, ContentType type) {
        if (!version.has("game_versions") || !contains(version.getAsJsonArray("game_versions"), "26.2")) {
            return false;
        }
        return type != ContentType.MOD
                || version.has("loaders") && contains(version.getAsJsonArray("loaders"), "fabric");
    }

    private static boolean contains(JsonArray values, String expected) {
        for (JsonElement value : values) {
            if (expected.equals(value.getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static JsonElement get(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", USER_AGENT)
                .GET().build();
        HttpResponse<String> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Modrinth request failed with HTTP " + response.statusCode() + ".");
        }
        return JsonParser.parseString(response.body());
    }

    private static void download(URI uri, Path destination) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMinutes(5))
                .header("User-Agent", USER_AGENT)
                .GET().build();
        HttpResponse<Path> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofFile(destination));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            Files.deleteIfExists(destination);
            throw new IOException("Modrinth download failed with HTTP " + response.statusCode() + ".");
        }
    }

    private static String value(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
    }

    private static String safeFilename(String filename) {
        String leaf = Path.of(filename).getFileName().toString();
        return leaf.replaceAll("[^A-Za-z0-9._ -]", "_");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String encodePath(String value) {
        return value.replaceAll("[^A-Za-z0-9_-]", "");
    }
}
