package dev.autobuilder;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.text.Text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

public class BuilderScreen extends Screen {
    private static final int W = 400, H = 226, ROWS = 6;
    private static Path selected;

    private int L, T, schemPage, playerPage;
    private String error = "";
    private TextFieldWidget nameField;
    private List<Path> files = new ArrayList<>();
    private List<String> online = new ArrayList<>();

    public BuilderScreen() { super(Text.literal("AutoBuilder")); }

    @Override
    protected void init() {
        L = width / 2 - W / 2;
        T = height / 2 - H / 2;
        MinecraftClient mc = MinecraftClient.getInstance();
        Config cfg = Config.get();
        files = listFiles(mc);
        online = AutoBuilderClient.onlineNames(mc);
        Builder b = AutoBuilderClient.BUILDER;

        // ----- left: schematics -----
        int x = L + 8, y = T + 38;
        for (int i = schemPage * ROWS; i < Math.min(files.size(), (schemPage + 1) * ROWS); i++) {
            Path p = files.get(i);
            String label = (p.equals(selected) ? "> " : "") + trim(p.getFileName().toString(), 15);
            addDrawableChild(ButtonWidget.builder(Text.literal(label), btn -> { selected = p; clearAndInit(); })
                    .dimensions(x, y, 116, 18).build());
            y += 20;
        }
        pager(x, T + 38 + ROWS * 20 + 2, files.size(), () -> schemPage, v -> schemPage = v);

        // ----- middle: controls -----
        int mx = L + 142;
        addDrawableChild(ButtonWidget.builder(Text.literal("Start here"), btn -> startBuild())
                .dimensions(mx, T + 112, 116, 18).build());
        String pauseLabel = b.state == Builder.State.PAUSED ? "Resume" : "Pause";
        addDrawableChild(ButtonWidget.builder(Text.literal(pauseLabel), btn -> {
            if (b.state == Builder.State.PAUSED) b.resume(); else b.pause("Paused by you");
            clearAndInit();
        }).dimensions(mx, T + 134, 116, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Stop"), btn -> { b.stop(); clearAndInit(); })
                .dimensions(mx, T + 156, 116, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Auto-buy: " + (cfg.useShop ? "ON" : "OFF")), btn -> {
            cfg.useShop = !cfg.useShop; cfg.save(); clearAndInit();
        }).dimensions(mx, T + 180, 116, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Auto-craft: " + (cfg.useCrafting ? "ON" : "OFF")), btn -> {
            cfg.useCrafting = !cfg.useCrafting; cfg.save(); clearAndInit();
        }).dimensions(mx, T + 200, 116, 18).build());

        // ----- right: players -----
        int rx = L + 276;
        y = T + 38;
        for (int i = playerPage * ROWS; i < Math.min(online.size(), (playerPage + 1) * ROWS); i++) {
            String n = online.get(i);
            boolean w = cfg.watched.contains(n.toLowerCase());
            addDrawableChild(ButtonWidget.builder(Text.literal((w ? "[x] " : "[ ] ") + trim(n, 12)), btn -> {
                toggle(n.toLowerCase()); clearAndInit();
            }).dimensions(rx, y, 116, 18).build());
            y += 20;
        }
        pager(rx, T + 38 + ROWS * 20 + 2, online.size(), () -> playerPage, v -> playerPage = v);

        nameField = new TextFieldWidget(textRenderer, rx, T + 182, 76, 18, Text.literal("name"));
        nameField.setSuggestion("player name");
        nameField.setChangedListener(s -> nameField.setSuggestion(s.isEmpty() ? "player name" : ""));
        addDrawableChild(nameField);
        addDrawableChild(ButtonWidget.builder(Text.literal("Add"), btn -> {
            String n = nameField.getText().trim().toLowerCase();
            if (!n.isEmpty()) { cfg.watched.add(n); cfg.save(); clearAndInit(); }
        }).dimensions(rx + 80, T + 182, 36, 18).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Clear watch list"), btn -> {
            cfg.watched.clear(); cfg.save(); clearAndInit();
        }).dimensions(rx, T + 202, 116, 16).build());
    }

    private void toggle(String n) {
        Config cfg = Config.get();
        if (!cfg.watched.remove(n)) cfg.watched.add(n);
        cfg.save();
    }

    private void pager(int x, int y, int count, java.util.function.IntSupplier page, java.util.function.IntConsumer set) {
        int pages = Math.max(1, (count + ROWS - 1) / ROWS);
        addDrawableChild(ButtonWidget.builder(Text.literal("<"), b -> { set.accept(Math.max(0, page.getAsInt() - 1)); clearAndInit(); })
                .dimensions(x, y, 20, 16).build());
        addDrawableChild(ButtonWidget.builder(Text.literal(">"), b -> { set.accept(Math.min(pages - 1, page.getAsInt() + 1)); clearAndInit(); })
                .dimensions(x + 96, y, 20, 16).build());
    }

    private void startBuild() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (selected == null) { error = "Select a schematic first"; return; }
        if (mc.player == null || mc.world == null) return;
        try {
            Schematic s = Schematic.load(selected, mc.world.getRegistryManager().getWrapperOrThrow(RegistryKeys.BLOCK));
            AutoBuilderClient.BUILDER.start(s, mc.player.getBlockPos());
            close();
        } catch (Exception e) {
            error = trim("Load failed: " + e.getMessage(), 60);
        }
    }

    private static List<Path> listFiles(MinecraftClient mc) {
        List<Path> out = new ArrayList<>();
        Path dir = mc.runDirectory.toPath().resolve("schematics");
        try {
            Files.createDirectories(dir);
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(p -> p.getFileName().toString().endsWith(".schem")).forEach(out::add);
            }
        } catch (Exception ignored) {}
        Collections.sort(out);
        return out;
    }

    private static String trim(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 1) + "…"; }

    @Override
    public void renderBackground(DrawContext c, int mx, int my, float d) {
        super.renderBackground(c, mx, my, d);
        c.fill(L, T, L + W, T + H, 0xF0141420);
        c.fill(L, T, L + W, T + 22, 0xFF2B2F5B);
        int[] xs = {L + 4, L + 138, L + 272};
        int[] ws = {124, 124, 124};
        for (int i = 0; i < 3; i++) c.fill(xs[i], T + 26, xs[i] + ws[i], T + H - 4, 0x90000000);
    }

    @Override
    public void render(DrawContext c, int mx, int my, float d) {
        super.render(c, mx, my, d);
        Builder b = AutoBuilderClient.BUILDER;
        Config cfg = Config.get();

        c.drawText(textRenderer, "AutoBuilder", L + 8, T + 7, 0xFFFFFFFF, true);
        c.drawText(textRenderer, "Schematics", L + 8, T + 29, 0xFFAAAAFF, false);
        c.drawText(textRenderer, "Status", L + 142, T + 29, 0xFFAAAAFF, false);
        c.drawText(textRenderer, "Stop when joins", L + 276, T + 29, 0xFFAAAAFF, false);
        c.drawText(textRenderer, files.isEmpty() ? "Put .schem files in" : "", L + 8, T + 190, 0xFF999999, false);
        c.drawText(textRenderer, files.isEmpty() ? ".minecraft/schematics" : "", L + 8, T + 201, 0xFF999999, false);

        int mx0 = L + 142;
        int color = switch (b.state) {
            case BUILDING -> 0xFF55FF55; case PAUSED -> 0xFFFFAA00; case DONE -> 0xFF55FFFF; default -> 0xFFBBBBBB;
        };
        c.drawText(textRenderer, b.state.name(), mx0, T + 42, color, false);
        if (b.schematic != null) {
            c.drawText(textRenderer, trim(b.schematic.name, 18), mx0, T + 53, 0xFFFFFFFF, false);
            int idx = b.schematic.layers.headMap(b.layerKey).size() + 1;
            c.drawText(textRenderer, "Layer " + idx + "/" + b.schematic.layers.size() + " (y" + b.layerKey + ")", mx0, T + 64, 0xFFFFFFFF, false);
            float p = Math.min(1f, (float) b.placed / Math.max(1, b.schematic.total));
            c.fill(mx0, T + 77, mx0 + 116, T + 85, 0xFF333333);
            c.fill(mx0, T + 77, mx0 + (int) (116 * p), T + 85, 0xFF3FA84F);
            c.drawText(textRenderer, b.placed + "/" + b.schematic.total + " placed", mx0, T + 88, 0xFFCCCCCC, false);
        }
        String msg = !error.isEmpty() ? error : b.status;
        c.drawText(textRenderer, trim(msg, 20), mx0, T + 99, error.isEmpty() ? 0xFFDDDDDD : 0xFFFF5555, false);

        c.drawText(textRenderer, "Watching: " + cfg.watched.size(), L + 276, T + 168, 0xFFCCCCCC, false);
    }
}
