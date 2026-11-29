package dev.ocelot.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class MinecraftInstaller {
    static final String GAME_VERSION = "26.2";
    static final String LOADER_VERSION = "0.20.1";
    private static final String FABRIC_API_VERSION = "0.161.0+26.2";
    private static final String CLIENT_MOD_URL =
            "https://github.com/CharfXD/Ocelot-Client/releases/download/Alpha/ocelot-client-1.0.0.jar";
    private static final String FABRIC_API_URL =
            "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/"
                    + FABRIC_API_VERSION + "/fabric-api-" + FABRIC_API_VERSION + ".jar";
    private static final String MANIFEST_URL =
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    record InstallResult(List<String> command, Path directory) {}

    InstallResult prepare(Path instance, MinecraftAuth.Account account, Consumer<String> progress)
            throws IOException, InterruptedException {
        Files.createDirectories(instance);
        Path versions = instance.resolve("versions");
        Path libraries = instance.resolve("libraries");
        Path assets = instance.resolve("assets");
        Path mods = instance.resolve("mods");
        Files.createDirectories(versions);
        Files.createDirectories(libraries);
        Files.createDirectories(assets.resolve("indexes"));
        Files.createDirectories(assets.resolve("objects"));
        Files.createDirectories(mods);

        progress.accept("Retrieving Minecraft " + GAME_VERSION + " metadata...");
        JsonObject base = loadGameMetadata();
        JsonObject fabric = getJson("https://meta.fabricmc.net/v2/versions/loader/"
                + GAME_VERSION + "/" + LOADER_VERSION + "/profile/json");
        JsonObject assetIndex = base.getAsJsonObject("assetIndex");
        if (assetIndex == null) {
            throw new IOException("Minecraft metadata did not contain an asset index.");
        }
        validateNativeSupport(base.getAsJsonArray("libraries"), fabric.getAsJsonArray("libraries"));

        progress.accept("Downloading Minecraft game files and libraries...");
        Path versionDir = versions.resolve(GAME_VERSION + "-fabric-" + LOADER_VERSION);
        Files.createDirectories(versionDir);
        Files.createDirectories(versionDir.resolve("natives/java"));
        Files.createDirectories(versionDir.resolve("natives/jna"));
        Files.createDirectories(versionDir.resolve("natives/lwjgl"));
        Files.createDirectories(versionDir.resolve("natives/netty"));
        Path clientJar = downloadDescriptor(base.getAsJsonObject("downloads").getAsJsonObject("client"),
                versions.resolve(GAME_VERSION).resolve(GAME_VERSION + ".jar"));
        Files.createDirectories(versions.resolve(GAME_VERSION));
        Files.writeString(versions.resolve(GAME_VERSION).resolve(GAME_VERSION + ".json"), base.toString());
        downloadLibraries(base.getAsJsonArray("libraries"), fabric.getAsJsonArray("libraries"),
                libraries, versionDir.resolve("natives"), progress);
        downloadAssets(assetIndex, assets, progress);
        downloadLogging(base, assets);

        Path gameDir = instance;
        installBuiltinMod(CLIENT_MOD_URL, mods.resolve("ocelot-client-1.0.0.jar"));
        installBuiltinMod(FABRIC_API_URL, mods.resolve("fabric-api-" + FABRIC_API_VERSION + ".jar"));

        JsonArray allLibraries = new JsonArray();
        append(allLibraries, base.getAsJsonArray("libraries"));
        append(allLibraries, fabric.getAsJsonArray("libraries"));
        List<Path> classpath = collectClasspath(allLibraries, libraries);
        classpath.add(clientJar);
        Map<String, String> substitutions = substitutions(instance, assets, assetIndex,
                versionDir.resolve("natives"), classpath, account);
        List<String> command = new ArrayList<>();
        command.add(javaExecutable());
        JsonObject baseArguments = base.getAsJsonObject("arguments");
        JsonArray defaultJvmArgs = baseArguments.getAsJsonArray("default-user-jvm");
        JsonObject fabricArguments = fabric.has("arguments") && fabric.get("arguments").isJsonObject()
                ? fabric.getAsJsonObject("arguments") : new JsonObject();
        appendArguments(command, defaultJvmArgs, substitutions);
        command.add("-Xms1G");
        command.add("-Xmx2G");
        appendArguments(command, fabricArguments.getAsJsonArray("jvm"), substitutions);
        appendArguments(command, baseArguments.getAsJsonArray("jvm"), substitutions);
        if (!command.contains("-cp") && !command.contains("-classpath")
                && !command.contains("--class-path")) {
            command.add("-cp");
            command.add(joinClasspath(classpath));
        }
        command.add(fabric.get("mainClass").getAsString());
        appendArguments(command,
                baseArguments.getAsJsonArray("game"), substitutions);

        Files.writeString(versionDir.resolve(GAME_VERSION + "-fabric-" + LOADER_VERSION + ".json"),
                fabric.toString());
        return new InstallResult(command, gameDir);
    }

    private JsonObject loadGameMetadata() throws IOException, InterruptedException {
        JsonObject manifest = getJson(MANIFEST_URL);
        JsonArray versions = manifest.getAsJsonArray("versions");
        for (JsonElement element : versions) {
            JsonObject version = element.getAsJsonObject();
            if (GAME_VERSION.equals(version.get("id").getAsString())) {
                return getJson(version.get("url").getAsString());
            }
        }
        throw new IOException("Minecraft " + GAME_VERSION + " was not found in Mojang's version manifest.");
    }

    private static void downloadLibraries(JsonArray base, JsonArray fabric, Path libraryRoot,
                                          Path nativesDirectory, Consumer<String> progress)
            throws IOException, InterruptedException {
        Files.createDirectories(nativesDirectory);
        List<JsonObject> all = new ArrayList<>();
        Set<String> names = new HashSet<>();
        addLibraries(all, names, base);
        addLibraries(all, names, fabric);
        int count = 0;
        for (JsonObject library : all) {
            String name = library.has("name") ? library.get("name").getAsString() : "";
            if (!allowed(library) || !nativeClassifierMatches(name, platformName(),
                    System.getProperty("os.arch"))) {
                continue;
            }
            JsonObject downloads = library.has("downloads") && library.get("downloads").isJsonObject()
                    ? library.getAsJsonObject("downloads") : new JsonObject();
            JsonObject artifact = downloads.has("artifact") && downloads.get("artifact").isJsonObject()
                    ? downloads.getAsJsonObject("artifact") : null;
            if (artifact != null) {
                Path path = libraryRoot.resolve(artifact.get("path").getAsString()).normalize();
                if (!path.startsWith(libraryRoot)) {
                    throw new IOException("Invalid library path in game metadata.");
                }
                downloadDescriptor(artifact, path);
                if (isNativeLibrary(name)) {
                    extractNativeFiles(path, nativesDirectory.resolve("java"));
                }
            } else if (library.has("name")) {
                Path path = libraryRoot.resolve(mavenPath(library.get("name").getAsString())).normalize();
                if (!path.startsWith(libraryRoot)) {
                    throw new IOException("Invalid library path in game metadata.");
                }
                String baseUrl = library.has("url") ? library.get("url").getAsString()
                        : "https://libraries.minecraft.net/";
                String sha1 = library.has("sha1") ? library.get("sha1").getAsString() : null;
                download(URI.create(baseUrl + mavenPath(library.get("name").getAsString())), path, sha1);
                if (isNativeLibrary(name)) {
                    extractNativeFiles(path, nativesDirectory.resolve("java"));
                }
            }

            JsonObject classifiers = downloads.has("classifiers") && downloads.get("classifiers").isJsonObject()
                    ? downloads.getAsJsonObject("classifiers") : null;
            String nativeKey = nativeKey(library);
            if (classifiers != null && nativeKey != null && classifiers.has(nativeKey)) {
                Path nativeJar = downloadDescriptor(classifiers.getAsJsonObject(nativeKey),
                        libraryRoot.resolve(classifiers.getAsJsonObject(nativeKey).get("path").getAsString()));
                extractNatives(nativeJar, nativesDirectory,
                        library.has("extract") && library.getAsJsonObject("extract").has("exclude")
                                ? library.getAsJsonObject("extract").getAsJsonArray("exclude") : null);
            }
            if (++count % 20 == 0) {
                progress.accept("Downloaded " + count + " libraries...");
            }
        }
    }

    private static void downloadAssets(JsonObject assetIndex, Path assets, Consumer<String> progress)
            throws IOException, InterruptedException {
        String indexId = assetIndex.get("id").getAsString();
        Path indexFile = assets.resolve("indexes").resolve(indexId + ".json");
        downloadDescriptor(assetIndex, indexFile);
        JsonObject index = JsonParser.parseString(Files.readString(indexFile)).getAsJsonObject();
        JsonObject objects = index.getAsJsonObject("objects");
        int count = 0;
        for (Map.Entry<String, JsonElement> entry : objects.entrySet()) {
            String hash = entry.getValue().getAsJsonObject().get("hash").getAsString();
            Path object = assets.resolve("objects").resolve(hash.substring(0, 2)).resolve(hash);
            download(URI.create("https://resources.download.minecraft.net/" + hash.substring(0, 2)
                    + "/" + hash), object, hash);
            if (++count % 100 == 0) {
                progress.accept("Downloaded " + count + " game assets...");
            }
        }
    }

    private static void downloadLogging(JsonObject metadata, Path assets) throws IOException, InterruptedException {
        if (!metadata.has("logging") || !metadata.getAsJsonObject("logging").has("client")) {
            return;
        }
        JsonObject file = metadata.getAsJsonObject("logging").getAsJsonObject("client")
                .getAsJsonObject("file");
        downloadDescriptor(file, assets.resolve("log_configs").resolve(file.get("id").getAsString()));
    }

    private static List<Path> collectClasspath(JsonArray libraries, Path libraryRoot) {
        List<Path> paths = new ArrayList<>();
        Set<Path> seen = new HashSet<>();
        for (JsonElement element : libraries) {
            JsonObject library = element.getAsJsonObject();
            String name = library.has("name") ? library.get("name").getAsString() : "";
            if (!allowed(library) || !nativeClassifierMatches(name, platformName(),
                    System.getProperty("os.arch"))) {
                continue;
            }
            JsonObject artifact = library.has("downloads") && library.getAsJsonObject("downloads").has("artifact")
                    ? library.getAsJsonObject("downloads").getAsJsonObject("artifact") : null;
            Path path = artifact != null
                    ? libraryRoot.resolve(artifact.get("path").getAsString()).normalize()
                    : library.has("name") ? libraryRoot.resolve(mavenPath(library.get("name").getAsString())).normalize()
                    : null;
            if (path != null && path.startsWith(libraryRoot) && seen.add(path)) {
                paths.add(path);
            }
        }
        return paths;
    }

    private static Map<String, String> substitutions(Path gameDir, Path assets, JsonObject assetIndex,
                                                      Path natives, List<Path> classpath,
                                                      MinecraftAuth.Account account) {
        Map<String, String> values = new HashMap<>();
        values.put("auth_player_name", account.name());
        values.put("auth_uuid", account.uuid());
        values.put("auth_access_token", account.accessToken());
        values.put("auth_session", account.accessToken());
        values.put("auth_xuid", account.xuid());
        values.put("clientid", account.clientId());
        values.put("user_type", "msa");
        values.put("version_name", GAME_VERSION + "-fabric-" + LOADER_VERSION);
        values.put("version_type", "release");
        values.put("game_directory", gameDir.toAbsolutePath().toString());
        values.put("assets_root", assets.toAbsolutePath().toString());
        values.put("assets_index_name", assetIndex.get("id").getAsString());
        values.put("natives_directory", natives.toAbsolutePath().toString());
        values.put("launcher_name", "OcelotLauncher");
        values.put("launcher_version", "1.0.0");
        values.put("classpath", joinClasspath(classpath));
        values.put("classpath_separator", System.getProperty("path.separator"));
        values.put("library_directory", gameDir.resolve("libraries").toAbsolutePath().toString());
        values.put("auth_session", account.accessToken());
        values.put("resolution_width", "854");
        values.put("resolution_height", "480");
        return values;
    }

    private static void appendArguments(List<String> command, JsonArray arguments,
                                        Map<String, String> substitutions) {
        if (arguments == null) {
            return;
        }
        for (JsonElement argument : arguments) {
            if (argument.isJsonPrimitive()) {
                command.add(substitute(argument.getAsString(), substitutions));
                continue;
            }
            JsonObject object = argument.getAsJsonObject();
            if (!allowed(object)) {
                continue;
            }
            JsonElement value = object.get("value");
            if (value == null) {
                continue;
            }
            if (value.isJsonArray()) {
                for (JsonElement part : value.getAsJsonArray()) {
                    command.add(substitute(part.getAsString(), substitutions));
                }
            } else {
                command.add(substitute(value.getAsString(), substitutions));
            }
        }
    }

    private static String substitute(String value, Map<String, String> substitutions) {
        String result = value;
        for (Map.Entry<String, String> entry : substitutions.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    private static boolean allowed(JsonObject object) {
        if (!object.has("rules") || !object.get("rules").isJsonArray()) {
            return true;
        }
        boolean enabled = false;
        for (JsonElement ruleElement : object.getAsJsonArray("rules")) {
            JsonObject rule = ruleElement.getAsJsonObject();
            if (matches(rule)) {
                enabled = "allow".equals(rule.get("action").getAsString());
            }
        }
        return enabled;
    }

    private static boolean matches(JsonObject rule) {
        if (!rule.has("os")) {
            return true;
        }
        JsonObject os = rule.getAsJsonObject("os");
        if (os.has("name") && !os.get("name").getAsString().equals(platformName())) {
            return false;
        }
        if (os.has("arch") && !Pattern.compile(os.get("arch").getAsString())
                .matcher(System.getProperty("os.arch")).matches()) {
            return false;
        }
        if (os.has("version") && !Pattern.compile(os.get("version").getAsString())
                .matcher(System.getProperty("os.version")).find()) {
            return false;
        }
        if (os.has("versionRange")) {
            JsonObject range = os.getAsJsonObject("versionRange");
            String current = System.getProperty("os.version");
            if (range.has("min") && compareVersions(current, range.get("min").getAsString()) < 0) {
                return false;
            }
            if (range.has("max") && compareVersions(current, range.get("max").getAsString()) >= 0) {
                return false;
            }
        }
        if (rule.has("features")) {
            for (Map.Entry<String, JsonElement> feature : rule.getAsJsonObject("features").entrySet()) {
                if (feature.getValue().getAsBoolean()) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int compareVersions(String left, String right) {
        String[] leftParts = left.split("\\.");
        String[] rightParts = right.split("\\.");
        for (int i = 0; i < Math.max(leftParts.length, rightParts.length); i++) {
            int leftValue = i < leftParts.length ? numericPart(leftParts[i]) : 0;
            int rightValue = i < rightParts.length ? numericPart(rightParts[i]) : 0;
            if (leftValue != rightValue) {
                return Integer.compare(leftValue, rightValue);
            }
        }
        return 0;
    }

    private static int numericPart(String value) {
        String digits = value.replaceAll("[^0-9].*$", "");
        return digits.isEmpty() ? 0 : Integer.parseInt(digits);
    }

    private static String platformName() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return "windows";
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return "osx";
        }
        return "linux";
    }

    private static String nativeKey(JsonObject library) {
        if (!library.has("natives")) {
            return null;
        }
        String key = platformName();
        JsonObject natives = library.getAsJsonObject("natives");
        if (!natives.has(key)) {
            return null;
        }
        String arch = System.getProperty("os.arch").contains("64") ? "64" : "32";
        return natives.get(key).getAsString().replace("${arch}", arch);
    }

    private static void validateNativeSupport(JsonArray base, JsonArray fabric) throws IOException {
        List<JsonObject> all = new ArrayList<>();
        Set<String> names = new HashSet<>();
        addLibraries(all, names, base);
        addLibraries(all, names, fabric);
        boolean hasNativeLwjgl = all.stream().anyMatch(library -> {
            String name = library.has("name") ? library.get("name").getAsString() : "";
            return name.startsWith("org.lwjgl:lwjgl:")
                    && isNativeLibrary(name)
                    && allowed(library)
                    && nativeClassifierMatches(name, platformName(), System.getProperty("os.arch"));
        });
        if (!hasNativeLwjgl) {
            throw new IOException("Minecraft 26.2 does not provide native libraries for this operating system "
                    + "and processor architecture.");
        }
    }

    static boolean nativeClassifierMatches(String coordinate, String platform, String architecture) {
        String[] parts = coordinate.split(":");
        if (parts.length < 4 || !parts[parts.length - 1].startsWith("natives-")) {
            return true;
        }
        String classifier = parts[parts.length - 1];
        String arch = architecture.toLowerCase(Locale.ROOT);
        boolean arm64 = arch.contains("aarch64") || arch.contains("arm64");
        boolean x86 = arch.equals("x86") || arch.matches("i[3-6]86");
        String expected = switch (platform) {
            case "osx" -> arm64 ? "natives-macos-arm64" : "natives-macos";
            case "windows" -> arm64 ? "natives-windows-arm64"
                    : x86 ? "natives-windows-x86" : "natives-windows";
            default -> arm64 ? "natives-linux-arm64"
                    : x86 ? "natives-linux-x86" : "natives-linux";
        };
        return classifier.equals(expected);
    }

    private static boolean isNativeLibrary(String coordinate) {
        String[] parts = coordinate.split(":");
        return parts.length >= 4 && parts[parts.length - 1].startsWith("natives-");
    }

    private static void extractNativeFiles(Path archive, Path destination) throws IOException {
        Files.createDirectories(destination);
        try (InputStream input = Files.newInputStream(archive);
             ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()
                        || !entry.getName().matches("(?i).+\\.(so(\\.\\d+)*|dll|dylib)$")) {
                    continue;
                }
                String filename = Path.of(entry.getName()).getFileName().toString();
                Path target = destination.resolve(filename).normalize();
                if (!target.getParent().equals(destination)) {
                    throw new IOException("Invalid native file path in library archive.");
                }
                Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void extractNatives(Path archive, Path destination, JsonArray excludes) throws IOException {
        try (InputStream input = Files.newInputStream(archive);
             ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || (excludes != null && excluded(name, excludes))) {
                    continue;
                }
                Path target = destination.resolve(name).normalize();
                if (!target.startsWith(destination)) {
                    throw new IOException("Invalid entry in native library archive.");
                }
                Files.createDirectories(target.getParent());
                Files.copy(zip, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static boolean excluded(String name, JsonArray excludes) {
        for (JsonElement exclude : excludes) {
            if (name.startsWith(exclude.getAsString())) {
                return true;
            }
        }
        return false;
    }

    private static void installBuiltinMod(String url, Path destination) throws IOException, InterruptedException {
        if (Files.isRegularFile(destination)) {
            return;
        }
        Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(destination.getParent(), "ocelot-", ".download");
        try {
            download(URI.create(url), temporary, null);
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Path downloadDescriptor(JsonObject descriptor, Path destination)
            throws IOException, InterruptedException {
        return download(URI.create(descriptor.get("url").getAsString()), destination,
                descriptor.has("sha1") ? descriptor.get("sha1").getAsString() : null);
    }

    private static Path download(URI uri, Path destination, String expectedSha1)
            throws IOException, InterruptedException {
        Files.createDirectories(destination.getParent());
        if (Files.isRegularFile(destination)
                && (expectedSha1 == null || sha1(destination).equalsIgnoreCase(expectedSha1))) {
            return destination;
        }
        Path temporary = Files.createTempFile(destination.getParent(), "download-", ".part");
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMinutes(5))
                    .GET().build();
            HttpResponse<Path> response = HTTP.send(request, HttpResponse.BodyHandlers.ofFile(temporary));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("Download failed from " + uri.getHost() + " (HTTP "
                        + response.statusCode() + ").");
            }
            if (expectedSha1 != null && !sha1(temporary).equalsIgnoreCase(expectedSha1)) {
                throw new IOException("Downloaded file failed its SHA-1 integrity check: " + uri.getHost());
            }
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            return destination;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static String sha1(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[16384];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            StringBuilder result = new StringBuilder();
            for (byte value : digest.digest()) {
                result.append(String.format("%02x", value & 0xff));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-1 is not available in this Java runtime.", exception);
        }
    }

    private static void addLibraries(List<JsonObject> target, Set<String> names, JsonArray libraries) {
        if (libraries == null) {
            return;
        }
        for (JsonElement element : libraries) {
            JsonObject library = element.getAsJsonObject();
            String name = library.has("name") ? library.get("name").getAsString() : library.toString();
            if (names.add(name)) {
                target.add(library);
            }
        }
    }

    private static String mavenPath(String coordinate) {
        String[] parts = coordinate.split(":");
        if (parts.length < 3) {
            throw new IllegalArgumentException("Invalid Maven coordinate: " + coordinate);
        }
        String group = parts[0].replace('.', '/');
        String artifact = parts[1];
        String version = parts[2];
        String classifier = parts.length > 3 ? "-" + parts[3] : "";
        return group + "/" + artifact + "/" + version + "/" + artifact + "-" + version + classifier + ".jar";
    }

    private static String joinClasspath(List<Path> paths) {
        return String.join(System.getProperty("path.separator"),
                paths.stream().map(path -> path.toAbsolutePath().toString()).toList());
    }

    private static String javaExecutable() {
        String executable = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toString();
    }

    private static void append(JsonArray destination, JsonArray source) {
        if (source != null) {
            source.forEach(destination::add);
        }
    }

    private static JsonObject getJson(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", "OcelotLauncher/1.0")
                .GET().build();
        HttpResponse<String> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Metadata request failed from " + URI.create(url).getHost()
                    + " (HTTP " + response.statusCode() + ").");
        }
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }
}
