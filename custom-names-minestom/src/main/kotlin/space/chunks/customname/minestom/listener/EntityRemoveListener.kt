package space.chunks.customname.minestom.listener

import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import net.minestom.server.event.entity.EntityDespawnEvent
import space.chunks.customname.minestom.CustomNameStorage

object EntityRemoveListener {

    fun register(node: EventNode<Event>) {
        node.addListener(EntityDespawnEvent::class.java) { event ->
            CustomNameStorage.remove(event.entity.uuid)
        }
    }

}
