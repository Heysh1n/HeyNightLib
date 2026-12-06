package com.hs1n.heynightlib;

import com.hs1n.heynightlib.permission.PermissionService;
import com.hs1n.heynightlib.util.EnvHelper;
import dev.architectury.event.events.common.LifecycleEvent;
import dev.architectury.event.events.common.PlayerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class HeyNightLib {
    public static final String MOD_ID = "heynightlib";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private HeyNightLib() {}

    public static void init() {
        LOGGER.info("Initializing HeyNightLib ({}) [env={}]", MOD_ID, EnvHelper.isDedicatedServer() ? "SERVER" : "CLIENT");
        EnvHelper.runOnDedicatedServer(PermissionService::initDedicatedServer);
        LifecycleEvent.SERVER_STARTED.register(PermissionService::onServerStarted);
        LifecycleEvent.SERVER_STOPPED.register(server -> PermissionService.onServerStopped());
        PlayerEvent.PLAYER_JOIN.register(PermissionService::onPlayerJoin);
    }
}
