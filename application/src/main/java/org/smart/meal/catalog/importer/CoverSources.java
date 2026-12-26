package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.JsonNode;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import static org.smart.meal.catalog.importer.CoverVision.*;

/** Discovery can use several indices. Licensing and the actual image always come from Commons. */
class CoverSources {
    private static final String COMMONS = "https://commons.wikimedia.org/w/api.php?";
    private static final String PARAMS = "action=query&format=json&formatversion=2&maxlag=5&";
    private static final String INFO = PARAMS + "prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata%7Csha1"
            + "&iiurlwidth=250&iiurlheight=250&iiextmetadatafilter=LicenseShortName%7CLicenseUrl%7CArtist%7CImageDescription"
            + "%7CAttribution%7CCredit%7CRestrictions&";
    private static final Pattern PAGE_ID = Pattern.compile("https://commons[.]wikimedia[.]org/w/index[.]php[?]curid=([0-9]+)");
    private static final Pattern LICENSE = Pattern.compile("CC (BY|BY-SA) (1[.]0|2[.]0|2[.]5|3[.]0|4[.]0)");
    private final CoverRequests requests;

    record Photo(String provider, String title, String page, String author, String license, String licenseUrl,
                 String sha1, String url, String thumb, String description) {
        int evidence(String text) {
            String metadata = " " + (title + " " + description).toLowerCase(Locale.ROOT)
                    .replaceAll("[^\\p{L}\\p{N}]+"," ") + " ";
            String[] words = text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+");
            var meaningful = Arrays.stream(words).filter(s -> s.length() > 2)
                    .filter(s -> !List.of("the","and","with","for","from","style").contains(s)).distinct().toList();
            long matches = meaningful.stream().filter(s -> metadata.contains(" " + s + " ")).count();
            return meaningful.isEmpty() ? 0 : (int)(100 * matches / meaningful.size());
        }

        int rank(String title, Terms terms) {
            return Math.max(evidence(terms.specific()), Math.max(evidence(terms.dish()), evidence(title)))
                    + evidence(terms.specific());
        }
    }

    CoverSources(CoverRequests requests) { this.requests = requests; }

    List<Photo> find(String title, Terms terms) throws IOException {
        var photos = new LinkedHashMap<String, Photo>();
        for (String phrase : List.of(terms.specific(), terms.dish(), searchWords(title)).stream().distinct().toList()) {
            if (photos.size() >= 5 || requests.paused("cirrus")) break;
            add(photos, "Commons", "generator=search&gsrnamespace=6&gsrlimit=8&gsrsearch="
                    + encode(phrase + " filetype:bitmap"));
        }
        // The filename index, category membership and article images also work without full-text search.
        String english = terms.dish().toLowerCase(Locale.ROOT).replaceFirst("^(.+) with ([a-z]+)$", "$2 $1");
        for (String phrase : List.of(english, searchWords(title), terms.specific().toLowerCase(Locale.ROOT))
                .stream().distinct().toList()) {
            if (photos.size() >= 3) break;
            if (phrase.length() >= 3 && phrase.split(" ").length <= 6) {
                add(photos, "Commons", "generator=allpages&gapnamespace=6&gaplimit=8&gapprefix="
                        + encode(capitalize(phrase)));
            }
        }
        if (photos.size() < 3) {
            add(photos, "Commons", "generator=categorymembers&gcmnamespace=6&gcmlimit=8&gcmtitle="
                    + encode("Category:" + capitalize(english)));
        }
        if (photos.size() < 3) {
            var names = new ArrayList<String>();
            articles(names, "en", terms.dish() + "|" + terms.specific());
            articles(names, "ru", title.replace('|', ' '));
            if (!names.isEmpty()) add(photos, "Wikipedia", "titles=" + encode(String.join("|", names)));
        }
        // Full-text search can be unavailable for hours. Long literal titles rarely start a filename.
        // Try one shorter dish prefix, retaining the original terms for ranking and visual checks.
        if (photos.isEmpty()) {
            String prefix = shorterPrefix(english);
            if (!prefix.isEmpty()) {
                add(photos, "Commons", "generator=allpages&gapnamespace=6&gaplimit=8&gapprefix="
                        + encode(capitalize(prefix)));
            }
        }
        if (photos.isEmpty() && !requests.paused("openverse")) {
            openverse(photos, terms.dish());
        }
        return photos.values().stream().filter(p -> p.rank(title,terms)>0)
                .sorted(Comparator.comparingInt((Photo p) -> p.rank(title, terms)).reversed()
                        .thenComparingInt(p -> p.title().length())).limit(3).toList();
    }

    static String shorterPrefix(String phrase) {
        String base = phrase.split(" (?:with|served|in|and|on) ",2)[0].strip();
        String[] parts = base.split(" ");
        if (parts.length < 2) return "";
        String prefix = parts[parts.length-2] + " " + parts[parts.length-1];
        return prefix.equals(phrase) || prefix.startsWith("of ") ? "" : prefix;
    }

    private void articles(List<String> names, String language, String titles) throws IOException {
        JsonNode data = requests.api("https://" + language + ".wikipedia.org/w/api.php?" + PARAMS +
                "prop=images&imlimit=12&redirects=1&titles=" + encode(titles));
        for (var page : data.path("query").path("pages")) {
            for (var image : page.path("images")) {
                String name = image.path("title").asText().replaceFirst("^[^:]+:", "File:");
                if (name.matches("(?i)File:[^|]+[.](jpe?g|png)")) names.add(name);
            }
        }
    }

    private void openverse(Map<String,Photo> photos, String term) throws IOException {
        JsonNode result;
        try {
            result = requests.api("https://api.openverse.org/v1/images/?source=wikimedia&license=cc0,by,by-sa"
                    + "&page_size=5&q=" + encode(term));
        } catch (IOException e) {
            requests.pause("openverse","Search unavailable", 3600);
            return;
        }
        var ids = new ArrayList<String>();
        for (var entry : result.path("results")) {
            var id = PAGE_ID.matcher(entry.path("foreign_landing_url").asText());
            if (!entry.path("mature").asBoolean(true) && id.matches()) ids.add(id.group(1));
        }
        if (!ids.isEmpty()) add(photos, "Openverse", "pageids=" + String.join("%7C",ids));
    }

    Photo refresh(Photo selected) throws IOException {
        var current = new LinkedHashMap<String,Photo>();
        add(current,selected.provider(), "titles=" + encode(selected.title()));
        return current.get(selected.sha1());
    }

    private void add(Map<String,Photo> photos, String provider, String query) throws IOException {
        var result = requests.api(COMMONS + INFO + query);
        for (var page : result.path("query").path("pages")) {
            Photo photo = parse(page,provider);
            if (photo!=null) photos.putIfAbsent(photo.sha1(), photo);
        }
    }

    static Photo parse(JsonNode page, String provider) {
        var info = page.path("imageinfo").path(0);
        var meta = info.path("extmetadata");
        String url = info.path("url").asText();
        String thumb = info.path("thumburl").asText();
        String source = info.path("descriptionurl").asText();
        String title = page.path("title").asText();
        String sha1 = info.path("sha1").asText();
        int width = info.path("width").asInt(), height = info.path("height").asInt();
        if (page.path("ns").asInt()!=6 || !title.matches("(?i)File:[^|]+[.](jpe?g|png)")
                || !List.of("image/jpeg","image/png").contains(info.path("mime").asText())
                || !source.startsWith("https://commons.wikimedia.org/wiki/File:")
                || !CoverRequests.imageUrl(url) || !CoverRequests.imageUrl(thumb)
                || !sha1.matches("[0-9a-f]{40}") || !field(meta,"Restrictions").isBlank()
                || width<640 || height<450 || (long)width*height>20_000_000L
                || width>height*2.2 || height>width*1.6 || info.path("size").asLong()>WebpCodec.MAX_BYTES) {
            return null;
        }
        String license = field(meta, "LicenseShortName");
        String licenseUrl = field(meta, "LicenseUrl").replaceFirst("^http:", "https:");
        var match = LICENSE.matcher(license);
        String expected;
        if ("CC0".equals(license)) {
            expected = "https://creativecommons.org/publicdomain/zero/1.0";
        } else if (match.matches()) {
            expected = "https://creativecommons.org/licenses/" + match.group(1).toLowerCase(Locale.ROOT)
                    + "/" + match.group(2);
        } else return null;
        if (!licenseUrl.matches(Pattern.quote(expected) + "/?(deed\\.[a-zA-Z_-]+)?")) return null;
        String author = field(meta,"Attribution");
        if (author.isBlank()) author = field(meta,"Artist");
        if (author.isBlank() || author.length()>300 || author.toLowerCase(Locale.ROOT).contains("unknown author")) {
            return null;
        }
        return new Photo(provider, title, source, author, license, expected + "/",
                sha1, url, thumb, shortText(field(meta,"ImageDescription"),360));
    }

    private static String field(JsonNode meta, String name) {
        return Jsoup.parse(meta.path(name).path("value").asText()).text().strip();
    }

    private static String encode(String text) { return URLEncoder.encode(text,StandardCharsets.UTF_8); }
    private static String capitalize(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
