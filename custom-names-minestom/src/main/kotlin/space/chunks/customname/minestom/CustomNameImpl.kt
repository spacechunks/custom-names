package space.chunks.customname.minestom

import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.Entity
import net.minestom.server.entity.EntityType
import net.minestom.server.entity.GameMode
import net.minestom.server.entity.LivingEntity
import net.minestom.server.entity.Metadata
import net.minestom.server.entity.MetadataDef
import net.minestom.server.entity.Player
import net.minestom.server.entity.attribute.Attribute
import net.minestom.server.network.packet.server.play.BundlePacket
import net.minestom.server.network.packet.server.play.DestroyEntitiesPacket
import net.minestom.server.network.packet.server.play.EntityMetaDataPacket
import net.minestom.server.network.packet.server.play.SetPassengersPacket
import net.minestom.server.network.packet.server.play.SpawnEntityPacket
import space.chunks.customname.api.CustomName
import java.util.HashMap
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class CustomNameImpl(
    private val entity: Entity,
) : CustomName {

    private val seeThroughDisplayId: Int = Entity.generateId()
    private val textDisplayId: Int = Entity.generateId()

    private val trackedViewers = ConcurrentHashMap.newKeySet<Player>()
    private val state = AtomicReference(withEntityState(CustomNameState()))
    private val syncedState = AtomicReference(state.get())
    private val ticks = AtomicInteger()

    @Synchronized
    fun tick() {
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
        for (player in trackedViewers) {
            sendDestroyPacket(player)
        }
        trackedViewers.clear()
    }

    fun removeViewer(player: Player) {
        trackedViewers.remove(player)
    }

    private fun updateViewers() {
        val currentViewers = entity.viewers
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
    override fun getTargetEntityId(): UUID = entity.uuid
    override fun isHidden(): Boolean = state.get().hidden

    private fun isVisible(): Boolean = syncedState.get().isVisible()

    private fun withEntityState(state: CustomNameState): CustomNameState =
        state.copy(
            sneaking = entity.isSneaking && entity.vehicle == null,
            carryingPassengers = entity.hasPassenger(),
            invisible = entity.isInvisible || entity is Player && entity.gameMode == GameMode.SPECTATOR,
            textOffset = calculateTextOffset(),
        )

    private fun getRiderPacket(): SetPassengersPacket {
        val passengerIds = entity.passengers.map { passenger -> passenger.entityId }
        if (!isVisible()) return SetPassengersPacket(entity.entityId, passengerIds)
        return SetPassengersPacket(entity.entityId, passengerIds + seeThroughDisplayId + textDisplayId)
    }

    private fun calculateTextOffset(): Double =
        attachmentOffset("NAME_TAG") + NAMETAG_OFFSET - LINE_HEIGHT - attachmentOffset("PASSENGER")

    private fun attachmentOffset(attachment: String): Double {
        val entityType = entity.entityType
        val offset = entityType.entityAttachments(attachment)?.firstOrNull()?.y() ?: entityType.height()
        val scale = (entity as? LivingEntity)?.getAttributeValue(Attribute.SCALE) ?: 1.0
        return offset * scale
    }

    private fun syncData() {
        if (!isVisible()) return

        for (player in trackedViewers) {
            player.sendPackets(BundlePacket(), *syncDataPackets(player), BundlePacket())
        }
    }

    private fun syncVisibility() {
        for (player in trackedViewers) {
            if (isVisible()) sendSpawnPackets(player) else sendDestroyPacket(player)
        }
    }

    private fun syncTextOffset() {
        for (player in trackedViewers) {
            player.sendPackets(
                BundlePacket(),
                translationPacket(seeThroughDisplayId),
                translationPacket(textDisplayId),
                BundlePacket(),
            )
        }
    }

    private fun syncRider() {
        if (!isVisible()) return

        val riderPacket = getRiderPacket()
        for (player in trackedViewers) {
            player.sendPacket(riderPacket)
        }
    }

    private fun sendDestroyPacket(player: Player) {
        player.sendPacket(DestroyEntitiesPacket(listOf(seeThroughDisplayId, textDisplayId)))
    }

    private fun syncDataPackets(viewer: Player): Array<EntityMetaDataPacket> {
        val name = getName(viewer)
        val sneaking = syncedState.get().sneaking
        val text = name ?: Component.empty()
        val backgroundFlag = if (name == null) 0 else DEFAULT_BACKGROUND_FLAG
        val seeThroughFlag = if (sneaking) 0 else SEE_THROUGH_FLAG

        val seeThroughEntries = HashMap<Int, Metadata.Entry<*>>()
        seeThroughEntries[MetadataDef.TextDisplay.TEXT.index()] = Metadata.Component(text)
        seeThroughEntries[MetadataDef.TextDisplay.TEXT_DISPLAY_FLAGS.index()] =
            Metadata.Byte((backgroundFlag or seeThroughFlag).toByte())

        val textEntries = HashMap<Int, Metadata.Entry<*>>()
        textEntries[MetadataDef.TextDisplay.TEXT.index()] = Metadata.Component(if (sneaking) Component.empty() else text)

        return arrayOf(
            EntityMetaDataPacket(seeThroughDisplayId, seeThroughEntries),
            EntityMetaDataPacket(textDisplayId, textEntries),
        )
    }

    private fun sendSpawnPackets(viewer: Player) {
        viewer.sendPackets(
            BundlePacket(),
            spawnPacket(seeThroughDisplayId),
            initialDataPacket(seeThroughDisplayId, SEE_THROUGH_TEXT_OPACITY),
            spawnPacket(textDisplayId),
            initialDataPacket(textDisplayId, TEXT_OPACITY),
            *syncDataPackets(viewer),
            getRiderPacket(),
            BundlePacket(),
        )
    }

    private fun spawnPacket(entityId: Int): SpawnEntityPacket =
        SpawnEntityPacket(
            entityId,
            UUID.randomUUID(),
            EntityType.TEXT_DISPLAY,
            entity.position.add(0.0, attachmentOffset("PASSENGER"), 0.0),
            0f,
            0,
            Vec.ZERO,
        )

    private fun initialDataPacket(entityId: Int, opacity: Byte): EntityMetaDataPacket {
        val entries = HashMap<Int, Metadata.Entry<*>>()
        entries[MetadataDef.Display.TRANSLATION.index()] = translation()
        entries[MetadataDef.Display.BILLBOARD_CONSTRAINTS.index()] = Metadata.Byte(BILLBOARD_CENTER)
        entries[MetadataDef.TextDisplay.LINE_WIDTH.index()] = Metadata.VarInt(Int.MAX_VALUE)
        entries[MetadataDef.TextDisplay.BACKGROUND_COLOR.index()] = Metadata.VarInt(0)
        entries[MetadataDef.TextDisplay.TEXT_OPACITY.index()] = Metadata.Byte(opacity)
        return EntityMetaDataPacket(entityId, entries)
    }

    private fun translationPacket(entityId: Int): EntityMetaDataPacket =
        EntityMetaDataPacket(entityId, mapOf(MetadataDef.Display.TRANSLATION.index() to translation()))

    private fun translation(): Metadata.Entry<*> = Metadata.Vector3(Vec(0.0, syncedState.get().textOffset, 0.0))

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
        const val SEE_THROUGH_FLAG = 2
        const val DEFAULT_BACKGROUND_FLAG = 4
        const val TEXT_OPACITY: Byte = -1
        const val SEE_THROUGH_TEXT_OPACITY: Byte = -128
    }
}
