package io.github.rnpmat08.minigames.client.poker;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Resolves public skin links without executing page scripts or using an account. */
public final class PokerSkinLinks {
    public static final int MAX_URL_LENGTH = 2048;
    private static final int MAX_PAGE_BYTES = 1024 * 1024;
    private static final int MAX_REQUESTS = 10;
    private static final int MAX_CANDIDATES = 6;
    private static final Pattern NAMEMC_SKIN = Pattern.compile("/skin/([0-9a-fA-F]{16})/?");
    private static final Pattern TAG = Pattern.compile("(?is)<(meta|a|img|link)\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*+)>");
    private static final Pattern ATTRIBUTE = Pattern.compile("([\\w:-]+)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'=<>]+)))?");

    record Download(PokerSkinFiles.Skin skin, byte[] bytes) { }
    record Response(URI url, String type, byte[] bytes) { }
    @FunctionalInterface interface Fetcher { Response get(URI url, boolean pageAllowed) throws IOException; }

    private PokerSkinLinks() { }

    public static boolean validLink(String input) {
        try {
            parse(input.strip());
            return true;
        } catch (IOException invalid) {
            return false;
        }
    }

    static Download download(String input) throws IOException {
        try {
            return download(input, new Requests()::get);
        } catch (java.net.SocketTimeoutException error) {
            throw new IOException("The skin site took too long to respond.");
        } catch (java.net.UnknownHostException | java.net.ConnectException error) {
            throw new IOException("The skin site could not be reached.");
        } catch (javax.net.ssl.SSLException error) {
            throw new IOException("Couldn't connect securely to the skin site.");
        }
    }

    static Download download(String input, Fetcher fetch) throws IOException {
        URI address = parse(input.strip());
        String label = label(address);
        var nameMc = NAMEMC_SKIN.matcher(address.getPath());
        if (site(address, "namemc.com") && nameMc.matches()) {
            var texture = URI.create("https://s.namemc.com/i/" + nameMc.group(1).toLowerCase(Locale.ROOT) + ".png");
            return decode(fetch.get(texture, false), label);
        }

        var first = fetch.get(address, true);
        if (PokerSkinFiles.hasPngHeader(first.bytes()) || first.type().startsWith("image/")) return decode(first, label);
        if (first.type().contains("html")) {
            for (URI candidate : imageCandidates(first.url(), new String(first.bytes(), StandardCharsets.UTF_8))) {
                try {
                    return decode(fetch.get(candidate, false), label);
                } catch (IOException unusable) {
                    // Some pages include rendered previews next to the original texture.
                }
            }
            throw new IOException("This page did not provide a usable skin. Try its direct PNG link.");
        }
        throw new IOException("Use a skin page or a direct PNG link.");
    }

    private static Download decode(Response response, String label) throws IOException {
        try {
            return new Download(PokerSkinFiles.decode(response.bytes(), label), response.bytes());
        } catch (RuntimeException invalid) {
            throw new IOException("This image could not be read as a skin PNG.");
        }
    }

    private static String label(URI url) {
        String path = url.getPath().replaceFirst("/+$", "");
        String name = path.substring(path.lastIndexOf('/') + 1).replaceFirst("(?i)\\.png$", "")
                .replaceAll("[^a-zA-Z0-9-]+", " ").strip();
        if (name.isEmpty()) name = "skin";
        return name.substring(0, Math.min(24, name.length())).stripTrailing();
    }

    static List<URI> imageCandidates(URI page, String html) {
        var download = new LinkedHashSet<URI>();
        var images = new LinkedHashSet<URI>();
        var tags = TAG.matcher(html);
        while (tags.find()) {
            String tag = tags.group(1).toLowerCase(Locale.ROOT);
            var attributes = new HashMap<String, String>();
            var tokens = ATTRIBUTE.matcher(tags.group(2));
            while (tokens.find()) {
                String value = tokens.group(2) != null ? tokens.group(2) : tokens.group(3) != null ? tokens.group(3) : tokens.group(4);
                attributes.putIfAbsent(tokens.group(1).toLowerCase(Locale.ROOT), value == null ? "" : value);
            }
            add(page, download, attributes.get("data-skin-url"));
            add(page, download, attributes.get("data-texture-url"));
            if (tag.equals("a")) {
                String href = attributes.getOrDefault("href", "");
                String target = href.toLowerCase(Locale.ROOT);
                if (attributes.containsKey("download") || target.contains("/download/") || target.contains("/skin/download")
                        || target.contains("textures.minecraft.net/texture/")) add(page, download, href);
            }
            if (tag.equals("meta")) {
                String type = attributes.getOrDefault("property", attributes.getOrDefault("name", attributes.getOrDefault("itemprop", "")));
                if (List.of("og:image", "og:image:url", "og:image:secure_url", "twitter:image", "image").contains(type.toLowerCase(Locale.ROOT))) {
                    add(page, images, attributes.get("content"));
                }
            }
            if (tag.equals("img") || tag.equals("link")) {
                String description = attributes.getOrDefault("id", "") + " " + attributes.getOrDefault("class", "");
                if ("image".equalsIgnoreCase(attributes.get("itemprop")) || "image_src".equalsIgnoreCase(attributes.get("rel"))
                        || description.toLowerCase(Locale.ROOT).contains("skin")) {
                    add(page, images, attributes.get(tag.equals("img") ? "src" : "href"));
                }
            }
        }
        download.addAll(images);
        return new ArrayList<>(download).stream().limit(MAX_CANDIDATES).toList();
    }

    private static void add(URI page, LinkedHashSet<URI> list, String value) {
        if (value == null || value.isBlank() || list.size() >= MAX_CANDIDATES) return;
        try {
            URI resolved = page.resolve(value.strip().replace("&amp;", "&").replace("&#38;", "&").replace("&#x26;", "&"));
            if ("http".equalsIgnoreCase(resolved.getScheme()) && "textures.minecraft.net".equalsIgnoreCase(resolved.getHost())) {
                resolved = URI.create("https:" + resolved.toString().substring(5));
            }
            URI candidate = parse(resolved.toString());
            if (!candidate.equals(page)) list.add(candidate);
        } catch (IllegalArgumentException | IOException ignored) {
            // Unusable references do not prevent trying the remaining candidates.
        }
    }

    private static boolean site(URI address, String domain) {
        String host = address.getHost().toLowerCase(Locale.ROOT);
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private static URI parse(String value) throws IOException {
        if (value.length() <= MAX_URL_LENGTH) {
            try {
                URI url = URI.create(value);
                if ("https".equalsIgnoreCase(url.getScheme()) && url.getHost() != null && url.getRawUserInfo() == null
                        && (url.getPort() == -1 || url.getPort() == 443) && url.getHost().contains(".")
                        && !site(url, "localhost") && !site(url, "local")) {
                    return url.getRawFragment() == null ? url : URI.create(value.substring(0, value.indexOf('#')));
                }
            } catch (IllegalArgumentException invalid) {
                // Keep malformed URLs and credentials out of error messages.
            }
        }
        throw new IOException("Enter a public HTTPS skin link.");
    }

    static boolean publicAddress(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        byte[] bytes = address.getAddress();
        int a = bytes[0] & 255, b = bytes[1] & 255;
        if (bytes.length == 4) {
            return a != 0 && a < 224 && !(a == 100 && b >= 64 && b < 128) && !(a == 198 && (b == 18 || b == 19));
        }
        // Global unicast only. Exclude 6to4 and Teredo addresses that can encode private IPv4 destinations.
        return (a & 0xe0) == 0x20 && !(a == 0x20 && b == 2)
                && !(a == 0x20 && b == 1 && bytes[2] == 0 && bytes[3] == 0);
    }

    private static final class Requests {
        private final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(16);
        private int requests;

        Response get(URI url, boolean pageAllowed) throws IOException {
            for (int redirects = 0; redirects < 5 && ++requests <= MAX_REQUESTS; redirects++) {
                if (timeout() == 0) break;
                for (var address : InetAddress.getAllByName(url.getHost())) {
                    if (!publicAddress(address)) throw new IOException("Only public skin sites are supported.");
                }
                var connection = (HttpURLConnection) url.toURL().openConnection(Proxy.NO_PROXY);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                int timeout = Math.max(1, timeout());
                connection.setConnectTimeout(timeout);
                connection.setReadTimeout(timeout);
                connection.setRequestProperty("User-Agent", "Minecraft Minigames skin importer");
                connection.setRequestProperty("Accept", pageAllowed ? "image/png, text/html, application/xhtml+xml, */*;q=0.1" : "image/png, */*;q=0.1");
                try {
                    int status = connection.getResponseCode();
                    if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                        String target = connection.getHeaderField("Location");
                        if (target == null) throw new IOException("The site sent an incomplete redirect.");
                        try {
                            url = parse(url.resolve(target).toString());
                        } catch (IllegalArgumentException invalid) {
                            throw new IOException("The site sent an invalid redirect.");
                        }
                        continue;
                    }
                    if (status != 200) throw new IOException("Site returned HTTP " + status + ". Try the direct skin PNG link.");
                    String type = connection.getContentType();
                    type = type == null ? "" : type.toLowerCase(Locale.ROOT);
                    int limit = pageAllowed && type.contains("html") ? MAX_PAGE_BYTES : PokerSkinFiles.MAX_BYTES;
                    return new Response(url, type, read(connection, limit));
                } finally {
                    connection.disconnect();
                }
            }
            throw new IOException("Skin link took too long or redirected too many times.");
        }

        private byte[] read(HttpURLConnection connection, int limit) throws IOException {
            if (connection.getContentLengthLong() > limit) throw new IOException("Skin page or PNG is too large.");
            try (var input = connection.getInputStream(); var bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                while (timeout() > 0) {
                    int count = input.read(buffer);
                    if (count < 0) return bytes.toByteArray();
                    if (bytes.size() + count > limit) throw new IOException("Skin page or PNG is too large.");
                    bytes.write(buffer, 0, count);
                }
            }
            throw new IOException("The skin download timed out.");
        }

        private int timeout() {
            return (int) Math.clamp(TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()), 0, 4000);
        }
    }
}
