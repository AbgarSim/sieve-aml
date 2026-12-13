package dev.sieve.ingest.media;

import static org.assertj.core.api.Assertions.assertThat;

import dev.sieve.ingest.enforcement.SuspectedBreach;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class GdeltBreachNewsTest {

    private static String withImage(String image) {
        String line =
                GdeltGkgParserTest.line(
                        "20261213120000",
                        "1",
                        "https://news.example/tanker",
                        "",
                        "",
                        "",
                        "",
                        "Tanker seized for evading Iran sanctions");
        String[] f = line.split("\t", -1);
        f[18] = image;
        return String.join("\t", f);
    }

    @Test
    void shouldKeepTheArticlesPreviewPicture() {
        Optional<SuspectedBreach> b =
                GdeltBreachNews.parseLine(withImage("https://news.example/img/tanker.jpg"));

        assertThat(b).isPresent();
        assertThat(b.get().image()).contains("https://news.example/img/tanker.jpg");
        assertThat(b.get().targets()).contains("IR");
    }

    @Test
    void shouldDropPicturesThatCannotShowOnAnHttpsPage() {
        assertThat(GdeltBreachNews.parseLine(withImage("")).orElseThrow().image()).isEmpty();
        assertThat(
                        GdeltBreachNews.parseLine(withImage("http://news.example/a.jpg"))
                                .orElseThrow()
                                .image())
                .isEmpty();
        assertThat(
                        GdeltBreachNews.parseLine(withImage("https://news.example/a\".jpg"))
                                .orElseThrow()
                                .image())
                .isEmpty();
    }
}
