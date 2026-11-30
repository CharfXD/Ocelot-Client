package dev.ocelot.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;

final class MinecraftAuth {
    private static final String MICROSOFT_CLIENT_ID = "00000000402b5328";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    record DeviceCode(String verificationUri, String userCode) {}
    record Account(String name, String uuid, String accessToken, String xuid, String clientId) {}

    boolean isConfigured() {
        return !MICROSOFT_CLIENT_ID.equals("00000000402b5328")
                && !MICROSOFT_CLIENT_ID.isBlank();
    }

    Account signIn(Consumer<DeviceCode> showCode, Consumer<String> progress)
            throws IOException, InterruptedException {
        if (!isConfigured()) {
            throw new IOException("Set MICROSOFT_CLIENT_ID in MinecraftAuth.java before signing in.");
        }
        JsonObject device = postForm("https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode",
                "client_id", MICROSOFT_CLIENT_ID,
                "scope", "XboxLive.signin offline_access");
        String deviceCode = required(device, "device_code");
        String verificationUri = device.has("verification_uri")
                ? device.get("verification_uri").getAsString()
                : "https://microsoft.com/devicelogin";
        showCode.accept(new DeviceCode(verificationUri, required(device, "user_code")));

        int interval = device.has("interval") ? device.get("interval").getAsInt() : 5;
        long expiresAt = System.nanoTime()
                + Duration.ofSeconds(device.get("expires_in").getAsLong()).toNanos();
        JsonObject oauth = null;
        while (System.nanoTime() < expiresAt) {
            Thread.sleep(Duration.ofSeconds(interval).toMillis());
            oauth = postForm("https://login.microsoftonline.com/consumers/oauth2/v2.0/token",
                    "grant_type", "urn:ietf:params:oauth:grant-type:device_code",
                    "client_id", MICROSOFT_CLIENT_ID,
                    "device_code", deviceCode);
            if (!oauth.has("error")) {
                break;
            }
            String error = oauth.get("error").getAsString();
            if ("authorization_pending".equals(error)) {
                continue;
            }
            if ("slow_down".equals(error)) {
                interval += 5;
                continue;
            }
            throw new IOException("Microsoft sign-in failed: " + errorDescription(oauth, error));
        }
        if (oauth == null || !oauth.has("access_token")) {
            throw new IOException("Microsoft sign-in timed out. Please try again.");
        }

        progress.accept("Exchanging Microsoft credentials with Xbox Live...");
        JsonObject xbox = postJson("https://user.auth.xboxlive.com/user/authenticate",
                xboxUserRequest(oauth.get("access_token").getAsString()));
        String xboxToken = required(xbox, "Token");

        JsonObject xsts = postJson("https://xsts.auth.xboxlive.com/xsts/authorize",
                xstsRequest(xboxToken));
        String xstsToken = required(xsts, "Token");
        String userHash = xsts.getAsJsonObject("DisplayClaims")
                .getAsJsonArray("xui").get(0).getAsJsonObject().get("uhs").getAsString();

        JsonObject minecraft = postJson("https://api.minecraftservices.com/authentication/login_with_xbox",
                minecraftLoginRequest(userHash, xstsToken));
        String minecraftToken = required(minecraft, "access_token");
        JsonObject entitlements = getJson("https://api.minecraftservices.com/entitlements/mcstore",
                minecraftToken);
        if (!entitlements.has("items") || entitlements.getAsJsonArray("items").isEmpty()) {
            throw new IOException("This Microsoft account does not appear to own Minecraft: Java Edition.");
        }

        JsonObject profile = getJson("https://api.minecraftservices.com/minecraft/profile", minecraftToken);
        if (profile == null || !profile.has("id") || !profile.has("name")) {
            throw new IOException("No Minecraft: Java Edition profile was found for this account.");
        }
        progress.accept("Signed in as " + profile.get("name").getAsString());
        JsonObject claims = xsts.getAsJsonObject("DisplayClaims").getAsJsonArray("xui")
                .get(0).getAsJsonObject();
        return new Account(profile.get("name").getAsString(),
                profile.get("id").getAsString(),
                minecraftToken,
                claims.has("xid") ? claims.get("xid").getAsString() : "",
                MICROSOFT_CLIENT_ID);
    }

    private static JsonObject xboxUserRequest(String token) {
        JsonObject properties = new JsonObject();
        properties.addProperty("AuthMethod", "RPS");
        properties.addProperty("SiteName", "user.auth.xboxlive.com");
        properties.addProperty("RpsTicket", "d=" + token);
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", "http://auth.xboxlive.com");
        body.addProperty("TokenType", "JWT");
        return body;
    }

    private static JsonObject xstsRequest(String token) {
        JsonArray tokens = new JsonArray();
        tokens.add(token);
        JsonObject properties = new JsonObject();
        properties.addProperty("SandboxId", "RETAIL");
        properties.add("UserTokens", tokens);
        JsonObject body = new JsonObject();
        body.add("Properties", properties);
        body.addProperty("RelyingParty", "rp://api.minecraftservices.com/");
        body.addProperty("TokenType", "JWT");
        return body;
    }

    private static JsonObject minecraftLoginRequest(String userHash, String token) {
        JsonObject body = new JsonObject();
        body.addProperty("identityToken", "XBL3.0 x=" + userHash + ";" + token);
        return body;
    }

    private static JsonObject postForm(String url, String... fields) throws IOException, InterruptedException {
        StringBuilder form = new StringBuilder();
        for (int i = 0; i < fields.length; i += 2) {
            if (!form.isEmpty()) {
                form.append('&');
            }
            form.append(encode(fields[i])).append('=').append(encode(fields[i + 1]));
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form.toString()))
                .build();
        return sendJson(request, url.contains("/oauth2/v2.0/token"));
    }

    private static JsonObject postJson(String url, JsonObject body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return sendJson(request, false);
    }

    private static JsonObject getJson(String url, String bearer) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + bearer)
                .GET()
                .build();
        return sendJson(request, false);
    }

    private static JsonObject sendJson(HttpRequest request, boolean allowOAuthError)
            throws IOException, InterruptedException {
        HttpResponse<String> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonObject body;
        try {
            body = JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new IOException("Unexpected response from " + request.uri().getHost(), exception);
        }
        if ((response.statusCode() < 200 || response.statusCode() >= 300)
                && !(allowOAuthError && body.has("error"))) {
            String message = body.has("errorMessage") ? body.get("errorMessage").getAsString()
                    : body.has("error_description") ? body.get("error_description").getAsString()
                    : "HTTP " + response.statusCode();
            throw new IOException("Request to " + request.uri().getHost() + " failed: " + message);
        }
        return body;
    }

    private static String required(JsonObject object, String key) throws IOException {
        if (!object.has(key) || object.get(key).isJsonNull()) {
            throw new IOException("Sign-in response was missing " + key + ".");
        }
        return object.get(key).getAsString();
    }

    private static String errorDescription(JsonObject object, String fallback) {
        return object.has("error_description")
                ? object.get("error_description").getAsString()
                : fallback;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
