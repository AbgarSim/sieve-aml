package dev.sieve.ingest.enforcement;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HtmlTest {

    @Test
    void shouldStripNestedTagsWhenReadingText() {
        assertThat(Html.text("<div><p>Hello <strong>bold</strong> world</p></div>"))
                .isEqualTo("Hello bold world");
    }

    @Test
    void shouldDecodeNamedEntitiesWhenReadingText() {
        assertThat(Html.text("Fish &amp; Chips&nbsp;Menu")).isEqualTo("Fish & Chips Menu");
    }

    @Test
    void shouldDecodeNumericEntitiesWhenReadingText() {
        assertThat(Html.text("Caf&#233; &#x2019;tis")).isEqualTo("Café ’tis");
    }

    @Test
    void shouldKeepAnUnknownEntityWhenReadingText() {
        assertThat(Html.text("a &madeup; b")).isEqualTo("a &madeup; b");
    }

    @Test
    void shouldCollapseLineBreaksAndTabsWhenReadingText() {
        assertThat(Html.text("one\n\ttwo\r\n   three")).isEqualTo("one two three");
    }

    @Test
    void shouldStripAccentsWhenSlugging() {
        assertThat(Html.slug("Société Générale")).isEqualTo("societe-generale");
    }

    @Test
    void shouldCollapsePunctuationRunsWhenSlugging() {
        assertThat(Html.slug("Bank -- of... America, N.A.")).isEqualTo("bank-of-america-n-a");
    }

    @Test
    void shouldCutAtAWordBoundaryWhenSlugIsLongerThanFortyCharacters() {
        String slug = Html.slug("The Quick Brown Fox Jumps Over The Lazy Dog Again");
        assertThat(slug).isEqualTo("the-quick-brown-fox-jumps-over-the-lazy");
        assertThat(slug.length()).isLessThanOrEqualTo(40);
    }

    @Test
    void shouldReturnXWhenNameHasNoLettersOrDigits() {
        assertThat(Html.slug("--- *** ---")).isEqualTo("x");
    }
}
