# OrbisCraft

OrbisCraft is a Fabric mod for Minecraft 26.4 focused on spacecraft construction, planetary exploration, and space survival.

## Development

- Minecraft: 26.4
- Fabric Loader: 0.20.1
- Fabric API: 0.169.4+26.4
- Fabric Loom: 1.19-SNAPSHOT
- Java: 25
- Gradle: 9.8.0 (Gradle Wrapper)

Build the mod with:

```bash
./gradlew build
```

The distributable JAR is created in `build/libs/` as `orbiscraft-0.7.0+26.4.jar`.

## Implemented content

- Oxygenator, pilot seat, thruster, sealed door, and launch platform blocks.
- Connected launch-platform tiles form a spacecraft construction footprint. A low cyan rail marks only its outside perimeter; shared edges between neighboring tiles are hidden.
- Right-click the pilot seat with an empty hand to validate the ship on the server. The connected platform must have a pilot seat, an oxygenator with a sealed room, and at least one thruster per 32 platform blocks (rounded up). Place these blocks directly above platform tiles.
- Validation is bounded to 4,096 platform tiles and never force-loads chunks; it reports incomplete validation when connected platform edges reach unloaded chunks.
- The sealed door is a hand-operated, two-block-tall door: closed doors seal oxygen rooms; open doors connect the room to the surrounding space.
- Equippable four-piece space suit, oxygen tank, and fuel crystal.
- Dedicated OrbisCraft creative tab with English and Spanish names.
- Bounded oxygenator room scanning, extensible vanilla vegetation recognition, a server-synchronized oxygen reserve, and a white 5%-opacity voxel bubble that expands through the room with a percentage label. Oxygen production updates four times per second for a faster fill.

The oxygen room system emits local white cloud particles at detected leak openings. Exact positions are taken from recently opened airtight boundary blocks; pre-existing narrow breaches are also detected during the initial scan. Particle effects are client-side and do not require per-particle network updates.

The implementation follows [ROADMAP.md](ROADMAP.md). Assets are stored in the mod namespace under `src/main/resources/assets/orbiscraft/`.
