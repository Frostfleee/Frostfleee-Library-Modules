# Frostfleee Library Modules

Frostfleee's shared library for Minecraft mods: the ragdoll physics engine, and the ragdolls built on it. It does nothing on its own. **Ragdoll Deaths** and **Ragdoll Stuff** carry it inside their own jars, so players never install it by hand; Mod Menu lists it under the mod that brought it.

Current version: **Frostfleee Library Modules v1.0.0**, for Minecraft 1.21 to 1.21.11 and 26.1 to 26.3 on Fabric, Quilt, NeoForge and Forge.

## What is in it

- **The physics engine** (`physics/`): rigid boxes, ball joints and hinges, contacts with every block's collision shape, water and lava, sleeping, and a time budget. It knows nothing about Minecraft.
- **The ragdoll rules** (`core/`): how each kind of body moves and falls, the joints of each kind of mob, the settings.
- **Client ragdolls** (`client/`): a dead mob's model turned into bodies, drawn part by part as the physics moves them. They stay off until a mod turns them on: Ragdoll Deaths does, with its own settings.
- **Server ragdolls** (`server/`, `rig/`, `net/`): the same bodies run on a server, built from each mob's measured rig (the server has no models), with the messages that tell players where they are. The client draws them where the server says (`client/RemoteRagdolls`). Ragdoll Stuff uses these.

## Rigs

A server builds a mob's body from `frostfleeelib/rigs.json`: every mob's boxes and joints, measured from its model by the client's own ragdoll builder. Run the measurement again after a change to how ragdolls are built, or for a new game version:

```
./gradlew runClient "-PdumpRigs=<full path to src/main/resources/frostfleeelib/rigs.json>"
```

The game creates a world, kills every kind of mob (and its baby, where it has a model of its own) in front of the camera, writes the file and quits. A player uses the mannequin's rig. A mob that has no rig (a modded one) gets a single box the size of its hitbox.

## For mods that use it

- Turn the client death ragdolls on: `RagdollClient.enableDeathRagdolls(configFolder, settingsScreenFactory)`.
- Server bodies: `ServerRagdolls.start(entity, living)`, `ServerRagdolls.tick(level)` every level tick, `ServerRagdolls.end(body)`, and a `ServerRagdolls.Listener` to hear about them. Send players `RagdollMessages` in a payload of your own; on the client hand them to `RemoteRagdolls.receive`.
- Two mods may carry different versions of the library: the loader keeps the newest. Anything public stays working in later versions.

## Building

The library is never shipped on its own: Ragdoll Deaths and Ragdoll Stuff carry it inside their jars, the way mods carry Fabric API, so players install one file. `./build-all.sh` builds the library jars the mods pack inside, into a build folder out of sight (`%LOCALAPPDATA%/frostfleeelib-build/library-jars/<Loader>/<version>/`), so build the library before the mods. The release gate is `./release-check.sh`.

## License

MIT.
