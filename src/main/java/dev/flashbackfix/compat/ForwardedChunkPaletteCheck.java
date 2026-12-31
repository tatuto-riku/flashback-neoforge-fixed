package dev.flashbackfix.compat;

import com.moulberry.flashback.playback.ReplayServer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sable snapshot chunks can be serialized from the physical client, while live plot chunks
 * can contain server IDs. Block-entity types provide evidence about which palette is valid.
 */
public final class ForwardedChunkPaletteCheck {
    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    private static final AtomicInteger DECISIONS = new AtomicInteger();
    private static final Set<String> REPORTED_STATES = ConcurrentHashMap.newKeySet();

    private ForwardedChunkPaletteCheck() {}

    private record Expected(BlockPos pos, BlockEntityType<?> type) {}
    private record Scores(int original, int translated) {}

    public static boolean preferOriginal(ReplayServer server, ClientboundLevelChunkWithLightPacket packet,
            FriendlyByteBuf original, int minSection, int sectionCount) {
        Scores scores = score(server, packet, original, minSection, sectionCount);
        if (scores == null) return false;
        int rawValid = scores.original();
        int translatedValid = scores.translated();
        boolean preferRaw = rawValid > 0 && translatedValid == 0
                || rawValid >= translatedValid + 2;
        if (DECISIONS.getAndIncrement() < 40) {
            LOGGER.info("Plot chunk ({}, {}) block-entity palette checks: original={}, translated={}, using {}",
                    packet.getX(), packet.getZ(), rawValid, translatedValid,
                    preferRaw ? "original" : "translated");
        }
        return preferRaw;
    }

    /** Only correct a client-bound chunk when its block entities provide positive evidence. */
    public static boolean shouldTranslateClientChunk(ReplayServer server,
            ClientboundLevelChunkWithLightPacket packet, FriendlyByteBuf original,
            int minSection, int sectionCount) {
        Scores scores = score(server, packet, original, minSection, sectionCount);
        return scores != null && scores.translated() > scores.original();
    }

    private static Scores score(ReplayServer server, ClientboundLevelChunkWithLightPacket packet,
            FriendlyByteBuf original, int minSection, int sectionCount) {
        Map<Integer, List<Expected>> bySection = new HashMap<>();
        packet.getChunkData().getBlockEntitiesTagsConsumer(packet.getX(), packet.getZ())
                .accept((pos, type, tag) -> bySection.computeIfAbsent(pos.getY() >> 4,
                        ignored -> new ArrayList<>()).add(new Expected(pos.immutable(), type)));
        if (bySection.isEmpty()) return null;
        FriendlyByteBuf input = new FriendlyByteBuf(original.duplicate());
        int rawValid = 0;
        int translatedValid = 0;
        try {
            for (int section = 0; section < sectionCount; section++) {
                input.readUnsignedShort();
                int bits = input.readUnsignedByte();
                if (bits > 32) return null;
                int[] palette = null;
                if (bits == 0) {
                    palette = new int[] {input.readVarInt()};
                } else if (bits <= 8) {
                    int size = input.readVarInt();
                    if (size < 1 || size > 4096) return null;
                    palette = new int[size];
                    for (int i = 0; i < size; i++) palette[i] = input.readVarInt();
                }
                int length = input.readVarInt();
                if (length < 0 || length > 4096) return null;
                List<Expected> expected = bySection.get(minSection + section);
                if (expected == null || expected.isEmpty()) {
                    input.skipBytes(length * Long.BYTES);
                } else {
                    long[] words = new long[length];
                    for (int i = 0; i < length; i++) words[i] = input.readLong();
                    SimpleBitStorage storage = bits == 0 ? null : new SimpleBitStorage(bits, 4096, words);
                    for (Expected entry : expected) {
                        BlockPos pos = entry.pos();
                        int index = ((pos.getY() & 15) << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
                        int value = storage == null ? 0 : storage.get(index);
                        int id = palette == null ? value : palette[value];
                        BlockState raw = Block.BLOCK_STATE_REGISTRY.byId(id);
                        BlockState translated = ReplayBlockPaletteRemap.translateRecordedId(server, id);
                        reportPropulsionState(pos, entry.type(), id, raw, translated);
                        if (raw != null && entry.type().isValid(raw)) rawValid++;
                        if (translated != null && entry.type().isValid(translated)) translatedValid++;
                    }
                }
                int biomeBits = input.readUnsignedByte();
                if (biomeBits == 0) {
                    input.readVarInt();
                } else if (biomeBits <= 3) {
                    int count = input.readVarInt();
                    if (count < 1 || count > 64) return null;
                    for (int i = 0; i < count; i++) input.readVarInt();
                }
                int biomeWords = input.readVarInt();
                if (biomeWords < 0 || biomeWords > 64) return null;
                input.skipBytes(biomeWords * Long.BYTES);
            }
        } catch (RuntimeException malformed) {
            return null;
        }
        return new Scores(rawValid, translatedValid);
    }

    private static void reportPropulsionState(BlockPos pos, BlockEntityType<?> type,
            int recordedId, BlockState raw, BlockState translated) {
        var typeKey = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
        var rawKey = raw == null ? null : BuiltInRegistries.BLOCK.getKey(raw.getBlock());
        var translatedKey = translated == null ? null
                : BuiltInRegistries.BLOCK.getKey(translated.getBlock());
        boolean relevant = typeKey != null && typeKey.getNamespace().equals("createpropulsion")
                || rawKey != null && rawKey.getNamespace().equals("createpropulsion")
                || translatedKey != null && translatedKey.getNamespace().equals("createpropulsion");
        if (!relevant || REPORTED_STATES.size() >= 150) return;
        String signature = typeKey + "|" + raw + "|" + translated;
        if (REPORTED_STATES.add(signature)) {
            LOGGER.info("Propulsion palette at {} recordedId={} blockEntity={} original={} valid={} "
                            + "translated={} valid={}",
                    pos, recordedId, typeKey, raw, raw != null && type.isValid(raw),
                    translated, translated != null && type.isValid(translated));
        }
    }
}
