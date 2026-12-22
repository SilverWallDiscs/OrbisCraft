# Source assets

This folder keeps original environment art and audio separate from Minecraft runtime resources. Source files are preserved as supplied; runtime resources are copied without re-encoding.

## Planet textures

Path: `textures/environment/planets/`

- `earth.png` — Earth texture.
- `moon.png` — Moon texture.
- `sun.png` — Sun texture.

## Space skybox

Path: `textures/environment/skybox_space/`

The six cube faces are stored with their directional names:

- `north.png`
- `south.png`
- `east.png`
- `west.png`
- `up.png`
- `down.png`

## Audio

- `Compressed_air_in_void.ogg` — compressed air escaping into a vacuum. The runtime copy is `src/main/resources/assets/orbiscraft/sounds/compressed_air_in_void.ogg`.

## Runtime copies

The six space skybox faces are copied without re-encoding into the active mod resources at `src/main/resources/assets/orbiscraft/textures/environment/sky/space/` and are rendered by the `orbiscraft:space` dimension.

The planet textures remain source/master assets for later planet-rendering phases. Their planned runtime location is `src/main/resources/assets/orbiscraft/textures/environment/planets/`.

Keep this source collection intact so future model, UV and skybox work can use the originals without depending on generated runtime assets.
