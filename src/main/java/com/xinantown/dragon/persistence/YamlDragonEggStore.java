package com.xinantown.dragon.persistence;

import com.xinantown.dragon.EggLocation;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.logging.Logger;

/**
 * data.yml 落盘实现：顶层键由 {@link EggLocation#serialize()} 决定，
 * 并保留旧格式（嵌套在 {@code egg.} 下）的兼容读取。
 * <p>键名、删除语义与日志文案与抽取前完全一致，不得改动。</p>
 */
public class YamlDragonEggStore implements DragonEggStore {

    private final File dataFile;
    private final Logger logger;

    public YamlDragonEggStore(File dataFile, Logger logger) {
        this.dataFile = dataFile;
        this.logger = logger;
    }

    @Override
    public EggState load() {
        if (!dataFile.exists()) return null;
        FileConfiguration cfg = YamlConfiguration.loadConfiguration(dataFile);

        // Try new format: top-level keys from EggLocation.serialize()
        if (cfg.contains("type")) {
            try {
                return EggState.of(EggLocation.deserialize(cfg.getValues(false)));
            } catch (Exception e) {
                logger.warning("Failed to load data.yml in new format, trying legacy: " + e.getMessage());
            }
        }

        // Fall back to legacy format: nested under "egg."
        if (cfg.contains("egg.type")) {
            return loadLegacy(cfg);
        }
        return null;
    }

    private EggState loadLegacy(FileConfiguration cfg) {
        String typeStr = cfg.getString("egg.type", "NONE");
        if ("NONE".equalsIgnoreCase(typeStr)) {
            return EggState.absent();
        }

        var map = new java.util.HashMap<String, Object>();
        map.put("type", typeStr.toUpperCase());
        map.put("world", cfg.getString("egg.world"));
        map.put("x", cfg.getInt("egg.x"));
        map.put("y", cfg.getInt("egg.y"));
        map.put("z", cfg.getInt("egg.z"));

        String puid = cfg.getString("egg.player-uuid");
        if (puid != null && !puid.isEmpty()) map.put("player-uuid", puid);
        String euid = cfg.getString("egg.entity-uuid");
        if (euid != null && !euid.isEmpty()) map.put("entity-uuid", euid);
        String containerType = cfg.getString("egg.container-type");
        if (containerType != null) map.put("container-type", containerType);

        return EggState.of(EggLocation.deserialize(map));
    }

    @Override
    public void save(EggState state) {
        if (state == null || !state.tracked()) {
            // Clear persisted state — delete data.yml so stale egg data isn't retained
            if (dataFile.exists()) dataFile.delete();
            return;
        }
        Map<String, Object> map = state.location().serialize();
        FileConfiguration cfg = new YamlConfiguration();
        for (var entry : map.entrySet()) {
            cfg.set(entry.getKey(), entry.getValue());
        }
        try {
            File folder = dataFile.getParentFile();
            if (folder != null && !folder.exists()) {
                folder.mkdirs();
            }
            cfg.save(dataFile);
        } catch (IOException e) {
            logger.warning("Failed to save data.yml: " + e.getMessage());
        }
    }
}
