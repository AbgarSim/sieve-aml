package dev.sieve.core.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CryptoAddressesTest {

    @Test
    void shouldLowercaseEthereumStyleAndBech32Addresses() {
        assertThat(CryptoAddresses.normalize(" 0x8576ACC5C05D6CE88F4E49BF65BDF0C62F91353C "))
                .isEqualTo("0x8576acc5c05d6ce88f4e49bf65bdf0c62f91353c");
        assertThat(CryptoAddresses.normalize("BC1Q67W36RCCWJU6PU72GAR6E7Z38K68K0PPNGXC9W"))
                .isEqualTo("bc1q67w36rccwju6pu72gar6e7z38k68k0ppngxc9w");
    }

    @Test
    void shouldKeepTheCaseOfBase58Addresses() {
        assertThat(CryptoAddresses.normalize("TAHEHY7wQncEfQc9gJq5RWX8RfCrvuNbTC"))
                .isEqualTo("TAHEHY7wQncEfQc9gJq5RWX8RfCrvuNbTC");
        assertThat(CryptoAddresses.normalize("15soXrE3NJBMkkQhrccXonTT9bpjpPvE67"))
                .isNotEqualTo(CryptoAddresses.normalize("15SOXRE3NJBMKKQHRCCXONTT9BPJPPVE67"));
    }

    @Test
    void shouldDropAUriSchemeAndQuery() {
        assertThat(CryptoAddresses.normalize("bitcoin:15soXrE3NJBMkkQhrccXonTT9bpjpPvE67?amount=1"))
                .isEqualTo("15soXrE3NJBMkkQhrccXonTT9bpjpPvE67");
    }

    @Test
    void shouldKeepAnExchangeTagSoTheSharedDepositAddressDoesNotMatch() {
        String tagged =
                CryptoAddresses.normalize(
                        "rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh (Address tag 102334770)");
        assertThat(tagged).isEqualTo("rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh (address tag 102334770)");
        assertThat(tagged)
                .isNotEqualTo(CryptoAddresses.normalize("rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh"));
    }

    @ParameterizedTest
    @CsvSource({
        "0x99d29380a2e37c04e4fe75111b7d410674a6cab3, 'EVM (Ethereum, BSC, Polygon and others)'",
        "bc1q67w36rccwju6pu72gar6e7z38k68k0ppngxc9w, Bitcoin",
        "15soXrE3NJBMkkQhrccXonTT9bpjpPvE67, Bitcoin",
        "TAHEHY7wQncEfQc9gJq5RWX8RfCrvuNbTC, Tron",
        "LcCBQ7fKwTrNf3nM522dcDXWsktbx95fTv, Litecoin",
        "D5hkVKXQvJnw9nEvd36eRipxJgu1ts8ydx, Dogecoin",
        "rEb8TK3gBgk5auZkwc6sHnwrGVJH8DuaLh, XRP Ledger",
        "nano_3t6k35gi95xu6tergt6p69ck76ogmitsa8mnijtpxm9fkcm736xtoncuohr3, Nano",
        "xrb_1111111111111111111111111111111111111111111111111111hifc8npp, Nano",
        "nano_3t6k35gi95xu6tergt6p69ck76ogmitsa8mnijtpxm9fkcm736xtoncuohr, Unknown",
        "962788680555, Unknown",
        "John Smith, Unknown"
    })
    void shouldGuessTheChainFromTheFormat(String address, String chain) {
        assertThat(CryptoAddresses.chain(address)).isEqualTo(chain);
    }

    @Test
    void shouldTellAddressesFromNames() {
        assertThat(CryptoAddresses.looksLikeAddress("TAHEHY7wQncEfQc9gJq5RWX8RfCrvuNbTC")).isTrue();
        assertThat(CryptoAddresses.looksLikeAddress("Vladimir Putin")).isFalse();
        assertThat(CryptoAddresses.looksLikeAddress("Rosneft")).isFalse();
        assertThat(CryptoAddresses.looksLikeAddress(null)).isFalse();
    }
}
