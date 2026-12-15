package space.chunks.customname.paper

import io.papermc.paper.adventure.PaperAdventure
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.minecraft.network.chat.Component as VanillaComponent
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.SynchedEntityData.DataItem
import net.minecraft.network.syncher.SynchedEntityData.DataValue
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntityAttachment
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.phys.Vec3
import org.bukkit.GameMode
import org.bukkit.craftbukkit.entity.CraftEntity
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import org.joml.Vector3f
import space.chunks.customname.api.CustomName
import space.chunks.customname.paper.util.DataAccessors
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class CustomNameImpl(
    plugin: JavaPlugin,
    private val entity: Entity,
) : CustomName {

    private val nmsEntity = (entity as CraftEntity).handle
    private val seeThroughDisplayId: Int = nmsEntity.level().nextEntityId
    private val textDisplayId: Int = nmsEntity.level().nextEntityId

    private val trackedViewers = ConcurrentHashMap.newKeySet<Player>()
    private val state = AtomicReference(withEntityState(CustomNameState()))
    private val syncedState = AtomicReference(state.get())
    private val ticks = AtomicInteger()

    private val updateTask = entity.scheduler.runAtFixedRate(plugin, { tick() }, { CustomNameStorage.remove(entity.uniqueId, this) }, 1, 1)

    @Synchronized
    private fun tick() {
        val new = state.get()
        if (new.removed) return

        val old = syncedState.getAndSet(new)
        syncChanges(old, new)

        updateViewers()
        if (ticks.incrementAndGet() % RIDER_SYNC_INTERVAL == 0) syncRider()

        state.updateAndGet(::withEntityState)
    }

    private fun syncChanges(old: CustomNameState, new: CustomNameState) {
        if (old.isVisible() != new.isVisible()) return syncVisibility()
        if (!new.isVisible()) return

        if (old.sneaking != new.sneaking) syncData()
        if (old.textOffset != new.textOffset) syncTextOffset()
    }

    @Synchronized
    fun remove() {
        state.updateAndGet { it.copy(removed = true) }
        updateTask?.cancel()
        for (player in trackedViewers) {
            sendDestroyPacket(player)
        }
        trackedViewers.clear()
    }

    private fun updateViewers() {
        val currentViewers = entity.trackedBy
        for (viewer in currentViewers) {
            if (trackedViewers.add(viewer) && isVisible()) {
                sendSpawnPackets(viewer)
            }
        }

        val iterator = trackedViewers.iterator()
        while (iterator.hasNext()) {
            val viewer = iterator.next()
            if (!currentViewers.contains(viewer)) {
                sendDestroyPacket(viewer)
                iterator.remove()
            }
        }
    }

    override fun setName(nameCallback: (viewer: Audience) -> Component?) {
        state.updateAndGet { it.copy(nameCallback = nameCallback) }
        syncData()
    }

    override fun setHidden(hidden: Boolean) {
        state.updateAndGet { it.copy(hidden = hidden) }
    }

    override fun getName(viewer: Audience): Component? = state.get().nameCallback(viewer)
    override fun getTargetEntityId(): UUID = entity.uniqueId
    override fun isHidden(): Boolean = state.get().hidden

    private fun isVisible(): Boolean = syncedState.get().isVisible()

    private fun withEntityState(state: CustomNameState): CustomNameState =
        state.copy(
            sneaking = entity.isSneaking && !entity.isInsideVehicle,
            carryingPassengers = entity.passengers.isNotEmpty(),
            invisible = entity.isInvisible || entity is Player && entity.gameMode == GameMode.SPECTATOR,
            textOffset = calculateTextOffset(),
        )

    private fun getRiderPacket(): Packet<ClientGamePacketListener> {
        val passengerIds = entity.passengers.map { passenger -> passenger.entityId }
        if (!isVisible()) return DataAccessors.createSetPassengersPacket(entity.entityId, passengerIds.toIntArray())
        return DataAccessors.createSetPassengersPacket(
            entity.entityId,
            (passengerIds + seeThroughDisplayId + textDisplayId).toIntArray(),
        )
    }

    private fun calculateTextOffset(): Double =
        nmsEntity.attachments.getClamped(EntityAttachment.NAME_TAG, 0, 0f).y + NAMETAG_OFFSET - LINE_HEIGHT - passengerOffset()

    private fun passengerOffset(): Double =
        nmsEntity.getPassengerRidingPosition(nmsEntity).subtract(nmsEntity.position()).y

    private fun syncData() {
        if (!isVisible()) return

        for (player in trackedViewers) {
            player.send(ClientboundBundlePacket(syncDataPackets(player)))
        }
    }

    private fun syncVisibility() {
        for (player in trackedViewers) {
            if (isVisible()) sendSpawnPackets(player) else sendDestroyPacket(player)
        }
    }

    private fun syncTextOffset() {
        val translationPacket = ClientboundBundlePacket(
            listOf(translationPacket(seeThroughDisplayId), translationPacket(textDisplayId)),
        )
        for (player in trackedViewers) {
            player.send(translationPacket)
        }
    }

    private fun syncRider() {
        if (!isVisible()) return

        val riderPacket = getRiderPacket()
        for (player in trackedViewers) {
            player.send(riderPacket)
        }
    }

    private fun sendDestroyPacket(player: Player) {
        player.send(ClientboundRemoveEntitiesPacket(seeThroughDisplayId, textDisplayId))
    }

    private fun syncDataPackets(viewer: Player): List<Packet<in ClientGamePacketListener>> {
        val name = getName(viewer)
        val sneaking = syncedState.get().sneaking
        val text = if (name == null) VanillaComponent.empty() else PaperAdventure.asVanilla(name)
        val backgroundFlag = if (name == null) 0 else Display.TextDisplay.FLAG_USE_DEFAULT_BACKGROUND.toInt()
        val seeThroughFlag = if (sneaking) 0 else Display.TextDisplay.FLAG_SEE_THROUGH.toInt()

        return listOf(
            ClientboundSetEntityDataPacket(
                seeThroughDisplayId,
                listOf(
                    ofData(DataAccessors.DATA_TEXT_ID, text),
                    ofData(DataAccessors.DATA_STYLE_FLAGS_ID, (backgroundFlag or seeThroughFlag).toByte()),
                ),
            ),
            ClientboundSetEntityDataPacket(
                textDisplayId,
                listOf<DataValue<*>>(
                    ofData(DataAccessors.DATA_TEXT_ID, if (sneaking) VanillaComponent.empty() else text),
                ),
            ),
        )
    }

    private fun sendSpawnPackets(viewer: Player) {
        viewer.send(
            ClientboundBundlePacket(
                listOf<Packet<in ClientGamePacketListener>>(
                    spawnPacket(seeThroughDisplayId),
                    initialDataPacket(seeThroughDisplayId, SEE_THROUGH_TEXT_OPACITY),
                    spawnPacket(textDisplayId),
                    initialDataPacket(textDisplayId, TEXT_OPACITY),
                ) + syncDataPackets(viewer) + getRiderPacket(),
            ),
        )
    }

    private fun spawnPacket(entityId: Int): Packet<ClientGamePacketListener> {
        val location = entity.location

        return ClientboundAddEntityPacket(
            entityId,
            UUID.randomUUID(),
            location.x(),
            location.y() + passengerOffset(),
            location.z(),
            0f,
            0f,
            EntityTypes.TEXT_DISPLAY,
            0,
            Vec3.ZERO,
            0.0,
        )
    }

    private fun initialDataPacket(entityId: Int, opacity: Byte): Packet<ClientGamePacketListener> =
        ClientboundSetEntityDataPacket(
            entityId,
            listOf(
                translation(),
                ofData(DataAccessors.DATA_BILLBOARD_RENDER_CONSTRAINTS_ID, BILLBOARD_CENTER),
                ofData(DataAccessors.DATA_LINE_WIDTH_ID, Int.MAX_VALUE),
                ofData(DataAccessors.DATA_BACKGROUND_COLOR_ID, 0),
                ofData(DataAccessors.DATA_TEXT_OPACITY_ID, opacity),
            ),
        )

    private fun translationPacket(entityId: Int): Packet<ClientGamePacketListener> =
        ClientboundSetEntityDataPacket(entityId, listOf(translation()))

    private fun translation(): DataValue<*> =
        ofData(DataAccessors.DATA_TRANSLATION_ID, Vector3f(0f, syncedState.get().textOffset.toFloat(), 0f))

    private fun <T : Any> ofData(data: EntityDataAccessor<T>, value: T): DataValue<T> = DataItem(data, value).value()

    private fun Player.send(packet: Packet<*>) {
        (this as CraftPlayer).handle.connection.send(packet)
    }

    private data class CustomNameState(
        val nameCallback: (viewer: Audience) -> Component? = { null },
        val hidden: Boolean = false,
        val sneaking: Boolean = false,
        val carryingPassengers: Boolean = false,
        val invisible: Boolean = false,
        val textOffset: Double = 0.0,
        val removed: Boolean = false,
    ) {
        fun isVisible(): Boolean = !hidden && !carryingPassengers && !invisible
    }

    private companion object {
        const val RIDER_SYNC_INTERVAL = 20
        const val NAMETAG_OFFSET = 0.5
        const val LINE_HEIGHT = 9 * 0.025
        const val BILLBOARD_CENTER: Byte = 3
        const val TEXT_OPACITY: Byte = -1
        const val SEE_THROUGH_TEXT_OPACITY: Byte = -128
    }
}
