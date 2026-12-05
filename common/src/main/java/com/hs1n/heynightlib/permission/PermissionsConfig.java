package com.hs1n.heynightlib.permission;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PermissionsConfig {
    public boolean useLuckPerms = true;
    public Map<String, GroupEntry> groups = defaultGroups();
    public Map<String, String> players = new LinkedHashMap<>();

    public static final class GroupEntry {
        public int opLevel;
        public List<String> nodes = new ArrayList<>();

        public GroupEntry() {}

        public GroupEntry(int opLevel, List<String> nodes) {
            this.opLevel = opLevel;
            this.nodes = new ArrayList<>(nodes);
        }
    }

    private static Map<String, GroupEntry> defaultGroups() {
        Map<String, GroupEntry> map = new LinkedHashMap<>();
        map.put("admin", new GroupEntry(4, List.of("*")));
        map.put("moderator", new GroupEntry(2, List.of("rhythmcraft.*", "blockguard.*")));
        map.put("helper", new GroupEntry(1, List.of("blockguard.inspect")));
        return map;
    }
}
