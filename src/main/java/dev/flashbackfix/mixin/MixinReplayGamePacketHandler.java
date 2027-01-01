package dev.flashbackfix.mixin;

import com.moulberry.flashback.playback.ReplayGamePacketHandler;
import com.moulberry.flashback.playback.ReplayServer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.flashbackfix.compat.CreateContraptionSnapshotCompat;
import dev.flashbackfix.compat.PowerGridReplayCompat;
import dev.flashbackfix.compat.ReplayComplexSpawnPairing;
import dev.flashbackfix.compat.ReplayBlockPaletteRemap;
import dev.flashbackfix.ext.ReplayGamePacketHandlerComplexSpawnExt;
import dev.flashbackfix.ext.ReplayGamePacketHandlerPowerGridExt;
import dev.flashbackfix.ext.ReplayServerCatchupExt;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies complex spawn data recorded by MixinRecorder back onto the entity it belongs to. Reuses
 * getEntityOrPending so this works whether the entity has already been flushed into the level or is
 * still sitting in the pending-entities map from the same snapshot/tick batch.
 */
@Mixin(ReplayGamePacketHandler.class)
public class MixinReplayGamePacketHandler implements ReplayGamePacketHandlerComplexSpawnExt,
        ReplayGamePacketHandlerPowerGridExt {

    private static final Logger LOGGER = LoggerFactory.getLogger("FlashbackNeoForgeFixed");
    private static final Set<String> LOGGED_ENTITY_DATA_SCHEMA_MISMATCHES =
            ConcurrentHashMap.newKeySet();

    @Unique
    private Set<Entity> flashbackNeoForgeFixed$deferredComplexSpawns;

    @Unique
    private Map<Integer, CompoundTag> flashbackNeoForgeFixed$pendingPowerGridEntityData;

    @Shadow
    @Final
    private ReplayServer replayServer;

    @Shadow
    private Entity getEntityOrPending(int entityId) {
        throw new UnsupportedOperationException();
    }

    @Shadow
    public ServerLevel level() {
        throw new UnsupportedOperationException();
    }

    @Shadow
    public void flushPendingEntities() {
        throw new UnsupportedOperationException();
    }

    @Shadow
    private Int2ObjectMap<Entity> pendingEntities;

    @Shadow
    private void forward(Entity entity, Packet<?> packet) {
        throw new UnsupportedOperationException();
    }

    /**
     * Apply timeline riding relationships on the physical client in their exact recorded order.
     * Reconstructing them in the fake server delays the vanilla passengers packet until entity
     * tracking runs, while the following modded seat packet is forwarded immediately. Cobblemon
     * then observes the seat update before the passenger exists and the recorded player is rendered
     * beside the Pokemon. Snapshot relationships still use Flashback's normal fake-server path so
     * a viewer joining after snapshot processing receives them from ordinary entity pairing.
     */
    @Inject(method = "handleSetEntityPassengersPacket", at = @At("HEAD"), cancellable = true)
    private void flashbackNeoForgeFixed$forwardTimelinePassengersInRecordedOrder(
            ClientboundSetPassengersPacket packet, CallbackInfo ci) {
        if (this.replayServer.isProcessingSnapshot) {
            return;
        }

        ReplayServerCatchupExt catchup = (ReplayServerCatchupExt) this.replayServer;
        var viewers = this.replayServer.getReplayViewers();
        if (viewers.isEmpty()) {
            catchup.flashbackNeoForgeFixed$queueForNewViewers(packet);
        } else if (!catchup.flashbackNeoForgeFixed$deferUntilSnapshotDelivered(packet)) {
            for (ServerPlayer viewer : viewers) {
                viewer.connection.send(packet);
            }
        }
        ci.cancel();
    }

    @Unique
    private Set<Entity> flashbackNeoForgeFixed$deferredComplexSpawns() {
        if (this.flashbackNeoForgeFixed$deferredComplexSpawns == null) {
            this.flashbackNeoForgeFixed$deferredComplexSpawns =
                    Collections.newSetFromMap(new IdentityHashMap<>());
        }
        return this.flashbackNeoForgeFixed$deferredComplexSpawns;
    }

    @Unique
    private Map<Integer, CompoundTag> flashbackNeoForgeFixed$pendingPowerGridEntityData() {
        if (this.flashbackNeoForgeFixed$pendingPowerGridEntityData == null) {
            this.flashbackNeoForgeFixed$pendingPowerGridEntityData = new HashMap<>();
        }
        return this.flashbackNeoForgeFixed$pendingPowerGridEntityData;
    }

    /**
     * A mod may inspect an entity during addFreshEntity before NeoForge sends pairing data. Keep an
     * uninitialized complex-spawn entity pending until its recorded AdvancedAddEntityPayload arrives.
     */
    @Redirect(method = "flushPendingEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean flashbackNeoForgeFixed$deferUninitializedComplexSpawn(
            ServerLevel level, Entity entity) {
        if (PowerGridReplayCompat.isUninitializedWire(entity)) {
            if (this.flashbackNeoForgeFixed$deferredComplexSpawns().add(entity)) {
                LOGGER.warn("Deferring replay PowerGrid wire {} ({}) until its entity data arrives",
                        entity.getId(), entity.getType());
            }
            return false;
        }

        if (entity instanceof IEntityWithComplexSpawn complexSpawn) {
            try {
                flashbackNeoForgeFixed$validateComplexSpawnRoundTrip(entity, complexSpawn);
            } catch (RuntimeException exception) {
                if (this.flashbackNeoForgeFixed$deferredComplexSpawns().add(entity)) {
                    LOGGER.warn("Deferring replay entity {} ({}) until its complex spawn data arrives: {}",
                            entity.getId(), entity.getType(), exception.toString());
                }
                return false;
            }
        }

        this.flashbackNeoForgeFixed$deferredComplexSpawns().remove(entity);
        return level.addFreshEntity(entity);
    }

    @Inject(method = "handleAddEntity", at = @At("TAIL"))
    private void flashbackNeoForgeFixed$applyDeferredPowerGridDataOnSpawn(
            ClientboundAddEntityPacket packet, CallbackInfo ci) {
        CompoundTag data = this.flashbackNeoForgeFixed$pendingPowerGridEntityData()
                .remove(packet.getId());
        if (data != null) {
            this.flashbackNeoForgeFixed$applyPowerGridEntityData(packet.getId(), data);
        }
    }

    @Inject(method = "handleRemoveEntities", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$discardRemovedPowerGridData(
            ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        if (this.flashbackNeoForgeFixed$pendingPowerGridEntityData == null) {
            return;
        }
        packet.getEntityIds().forEach(
                (int id) -> this.flashbackNeoForgeFixed$pendingPowerGridEntityData.remove(id));
    }

    @Override
    public void flashbackNeoForgeFixed$applyPowerGridEntityData(
            int entityId, CompoundTag data) {
        Entity entity = this.getEntityOrPending(entityId);
        if (entity == null) {
            this.flashbackNeoForgeFixed$pendingPowerGridEntityData().put(entityId, data.copy());
            return;
        }
        if (!PowerGridReplayCompat.isWire(entity)) {
            LOGGER.warn("Ignoring PowerGrid entity data for non-wire replay entity {} ({})",
                    entityId, entity.getType());
            return;
        }

        boolean wasPending = this.pendingEntities.get(entityId) == entity;
        try {
            PowerGridReplayCompat.applyEntityData(entity, data);
            this.flashbackNeoForgeFixed$pendingPowerGridEntityData().remove(entityId);
            this.flashbackNeoForgeFixed$deferredComplexSpawns().remove(entity);
            if (wasPending) {
                this.flushPendingEntities();
            }
        } catch (RuntimeException exception) {
            this.flashbackNeoForgeFixed$pendingPowerGridEntityData().remove(entityId);
            this.flashbackNeoForgeFixed$deferredComplexSpawns().remove(entity);
            if (wasPending) {
                this.pendingEntities.remove(entityId);
            }
            entity.discard();
            LOGGER.error("Rejected invalid PowerGrid wire data for replay entity {} before pairing",
                    entityId, exception);
        }
    }

    @Override
    public void flashbackNeoForgeFixed$resetPowerGridEntityData() {
        if (this.flashbackNeoForgeFixed$pendingPowerGridEntityData != null) {
            this.flashbackNeoForgeFixed$pendingPowerGridEntityData.clear();
        }
        if (this.flashbackNeoForgeFixed$deferredComplexSpawns != null) {
            this.flashbackNeoForgeFixed$deferredComplexSpawns.removeIf(
                    PowerGridReplayCompat::isWire);
        }
    }

    /** Flashback normally clears every pending entity even when insertion was deliberately deferred. */
    @Redirect(method = "flushPendingEntities", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;clear()V"))
    private void flashbackNeoForgeFixed$retainDeferredComplexSpawns(
            Int2ObjectMap<Entity> pendingEntities) {
        Set<Entity> deferred = this.flashbackNeoForgeFixed$deferredComplexSpawns();
        if (deferred.isEmpty()) {
            pendingEntities.clear();
            return;
        }
        pendingEntities.int2ObjectEntrySet().removeIf(
                entry -> !deferred.contains(entry.getValue()));
        deferred.retainAll(pendingEntities.values());
    }

    /** Proves that pairing bytes can be decoded by a fresh client-side-shaped entity. */
    @Unique
    private static void flashbackNeoForgeFixed$validateComplexSpawnRoundTrip(
            Entity entity, IEntityWithComplexSpawn complexSpawn) {
        byte[] data;
        RegistryFriendlyByteBuf encoded = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), entity.registryAccess());
        try {
            complexSpawn.writeSpawnData(encoded);
            data = new byte[encoded.readableBytes()];
            encoded.getBytes(encoded.readerIndex(), data);
        } finally {
            encoded.release();
        }

        Entity probe = entity.getType().create(entity.level());
        if (!(probe instanceof IEntityWithComplexSpawn probeComplexSpawn)) {
            throw new IllegalStateException(
                    "Could not create a validation entity for " + entity.getType());
        }
        flashbackNeoForgeFixed$readComplexSpawnData(probe, probeComplexSpawn, data);

        RegistryFriendlyByteBuf reencoded = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), probe.registryAccess());
        try {
            probeComplexSpawn.writeSpawnData(reencoded);
        } finally {
            reencoded.release();
        }
    }

    /**
     * A replay can outlive the exact mod/schema set with which it was recorded. Entity metadata has
     * only a numeric field id, so applying an entry whose serializer no longer matches that id would
     * otherwise terminate the whole replay server. Preserve every compatible entry and omit only
     * entries that cannot possibly be assigned to the reconstructed entity.
     */
    @Inject(method = "handleSetEntityData", at = @At("HEAD"), cancellable = true)
    private void flashbackNeoForgeFixed$validateEntityDataSchema(
            ClientboundSetEntityDataPacket packet, CallbackInfo ci) {
        Entity entity = this.getEntityOrPending(packet.id());
        if (entity == null) {
            return;
        }

        SynchedEntityData.DataItem<?>[] items =
                ((AccessorSynchedEntityData) (Object) entity.getEntityData())
                        .flashbackNeoForgeFixed$getItemsById();
        List<SynchedEntityData.DataValue<?>> compatible = new ArrayList<>(packet.packedItems().size());
        boolean rejectedAny = false;
        for (SynchedEntityData.DataValue<?> incoming : packet.packedItems()) {
            int id = incoming.id();
            SynchedEntityData.DataItem<?> current = id >= 0 && id < items.length ? items[id] : null;
            if (current != null
                    && Objects.equals(incoming.serializer(), current.getAccessor().serializer())) {
                compatible.add(incoming);
                continue;
            }

            rejectedAny = true;
            int expectedSerializer = current == null ? -1
                    : EntityDataSerializers.getSerializedId(current.getAccessor().serializer());
            int incomingSerializer = EntityDataSerializers.getSerializedId(incoming.serializer());
            String mismatch = entity.getType() + ":" + id + ":"
                    + expectedSerializer + ":" + incomingSerializer;
            if (LOGGED_ENTITY_DATA_SCHEMA_MISMATCHES.add(mismatch)) {
                LOGGER.warn("Ignoring incompatible replay entity data field {} for {} (entity {}): "
                                + "expected serializer {}, recorded serializer {}",
                        id, entity.getType(), entity.getId(), expectedSerializer, incomingSerializer);
            }
        }

        if (!rejectedAny) {
            return;
        }

        if (!compatible.isEmpty()) {
            ClientboundSetEntityDataPacket sanitized =
                    new ClientboundSetEntityDataPacket(packet.id(), compatible);
            this.forward(entity, sanitized);
            entity.getEntityData().assignValues(compatible);
        }
        ci.cancel();
    }

    /**
     * Send the recorded client update directly to viewers without decoding it in the replay server.
     *
     * <p>A {@link ClientboundBlockEntityDataPacket} contains a client update tag, not necessarily a
     * server-persistence tag. Some modded block entities select their decoding path from that fact and
     * perform client-only work while loading it. Applying such a tag to Flashback's server-side mirror
     * can therefore crash (or partially mutate it) before the packet ever reaches the real client.
     * The recorded packet is already the authoritative client state, so keep it opaque on the replay
     * server and deliver the exact packet instead.</p>
     */
    @Inject(method = "handleBlockEntityData", at = @At("HEAD"), cancellable = true)
    private void flashbackNeoForgeFixed$preserveExactBlockEntityClientPacket(
            ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        ClientboundBlockEntityDataPacket replayPacket =
                this.flashbackNeoForgeFixed$retargetBlockEntityPacket(packet);
        ReplayServerCatchupExt replayState = (ReplayServerCatchupExt) this.replayServer;
        replayState.flashbackNeoForgeFixed$cacheChunkBlockEntityUpdate(replayPacket);
        var viewers = this.replayServer.getReplayViewers();
        if (!this.replayServer.isProcessingSnapshot && !viewers.isEmpty()) {
            for (ServerPlayer viewer : viewers) {
                viewer.connection.send(replayPacket);
            }
        }
        ci.cancel();
    }

    @Unique
    private ClientboundBlockEntityDataPacket flashbackNeoForgeFixed$retargetBlockEntityPacket(
            ClientboundBlockEntityDataPacket packet) {
        BlockEntity blockEntity = this.level().getChunkAt(packet.getPos()).getBlockEntity(
                packet.getPos(), net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.IMMEDIATE);
        if (blockEntity == null || blockEntity.getType() == packet.getType()) {
            return packet;
        }
        return this.flashbackNeoForgeFixed$createRetargetedBlockEntityPacket(
                packet.getPos(), packet.getType(), blockEntity.getType(), packet.getTag());
    }

    @Unique
    private ClientboundBlockEntityDataPacket flashbackNeoForgeFixed$createRetargetedBlockEntityPacket(
            net.minecraft.core.BlockPos pos,
            BlockEntityType<?> recordedType,
            BlockEntityType<?> actualType,
            net.minecraft.nbt.CompoundTag tag) {
        return InvokerClientboundBlockEntityDataPacket.flashbackNeoForgeFixed$create(
                pos.immutable(), actualType, tag.copy());
    }

    // Cache the recorded tags before Flashback applies the chunk to its fake server. Applying the
    // chunk can synchronously make the server send a reconstructed chunk to the viewer; caching at
    // TAIL is therefore too late for the connection-ordering hook below.
    @Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"))
    private void flashbackNeoForgeFixed$cacheChunkBlockEntityClientTagsBeforeApply(
            ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        packet.getChunkData().getBlockEntitiesTagsConsumer(packet.getX(), packet.getZ()).accept(
                (pos, type, tag) -> {
                    if (tag != null) {
                        ((ReplayServerCatchupExt) this.replayServer)
                                .flashbackNeoForgeFixed$cacheChunkBlockEntityUpdate(
                                        InvokerClientboundBlockEntityDataPacket
                                                .flashbackNeoForgeFixed$create(
                                                        pos.immutable(), type, tag.copy()));
                    }
                });
    }

    @WrapOperation(method = "handleLevelChunkWithLight", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunk;replaceWithPacketData(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/nbt/CompoundTag;Ljava/util/function/Consumer;)V"))
    private void flashbackNeoForgeFixed$translateRecordedBlockStates(LevelChunk chunk,
            FriendlyByteBuf buffer, CompoundTag heightmaps, Consumer<?> blockEntities,
            Operation<Void> original) {
        FriendlyByteBuf translated = ReplayBlockPaletteRemap.translate(this.replayServer, chunk, buffer);
        try {
            original.call(chunk, translated == null ? buffer : translated, heightmaps, blockEntities);
        } finally {
            if (translated != null) translated.release();
        }
    }

    // Chunk snapshots already contain each client block entity's exact update tag. Flashback loads
    // those tags into a server chunk, which changes their decoding path. Re-emit the raw tags after
    // normal chunk tracking so old recordings also recover client-only interpolation state on seek.
    @Inject(method = "handleLevelChunkWithLight", at = @At("TAIL"))
    private void flashbackNeoForgeFixed$preserveChunkBlockEntityClientTags(
            ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        packet.getChunkData().getBlockEntitiesTagsConsumer(packet.getX(), packet.getZ()).accept(
                (pos, type, tag) -> {
                    if (tag == null) {
                        return;
                    }
                    BlockEntity blockEntity = this.level().getChunkAt(pos).getBlockEntity(
                            pos, net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.IMMEDIATE);
                    BlockEntityType<?> actualType = blockEntity == null
                            ? type
                            : blockEntity.getType();
                    ClientboundBlockEntityDataPacket exact =
                            actualType == type
                                    ? InvokerClientboundBlockEntityDataPacket
                                            .flashbackNeoForgeFixed$create(
                                                    pos.immutable(), type, tag.copy())
                                    : this.flashbackNeoForgeFixed$createRetargetedBlockEntityPacket(
                                            pos, type, actualType, tag);
                    ((ReplayServerCatchupExt) this.replayServer)
                            .flashbackNeoForgeFixed$cacheChunkBlockEntityUpdate(exact);
                    // Live timeline updates may go straight through. Snapshot tags are published as
                    // one final image only after ReplayReader has completed every chunk, otherwise
                    // an early chunk can race a later seek and make the visible material alternate.
                    if (!this.replayServer.isProcessingSnapshot) {
                        for (ServerPlayer viewer : this.replayServer.getReplayViewers()) {
                            viewer.connection.send(exact);
                        }
                    }
                });
    }

    @Override
    public Entity flashbackNeoForgeFixed$applyComplexSpawnData(int entityId, byte[] data) {
        boolean wasPending = this.pendingEntities.containsKey(entityId);
        Entity entity = this.getEntityOrPending(entityId);
        if (!(entity instanceof IEntityWithComplexSpawn complexSpawn)) {
            LOGGER.warn("No IEntityWithComplexSpawn entity {} found for recorded complex spawn data (got {})", entityId, entity);
            return null;
        }

        // readSpawnData is not transactional. Create, for example, assigns several fields before it
        // discovers that the recorded contraption type is unavailable. Retrying pairing after that
        // failure serializes the half-initialized entity and disconnects the replay viewer. Decode
        // into an untracked entity of the same runtime type first, then prove that the resulting
        // state can also be written before touching Flashback's real pending/tracked entity.
        Entity probe = entity.getType().create(entity.level());
        if (!(probe instanceof IEntityWithComplexSpawn probeComplexSpawn)) {
            LOGGER.warn("Could not create validation entity for recorded complex spawn data {} ({})",
                    entityId, entity.getType());
            return null;
        }

        try {
            flashbackNeoForgeFixed$readComplexSpawnData(probe, probeComplexSpawn, data);

            RegistryFriendlyByteBuf validation = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), probe.registryAccess());
            try {
                probeComplexSpawn.writeSpawnData(validation);
            } finally {
                validation.release();
            }

            flashbackNeoForgeFixed$readComplexSpawnData(entity, complexSpawn, data);
            ReplayComplexSpawnPairing.clearInvalid(entity);
            this.flashbackNeoForgeFixed$deferredComplexSpawns().remove(entity);
            if (wasPending && this.pendingEntities.get(entityId) == entity) {
                this.flushPendingEntities();
            }
            return entity;
        } catch (Exception e) {
            ReplayComplexSpawnPairing.blockInvalid(entity);
            this.flashbackNeoForgeFixed$deferredComplexSpawns().remove(entity);
            if (wasPending && this.pendingEntities.get(entityId) == entity) {
                this.pendingEntities.remove(entityId);
            }
            entity.discard();
            LOGGER.error("Rejected invalid or incompatible complex spawn data for entity {} before replay pairing",
                    entity, e);
            return null;
        }
    }

    private static void flashbackNeoForgeFixed$readComplexSpawnData(
            Entity entity, IEntityWithComplexSpawn complexSpawn, byte[] data) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(
                Unpooled.wrappedBuffer(data), entity.registryAccess());
        try {
            complexSpawn.readSpawnData(buf);
            CreateContraptionSnapshotCompat.prepareForComplexSpawnSnapshot(entity);
        } finally {
            buf.release();
        }
    }
}
