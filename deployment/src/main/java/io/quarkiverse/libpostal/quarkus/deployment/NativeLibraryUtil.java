package io.quarkiverse.libpostal.quarkus.deployment;

/**
 * Build-time utility for determining native library resource paths.
 * <p>
 * Mirrors the logic in NativeLibraryLoader but is safe to call during
 * Quarkus augmentation (build time) without triggering class initialization
 * of the runtime loader.
 */
public class NativeLibraryUtil {

    private static final String NATIVE_LIBRARY_NAME = "postal4j_jni";

    public enum OS {
        LINUX("linux"),
        OSX("osx"),
        WINDOWS("windows");

        private final String dir;

        OS(String dir) {
            this.dir = dir;
        }

        public static OS getCurrent() {
            String name = System.getProperty("os.name").toLowerCase();
            if (name.contains("linux"))
                return LINUX;
            if (name.contains("mac"))
                return OSX;
            if (name.contains("windows"))
                return WINDOWS;
            throw new UnsupportedOperationException("Unsupported OS: " + name);
        }
    }

    public enum Arch {
        X86_64("x86_64"),
        AARCH64("aarch64");

        private final String dir;

        Arch(String dir) {
            this.dir = dir;
        }

        public static Arch getCurrent() {
            String arch = System.getProperty("os.arch").toLowerCase();
            if (arch.equals("amd64") || arch.equals("x86_64"))
                return X86_64;
            if (arch.equals("aarch64") || arch.equals("arm64"))
                return AARCH64;
            throw new UnsupportedOperationException("Unsupported arch: " + arch);
        }
    }

    /**
     * Returns the classpath resource path (with leading slash) for the given platform.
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
        return "/io/quarkiverse/libpostal/native/" + os.dir + "/" + arch.dir + "/" + libName;
    }
}
