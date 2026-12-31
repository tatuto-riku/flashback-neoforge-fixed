package dev.flashbackfix.mixin;

import com.moulberry.flashback.playback.ReplayServer;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.flashbackfix.compat.ForwardedChunkPaletteCheck;
import dev.flashbackfix.compat.ReplayBlockPaletteRemap;
import dev.flashbackfix.FlashbackNeoForgeFixed;
import dev.flashbackfix.compat.BlockEntityPacketSnapshotCache;
import dev.flashbackfix.compat.InboundPayloadCapture;
import dev.flashbackfix.compat.ReplayAuthoritativeEntityCompat;
import dev.flashbackfix.compat.ReplayCreateElevatorCompat;
import dev.flashbackfix.compat.ReplayDeferredEntityPayloads;
import dev.flashbackfix.compat.ModdedPayloadSnapshotCache;
import dev.flashbackfix.compat.SableReplayRidingCompat;
import dev.flashbackfix.compat.SimulatedPhysicsStaffReplayCompat;
import dev.flashbackfix.compat.SmoothMovementReplayCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records vanilla riding relationships even when their direct plot vehicle has not spawned yet. */
@Mixin(ClientPacketListener.class)
public class MixinClientPacketListenerSableRiding {

    @Unique private static final Logger FLASHBACKFIX$PALETTE_LOG = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    @Unique private static final AtomicInteger FLASHBACKFIX$PALETTE_MISMATCHES = new AtomicInteger();
    @Unique private static final AtomicInteger FLASHBACKFIX$PALETTE_MATCHES = new AtomicInteger();
    @Unique private static final AtomicInteger FLASHBACKFIX$PALETTE_OVERWRITES = new AtomicInteger();

    /** Some cached plot chunks reach the client outside the forwarded-packet path. */
    @WrapMethod(method = "handleLevelChunkWithLight")
    private void flashbackNeoForgeFixed$correctClientPlotPalette(
            ClientboundLevelChunkWithLightPacket packet, Operation<Void> original) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (!minecraft.isSameThread() || level == null
                || !(minecraft.getSingleplayerServer() instanceof ReplayServer server)
                || !FlashbackNeoForgeFixed.isSableLoaded
                || !dev.flashbackfix.compat.SableCompat.isPlotChunk(packet.getX(), packet.getZ())) {
            original.call(packet);
            return;
        }
        var data = packet.getChunkData();
        var input = data.getReadBuffer();
        var accessor = (AccessorReplayChunkPacketData) (Object) data;
        byte[] saved = new byte[input.readableBytes()];
        input.getBytes(input.readerIndex(), saved);
        net.minecraft.network.FriendlyByteBuf translated = null;
        boolean replaced = false;
        try {
            if (ForwardedChunkPaletteCheck.shouldTranslateClientChunk(server, packet, input,
                    level.getMinSection(), level.getSectionsCount())) {
                translated = ReplayBlockPaletteRemap.translate(server, level.getSectionsCount(),
                        new net.minecraft.world.level.ChunkPos(packet.getX(), packet.getZ()), input);
                if (translated != null) {
                    byte[] bytes = new byte[translated.readableBytes()];
                    translated.readBytes(bytes);
                    accessor.flashbackNeoForgeFixed$setBuffer(bytes);
                    replaced = true;
                }
            }
            original.call(packet);
        } finally {
            if (replaced) accessor.flashbackNeoForgeFixed$setBuffer(saved);
            input.release();
            if (translated != null) translated.release();
        }
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$verifyPlotBlockUpdate(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (!minecraft.isSameThread() || level == null
                || !(minecraft.getSingleplayerServer() instanceof ReplayServer)
                || !FlashbackNeoForgeFixed.isSableLoaded
                || !dev.flashbackfix.compat.SableCompat.isPlotPos(packet.getPos())) return;
        BlockEntity entity = level.getBlockEntity(packet.getPos());
        if (entity == null) return;
        var type = entity.getType();
        var key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
        if (key != null && key.getNamespace().equals("createpropulsion")
                && !type.isValid(packet.getBlockState()) && FLASHBACKFIX$PALETTE_OVERWRITES.getAndIncrement() < 40) {
            FLASHBACKFIX$PALETTE_LOG.warn("Client plot block update replaces {} at {} with {}",
                    key, packet.getPos(), packet.getBlockState());
        }
    }

    /** Verify what the physical client actually installed, after Sable has handled the chunk. */
    @Inject(method = "handleLevelChunkWithLight", at = @At("TAIL"))
    private void flashbackNeoForgeFixed$verifyPlotChunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || !(minecraft.getSingleplayerServer() instanceof ReplayServer)
                || !FlashbackNeoForgeFixed.isSableLoaded
                || !dev.flashbackfix.compat.SableCompat.isPlotChunk(packet.getX(), packet.getZ())) return;
        var chunk = level.getChunkSource().getChunk(packet.getX(), packet.getZ(), false);
        if (chunk == null) return;
        packet.getChunkData().getBlockEntitiesTagsConsumer(packet.getX(), packet.getZ()).accept((pos, type, tag) -> {
            var key = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type);
            if (key == null || !key.getNamespace().equals("createpropulsion")) return;
            var actual = chunk.getBlockState(pos);
            if (!type.isValid(actual)) {
                if (FLASHBACKFIX$PALETTE_MISMATCHES.getAndIncrement() < 40)
                    FLASHBACKFIX$PALETTE_LOG.warn("Client plot palette mismatch at {}: expected {}, installed {}", pos, key, actual);
            } else if (FLASHBACKFIX$PALETTE_MATCHES.getAndIncrement() < 8) {
                FLASHBACKFIX$PALETTE_LOG.info("Client plot palette verified at {}: {} = {}", pos, key, actual);
            }
        });
    }

    @Inject(method = "handleBlockEntityData", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$cacheExactBlockEntityState(
            ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        BlockEntityPacketSnapshotCache.capture(Minecraft.getInstance().level, packet);
    }

    @Inject(method = "handleBlockEntityData", at = @At("RETURN"))
    private void flashbackNeoForgeFixed$rebuildReplayCopycatModel(
            ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || !(minecraft.getSingleplayerServer() instanceof ReplayServer)) {
            return;
        }
        BlockEntity blockEntity = level.getBlockEntity(packet.getPos());
        if (blockEntity == null || !blockEntity.getClass().getName()
                .startsWith("com.copycatsplus.copycats.")) {
            return;
        }

        // Copycats' material lives in NeoForge ModelData. Sodium can otherwise keep the mesh it
        // built from the empty material while the exact replay tag is arriving, producing either
        // an empty copycat or both old and new meshes until an unrelated later chunk rebuild.
        blockEntity.requestModelDataUpdate();
        var state = blockEntity.getBlockState();
        minecraft.levelRenderer.setBlockDirty(packet.getPos(), state, state);
    }

    @Inject(method = "handleMoveEntity", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$preservePlotMoveSpace(ClientboundMoveEntityPacket packet, CallbackInfo ci) {
        ClientLevel level = Minecraft.getInstance().level;
        if (FlashbackNeoForgeFixed.isSableLoaded && level != null) {
            SableReplayRidingCompat.beforeMovement(level, packet.getEntity(level), packet);
        }
    }

    @Inject(method = "handleMoveEntity", at = @At("RETURN"))
    private void flashbackNeoForgeFixed$rememberPlotMove(ClientboundMoveEntityPacket packet, CallbackInfo ci) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            ReplayAuthoritativeEntityCompat.afterMove(level, packet);
        }
        if (FlashbackNeoForgeFixed.isSableLoaded && level != null) {
            SableReplayRidingCompat.afterMovement(level, packet.getEntity(level));
        }
    }

    @Inject(method = "handleTeleportEntity", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$preservePlotTeleportSpace(
            ClientboundTeleportEntityPacket packet, CallbackInfo ci) {
        // Must run before LivingEntity#lerpTo: Smooth Movement's TAIL handler reads this flag while
        // the teleport packet is being applied.
        SmoothMovementReplayCompat.updateClientState();
        ClientLevel level = Minecraft.getInstance().level;
        if (FlashbackNeoForgeFixed.isSableLoaded && level != null) {
            SableReplayRidingCompat.beforeMovement(level, level.getEntity(packet.getId()), packet);
        }
    }

    @Inject(method = "handleTeleportEntity", at = @At("RETURN"))
    private void flashbackNeoForgeFixed$rememberPlotTeleport(
            ClientboundTeleportEntityPacket packet, CallbackInfo ci) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            ReplayAuthoritativeEntityCompat.afterTeleport(level, packet);
            SmoothMovementReplayCompat.clampTeleportInterpolation(
                    level.getEntity(packet.getId()));
        }
        if (FlashbackNeoForgeFixed.isSableLoaded && level != null) {
            SableReplayRidingCompat.afterMovement(level, level.getEntity(packet.getId()));
        }
    }

    @Inject(method = "handleAddEntity", at = @At("RETURN"))
    private void flashbackNeoForgeFixed$resetReusedRidingId(ClientboundAddEntityPacket packet, CallbackInfo ci) {
        ClientLevel level = Minecraft.getInstance().level;
        ReplayDeferredEntityPayloads.onAddEntity(packet.getId());
        if (FlashbackNeoForgeFixed.isSableLoaded && level != null) {
            SableReplayRidingCompat.onAddEntity(level, packet);
        }
    }

    // RETURN targets every return instruction, including vanilla's early "unknown vehicle" path.
    // That turns a packet-order failure into a pending relationship instead of losing it forever.
    @Inject(method = "handleSetEntityPassengersPacket", at = @At("RETURN"))
    private void flashbackNeoForgeFixed$rememberRiding(ClientboundSetPassengersPacket packet, CallbackInfo ci) {
        ClientLevel level = Minecraft.getInstance().level;
        if (FlashbackNeoForgeFixed.isSableLoaded && level != null) {
            SableReplayRidingCompat.onPassengers(level, packet);
        }
    }

    @Inject(method = "handleRemoveEntities", at = @At("RETURN"))
    private void flashbackNeoForgeFixed$forgetRemovedRidingEntities(
            ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        ClientLevel level = Minecraft.getInstance().level;
        ReplayAuthoritativeEntityCompat.remove(packet.getEntityIds());
        ReplayDeferredEntityPayloads.remove(packet.getEntityIds());
        if (FlashbackNeoForgeFixed.isSableLoaded && level != null) {
            SableReplayRidingCompat.onRemoveEntities(level, packet.getEntityIds());
        }
    }

    @Inject(method = "handleLogin", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$resetRidingOnLogin(ClientboundLoginPacket packet, CallbackInfo ci) {
        ModdedPayloadSnapshotCache.reset();
        InboundPayloadCapture.reset();
        BlockEntityPacketSnapshotCache.reset();
        ReplayAuthoritativeEntityCompat.reset();
        ReplayCreateElevatorCompat.reset();
        ReplayDeferredEntityPayloads.reset();
        if (FlashbackNeoForgeFixed.isSableLoaded) {
            SableReplayRidingCompat.reset();
        }
    }

    @Inject(method = "handleLogin", at = @At("RETURN"))
    private void flashbackNeoForgeFixed$clearStaffOnReplayLogin(ClientboundLoginPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().getSingleplayerServer() instanceof ReplayServer) {
            SimulatedPhysicsStaffReplayCompat.resetClientState();
        }
    }

    @Inject(method = "handleRespawn", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$resetRidingOnRespawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
        ReplayAuthoritativeEntityCompat.reset();
        ReplayCreateElevatorCompat.reset();
        ReplayDeferredEntityPayloads.reset();
        if (FlashbackNeoForgeFixed.isSableLoaded) {
            SableReplayRidingCompat.reset();
        }
    }
}
