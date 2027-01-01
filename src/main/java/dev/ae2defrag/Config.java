package dev.ae2defrag;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Properties;

import com.mojang.logging.LogUtils;
import net.fabricmc.loader.api.FabricLoader;

record Config(int itemsPerTick, double idlePowerFactor, boolean partitionBulkCells) {
    static Config load() {
        var path = FabricLoader.getInstance().getConfigDir().resolve("ae2defrag.properties");
        var values = new Properties();
        try {
            if (Files.notExists(path)) Files.writeString(path, """
                    # Items a Defrag Cell moves per tick, at 1 AE each, for all drives together. Every Acceleration Card doubles it. An ME IO Port does 256.
                    # An Extended Defrag Cell does 8 times as many, like the IO port of ExtendedAE.
                    # Range: 1 to 16777216
                    itemsPerTick=256
                    # What it takes to look after a storage cell all the time, as a multiple of the idle power of that cell.
                    # Range: 0 to 10000
                    idlePowerFactor=10.0
                    # Whether an empty bulk cell without a partition, next to a defrag cell, gets one for whatever there is most of.
                    partitionBulkCells=true
                    """);
            try (var reader = Files.newBufferedReader(path)) { values.load(reader); }
        } catch (IOException | IllegalArgumentException ex) {
            LogUtils.getLogger().warn("Cannot read {}. Using defaults", path, ex);
            values.clear();
        }
        int speed = 256;
        double idle = 10;
        try { speed = Integer.parseInt(values.getProperty("itemsPerTick", "256").trim()); }
        catch (NumberFormatException ignored) {}
        try { idle = Double.parseDouble(values.getProperty("idlePowerFactor", "10")); }
        catch (NumberFormatException ignored) {}
        return new Config(speed >= 1 && speed <= 1 << 24 ? speed : 256, idle >= 0 && idle <= 10000 ? idle : 10, !values.getProperty("partitionBulkCells", "true").trim().equalsIgnoreCase("false"));
    }
}
