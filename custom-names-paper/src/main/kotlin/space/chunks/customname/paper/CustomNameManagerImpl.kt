package space.chunks.customname.paper

import org.bukkit.Bukkit
import org.bukkit.entity.Entity
import org.bukkit.plugin.java.JavaPlugin
import space.chunks.customname.api.CustomNameManager
import space.chunks.customname.paper.listener.EntityRemoveListener
import space.chunks.customname.paper.listener.PlayerQuitListener

class CustomNameManagerImpl(
    private val plugin: JavaPlugin,
) : CustomNameManager<Entity> {

    fun registerListeners() {
        val manager = Bukkit.getPluginManager()
        manager.registerEvents(PlayerQuitListener(plugin), plugin)
        manager.registerEvents(EntityRemoveListener(), plugin)
    }

    fun stop() {
        CustomNameStorage.clear()
        Bukkit.getGlobalRegionScheduler().cancelTasks(plugin)
    }

    override fun forEntity(entity: Entity): CustomNameImpl {
        val existing = CustomNameStorage.get(entity.uniqueId)
        if (existing != null) return existing

        val customName = CustomNameImpl(plugin, entity)
        CustomNameStorage.register(entity.uniqueId, customName)
        return customName
    }

    override fun unregister(entity: Entity) {
        CustomNameStorage.remove(entity.uniqueId)
    }

}
