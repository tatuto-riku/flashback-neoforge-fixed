<p align="center"><img src="./images/icon.png" alt="Logo" width="200"></p>
<p align="center"><sub>Icon by <a href="https://github.com/ArthurSimin">ArthurSimin</a></sub></p>
<h1 align="center">Flashback Neoforge Fixed<br>
	<a href="https://www.curseforge.com/minecraft/mc-mods/flashback-neoforge-fixed"><img src="https://img.shields.io/curseforge/dt/1671440?logo=curseforge&label=&suffix=%20&style=flat&color=242629&labelColor=F16436&logoColor=1C1C1C" alt="CurseForge"></a>
    <a href="https://modrinth.com/mod/flashback-neoforge-fixed"><img src="https://img.shields.io/modrinth/dt/flashback-neoforge-fixed?logo=modrinth&label=&suffix=%20&style=flat&color=242629&labelColor=5CA424&logoColor=1C1C1C" alt="Modrinth"></a>
</h1>

Compatibility fixes for running [Flashback](https://modrinth.com/mod/flashback) on
NeoForge 1.21.1 through Sinytra Connector. The mod preserves modded packets and replay
snapshot state, with additional compatibility for Create, Sable-based sub-levels and Loconautics,
Create: Aeronautics, Create: Cosmonautics, Immersive Vehicles, Voxy, and several
rendering integrations.

<img src="./images/aeronautics.png">

<p align="center">
  <a href="https://www.curseforge.com/minecraft/mc-mods/flashback-neoforge-fixed">
    <img src="./images/curseforge.svg">
  </a>
  <a href="https://modrinth.com/mod/flashback-neoforge-fixed">
    <img src="./images/modrinth.svg">
  </a>
</p>

<h1>Requirements</h1>

- Minecraft 1.21.1
- NeoForge 21.1 or newer
- [Sinytra Connector](https://www.curseforge.com/minecraft/mc-mods/sinytra-connector)
- [Forgified Fabric API](https://www.curseforge.com/minecraft/mc-mods/forgified-fabric-api)
- [Flashback](https://modrinth.com/mod/flashback) 0.39 or newer

Sable, Create, Voxy, and the other supported integrations are optional.

Mods can keep a clientbound custom payload that has no replay-visible effect out of new
recordings by calling
`ReplayPayloadPolicy.registerRecordingExclusion(ResourceLocation)`. Users can add payload IDs to
`ignoredCustomPayloads` in `config/flashback_neoforge_fixed.json`; the file is reloaded whenever a
recording starts. World-state payloads such as `lss:voxel_column` must not be excluded.

When Simple Voice Chat is installed, Flashback's voice-chat plugin is registered with its
NeoForge loader automatically. Voice recording is disabled by default and must be enabled in
Flashback's config file before starting a recording: open `config/flashback/flashback.json`
(the `config` folder next to your `mods` folder) and set `"recordVoiceChat"` to `true`. Voice
audio cannot be reconstructed in recordings made while it was disabled.

<h1>Compatibility</h1>

<p align="center">
  <img src="./images/AERONAUTICS_BANNER.png" alt="Create: Aeronautics compatibility">
  <br>Create: Aeronautics sub-level recording, rewind-safe state replacement, and dedicated-server support
</p>

<p align="center">
  <img src="./images/CREATE_BANNER.png" alt="Create compatibility">
  <br>Create trains, elevators, and FramedBlocks camo on contraptions
</p>

<p align="center">
  <img src="./images/VOXY_BANNER.png" alt="Voxy compatibility">
  <br>Voxy replay storage and distant terrain rendering
</p>

<h1>Building</h1>

Java 21 is required. This repository does not redistribute third-party mod jars.
Before building, place these compile-only dependencies in `libs/`:

- `Flashback-0.39.7-for-MC1.21.1_mapped_moj_1.21.1.jar`
- `sable-neoforge-1.21.1-2.0.5.jar`
- `sable-companion-common-1.21.1-1.6.0.jar`

The Flashback jar must use Mojang mappings, matching the jar produced by Connector's
remapping cache. Then run:

```text
./gradlew build
```

On Windows, use `gradlew.bat build`. The built mod is written to `build/libs/`.

<h1>License</h1>

This project is available under the [MIT License](LICENSE).

Gallery equipment shown in project images includes
[v2-survival-friendly-airship](https://createmod.com/schematics/v2-survival-friendly-airship)
and [cogrider-car](https://createmod.com/schematics/cogrider-car).
