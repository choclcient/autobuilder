package dev.autobuilder;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

public class Config {
    public String shopCommand = "/shop";
    /** If your server has a direct buy command, e.g. "/buy {item} {amount}". Leave empty to use the shop GUI. */
    public String buyCommandTemplate = "";
    public int placeDelayTicks = 3;
    public boolean useCrafting = true;
    public boolean useShop = true;
    /** Lower-case names. Building pauses when one of these players joins. */
    public Set<String> watched = new LinkedHashSet<>();

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("autobuilder.json");
    private static Config instance;

    public static Config get() {
        if (instance == null) {
            try {
                if (Files.exists(FILE)) instance = GSON.fromJson(Files.readString(FILE), Config.class);
            } catch (Exception ignored) {}
            if (instance == null) instance = new Config();
        }
        return instance;
    }

    public void save() {
        try { Files.writeString(FILE, GSON.toJson(this)); } catch (Exception ignored) {}
    }
}
