package dev.flashbackfix.compat;

import com.moulberry.flashback.playback.ReplayServer;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.registries.RegistrySnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Translates recorded block-state IDs without mutating NeoForge's live block registry. */
public final class ReplayBlockPaletteRemap {
    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    private static final Map<ReplayServer, int[]> MAPPINGS = new WeakHashMap<>();
    private static final AtomicInteger WARNINGS = new AtomicInteger();

    private ReplayBlockPaletteRemap() {}

    public static synchronized void install(ReplayServer server, RegistrySnapshot snapshot) {
        MAPPINGS.remove(server);
        if (snapshot == null) {
            LOGGER.warn("Replay has no exact block registry snapshot; chunk palette translation is unavailable");
            return;
        }
        // Defaulted registries can report ID 0 for an unregistered value. A snapshot
        // can then contain that value in place of air while IDs 1 onward remain valid.
        // Recover only when the remaining vanilla entries agree with the live registry.
        ResourceLocation air = ResourceLocation.withDefaultNamespace("air");
        boolean recoverZero = false;
        if (!air.equals(snapshot.getIds().get(0))) {
            ResourceLocation zero = snapshot.getIds().get(0);
            int vanillaMatches = 0;
            boolean valid = zero != null && !zero.getNamespace().equals("minecraft")
                    && !snapshot.getIds().containsValue(air)
                    && ResourceLocation.withDefaultNamespace("stone").equals(snapshot.getIds().get(1));
            if (valid) {
                for (var entry : snapshot.getIds().int2ObjectEntrySet()) {
                    ResourceLocation key = entry.getValue();
                    if (key == null || entry.getIntKey() == 0 || !key.getNamespace().equals("minecraft")) continue;
                    if (!BuiltInRegistries.BLOCK.containsKey(key)
                            || BuiltInRegistries.BLOCK.getId(BuiltInRegistries.BLOCK.get(key)) != entry.getIntKey()) {
                        valid = false;
                        break;
                    }
                    vanillaMatches++;
                }
            }
            if (!valid || vanillaMatches < 100) {
                LOGGER.warn("Invalid replay block registry snapshot at ID 0 ({}); skipping translation", zero);
                return;
            }
            recoverZero = true;
            LOGGER.warn("Recovering air at replay block ID 0 (snapshot contained {}); verified {} vanilla block IDs",
                    zero, vanillaMatches);
        }
        var entries = new ArrayList<>(snapshot.getIds().int2ObjectEntrySet());
        entries.sort(Comparator.comparingInt(entry -> entry.getIntKey()));
        var ids = new ArrayList<Integer>();
        int expectedBlockId = 0;
        int changed = 0;
        for (var entry : entries) {
            ResourceLocation key = recoverZero && entry.getIntKey() == 0 ? air : entry.getValue();
            // A missing block makes the number of recorded states unknowable.
            if (entry.getIntKey() != expectedBlockId++ || key == null
                    || !BuiltInRegistries.BLOCK.containsKey(key)) {
                LOGGER.warn("Cannot safely translate replay block IDs at {}. Keeping the live mapping", key);
                MAPPINGS.remove(server);
                return;
            }
            for (var state : BuiltInRegistries.BLOCK.get(key).getStateDefinition().getPossibleStates()) {
                int localId = Block.BLOCK_STATE_REGISTRY.getId(state);
                if (localId < 0) {
                    LOGGER.warn("Cannot translate unregistered local block state {}", state);
                    MAPPINGS.remove(server);
                    return;
                }
                if (localId != ids.size()) changed++;
                ids.add(localId);
            }
        }
        if (changed == 0) {
            MAPPINGS.remove(server);
        } else {
            int[] mapping = ids.stream().mapToInt(Integer::intValue).toArray();
            MAPPINGS.put(server, mapping);
            LOGGER.info("Translating {} of {} recorded block-state IDs to the live registry",
                    changed, mapping.length);
        }
    }

    public static synchronized void clear(ReplayServer server) {
        MAPPINGS.remove(server);
    }

    /**
     * Returns an owned buffer when translation is needed, or null to use the original.
     * The original reader index is unchanged even if a malformed section is encountered.
     */
    public static FriendlyByteBuf translate(ReplayServer server, LevelChunk chunk, FriendlyByteBuf original) {
        return translate(server, chunk.getSections().length, chunk.getPos(), original);
    }

    public static BlockState translateState(ReplayServer server, BlockState state) {
        int[] mapping;
        synchronized (ReplayBlockPaletteRemap.class) {
            mapping = MAPPINGS.get(server);
        }
        if (mapping == null || state == null) return state;
        int recorded = Block.BLOCK_STATE_REGISTRY.getId(state);
        if (recorded < 0 || recorded >= mapping.length) return state;
        BlockState translated = Block.BLOCK_STATE_REGISTRY.byId(mapping[recorded]);
        return translated == null ? state : translated;
    }

    public static BlockState translateRecordedId(ReplayServer server, int id) {
        int[] mapping;
        synchronized (ReplayBlockPaletteRemap.class) {
            mapping = MAPPINGS.get(server);
        }
        if (id < 0) return null;
        if (mapping == null) return Block.BLOCK_STATE_REGISTRY.byId(id);
        return id < mapping.length ? Block.BLOCK_STATE_REGISTRY.byId(mapping[id]) : null;
    }

    public static FriendlyByteBuf translate(ReplayServer server, int sectionCount,
            ChunkPos pos, FriendlyByteBuf original) {
        int[] mapping;
        synchronized (ReplayBlockPaletteRemap.class) {
            mapping = MAPPINGS.get(server);
        }
        if (mapping == null) return null;
        FriendlyByteBuf input = new FriendlyByteBuf(original.duplicate());
        ByteBuf storage = Unpooled.buffer(4096, ReplayChunkSectionSize.MAX_BYTES);
        FriendlyByteBuf output = new FriendlyByteBuf(storage);
        boolean success = false;
        try {
            for (int section = 0; section < sectionCount; section++) {
                output.writeShort(input.readUnsignedShort());
                translateStates(input, output, mapping);
                copyBiomes(input, output);
            }
            output.writeBytes(input, input.readableBytes());
            success = true;
            return output;
        } catch (RuntimeException exception) {
            if (WARNINGS.getAndIncrement() < 10) {
                LOGGER.warn("Could not translate chunk {} block palette: {}", pos, exception.toString());
            }
            return null;
        } finally {
            if (!success) storage.release();
        }
    }

    private static int translateId(int id, int[] mapping) {
        if (id < 0 || id >= mapping.length) {
            throw new IllegalArgumentException("Unknown recorded block-state ID " + id);
        }
        return mapping[id];
    }

    private static void translateStates(FriendlyByteBuf input, FriendlyByteBuf output, int[] mapping) {
        int bits = input.readUnsignedByte();
        if (bits > 32) throw new IllegalArgumentException("Invalid block palette bits " + bits);
        if (bits <= 8) {
            output.writeByte(bits);
            if (bits == 0) {
                output.writeVarInt(translateId(input.readVarInt(), mapping));
            } else {
                int count = input.readVarInt();
                if (count < 1 || count > 4096) throw new IllegalArgumentException("Invalid palette size " + count);
                output.writeVarInt(count);
                for (int i = 0; i < count; i++) {
                    output.writeVarInt(translateId(input.readVarInt(), mapping));
                }
            }
            copyLongs(input, output);
            return;
        }
        int count = input.readVarInt();
        if (count < 1 || count > 4096) throw new IllegalArgumentException("Invalid storage length " + count);
        long[] raw = new long[count];
        for (int i = 0; i < count; i++) raw[i] = input.readLong();
        int localBits = Math.max(9, 32 - Integer.numberOfLeadingZeros(Block.BLOCK_STATE_REGISTRY.size() - 1));
        SimpleBitStorage recorded = new SimpleBitStorage(bits, 4096, raw);
        SimpleBitStorage local = new SimpleBitStorage(localBits, 4096);
        for (int i = 0; i < 4096; i++) local.set(i, translateId(recorded.get(i), mapping));
        output.writeByte(localBits);
        long[] translated = local.getRaw();
        output.writeVarInt(translated.length);
        for (long value : translated) output.writeLong(value);
    }

    private static void copyBiomes(FriendlyByteBuf input, FriendlyByteBuf output) {
        int start = input.readerIndex();
        int bits = input.readUnsignedByte();
        if (bits == 0) {
            input.readVarInt();
        } else if (bits <= 3) {
            int count = input.readVarInt();
            if (count < 1 || count > 64) throw new IllegalArgumentException("Invalid biome palette " + count);
            for (int i = 0; i < count; i++) input.readVarInt();
        }
        int longs = input.readVarInt();
        if (longs < 0 || longs > 64) throw new IllegalArgumentException("Invalid biome storage " + longs);
        input.skipBytes(longs * Long.BYTES);
        output.writeBytes(input, start, input.readerIndex() - start);
    }

    private static void copyLongs(FriendlyByteBuf input, FriendlyByteBuf output) {
        int count = input.readVarInt();
        if (count < 0 || count > 4096) throw new IllegalArgumentException("Invalid storage length " + count);
        output.writeVarInt(count);
        for (int i = 0; i < count; i++) output.writeLong(input.readLong());
    }
}
