package io.quarkiverse.libpostal;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.logging.Logger;

/**
 * Platform-aware native library loader for postal4j_jni.
 * <p>
 * Extracts the correct platform-specific JNI bridge library from the JAR
 * and loads it via System.load(). The JNI bridge dynamically links to
 * system-installed libpostal at runtime.
 */
public class NativeLibraryLoader {

    private static final Logger logger = Logger.getLogger(NativeLibraryLoader.class.getName());

    public static final String NATIVE_LIBRARY_NAME = "postal4j_jni";

    public enum OS {
        LINUX("linux"),
        OSX("osx"),
        WINDOWS("windows");

        private final String resourceDir;

        OS(String resourceDir) {
            this.resourceDir = resourceDir;
        }

        public String getResourceDir() {
            return resourceDir;
        }

        public static OS getCurrent() {
            String osName = System.getProperty("os.name").toLowerCase();
            if (osName.contains("linux"))
                return LINUX;
            if (osName.contains("mac"))
                return OSX;
            if (osName.contains("windows"))
                return WINDOWS;
            throw new UnsupportedOperationException("Unsupported OS: " + osName);
        }
    }

    public enum Arch {
        X86_64("x86_64", "amd64", "x86_64"),
        AARCH64("aarch64", "aarch64", "arm64");

        private final String resourceDir;
        private final String[] patterns;

        Arch(String resourceDir, String... patterns) {
            this.resourceDir = resourceDir;
            this.patterns = patterns;
        }

        public String getResourceDir() {
            return resourceDir;
        }

        public static Arch getCurrent() {
            String osArch = System.getProperty("os.arch").toLowerCase();
            for (Arch arch : values()) {
                for (String pattern : arch.patterns) {
                    if (osArch.equals(pattern))
                        return arch;
                }
            }
            throw new UnsupportedOperationException("Unsupported architecture: " + osArch);
        }
    }

    /**
     * Initialization-on-demand holder for thread-safe singleton loading.
     * <p>
     * CRITICAL for Quarkus native mode: this class and its Holder inner class
     * must be registered as RuntimeInitializedClassBuildItem.
     */
    private static class LocalLoader {

        private static class Holder {
            private static final LocalLoader INSTANCE = new LocalLoader();
        }

        static LocalLoader getInstance() {
            return Holder.INSTANCE;
        }

        LocalLoader() {
            try {
                Path nativeLib = extractNativeBinary();
                System.load(nativeLib.toAbsolutePath().toString());
                logger.info("Loaded native library: " + nativeLib);
            } catch (IOException e) {
                throw new RuntimeException("Failed to load native library", e);
            }
        }
    }

    /**
     * Loads the native JNI bridge library by extracting from JAR resources.
     * Safe to call multiple times; only loads once per classloader.
     */
    public static void load() {
        LocalLoader.getInstance();
    }

    /**
     * For backward compatibility with the old API.
     */
    public static void load(String libraryName) {
        load();
    }

    /**
     * Returns the classpath resource path for the native library on the current platform.
     */
    public static String getNativeResourcePath() {
        return getNativeResourcePath(OS.getCurrent(), Arch.getCurrent());
    }

    /**
     * Returns the classpath resource path for the native library on the specified platform.
     */
    public static String getNativeResourcePath(OS os, Arch arch) {
        String libName;
        switch (os) {
            case LINUX:
                libName = "lib" + NATIVE_LIBRARY_NAME + ".so";
                break;
            case OSX:
                libName = "lib" + NATIVE_LIBRARY_NAME + ".dylib";
                break;
            case WINDOWS:
                libName = NATIVE_LIBRARY_NAME + ".dll";
                break;
            default:
                throw new UnsupportedOperationException("Unsupported OS: " + os);
        }
        return "/io/quarkiverse/libpostal/native/" + os.resourceDir + "/" + arch.resourceDir + "/" + libName;
    }

    private static Path extractNativeBinary() throws IOException {
        String resourcePath = getNativeResourcePath();
        try (InputStream is = NativeLibraryLoader.class.getResourceAsStream(resourcePath)) {
            if (is == null) {
                throw new FileNotFoundException("Native library not found in JAR: " + resourcePath);
            }

            Path tempDir = Files.createTempDirectory("postal4j_");
            if (!System.getProperty("os.name").toLowerCase().contains("windows")) {
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    try {
                        Files.walk(tempDir)
                                .sorted(Comparator.reverseOrder())
                                .map(Path::toFile)
                                .forEach(File::delete);
                    } catch (IOException ignored) {
                    }
                }));
            }

            String fileName = resourcePath.substring(resourcePath.lastIndexOf('/') + 1);
            Path tempFile = tempDir.resolve(fileName);
            Files.copy(is, tempFile, StandardCopyOption.REPLACE_EXISTING);

            return tempFile;
        }
    }
}
