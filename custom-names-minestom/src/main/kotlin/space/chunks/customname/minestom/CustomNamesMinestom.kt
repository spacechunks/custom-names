package space.chunks.customname.minestom

import net.minestom.server.MinecraftServer
import net.minestom.server.entity.Entity
import net.minestom.server.event.EventNode
import space.chunks.customname.api.CustomNameManager
import space.chunks.customname.minestom.listener.EntityRemoveListener
import space.chunks.customname.minestom.listener.EntityTickListener
import space.chunks.customname.minestom.listener.PlayerRespawnListener

object CustomNamesMinestom {

    private val customNameManager = CustomNameManagerImpl()
    private val node = EventNode.all("custom-names")

    fun getManager(): CustomNameManager<Entity> = customNameManager

    fun init() {
        if (node.parent != null) return

        EntityTickListener.register(node)
        EntityRemoveListener.register(node)
        PlayerRespawnListener.register(node)

        MinecraftServer.getGlobalEventHandler().addChild(node)
    }

    fun shutdown() {
        if (node.parent == null) return
        
        MinecraftServer.getGlobalEventHandler().removeChild(node)
        CustomNameStorage.clear()
    }

}
