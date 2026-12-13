package dev.autobuilder;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.*;

public class AutoBuilderClient implements ClientModInitializer {
    public static final Builder BUILDER = new Builder();
    private static KeyBinding openKey, pauseKey;
    private static Set<String> lastOnline = null;

    @Override
    public void onInitializeClient() {
        openKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.autobuilder.open", GLFW.GLFW_KEY_B, "category.autobuilder"));
        pauseKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.autobuilder.pause", GLFW.GLFW_KEY_N, "category.autobuilder"));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (openKey.wasPressed()) mc.setScreen(new BuilderScreen());
            while (pauseKey.wasPressed()) {
                if (BUILDER.state == Builder.State.BUILDING) BUILDER.pause("Paused by you");
                else BUILDER.resume();
            }
            watchPlayers(mc);
            BUILDER.tick(mc);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> {
            lastOnline = null;
            BUILDER.stop();
        });
    }

    /** Names currently in the tab list (excluding yourself). */
    public static List<String> onlineNames(MinecraftClient mc) {
        List<String> out = new ArrayList<>();
        if (mc.getNetworkHandler() == null || mc.player == null) return out;
        for (PlayerListEntry e : mc.getNetworkHandler().getPlayerList()) {
            String n = e.getProfile().getName();
            if (!n.equalsIgnoreCase(mc.player.getGameProfile().getName())) out.add(n);
        }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** Pauses the build when a watched player appears in the tab list. */
    private static void watchPlayers(MinecraftClient mc) {
        if (mc.player == null || mc.getNetworkHandler() == null) return;
        if (mc.player.age % 5 != 0) return;
        Set<String> now = new HashSet<>();
        for (String n : onlineNames(mc)) now.add(n.toLowerCase());

        if (lastOnline != null) {
            for (String n : now) {
                if (!lastOnline.contains(n) && Config.get().watched.contains(n)) {
                    BUILDER.pause("Stopped: " + n + " joined");
                    mc.player.sendMessage(Text.literal("[AutoBuilder] " + n + " joined - building stopped."), false);
                }
            }
        }
        lastOnline = now;
    }
}
