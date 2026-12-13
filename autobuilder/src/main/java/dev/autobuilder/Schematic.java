package dev.autobuilder;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.util.math.BlockPos;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Loads Sponge .schem (v2 and v3) files and groups blocks by layer (relative Y). */
public class Schematic {
    public record Entry(BlockPos rel, BlockState state) {}

    public final String name;
    public final TreeMap<Integer, List<Entry>> layers = new TreeMap<>();
    public int total;

    private Schematic(String name) { this.name = name; }

    public static Schematic load(Path file, RegistryWrapper<Block> blocks) throws Exception {
        NbtCompound root;
        try (InputStream in = Files.newInputStream(file)) {
            root = NbtIo.readCompressed(in, NbtSizeTracker.ofUnlimitedBytes());
        }
        if (root.contains("Schematic")) root = root.getCompound("Schematic");

        int w = root.getShort("Width") & 0xFFFF;
        int h = root.getShort("Height") & 0xFFFF;
        int l = root.getShort("Length") & 0xFFFF;

        NbtCompound pal;
        byte[] data;
        if (root.contains("Blocks")) { // v3
            NbtCompound b = root.getCompound("Blocks");
            pal = b.getCompound("Palette");
            data = b.getByteArray("Data");
        } else {                       // v2
            pal = root.getCompound("Palette");
            data = root.getByteArray("BlockData");
        }

        Map<Integer, BlockState> palette = new HashMap<>();
        for (String key : pal.getKeys()) {
            palette.put(pal.getInt(key), BlockArgumentParser.block(blocks, key, false).blockState());
        }

        Schematic s = new Schematic(file.getFileName().toString());
        int i = 0, idx = 0;
        while (i < data.length) {
            int value = 0, shift = 0;
            byte b;
            do {
                b = data[i++];
                value |= (b & 0x7F) << shift;
                shift += 7;
            } while ((b & 0x80) != 0 && i < data.length);

            int x = idx % w, z = (idx / w) % l, y = idx / (w * l);
            idx++;
            BlockState st = palette.get(value);
            if (st == null || st.isAir()) continue;
            if (st.getBlock().asItem() == net.minecraft.item.Items.AIR) continue; // water, fire, etc.
            s.layers.computeIfAbsent(y, k -> new ArrayList<>()).add(new Entry(new BlockPos(x, y, z), st));
            s.total++;
        }
        if (s.layers.isEmpty()) throw new IllegalStateException("Schematic has no placeable blocks");
        return s;
    }
}
