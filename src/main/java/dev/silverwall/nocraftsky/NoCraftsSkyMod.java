package dev.silverwall.nocraftsky;

import dev.silverwall.nocraftsky.config.NoCraftsSkyConfig;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NoCraftsSkyMod implements ModInitializer {

    public static final String MOD_ID = "nocraftsky";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        NoCraftsSkyConfig config = NoCraftsSkyConfig.getInstance();
        LOGGER.info("[NoCraftsSky] Config loaded: {}", config);
    }
}
