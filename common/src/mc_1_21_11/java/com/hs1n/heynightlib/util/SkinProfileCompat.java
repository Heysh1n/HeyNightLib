package com.hs1n.heynightlib.util;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.Collection;
import java.util.ConcurrentModificationException;
import java.util.UUID;

final class SkinProfileCompat {
    private SkinProfileCompat() {
    }

    static UUID getProfileId(GameProfile profile) {
        return profile == null ? null : profile.id();
    }

    static String getProfileName(GameProfile profile) {
        return profile == null ? null : profile.name();
    }

    static Property extractTextures(GameProfile profile) {
        if (profile == null) {
            return null;
        }
        PropertyMap props = profile.properties();
        if (props == null || props.isEmpty()) {
            return null;
        }
        Collection<Property> textures = props.get("textures");
        if (textures == null || textures.isEmpty()) {
            return null;
        }
        for (Property prop : textures) {
            if (prop != null && prop.value() != null && !prop.value().isBlank()) {
                return prop;
            }
        }
        return null;
    }

    static GameProfile createGameProfile(UUID id, String name, Property textures) {
        PropertyMap map = PropertyMap.EMPTY;
        if (textures != null) {
            ImmutableMultimap.Builder<String, Property> builder = ImmutableMultimap.builder();
            builder.put("textures", textures);
            map = new PropertyMap(builder.build());
        }
        return new GameProfile(id, name, map);
    }

    static ResolvableProfile toResolvableProfile(GameProfile profile) {
        return ResolvableProfile.createResolved(profile);
    }

    static ItemStack applyProfile(ItemStack headStack, GameProfile profile) {
        headStack.set(DataComponents.PROFILE, toResolvableProfile(profile));
        return headStack;
    }

    static ServerPlayer findOnlinePlayer(MinecraftServer server, String playerName, UUID playerUuid) {
        if (server == null) {
            return null;
        }
        PlayerList list = server.getPlayerList();
        if (list == null) {
            return null;
        }
        if (playerUuid != null) {
            ServerPlayer byId = list.getPlayer(playerUuid);
            if (byId != null) {
                return byId;
            }
        }
        if (playerName != null && !playerName.isBlank()) {
            ServerPlayer byName = list.getPlayerByName(playerName);
            if (byName != null) {
                return byName;
            }
            try {
                for (ServerPlayer player : list.getPlayers()) {
                    String currentName = getProfileName(player.getGameProfile());
                    if (currentName != null && currentName.equalsIgnoreCase(playerName)) {
                        return player;
                    }
                }
            } catch (ConcurrentModificationException ignored) {
            }
        }
        return null;
    }
}
