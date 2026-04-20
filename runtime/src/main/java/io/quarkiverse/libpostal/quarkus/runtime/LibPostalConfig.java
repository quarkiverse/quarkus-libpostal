package io.quarkiverse.libpostal.quarkus.runtime;

import java.util.Optional;

import io.quarkus.runtime.annotations.ConfigPhase;
import io.quarkus.runtime.annotations.ConfigRoot;
import io.smallrye.config.ConfigMapping;

@ConfigMapping(prefix = "quarkus.libpostal")
@ConfigRoot(phase = ConfigPhase.RUN_TIME)
public interface LibPostalConfig {

    /**
     * Path to the libpostal data directory.
     * If not set, libpostal uses its default compiled-in data path.
     */
    Optional<String> dataDir();
}
