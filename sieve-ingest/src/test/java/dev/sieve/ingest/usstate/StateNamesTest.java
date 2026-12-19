package dev.sieve.ingest.usstate;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StateNamesTest {

    // Primary
    @Test
    void shouldReturnOnlyPrimaryNameWhenTextIsPlain() {
        StateNames result = StateNames.parse("Some Company");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.notes()).isEmpty();
        assertThat(result.aliases()).isEmpty();
    }

    // Aliases
    @Test
    void shouldReturnPrimaryAndAliasesWhenItHasAka() {
        StateNames result = StateNames.parse("Some Company (a.k.a. The Company)");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.aliases()).containsExactly("The Company");
        assertThat(result.notes()).isEmpty();
    }

    @Test
    void shouldReturnPrimaryAndAliasesWhenItHasFka() {
        StateNames result = StateNames.parse("Some Company (f.k.a. The Business )");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.aliases()).containsExactly("The Business");
        assertThat(result.notes()).isEmpty();
    }

    @Test
    void shouldReturnPrimaryAndAliasesWhenItHasAkaAndFka() {
        StateNames result =
                StateNames.parse("Some Company (a.k.a. The Company, f.k.a. The Business )");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.aliases()).containsExactly("The Company", "The Business");
        assertThat(result.notes()).isEmpty();
    }

    @Test
    void shouldReturnPrimaryAndAliasesWhenItHasAcronyms() {
        StateNames result = StateNames.parse("Some Company (SC)");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.aliases()).containsExactly("SC");
        assertThat(result.notes()).isEmpty();
    }

    // Formerly

    @Test
    void shouldReturnPrimaryAndAliasesWhenItHasFormerly() {
        StateNames result = StateNames.parse("Some Company, formerly The Business");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.aliases()).containsExactly("The Business");
        assertThat(result.notes()).isEmpty();
    }

    // Notes
    @Test
    void shouldReturnPrimaryAndNotesWhenItHasNotesWithBracketsAndNotDesignated() {
        StateNames result = StateNames.parse("Some Company (Brazilian office not designated)");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.notes()).containsExactly("Brazilian office not designated");
        assertThat(result.aliases()).isEmpty();
    }

    @Test
    void shouldReturnPrimaryAndNotesWhenItHasNotesWithEmDash() {
        StateNames result =
                StateNames.parse(
                        "Some Company (Pakistan and Afghanistan offices — Kuwait office Excluded)");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.notes())
                .containsExactly("Pakistan and Afghanistan offices — Kuwait office Excluded");
        assertThat(result.aliases()).isEmpty();
    }

    @Test
    void shouldReturnPrimaryAndNotesWhenItHasNotesWithEmDashAndNotDesignated() {
        StateNames result =
                StateNames.parse(
                        "Some Company (Pakistan and Afghanistan offices — Kuwait office not designated)");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.notes())
                .containsExactly("Pakistan and Afghanistan offices — Kuwait office not designated");
        assertThat(result.aliases()).isEmpty();
    }

    // Odd spacing or punctuation
    @Test
    void shouldReturnPrimaryWithOddSpacing() {
        StateNames result = StateNames.parse("Some  Company");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.notes()).isEmpty();
        assertThat(result.aliases()).isEmpty();
    }

    @Test
    void shouldReturnPrimaryWithSpacingInPunctuation() {
        StateNames result = StateNames.parse("Some Company ,");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.notes()).isEmpty();
        assertThat(result.aliases()).isEmpty();
    }

    @Test
    void shouldReturnPrimaryWithOddSpacingAndSpacingInPunctuation() {
        StateNames result = StateNames.parse("Some        Company  ,");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.notes()).isEmpty();
        assertThat(result.aliases()).isEmpty();
    }

    @Test
    void shouldReturnNullWhenTextIsOnlySpaces() {
        StateNames result = StateNames.parse("     ");
        assertThat(result).isNull();
    }

    // Several forms in one name

    @Test
    void shouldSeparateAliasesAndNotesWhenNameHasSeveralBrackets() {
        StateNames result =
                StateNames.parse(
                        "Some Company (SC) (a.k.a. The Company, f.k.a. The Business) (Brazilian office not designated)");
        assertThat(result.primary()).isEqualTo("Some Company");
        assertThat(result.aliases()).containsExactly("SC", "The Company", "The Business");
        assertThat(result.notes()).containsExactly("Brazilian office not designated");
    }
}
