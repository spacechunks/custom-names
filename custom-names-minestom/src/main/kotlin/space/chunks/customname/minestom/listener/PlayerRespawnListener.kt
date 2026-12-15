package space.chunks.customname.minestom.listener

import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import net.minestom.server.event.player.PlayerRespawnEvent
import space.chunks.customname.minestom.CustomNameStorage

object PlayerRespawnListener {

    fun register(node: EventNode<Event>) {
        node.addListener(PlayerRespawnEvent::class.java) { event ->
            for (customName in CustomNameStorage.getAll()) {
                customName.removeViewer(event.player)
            }
        }
    }

}
