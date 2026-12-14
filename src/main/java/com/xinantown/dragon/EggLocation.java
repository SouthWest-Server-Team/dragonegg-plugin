package com.xinantown.dragon;

import java.util.Map;

public sealed interface EggLocation
        permits BlockLocation, ItemEntityLocation, PlayerInventoryLocation,
                ContainerLocation, ItemFrameLocation {

    boolean verify();

    void remove();

    String describe();

    boolean matches(EggLocation other);

    /** Returns the type discriminator string used for serialization. */
    String typeName();

    /** Append type-specific detail lines to the given StringBuilder. */
    void appendDetailsTo(StringBuilder sb);

    Map<String, Object> serialize();

    // The serializer writes "" for a historical entity without a UUID.
    // Accept that or a missing key in legacy data, but not a malformed UUID.
    private static java.util.UUID entityId(Map<String, Object> map) {
        String id = (String) map.get("entity-uuid");
        return id == null || id.isEmpty() ? null : java.util.UUID.fromString(id);
    }

    static EggLocation deserialize(Map<String, Object> map) {
        String type = (String) map.get("type");
        return switch (type) {
            case "BLOCK" -> new BlockLocation(
                    (String) map.get("world"),
                    (int) map.get("x"),
                    (int) map.get("y"),
                    (int) map.get("z"));
            case "ITEM_ENTITY" -> new ItemEntityLocation(
                    (String) map.get("world"),
                    (int) map.getOrDefault("x", 0),
                    (int) map.getOrDefault("y", 0),
                    (int) map.getOrDefault("z", 0),
                    entityId(map));
            case "PLAYER_INVENTORY" -> new PlayerInventoryLocation(
                    java.util.UUID.fromString((String) map.get("player-uuid")));
            case "CONTAINER" -> new ContainerLocation(
                    (String) map.get("world"),
                    (int) map.get("x"),
                    (int) map.get("y"),
                    (int) map.get("z"),
                    (String) map.getOrDefault("container-type", "容器"));
            case "ITEM_FRAME" -> new ItemFrameLocation(
                    (String) map.get("world"),
                    (int) map.getOrDefault("x", 0),
                    (int) map.getOrDefault("y", 0),
                    (int) map.getOrDefault("z", 0),
                    entityId(map));
            default -> throw new IllegalArgumentException("Unknown EggLocation type: " + type);
        };
    }
}
