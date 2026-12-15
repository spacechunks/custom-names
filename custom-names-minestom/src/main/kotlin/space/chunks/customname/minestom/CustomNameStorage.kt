package space.chunks.customname.minestom

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object CustomNameStorage {

    private val storage = ConcurrentHashMap<UUID, CustomNameImpl>()

    fun getAll(): Collection<CustomNameImpl> = storage.values

    fun get(uuid: UUID): CustomNameImpl? = storage[uuid]

    fun register(uuid: UUID, name: CustomNameImpl) {
        storage[uuid] = name
    }

    fun remove(uuid: UUID) {
        storage.remove(uuid)?.remove()
    }

    fun clear() {
        storage.values.forEach { it.remove() }
        storage.clear()
    }

}
