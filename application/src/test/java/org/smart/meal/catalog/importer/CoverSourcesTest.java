package org.smart.meal.catalog.importer;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.smart.meal.catalog.importer.CoverVision.JSON;

class CoverSourcesTest {
    private static ObjectNode file() {
        var file = JSON.createObjectNode().put("ns",6).put("title","File:Lassi.jpg");
        var metadata = file.putArray("imageinfo").addObject()
                .put("url","https://upload.wikimedia.org/wikipedia/commons/1/11/Lassi.jpg")
                .put("thumburl","https://thumb.wikimedia.org/wikipedia/commons/thumb/1/11/Lassi.jpg/330px-Lassi.jpg")
                .put("descriptionurl","https://commons.wikimedia.org/wiki/File:Lassi.jpg")
                .put("sha1","1".repeat(40)).put("mime","image/jpeg").put("width",1500).put("height",1000)
                .putObject("extmetadata");
        metadata.putObject("Artist").put("value","<a href='https://example.test/'>Author</a>");
        metadata.putObject("LicenseShortName").put("value","CC BY-SA 4.0");
        metadata.putObject("LicenseUrl").put("value","https://creativecommons.org/licenses/by-sa/4.0");
        return file;
    }

    @Test
    void requiresAnExactCompatibleLicenseAndPlainAttribution() {
        var page=file();
        var photo=CoverSources.parse(page,"Commons");
        assertThat(photo.author()).isEqualTo("Author");
        assertThat(photo.licenseUrl()).isEqualTo("https://creativecommons.org/licenses/by-sa/4.0/");
        ObjectNode meta=(ObjectNode)page.at("/imageinfo/0/extmetadata");
        meta.putObject("LicenseShortName").put("value","CC BY 4.0");
        assertThat(CoverSources.parse(page,"Commons")).isNull();
        meta.putObject("LicenseShortName").put("value","CC BY-NC 4.0");
        assertThat(CoverSources.parse(page,"Commons")).isNull();
        meta.putObject("LicenseShortName").put("value","CC0");
        meta.putObject("LicenseUrl").put("value","http://creativecommons.org/publicdomain/zero/1.0/deed.en");
        assertThat(CoverSources.parse(page,"Commons")).isNotNull();
        meta.putObject("Restrictions").put("value","personality rights");
        assertThat(CoverSources.parse(page,"Commons")).isNull();
    }

    @Test
    void rejectsUntrustedUrlsAndHonoursBackoff() {
        for (String url: new String[]{"https://localhost/", "https://upload.wikimedia.org@127.0.0.1/wikipedia/commons/a",
                "https://upload.wikimedia.org:123/wikipedia/commons/a","https://upload.wikimedia.org.evil/wikipedia/commons/a",
                "http://upload.wikimedia.org/wikipedia/commons/a","https://upload.wikimedia.org/wikipedia/commons/%2e%2e/a"}) {
            assertThat(CoverRequests.imageUrl(url)).isFalse();
        }
        assertThat(CoverRequests.retryAfter("600")).isEqualTo(600);
        assertThat(CoverRequests.retryAfter("unavailable")).isEqualTo(120);
    }

    @Test
    void reusesOnlyValidTermsAndKeepsDistinctiveSearchPrefixes() {
        assertThat(CoverVision.Terms.restore("lassi / mango lassi"))
                .isEqualTo(new CoverVision.Terms("lassi","mango lassi"));
        for (String invalid : java.util.List.of("","lassi / ","a / b / c","a / b|namespace:1",
                "long list of ingredients / salad")) {
            assertThat(CoverVision.Terms.restore(invalid)).isNull();
        }
        assertThat(CoverSources.shorterPrefix("korean style chicken salad with mushrooms")).isEqualTo("chicken salad");
        assertThat(CoverSources.shorterPrefix("seaweed salad")).isEmpty();
        assertThat(CoverSources.shorterPrefix("salad")).isEmpty();
    }

    @Test
    void emptyTitlesCannotTurnIntoUnboundedSearches() {
        assertThat(CoverVision.searchWords("Lassi | namespace:6 # mango!!")).isEqualTo("Lassi namespace 6 mango");
        assertThat(CoverVision.searchWords("a".repeat(200))).hasSize(85);
    }
}
