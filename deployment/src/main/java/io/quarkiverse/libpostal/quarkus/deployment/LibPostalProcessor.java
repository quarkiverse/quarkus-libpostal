package io.quarkiverse.libpostal.quarkus.deployment;

import io.quarkiverse.libpostal.quarkus.runtime.LibPostalConfig;
import io.quarkiverse.libpostal.quarkus.runtime.LibPostalRecorder;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.annotations.ExecutionTime;
import io.quarkus.deployment.annotations.Record;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.JniRuntimeAccessBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourceBuildItem;
import io.quarkus.deployment.builditem.nativeimage.RuntimeInitializedClassBuildItem;
import io.quarkus.deployment.pkg.builditem.NativeImageRunnerBuildItem;
import io.quarkus.deployment.pkg.steps.NativeOrNativeSourcesBuild;

public class LibPostalProcessor {

    private static final String FEATURE = "libpostal";

    /**
     * Register the extension feature name.
     * Appears in Quarkus startup log: "Installed features: [..., libpostal, ...]"
     */
    @BuildStep
    FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    /**
     * Configure native image for JNI.
     * Only runs during native image builds (-Dnative).
     */
    @BuildStep(onlyIf = NativeOrNativeSourcesBuild.class)
    void configureNativeImage(
            BuildProducer<RuntimeInitializedClassBuildItem> runtimeInitializedClasses,
            BuildProducer<NativeImageResourceBuildItem> nativeImageResources,
            BuildProducer<JniRuntimeAccessBuildItem> jniRuntimeAccess,
            NativeImageRunnerBuildItem nativeImageRunner) {

        // --- A) Include the correct native library binary in the native image ---
        String resourcePath;
        if (nativeImageRunner.isContainerBuild()) {
            resourcePath = NativeLibraryUtil.getNativeResourcePath(
                    NativeLibraryUtil.OS.LINUX, NativeLibraryUtil.Arch.X86_64);
        } else {
            resourcePath = NativeLibraryUtil.getNativeResourcePath(
                    NativeLibraryUtil.OS.getCurrent(), NativeLibraryUtil.Arch.getCurrent());
        }
        // NativeImageResourceBuildItem expects paths WITHOUT leading slash
        if (resourcePath.startsWith("/")) {
            resourcePath = resourcePath.substring(1);
        }
        nativeImageResources.produce(new NativeImageResourceBuildItem(resourcePath));

        // --- B) Defer class initialization to runtime ---
        // Classes that load native libraries in their static initializers MUST be
        // initialized at runtime, not at build time.

        // NativeLibraryLoader and its inner holder classes
        runtimeInitializedClasses.produce(
                new RuntimeInitializedClassBuildItem("io.quarkiverse.libpostal.NativeLibraryLoader"));
        runtimeInitializedClasses.produce(
                new RuntimeInitializedClassBuildItem("io.quarkiverse.libpostal.NativeLibraryLoader$LocalLoader"));
        runtimeInitializedClasses.produce(
                new RuntimeInitializedClassBuildItem("io.quarkiverse.libpostal.NativeLibraryLoader$LocalLoader$Holder"));

        // LibPostal has a static { NativeLibraryLoader.load(); } block
        runtimeInitializedClasses.produce(
                new RuntimeInitializedClassBuildItem("io.quarkiverse.libpostal.LibPostal"));

        // --- C) Register JNI-accessible classes ---
        // The postal4j_jni.c code uses FindClass() for HashMap, String, and RuntimeException
        // from native code, so these must be registered for JNI access in native mode.
        jniRuntimeAccess.produce(new JniRuntimeAccessBuildItem(
                true, // constructors accessible
                true, // methods accessible
                true, // fields accessible
                "java.util.HashMap",
                "java.lang.String",
                "java.lang.RuntimeException"));
    }

    /**
     * Load the JNI bridge library and initialize libpostal at application startup.
     * This runs in BOTH JVM and native modes.
     */
    @BuildStep
    @Record(ExecutionTime.RUNTIME_INIT)
    void loadLibrary(LibPostalRecorder recorder, LibPostalConfig config) {
        recorder.loadLibrary();
        recorder.initializeLibPostal(config);
    }
}
