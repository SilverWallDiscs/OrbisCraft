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

The distributable JAR is created in `build/libs/` as `orbiscraft-0.11.1+26.4.jar`.

## Implemented content

- Oxygenator, pilot seat, thruster, sealed door, and launch platform blocks.
- Place one Launch Platform block as the ship anchor, then build the spacecraft above and around it.
- Right-click the pilot seat with an empty hand to validate the full three-dimensional structure. Every non-air block connected by a face is included, regardless of height; air gaps and blocks touching only at edges or corners are not included.
- The block directly beneath the Launch Platform anchor is ignored as ground support. All other connected blocks are scanned, so a path from the ship into the terrain makes the anchor perimeter turn red.
- The structure must contain a pilot seat, an oxygenator with a sealed room, and one thruster per 32 connected ship blocks (rounded up).
- Operators can test ship copying with `/orbiscraft ship copy <seat x y z> <target anchor x y z>`. The copy preserves block states and orientations, inventories and block-entity data, plus non-player entities and passengers with fresh UUIDs. It never overwrites occupied destination blocks or force-loads chunks; the safety limit is 4,096 blocks and 512 entities.
- Ship travel state is saved in the world's shared data and resumes from saved game-time progress after a normal server restart. The travel debug command uses Minecraft's serializable dimension and integer arguments. Before recording a trip, run the command from the source dimension near the complete ship. It captures the ship, temporarily loads only the destination chunks occupied by its blocks and entities using short-lived chunk tickets, checks bounds and empty space, then releases those tickets. It does not create persistent /forceload chunks or modify either dimension. Operators can inspect it with `/orbiscraft ship travel status`, test persistence with `/orbiscraft ship travel debug start <source dimension> <source anchor x y z> <destination dimension> <destination anchor x y z> <duration ticks>`, and clear the test record with `/orbiscraft ship travel debug clear`.
- Scanning follows occupied blocks only, has a 4,096-block safety limit, and never force-loads chunks; if an adjacent chunk is unavailable, validation reports that the scan is incomplete.
- The sealed door is a hand-operated, two-block-tall door: closed doors seal oxygen rooms; open doors connect the room to the surrounding space.
- Equippable four-piece space suit, oxygen tank, and fuel crystal.
- Dedicated OrbisCraft creative tab with English and Spanish names.
- Bounded oxygenator room scanning, extensible vanilla vegetation recognition, a server-synchronized oxygen reserve, and a white 5%-opacity voxel bubble that expands through the room with a percentage label. Oxygen production updates four times per second for a faster fill.

The oxygen room system emits local white cloud particles at detected leak openings. Exact positions are taken from recently opened airtight boundary blocks; pre-existing narrow breaches are also detected during the initial scan. Particle effects are client-side and do not require per-particle network updates.

The implementation follows [ROADMAP.md](ROADMAP.md). Assets are stored in the mod namespace under `src/main/resources/assets/orbiscraft/`.
