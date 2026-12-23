package dev.sieve.core.crypto;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalises digital currency addresses so that a wallet address can be looked up exactly, and
 * guesses the chain an address belongs to from its format.
 *
 * <p>Normalisation is per address format, because case matters in some and not in others:
 * Ethereum-style {@code 0x} addresses and bech32 addresses ({@code bc1...}, {@code ltc1...}) are
 * case-insensitive and are lowercased, while base58 addresses (legacy Bitcoin, Tron, Litecoin, XRP
 * and most others) are case-sensitive and keep their case. Whitespace and a URI scheme such as
 * {@code bitcoin:} are removed. Exchange deposit addresses that need a tag or memo keep the tag as
 * part of the value, so the shared deposit address alone does not match one customer's account.
 */
public final class CryptoAddresses {

    private static final Pattern EVM = Pattern.compile("(?i)0x[0-9a-f]{40}");
    private static final Pattern BECH32 = Pattern.compile("(?i)[a-z]{1,10}1[ac-hj-np-z02-9]{6,90}");
    private static final Pattern BTC_BASE58 = Pattern.compile("[13][1-9A-HJ-NP-Za-km-z]{25,34}");
    private static final Pattern TRON = Pattern.compile("T[1-9A-HJ-NP-Za-km-z]{33}");
    private static final Pattern LTC_BASE58 = Pattern.compile("[LM][1-9A-HJ-NP-Za-km-z]{26,33}");
    private static final Pattern XRP = Pattern.compile("r[1-9A-HJ-NP-Za-km-z]{24,34}");
    private static final Pattern DOGE = Pattern.compile("D[1-9A-HJ-NP-Za-km-z]{33}");
    private static final Pattern MONERO = Pattern.compile("[48][1-9A-HJ-NP-Za-km-z]{94}");
    private static final Pattern NANO = Pattern.compile("(?:nano|xrb)_[13][13-9a-km-uw-z]{59}");
    private static final Pattern SCHEME = Pattern.compile("(?i)^[a-z]+:(?!//)");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private CryptoAddresses() {}

    /**
     * Returns the form of an address used for exact lookup.
     *
     * @param address the address as written, may be {@code null}
     * @return the normalised address, or an empty string when there is none
     */
    public static String normalize(String address) {
        if (address == null) {
            return "";
        }
        String a = address.strip();
        int tag = a.indexOf('(');
        String base = tag < 0 ? a : a.substring(0, tag).strip();
        String rest = tag < 0 ? "" : a.substring(tag);
        base = SCHEME.matcher(base).replaceFirst("");
        int query = base.indexOf('?');
        if (query >= 0) {
            base = base.substring(0, query);
        }
        base = WHITESPACE.matcher(base).replaceAll("");
        if (EVM.matcher(base).matches() || isBech32(base)) {
            base = base.toLowerCase(Locale.ROOT);
        }
        rest = WHITESPACE.matcher(rest).replaceAll(" ").toLowerCase(Locale.ROOT);
        return rest.isEmpty() ? base : base + " " + rest;
    }

    /**
     * Guesses the chain from the address format. Formats overlap (an Ethereum-style address is
     * valid on every EVM chain), so this is a hint for display, not a fact about the wallet.
     *
     * @param address the address, may be {@code null}
     * @return a short chain name, or {@code "Unknown"}
     */
    public static String chain(String address) {
        String a = normalize(address);
        int space = a.indexOf(' ');
        if (space >= 0) {
            a = a.substring(0, space);
        }
        if (EVM.matcher(a).matches()) {
            return "EVM (Ethereum, BSC, Polygon and others)";
        }
        if (a.startsWith("bc1") && isBech32(a)) {
            return "Bitcoin";
        }
        if (a.startsWith("ltc1") && isBech32(a)) {
            return "Litecoin";
        }
        if (BTC_BASE58.matcher(a).matches()) {
            return "Bitcoin";
        }
        if (TRON.matcher(a).matches()) {
            return "Tron";
        }
        if (LTC_BASE58.matcher(a).matches()) {
            return "Litecoin";
        }
        if (DOGE.matcher(a).matches()) {
            return "Dogecoin";
        }
        if (XRP.matcher(a).matches()) {
            return "XRP Ledger";
        }
        if (MONERO.matcher(a).matches()) {
            return "Monero";
        }
        if (NANO.matcher(a).matches()) {
            return "Nano";
        }
        return "Unknown";
    }

    /**
     * Tells whether a search term looks like a wallet address rather than a name: one token, no
     * spaces, of a known address format.
     *
     * @param text the search term, may be {@code null}
     * @return {@code true} when it has a known address format
     */
    public static boolean looksLikeAddress(String text) {
        if (text == null || text.isBlank() || WHITESPACE.matcher(text.strip()).find()) {
            return false;
        }
        return !"Unknown".equals(chain(text));
    }

    private static boolean isBech32(String a) {
        return BECH32.matcher(a).matches()
                && (a.equals(a.toLowerCase(Locale.ROOT)) || a.equals(a.toUpperCase(Locale.ROOT)));
    }
}
