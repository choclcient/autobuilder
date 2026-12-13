package dev.autobuilder;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;

public class Builder {
    public enum State { IDLE, BUILDING, PAUSED, DONE }

    public State state = State.IDLE;
    public String status = "Idle";
    public Schematic schematic;
    public BlockPos origin;
    public int layerKey, placed;
    public final Resolver resolver = new Resolver(this);

    private int cooldown;
    private boolean walking;
    private static final double REACH_SQ = 4.4 * 4.4;

    public void start(Schematic s, BlockPos origin) {
        this.schematic = s;
        this.origin = origin;
        this.layerKey = s.layers.firstKey();
        this.placed = 0;
        resolver.reset();
        state = State.BUILDING;
        status = "Building";
    }

    public void pause(String why) {
        if (state != State.BUILDING) return;
        state = State.PAUSED;
        status = why;
        releaseKeys();
        resolver.abort();
    }

    public void resume() {
        if (state == State.PAUSED) { state = State.BUILDING; status = "Building"; }
    }

    public void stop() {
        state = State.IDLE;
        status = "Stopped";
        releaseKeys();
        resolver.abort();
    }

    public void tick(MinecraftClient mc) {
        if (state != State.BUILDING) return;
        if (mc.player == null || mc.world == null || mc.interactionManager == null) { stop(); return; }
        if (cooldown > 0) { cooldown--; return; }

        List<Schematic.Entry> todo = remaining(mc.world);
        if (todo.isEmpty()) {
            Integer next = schematic.layers.higherKey(layerKey);
            if (next == null) {
                state = State.DONE; status = "Done!"; releaseKeys();
                mc.player.sendMessage(Text.literal("[AutoBuilder] Build finished."), false);
            } else layerKey = next;
            return;
        }

        // Only this layer's materials are checked/bought.
        Map<Item, Integer> missing = missing(mc, todo);
        if (!missing.isEmpty()) {
            releaseKeys();
            status = "Getting materials for layer " + layerKey;
            resolver.tick(mc, missing);
            return;
        }
        if (mc.currentScreen != null) return;

        // Pick nearest placeable block in this layer.
        Vec3d eye = mc.player.getEyePos();
        Schematic.Entry best = null;
        double bestD = Double.MAX_VALUE;
        for (Schematic.Entry e : todo) {
            BlockPos p = origin.add(e.rel());
            if (!isFree(mc.world.getBlockState(p)) || !hasSupport(mc.world, p)) continue;
            double d = eye.squaredDistanceTo(Vec3d.ofCenter(p));
            if (d < bestD) { bestD = d; best = e; }
        }
        if (best == null) {
            releaseKeys();
            status = "Layer " + layerKey + ": " + todo.size() + " blocks obstructed/unsupported";
            return;
        }

        BlockPos target = origin.add(best.rel());
        if (bestD > REACH_SQ) {
            status = "Walking to " + target.toShortString();
            walkToward(mc, Vec3d.ofCenter(target));
            return;
        }
        releaseKeys();
        status = "Building layer " + layerKey;
        if (place(mc, target, best.state())) cooldown = Config.get().placeDelayTicks;
    }

    private List<Schematic.Entry> remaining(World w) {
        List<Schematic.Entry> out = new ArrayList<>();
        for (Schematic.Entry e : schematic.layers.getOrDefault(layerKey, List.of())) {
            if (!w.getBlockState(origin.add(e.rel())).isOf(e.state().getBlock())) out.add(e);
        }
        return out;
    }

    private Map<Item, Integer> missing(MinecraftClient mc, List<Schematic.Entry> todo) {
        Map<Item, Integer> need = new LinkedHashMap<>();
        for (Schematic.Entry e : todo) need.merge(e.state().getBlock().asItem(), 1, Integer::sum);
        Map<Item, Integer> miss = new LinkedHashMap<>();
        need.forEach((item, n) -> {
            int have = mc.player.getInventory().count(item);
            if (have < n) miss.put(item, n - have);
        });
        return miss;
    }

    private static boolean isFree(BlockState s) { return s.isAir() || s.isReplaceable(); }

    private boolean hasSupport(World w, BlockPos p) {
        for (Direction d : Direction.values()) {
            BlockState s = w.getBlockState(p.offset(d));
            if (!s.isAir() && !s.isReplaceable() && s.getFluidState().isEmpty()) return true;
        }
        return false;
    }

    private boolean place(MinecraftClient mc, BlockPos pos, BlockState target) {
        Item item = target.getBlock().asItem();
        PlayerInventory inv = mc.player.getInventory();
        int hot = -1;
        for (int i = 0; i < 9; i++) if (inv.getStack(i).isOf(item)) { hot = i; break; }
        if (hot < 0) {
            for (int i = 9; i < 36; i++) {
                if (inv.getStack(i).isOf(item)) {
                    mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, i,
                            inv.selectedSlot, SlotActionType.SWAP, mc.player);
                    return true;
                }
            }
            return false;
        }
        inv.selectedSlot = hot;

        for (Direction d : Direction.values()) {
            BlockPos n = pos.offset(d);
            BlockState ns = mc.world.getBlockState(n);
            if (ns.isAir() || ns.isReplaceable() || !ns.getFluidState().isEmpty()) continue;
            Direction face = d.getOpposite();
            Vec3d hitPos = Vec3d.ofCenter(n).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
            lookAt(mc, hitPos);
            BlockHitResult hit = new BlockHitResult(hitPos, face, n, false);
            ActionResult r = mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
            if (r.isAccepted()) { mc.player.swingHand(Hand.MAIN_HAND); placed++; }
            return true;
        }
        return false;
    }

    private void lookAt(MinecraftClient mc, Vec3d t) {
        Vec3d d = t.subtract(mc.player.getEyePos());
        double h = Math.sqrt(d.x * d.x + d.z * d.z);
        mc.player.setYaw((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90));
        mc.player.setPitch((float) -Math.toDegrees(Math.atan2(d.y, h)));
    }

    private void walkToward(MinecraftClient mc, Vec3d t) {
        Vec3d d = t.subtract(mc.player.getPos());
        mc.player.setYaw((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90));
        mc.player.setPitch(10);
        mc.options.forwardKey.setPressed(true);
        mc.options.jumpKey.setPressed(mc.player.horizontalCollision);
        walking = true;
    }

    private void releaseKeys() {
        if (!walking) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.options.forwardKey.setPressed(false);
        mc.options.jumpKey.setPressed(false);
        walking = false;
    }
}
