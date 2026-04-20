package io.quarkiverse.libpostal;

import java.util.Map;

/**
 * JNI wrapper for the libpostal C library.
 * Provides address parsing, normalization, and expansion functionality.
 */
public class LibPostal {

    static {
        NativeLibraryLoader.load();
    }

    // --- Setup / Teardown ---

    /**
     * Initialize libpostal with default data directory.
     * Must be called before any other method.
     */
    public static native void setup();

    /**
     * Initialize libpostal with a custom data directory.
     * Must be called before any other method.
     */
    public static native void setup(String dataDir);

    /**
     * Tear down libpostal and free all resources.
     */
    public static native void teardown();

    // --- Address Parsing ---

    /**
     * Parse an address into labeled components using default options.
     *
     * @param address the address string to parse
     * @return a map of label to component value (e.g. "house_number" -> "123")
     */
    public static native Map<String, String> parseAddress(String address);

    /**
     * Parse an address into labeled components with language and country hints.
     *
     * @param address the address string to parse
     * @param language ISO language code hint (e.g. "en"), or null
     * @param country ISO country code hint (e.g. "us"), or null
     * @return a map of label to component value
     */
    public static native Map<String, String> parseAddress(String address, String language, String country);

    // --- Address Expansion ---

    /**
     * Expand an address into normalized variations using default options.
     *
     * @param address the address string to expand
     * @return array of expanded/normalized address strings
     */
    public static native String[] expandAddress(String address);

    /**
     * Expand an address into normalized variations with full control over options.
     *
     * @param address the address string to expand
     * @param languages array of language codes, or null for auto-detect
     * @param latinAscii convert to Latin ASCII
     * @param transliterate transliterate to Latin script
     * @param stripAccents remove accent marks
     * @param decompose Unicode decomposition
     * @param lowercase convert to lowercase
     * @param trimString trim whitespace
     * @param dropParentheticals remove parenthetical content
     * @param replaceNumericHyphens replace hyphens in numbers
     * @param deleteNumericHyphens delete hyphens in numbers
     * @param splitAlphaFromNumeric split alpha/numeric tokens
     * @param replaceWordHyphens replace hyphens between words
     * @param deleteWordHyphens delete hyphens between words
     * @param deleteFinalPeriods remove trailing periods
     * @param deleteAcronymPeriods remove periods in acronyms
     * @param dropEnglishPossessives remove English possessives
     * @param deleteApostrophes remove apostrophes
     * @param expandNumex expand numeric expressions
     * @param romanNumerals expand roman numerals
     * @param addressComponents bitmask of address components to include
     * @return array of expanded/normalized address strings
     */
    public static native String[] expandAddress(String address, String[] languages,
            boolean latinAscii, boolean transliterate, boolean stripAccents,
            boolean decompose, boolean lowercase, boolean trimString,
            boolean dropParentheticals, boolean replaceNumericHyphens,
            boolean deleteNumericHyphens, boolean splitAlphaFromNumeric,
            boolean replaceWordHyphens, boolean deleteWordHyphens,
            boolean deleteFinalPeriods, boolean deleteAcronymPeriods,
            boolean dropEnglishPossessives, boolean deleteApostrophes,
            boolean expandNumex, boolean romanNumerals, int addressComponents);

    // --- Root Address Expansion ---

    /**
     * Expand a root address into normalized variations using default options.
     *
     * @param address the address string to expand
     * @return array of expanded/normalized address strings
     */
    public static native String[] expandRootAddress(String address);

    /**
     * Expand a root address into normalized variations with full control over options.
     * Parameters are identical to {@link #expandAddress(String, String[], boolean, boolean,
     * boolean, boolean, boolean, boolean, boolean, boolean, boolean, boolean, boolean,
     * boolean, boolean, boolean, boolean, boolean, boolean, boolean, int)}.
     */
    public static native String[] expandRootAddress(String address, String[] languages,
            boolean latinAscii, boolean transliterate, boolean stripAccents,
            boolean decompose, boolean lowercase, boolean trimString,
            boolean dropParentheticals, boolean replaceNumericHyphens,
            boolean deleteNumericHyphens, boolean splitAlphaFromNumeric,
            boolean replaceWordHyphens, boolean deleteWordHyphens,
            boolean deleteFinalPeriods, boolean deleteAcronymPeriods,
            boolean dropEnglishPossessives, boolean deleteApostrophes,
            boolean expandNumex, boolean romanNumerals, int addressComponents);

    // --- Address Component Constants ---

    public static final int ADDRESS_NONE = 0;
    public static final int ADDRESS_ANY = 1 << 0;
    public static final int ADDRESS_NAME = 1 << 1;
    public static final int ADDRESS_HOUSE_NUMBER = 1 << 2;
    public static final int ADDRESS_STREET = 1 << 3;
    public static final int ADDRESS_UNIT = 1 << 4;
    public static final int ADDRESS_LEVEL = 1 << 5;
    public static final int ADDRESS_STAIRCASE = 1 << 6;
    public static final int ADDRESS_ENTRANCE = 1 << 7;
    public static final int ADDRESS_CATEGORY = 1 << 8;
    public static final int ADDRESS_NEAR = 1 << 9;
    public static final int ADDRESS_TOPONYM = 1 << 13;
    public static final int ADDRESS_POSTAL_CODE = 1 << 14;
    public static final int ADDRESS_PO_BOX = 1 << 15;
    public static final int ADDRESS_ALL = (1 << 16) - 1;
}
