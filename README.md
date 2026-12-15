# Custom Names

Allows you to register custom names on top of entities. The names are fully client side and correctly synced between players.

## Installation

Add the repository as a git submodule and compile the sources into your project.

```
git submodule add https://github.com/spacechunks/custom-names.git custom-names
```

```kotlin
sourceSets {
    main {
        kotlin {
            srcDir("custom-names/custom-names-api/src/main/kotlin")
            srcDir("custom-names/custom-names-paper/src/main/kotlin") // or custom-names-minestom
            exclude("**/CustomNamesPlugin.kt")
        }
    }
}
```

On Paper you also need [paperweight-userdev](https://docs.papermc.io/paper/dev/userdev) and `xyz.jpenilla:reflection-remapper`.

## Usage

### Paper

```kotlin
class MyPlugin : JavaPlugin() {

    private val manager = CustomNameManagerImpl(this)

    override fun onEnable() {
        manager.registerListeners()
    }

    override fun onDisable() {
        manager.stop()
    }

}
```

### Minestom

```kotlin
CustomNamesMinestom.init()
val manager = CustomNamesMinestom.getManager()

// on shutdown
CustomNamesMinestom.shutdown()
```

## Credits

This project started as a Kotlin port of [Owen1212055's Custom Names POC](https://github.com/Owen1212055/CustomNames). The original plugin were created by him.
