package dev.autobuilder;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeType;
import net.minecraft.registry.Registries;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;

import java.util.*;

/**
 * Gets missing items: 1) craft from inventory (2x2 recipes), 2) buy via shop,
 * 3) buy the recipe's ingredients and craft.
 */
public class Resolver {
    private enum Mode { NONE, CRAFT_WAIT, CMD_WAIT, SHOP_GUI }

    private final Builder builder;
    private final Set<Item> craftFailed = new HashSet<>();
    private final Set<Item> shopFailed = new HashSet<>();
    private Mode mode = Mode.NONE;
    private Item target;
    private int wait, steps, countBefore;
    private boolean crafted;

    private static final Set<Item> CONFIRM = Set.of(Items.LIME_STAINED_GLASS_PANE, Items.LIME_WOOL,
            Items.GREEN_WOOL, Items.EMERALD_BLOCK, Items.GREEN_STAINED_GLASS_PANE);

    public Resolver(Builder b) { this.builder = b; }

    public void reset() { craftFailed.clear(); shopFailed.clear(); mode = Mode.NONE; wait = 0; }

    public void abort() {
        mode = Mode.NONE;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null && mc.currentScreen instanceof HandledScreen && !(mc.currentScreen instanceof InventoryScreen)) {
            mc.player.closeHandledScreen();
        }
    }

    public void tick(MinecraftClient mc, Map<Item, Integer> missing) {
        if (wait > 0) { wait--; return; }
        switch (mode) {
            case CRAFT_WAIT -> finishCraft(mc);
            case CMD_WAIT -> finishCommandBuy(mc);
            case SHOP_GUI -> shopStep(mc);
            case NONE -> choose(mc, missing);
        }
    }

    private void choose(MinecraftClient mc, Map<Item, Integer> missing) {
        Config cfg = Config.get();
        Map.Entry<Item, Integer> first = missing.entrySet().iterator().next();
        Item item = first.getKey();
        int need = first.getValue();
        target = item;

        if (cfg.useCrafting && !craftFailed.contains(item) && startCraft(mc, item)) return;
        if (cfg.useShop && !shopFailed.contains(item)) { startBuy(mc, item, need); return; }

        // Fallback: buy the ingredients, then craft.
        if (cfg.useCrafting && cfg.useShop) {
            RecipeEntry<CraftingRecipe> r = findRecipe(mc, item);
            if (r != null) {
                for (Ingredient ing : r.value().getIngredients()) {
                    ItemStack[] opts = ing.getMatchingStacks();
                    if (opts.length == 0) continue;
                    Item ingItem = opts[0].getItem();
                    if (mc.player.getInventory().count(ingItem) == 0 && !shopFailed.contains(ingItem)) {
                        craftFailed.remove(item);
                        target = ingItem;
                        startBuy(mc, ingItem, Math.max(1, need));
                        return;
                    }
                }
            }
        }
        builder.pause("Can't get " + item.getName().getString());
    }

    // ---------- crafting (2x2 inventory grid) ----------
    private RecipeEntry<CraftingRecipe> findRecipe(MinecraftClient mc, Item item) {
        for (RecipeEntry<CraftingRecipe> e : mc.world.getRecipeManager().listAllOfType(RecipeType.CRAFTING)) {
            if (e.value().fits(2, 2) && e.value().getResult(mc.world.getRegistryManager()).isOf(item)) return e;
        }
        return null;
    }

    private boolean startCraft(MinecraftClient mc, Item item) {
        RecipeEntry<CraftingRecipe> r = findRecipe(mc, item);
        if (r == null) { craftFailed.add(item); return false; }
        mc.interactionManager.clickRecipe(0, r, true);
        mode = Mode.CRAFT_WAIT; wait = 4; crafted = false;
        return true;
    }

    private void finishCraft(MinecraftClient mc) {
        PlayerScreenHandler h = mc.player.playerScreenHandler;
        ItemStack out = h.getSlot(0).getStack();
        if (out.isOf(target)) {
            mc.interactionManager.clickSlot(h.syncId, 0, 0, SlotActionType.QUICK_MOVE, mc.player);
            crafted = true; wait = 3; return;
        }
        for (int i = 1; i <= 4; i++) { // give back leftovers
            if (!h.getSlot(i).getStack().isEmpty())
                mc.interactionManager.clickSlot(h.syncId, i, 0, SlotActionType.QUICK_MOVE, mc.player);
        }
        if (!crafted) craftFailed.add(target);
        mode = Mode.NONE;
    }

    // ---------- shop ----------
    private void startBuy(MinecraftClient mc, Item item, int need) {
        Config cfg = Config.get();
        target = item;
        countBefore = mc.player.getInventory().count(item);
        String tpl = cfg.buyCommandTemplate;
        if (tpl != null && !tpl.isBlank()) {
            String cmd = tpl.replace("{item}", Registries.ITEM.getId(item).getPath())
                            .replace("{amount}", String.valueOf(Math.min(Math.max(need, 1), 64)));
            send(mc, cmd);
            mode = Mode.CMD_WAIT; wait = 20;
        } else {
            send(mc, cfg.shopCommand);
            mode = Mode.SHOP_GUI; steps = 0; wait = 10;
        }
    }

    private void send(MinecraftClient mc, String cmd) {
        mc.getNetworkHandler().sendChatCommand(cmd.startsWith("/") ? cmd.substring(1) : cmd);
    }

    private void finishCommandBuy(MinecraftClient mc) {
        if (mc.player.getInventory().count(target) <= countBefore) shopFailed.add(target);
        mode = Mode.NONE;
    }

    private void shopStep(MinecraftClient mc) {
        if (mc.player.getInventory().count(target) > countBefore) {
            mc.player.closeHandledScreen(); mode = Mode.NONE; return;
        }
        if (++steps > 10) { fail(mc); return; }

        Screen s = mc.currentScreen;
        if (!(s instanceof HandledScreen<?> hs) || s instanceof InventoryScreen) { wait = 8; return; }
        ScreenHandler h = hs.getScreenHandler();
        int shopSlots = h.slots.size() - 36;

        for (Slot slot : h.slots) {
            if (slot.id < shopSlots && slot.getStack().isOf(target)) { click(mc, h, slot.id); wait = 8; return; }
        }
        for (Slot slot : h.slots) {
            if (slot.id < shopSlots && CONFIRM.contains(slot.getStack().getItem())) { click(mc, h, slot.id); wait = 8; return; }
        }
        fail(mc);
    }

    private void click(MinecraftClient mc, ScreenHandler h, int id) {
        mc.interactionManager.clickSlot(h.syncId, id, 0, SlotActionType.PICKUP, mc.player);
    }

    private void fail(MinecraftClient mc) {
        shopFailed.add(target);
        mc.player.closeHandledScreen();
        mode = Mode.NONE;
    }
}
