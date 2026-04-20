package io.quarkiverse.libpostal.quarkus.runtime;

import io.quarkiverse.libpostal.LibPostal;
import io.quarkiverse.libpostal.NativeLibraryLoader;
import io.quarkus.runtime.annotations.Recorder;

/**
 * Quarkus recorder that loads the native JNI library and initializes libpostal
 * during application startup.
 * <p>
 * Called by the deployment processor at RUNTIME_INIT phase.
 */
@Recorder
public class LibPostalRecorder {

    public void loadLibrary() {
        NativeLibraryLoader.load();
    }

    public void initializeLibPostal(LibPostalConfig config) {
        if (config.dataDir().isPresent()) {
            LibPostal.setup(config.dataDir().get());
        } else {
            LibPostal.setup();
        }
    }
}
