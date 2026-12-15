package space.chunks.customname.paper

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object CustomNameStorage {

    private val storage = ConcurrentHashMap<UUID, CustomNameImpl>()

    fun get(uuid: UUID): CustomNameImpl? = storage[uuid]

    fun register(uuid: UUID, name: CustomNameImpl) {
        storage[uuid] = name
    }

    fun remove(uuid: UUID) {
        storage.remove(uuid)?.remove()
    }

    fun remove(uuid: UUID, name: CustomNameImpl) {
        if (storage.remove(uuid, name)) name.remove()
    }

    fun clear() {
        storage.values.forEach { it.remove() }
        storage.clear()
    }

}
