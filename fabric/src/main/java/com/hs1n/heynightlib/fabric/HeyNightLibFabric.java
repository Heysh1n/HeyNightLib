package com.hs1n.heynightlib.fabric;

import com.hs1n.heynightlib.HeyNightLib;
import net.fabricmc.api.ModInitializer;

public final class HeyNightLibFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        HeyNightLib.init();
    }
}
