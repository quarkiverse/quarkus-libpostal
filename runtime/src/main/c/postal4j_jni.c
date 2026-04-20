/*
 * postal4j_jni.c
 * JNI bindings implementation for libpostal
 * Package: io.quarkiverse.libpostal
 */

#include "postal4j_jni.h"
#include <stdlib.h>
#include <string.h>

// Forward declarations for helper functions
void throwException(JNIEnv *env, const char *message);
jobject parseAddressWithOptions(JNIEnv *env, char* address, libpostal_address_parser_options_t* options);
jobjectArray expandAddressWithOptions(JNIEnv *env, char* address, libpostal_normalize_options_t* options);
jobjectArray expandRootAddressWithOptions(JNIEnv *env, char* address, libpostal_normalize_options_t* options);
void updateNormalizeOptions(JNIEnv *env, libpostal_normalize_options_t* options, jobjectArray languages, jboolean latinAscii, jboolean transliterate,
    jboolean stripAccents, jboolean decompose, jboolean lowercase, jboolean trimString, jboolean dropParentheticals, jboolean replaceNumericHyphens,
    jboolean deleteNumericHyphens, jboolean splitAlphaFromNumeric, jboolean replaceWordHyphens, jboolean deleteWordHyphens,
    jboolean deleteFinalPeriods, jboolean deleteAcronymPeriods, jboolean dropEnglishPossessives, jboolean deleteApostrophes, jboolean expandNumex,
    jboolean romanNumerals, jint addressComponents);
void cleanupNormalizeOptions(libpostal_normalize_options_t* options);
jobjectArray createResultArray(JNIEnv *env, char** expansions, size_t numExpansions);

// Cached values for the class and method IDs
static jclass hashMapClass;
static jmethodID hashMapInit;
static jmethodID hashMapPut;
static jclass stringClass;
static jclass exceptionClass;
volatile int initialized = 0;

void initialize(JNIEnv* env) {
    jclass local = (*env)->FindClass(env, "java/lang/RuntimeException");
    exceptionClass = (*env)->NewGlobalRef(env, local);
    (*env)->DeleteLocalRef(env, local);

    // initialize the cached values, first the hash map class
    jclass localHashMapClass = (*env)->FindClass(env, "java/util/HashMap");

    // Create a Global Reference so it survives the end of this function
    hashMapClass = (jclass)(*env)->NewGlobalRef(env, localHashMapClass);
    (*env)->DeleteLocalRef(env, localHashMapClass);

    // Get Method IDs (these don't need GlobalRefs)
    hashMapInit = (*env)->GetMethodID(env, hashMapClass, "<init>", "()V");
    hashMapPut = (*env)->GetMethodID(env, hashMapClass, "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;");

    // Find the String class
    jclass localStringClass = (*env)->FindClass(env, "java/lang/String");

    // Create a Global Reference so it survives the end of this function
    stringClass = (jclass)(*env)->NewGlobalRef(env, localStringClass);
    (*env)->DeleteLocalRef(env, localStringClass);
}

void cleanup(JNIEnv* env) {
    // if we initialized libpostal, be sure to tear it down before unloading the library
    if (initialized) {
        // clear the flag to prevent multiple teardowns
        initialized = 0;

        libpostal_teardown_language_classifier();
        libpostal_teardown_parser();
        libpostal_teardown();
    }

    if (exceptionClass) {
        (*env)->DeleteGlobalRef(env, exceptionClass);
        exceptionClass = NULL;
    }
    if (hashMapClass) {
        (*env)->DeleteGlobalRef(env, hashMapClass);
        hashMapClass = NULL;
    }
    if (stringClass) {
        (*env)->DeleteGlobalRef(env, stringClass);
        stringClass = NULL;
    }

    // set to nulls so we don't try to use or delete them again.
    hashMapInit = NULL;
    hashMapPut = NULL;
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    setup
 * Signature: ()V
 */
JNIEXPORT void JNICALL Java_io_quarkiverse_libpostal_LibPostal_setup__
  (JNIEnv *env, jclass cls) {

    initialize(env);

    if (initialized) {
        throwException(env, "LibPostal already initialized");
        return;
    }

    // initialize libpostal first
    if (!libpostal_setup()) {
        throwException(env, "Error initializing libpostal");
        return;
    }

    // next initialize the parser
    if (!libpostal_setup_parser()) {
        throwException(env, "Error initializing libpostal parser");
        libpostal_teardown();
        return;
    }

    // finally initialize the language classifier
    if (!libpostal_setup_language_classifier()) {
        throwException(env, "Error initializing libpostal language classifier");
        libpostal_teardown_parser();
        libpostal_teardown();
        return;
    }

    // set initialized successfully
    initialized = 1;
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    setup
 * Signature: (Ljava/lang/String;)V
 */
JNIEXPORT void JNICALL Java_io_quarkiverse_libpostal_LibPostal_setup__Ljava_lang_String_2
  (JNIEnv *env, jclass cls, jstring dataDir) {

    initialize(env);

    if (initialized) {
        throwException(env, "LibPostal already initialized");
        return;
    }

    // extract the data directory from the JNI string
    const char *dataDirStr = (*env)->GetStringUTFChars(env, dataDir, NULL);

    if (dataDirStr == NULL) {
        throwException(env, "Error extracting data directory");
        return;
    }

    // initialize libpostal with the data directory
    if (!libpostal_setup_datadir((char*)dataDirStr)) {
        throwException(env, "Error initializing libpostal with data directory");
        (*env)->ReleaseStringUTFChars(env, dataDir, dataDirStr);
        return;
    }

    // initialize the parser with the data directory
    if (!libpostal_setup_parser_datadir((char*)dataDirStr)) {
        throwException(env, "Error initializing libpostal parser with data directory");
        (*env)->ReleaseStringUTFChars(env, dataDir, dataDirStr);
        libpostal_teardown();
        return;
    }

    // initialize the language classifier with the data directory
    if (!libpostal_setup_language_classifier_datadir((char*)dataDirStr)) {
        throwException(env, "Error initializing libpostal language classifier with data directory");
        (*env)->ReleaseStringUTFChars(env, dataDir, dataDirStr);
        libpostal_teardown_parser();
        libpostal_teardown();
        return;
    }

    // free the data directory string
    (*env)->ReleaseStringUTFChars(env, dataDir, dataDirStr);

    // set initialized successfully
    initialized = 1;
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    teardown
 * Signature: ()V
 */
JNIEXPORT void JNICALL Java_io_quarkiverse_libpostal_LibPostal_teardown
  (JNIEnv *env, jclass cls) {

    if (initialized) {
        // clear the flag to prevent multiple teardowns
        initialized = 0;

        // reverse order teardown of the modules
        libpostal_teardown_language_classifier();
        libpostal_teardown_parser();
        libpostal_teardown();

        cleanup(env);
    }
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    parseAddress
 * Signature: (Ljava/lang/String;)Ljava/util/Map;
 */
JNIEXPORT jobject JNICALL Java_io_quarkiverse_libpostal_LibPostal_parseAddress__Ljava_lang_String_2
  (JNIEnv *env, jclass cls, jstring jaddress) {

    if (!initialized) {
        throwException(env, "LibPostal not initialized - call setup() first");
        return NULL;
    }

    // extract the address from the JNI string
    const char *address = (*env)->GetStringUTFChars(env, jaddress, 0);

    // check if the address is null
    if (address == NULL) {
        throwException(env, "Error extracting address");
        return NULL;
    }

    // initialize the address parser options
    libpostal_address_parser_options_t options = libpostal_get_address_parser_default_options();

    jobject resultMap = parseAddressWithOptions(env, (char*)address, &options);

    // free the address string
    (*env)->ReleaseStringUTFChars(env, jaddress, address);

    // return the result map
    return resultMap;
}

/*
 * Helper function to parse an address with options
 */
jobject parseAddressWithOptions(JNIEnv *env, char* address, libpostal_address_parser_options_t* options) {
    // parse the address
    libpostal_address_parser_response_t *response = libpostal_parse_address(address, *options);

    if (response == NULL) {
        throwException(env, "Error parsing address");
        return NULL;
    }

    // Create HashMap<String, String> directly that we will return to the caller
    jobject resultMap = (*env)->NewObject(env, hashMapClass, hashMapInit);

    if (resultMap == NULL) {
        throwException(env, "Error creating result map");
        libpostal_address_parser_response_destroy(response);
        return NULL;
    }

    // populate the hash map with the address components
    for (size_t i = 0; i < response->num_components; i++) {
        // create new strings for the label and value
        jstring jlabel = (*env)->NewStringUTF(env, response->labels[i]);
        jstring jvalue = (*env)->NewStringUTF(env, response->components[i]);

        // put the label and value into the hash map
        (*env)->CallObjectMethod(env, resultMap, hashMapPut, jlabel, jvalue);

        // Clean up the local table pointers immediately
        (*env)->DeleteLocalRef(env, jlabel);
        (*env)->DeleteLocalRef(env, jvalue);
    }

    // done with the response
    libpostal_address_parser_response_destroy(response);

    // return the result map
    return resultMap;
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    parseAddress
 * Signature: (Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/util/Map;
 */
JNIEXPORT jobject JNICALL Java_io_quarkiverse_libpostal_LibPostal_parseAddress__Ljava_lang_String_2Ljava_lang_String_2Ljava_lang_String_2
  (JNIEnv *env, jclass cls, jstring jaddress, jstring jlanguage, jstring jcountry) {

    if (!initialized) {
        throwException(env, "LibPostal not initialized - call setup() first");
        return NULL;
    }

    // extract the address from the JNI string
    const char *address = (*env)->GetStringUTFChars(env, jaddress, 0);

    // check if the address is null
    if (address == NULL) {
        throwException(env, "Error extracting address");
        return NULL;
    }

    // extract language and country
    const char *language = (jlanguage != NULL ? (*env)->GetStringUTFChars(env, jlanguage, NULL) : NULL);
    const char *country = (jcountry != NULL ? (*env)->GetStringUTFChars(env, jcountry, NULL) : NULL);

    // create options struct with the language and country
    libpostal_address_parser_options_t options = libpostal_get_address_parser_default_options();

    options.language = (char*)language;
    options.country = (char*)country;

    // parse the address
    jobject resultMap = parseAddressWithOptions(env, (char*)address, &options);

    // free the strings
    if (language != NULL) {
        (*env)->ReleaseStringUTFChars(env, jlanguage, language);
    }
    if (country != NULL) {
        (*env)->ReleaseStringUTFChars(env, jcountry, country);
    }
    (*env)->ReleaseStringUTFChars(env, jaddress, address);

    // return the result map
    return resultMap;
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    expandAddress
 * Signature: (Ljava/lang/String;)[Ljava/lang/String;
 */
JNIEXPORT jobjectArray JNICALL Java_io_quarkiverse_libpostal_LibPostal_expandAddress__Ljava_lang_String_2
  (JNIEnv *env, jclass cls, jstring jaddress) {

    if (!initialized) {
        throwException(env, "LibPostal not initialized - call setup() first");
        return NULL;
    }

    // extract the address from the JNI string
    const char *address = (*env)->GetStringUTFChars(env, jaddress, 0);

    // check if the address is null
    if (address == NULL) {
        throwException(env, "Error extracting address");
        return NULL;
    }

    // get the default normalize options
    libpostal_normalize_options_t options = libpostal_get_default_options();

    // expand the address
    jobjectArray resultArray = expandAddressWithOptions(env, (char*)address, &options);

    // free the address string
    (*env)->ReleaseStringUTFChars(env, jaddress, address);

    // return the result array
    return resultArray;
}

/*
 * Helper function to expand an address with options
 */
jobjectArray expandAddressWithOptions(JNIEnv *env, char* address, libpostal_normalize_options_t* options) {
    // expand the address
    size_t numExpansions;
    char **expansions = libpostal_expand_address(address, *options, &numExpansions);

    if (expansions == NULL) {
        throwException(env, "Error expanding address");
        return NULL;
    }

    return createResultArray(env, expansions, numExpansions);
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    expandAddress
 * Signature: (Ljava/lang/String;[Ljava/lang/String;ZZZZZZZZZZZZZZZZZZI)[Ljava/lang/String;
 */
JNIEXPORT jobjectArray JNICALL Java_io_quarkiverse_libpostal_LibPostal_expandAddress__Ljava_lang_String_2_3Ljava_lang_String_2ZZZZZZZZZZZZZZZZZZI
  (JNIEnv *env, jclass cls, jstring jaddress, jobjectArray languages,
   jboolean latinAscii, jboolean transliterate, jboolean stripAccents,
   jboolean decompose, jboolean lowercase, jboolean trimString,
   jboolean dropParentheticals, jboolean replaceNumericHyphens,
   jboolean deleteNumericHyphens, jboolean splitAlphaFromNumeric,
   jboolean replaceWordHyphens, jboolean deleteWordHyphens,
   jboolean deleteFinalPeriods, jboolean deleteAcronymPeriods,
   jboolean dropEnglishPossessives, jboolean deleteApostrophes,
   jboolean expandNumex, jboolean romanNumerals, jint addressComponents) {

    if (!initialized) {
        throwException(env, "LibPostal not initialized - call setup() first");
        return NULL;
    }

    // extract the address from the JNI string
    const char *address = (*env)->GetStringUTFChars(env, jaddress, 0);

    // check if the address is null
    if (address == NULL) {
        throwException(env, "Error extracting address");
        return NULL;
    }

    // create the normalize options struct
    libpostal_normalize_options_t options = libpostal_get_default_options();

    updateNormalizeOptions(env, &options, languages, latinAscii, transliterate, stripAccents, decompose, lowercase, trimString,
        dropParentheticals, replaceNumericHyphens, deleteNumericHyphens, splitAlphaFromNumeric, replaceWordHyphens, deleteWordHyphens, deleteFinalPeriods,
        deleteAcronymPeriods, dropEnglishPossessives, deleteApostrophes, expandNumex, romanNumerals, addressComponents);

    // expand the address
    jobjectArray resultArray = expandAddressWithOptions(env, (char*)address, &options);

    // free the normalize options
    cleanupNormalizeOptions(&options);

    // free the address string
    (*env)->ReleaseStringUTFChars(env, jaddress, address);

    // return the result array
    return resultArray;
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    expandRootAddress
 * Signature: (Ljava/lang/String;)[Ljava/lang/String;
 */
JNIEXPORT jobjectArray JNICALL Java_io_quarkiverse_libpostal_LibPostal_expandRootAddress__Ljava_lang_String_2
  (JNIEnv *env, jclass cls, jstring jaddress) {

    if (!initialized) {
        throwException(env, "LibPostal not initialized - call setup() first");
        return NULL;
    }

    // extract the address from the JNI string
    const char *address = (*env)->GetStringUTFChars(env, jaddress, 0);

    // check if the address is null
    if (address == NULL) {
        throwException(env, "Error extracting address");
        return NULL;
    }

    // get the default normalize options
    libpostal_normalize_options_t options = libpostal_get_default_options();

    // expand the address
    jobjectArray resultArray = expandRootAddressWithOptions(env, (char*)address, &options);

    // free the address string
    (*env)->ReleaseStringUTFChars(env, jaddress, address);

    // return the result array
    return resultArray;
}

/*
 * Helper function to expand a root address with options
 */
jobjectArray expandRootAddressWithOptions(JNIEnv *env, char* address, libpostal_normalize_options_t* options) {
    // expand the address
    size_t numExpansions;
    char **expansions = libpostal_expand_address_root(address, *options, &numExpansions);

    if (expansions == NULL) {
        throwException(env, "Error expanding root address");
        return NULL;
    }

    return createResultArray(env, expansions, numExpansions);
}

/*
 * Helper function to create a result array
 */
jobjectArray createResultArray(JNIEnv *env, char** expansions, size_t numExpansions) {
    // create the result array
    jobjectArray resultArray = (*env)->NewObjectArray(env, numExpansions, stringClass, NULL);

    if (resultArray == NULL) {
        throwException(env, "Error creating result array");
        libpostal_expansion_array_destroy(expansions, numExpansions);
        return NULL;
    }

    // populate the result array
    for (size_t i = 0; i < numExpansions; i++) {
        // create new string for the expansion
        jstring jexpansion = (*env)->NewStringUTF(env, expansions[i]);

        if (jexpansion == NULL) {
            throwException(env, "Error creating expansion string");
            (*env)->DeleteLocalRef(env, resultArray);
            libpostal_expansion_array_destroy(expansions, numExpansions);
            return NULL;
        }

        // set the expansion in the result array
        (*env)->SetObjectArrayElement(env, resultArray, i, jexpansion);

        // We can safely release the local reference now
        (*env)->DeleteLocalRef(env, jexpansion);
    }

    // done with the expansions
    libpostal_expansion_array_destroy(expansions, numExpansions);

    // return the result array
    return resultArray;
}

/*
 * Class:     io_quarkiverse_libpostal_LibPostal
 * Method:    expandRootAddress
 * Signature: (Ljava/lang/String;[Ljava/lang/String;ZZZZZZZZZZZZZZZZZZI)[Ljava/lang/String;
 */
JNIEXPORT jobjectArray JNICALL Java_io_quarkiverse_libpostal_LibPostal_expandRootAddress__Ljava_lang_String_2_3Ljava_lang_String_2ZZZZZZZZZZZZZZZZZZI
  (JNIEnv *env, jclass cls, jstring jaddress, jobjectArray languages,
   jboolean latinAscii, jboolean transliterate, jboolean stripAccents,
   jboolean decompose, jboolean lowercase, jboolean trimString,
   jboolean dropParentheticals, jboolean replaceNumericHyphens,
   jboolean deleteNumericHyphens, jboolean splitAlphaFromNumeric,
   jboolean replaceWordHyphens, jboolean deleteWordHyphens,
   jboolean deleteFinalPeriods, jboolean deleteAcronymPeriods,
   jboolean dropEnglishPossessives, jboolean deleteApostrophes,
   jboolean expandNumex, jboolean romanNumerals, jint addressComponents) {

    if (!initialized) {
        throwException(env, "LibPostal not initialized - call setup() first");
        return NULL;
    }

    // extract the address from the JNI string
    const char *address = (*env)->GetStringUTFChars(env, jaddress, 0);

    // check if the address is null
    if (address == NULL) {
        throwException(env, "Error extracting address");
        return NULL;
    }

    // create the normalize options
    libpostal_normalize_options_t options = libpostal_get_default_options();

    updateNormalizeOptions(env, &options, languages, latinAscii, transliterate, stripAccents, decompose, lowercase, trimString,
        dropParentheticals, replaceNumericHyphens, deleteNumericHyphens, splitAlphaFromNumeric, replaceWordHyphens, deleteWordHyphens, deleteFinalPeriods,
        deleteAcronymPeriods, dropEnglishPossessives, deleteApostrophes, expandNumex, romanNumerals, addressComponents);

    // expand the address
    jobjectArray resultArray = expandRootAddressWithOptions(env, (char*)address, &options);

    // free the address string
    (*env)->ReleaseStringUTFChars(env, jaddress, address);

    // free the normalize options
    cleanupNormalizeOptions(&options);

    // return the result array
    return resultArray;
}

/*
 * Helper function to update normalize options from JNI parameters
 */
void updateNormalizeOptions(JNIEnv *env, libpostal_normalize_options_t* options, jobjectArray languages, jboolean latinAscii, jboolean transliterate, jboolean stripAccents,
    jboolean decompose, jboolean lowercase, jboolean trimString, jboolean dropParentheticals, jboolean replaceNumericHyphens, jboolean deleteNumericHyphens,
    jboolean splitAlphaFromNumeric, jboolean replaceWordHyphens, jboolean deleteWordHyphens, jboolean deleteFinalPeriods, jboolean deleteAcronymPeriods,
    jboolean dropEnglishPossessives, jboolean deleteApostrophes, jboolean expandNumex, jboolean romanNumerals, jint addressComponents) {

    if (languages != NULL) {
        // set the languages
        options->num_languages = (*env)->GetArrayLength(env, languages);

        if (options->num_languages > 0) {
            // allocate memory for the languages
            char** c_languages = malloc(options->num_languages * sizeof(char*));

            // populate the languages
            for (int i = 0; i < options->num_languages; i++) {
                // get the language from the JNI array
                jstring jlang = (*env)->GetObjectArrayElement(env, languages, i);

                // convert the language to a UTF-8 string
                const char* lang_utf = (*env)->GetStringUTFChars(env, jlang, NULL);

                // make a copy of the language
                c_languages[i] = strdup(lang_utf);

                // release the language string
                (*env)->ReleaseStringUTFChars(env, jlang, lang_utf);
                (*env)->DeleteLocalRef(env, jlang);
            }

            // set the languages in the options struct
            options->languages = c_languages;
        }
        else {
            options->num_languages = 0;
            options->languages = NULL;
        }
    } else {
        options->num_languages = 0;
        options->languages = NULL;
    }

    // set the other options
    options->latin_ascii = latinAscii;
    options->transliterate = transliterate;
    options->strip_accents = stripAccents;
    options->decompose = decompose;
    options->lowercase = lowercase;
    options->trim_string = trimString;
    options->drop_parentheticals = dropParentheticals;
    options->replace_numeric_hyphens = replaceNumericHyphens;
    options->delete_numeric_hyphens = deleteNumericHyphens;
    options->split_alpha_from_numeric = splitAlphaFromNumeric;
    options->replace_word_hyphens = replaceWordHyphens;
    options->delete_word_hyphens = deleteWordHyphens;
    options->delete_final_periods = deleteFinalPeriods;
    options->delete_acronym_periods = deleteAcronymPeriods;
    options->drop_english_possessives = dropEnglishPossessives;
    options->delete_apostrophes = deleteApostrophes;
    options->expand_numex = expandNumex;
    options->roman_numerals = romanNumerals;
    options->address_components = addressComponents;
}

/*
 * Helper function to free a normalize options struct
 */
void cleanupNormalizeOptions(libpostal_normalize_options_t* options) {
    if (options == NULL) {
        return;
    }

    if (options->num_languages > 0) {
        // free the languages
        for (int i = 0; i < options->num_languages; i++) {
            free(options->languages[i]);
        }
        free(options->languages);
    }
}

/*
 * Helper function to throw an exception
 */
void throwException(JNIEnv *env, const char *message) {
    (*env)->ThrowNew(env, exceptionClass, message);
}
