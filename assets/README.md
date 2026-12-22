# Source assets

This folder keeps original environment art separate from Minecraft runtime resources. The PNG files are preserved as supplied; this catalogue does not modify or re-encode them.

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

## Intended future use

These are source/master assets, not active Minecraft resources yet. When the planet renderer and space dimension are implemented, copy or adapt the required textures into the mod namespace under:

- `src/main/resources/assets/orbiscraft/textures/environment/planets/`
- `src/main/resources/assets/orbiscraft/textures/environment/sky/space/`

Keep this source collection intact so future model, UV and skybox work can use the originals without depending on generated runtime assets.
