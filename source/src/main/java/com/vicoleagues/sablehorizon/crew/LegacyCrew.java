package com.vicoleagues.sablehorizon.crew;

import com.vicoleagues.sablehorizon.SableHorizon;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.chunk.storage.RegionFileVersion;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

/** One-time read-only migration. Opening a vanilla RegionFile can create or repair a file. */
final class LegacyCrew {
    private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final int SECTOR = 4096;
    private final ArrayDeque<Path> regions = new ArrayDeque<>();
    private final ByteBuffer offsets = ByteBuffer.allocate(SECTOR);
    private int slot;
    private boolean failed;

    LegacyCrew(MinecraftServer server) {
        var root = server.getWorldPath(LevelResource.ROOT);
        for (var level : server.getAllLevels()) {
            var dir = DimensionType.getStorageFolder(level.dimension(), root).resolve("entities");
            if (Files.notExists(dir)) continue;
            try (var entries = Files.newDirectoryStream(dir, "r.*.*.mca")) {
                for (var path : entries)
                    if (REGION.matcher(path.getFileName().toString()).matches()) regions.add(path);
            } catch (IOException | RuntimeException ex) {
                incomplete(dir, ex);
            }
        }
    }

    boolean failed() { return failed; }

    private void incomplete(Path path, Exception ex) {
        if (!failed) SableHorizon.LOG.warn("Could not index legacy crew in {}", path, ex);
        failed = true;
    }

    /** Yield between entity chunks. No region handle or chunk ticket survives the call. */
    boolean step(BiConsumer<Boolean, UUID> accept) {
        long start = System.nanoTime();
        while (!regions.isEmpty()) {
            Path path = regions.getFirst();
            try (var file = new RandomAccessFile(path.toFile(), "r")) {
                if (file.length() != 0) {
                    file.readFully(offsets.array());
                    while (slot < 1024) {
                        int entry = offsets.getInt(slot * Integer.BYTES);
                        int current = slot++;
                        if (entry == 0) continue;
                        var chunk = read(file, path, current, entry);
                        collect(chunk, "Entities", accept);
                        if (System.nanoTime() - start >= 3_000_000L && slot < 1024) return false;
                    }
                }
            } catch (IOException | RuntimeException ex) {
                incomplete(path, ex);
            }
            regions.removeFirst();
            slot = 0;
            if (System.nanoTime() - start >= 3_000_000L) break;
        }
        return regions.isEmpty();
    }

    private static CompoundTag read(RandomAccessFile file, Path path, int slot, int entry) throws IOException {
        int sector = entry >>> 8;
        if (sector < 2) throw new IOException("Invalid entity sector");
        file.seek((long) sector * SECTOR);
        int length = file.readInt();
        int flags = file.readUnsignedByte();
        var format = RegionFileVersion.fromId(flags & 127);
        if (format == null || length < 1 || length > (entry & 255) * SECTOR - Integer.BYTES)
            throw new IOException("Invalid entity region header");
        InputStream source;
        if ((flags & 128) != 0) {
            // An oversized chunk is stored separately, addressed by absolute chunk coordinates.
            var name = REGION.matcher(path.getFileName().toString());
            if (!name.matches()) throw new IOException("Invalid entity region name");
            int x = Integer.parseInt(name.group(1)) * 32 + slot % 32;
            int z = Integer.parseInt(name.group(2)) * 32 + slot / 32;
            source = Files.newInputStream(path.resolveSibling("c." + x + "." + z + ".mcc"));
        } else {
            byte[] payload = new byte[length - 1];
            file.readFully(payload);
            source = new ByteArrayInputStream(payload);
        }
        try (source; var input = new DataInputStream(format.wrap(source))) {
            return NbtIo.read(input, NbtAccounter.create(16L << 20));
        }
    }

    private static void collect(CompoundTag parent, String key, BiConsumer<Boolean, UUID> accept) {
        for (var tag : parent.getList(key, Tag.TAG_COMPOUND)) {
            var entity = (CompoundTag) tag;
            String id = entity.getString("id");
            boolean captain = id.equals(SableHorizon.ID + ":captain");
            if ((captain || id.equals(SableHorizon.ID + ":first_officer")) && entity.hasUUID("UUID"))
                accept.accept(captain, entity.getUUID("UUID"));
            if (entity.contains("Passengers")) collect(entity, "Passengers", accept);
        }
    }
}
