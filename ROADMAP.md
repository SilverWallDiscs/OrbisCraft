# No Crafts Sky — Roadmap

**Stack fijo para todo el proyecto**
- Minecraft Java Edition 1.21.1
- Loader: Fabric + Fabric API
- Java 21
- Mappings: Mojang Mappings
- Build: Gradle (loom)

---

## Reglas de desarrollo

1. Una fase a la vez. No empieces la siguiente hasta que la anterior compile y sea verificable en juego.
2. Nunca reescribas una clase entera para corregir un error; corrige solo la línea exacta.
3. Separa siempre lógica de servidor (física, coordenadas, chunks) de lógica de cliente (render, skybox, HUD).
4. Cada fase termina con un criterio de prueba concreto dentro del juego.

---

## Fase 0 — Scaffold del mod

**Objetivo:** El mod carga, imprime un mensaje en consola y no rompe nada.

Entregables:
- `fabric.mod.json` con `id`, `version`, `entrypoints`
- Clase principal `NoCraftsSkyMod` que implementa `ModInitializer`
- Sistema de configuración con `Gson` o `Cloth Config`: lee `nocrафtssky.json` al arrancar
  - `planetSize` (default 4096) — lado del cuadrado en bloques
  - `spaceStartY` (default 320) — a partir de qué Y empieza el espacio
  - `galaxyRadius` (default 3) — número de planetas visibles por galaxia

Criterio de prueba: el juego arranca, en la consola aparece `[NoCraftsSky] Config loaded: planetSize=4096`.

---

## Fase 1 — Generación de mundo cuadrado

**Objetivo:** Reemplazar el `ChunkGenerator` por uno propio que produzca un planeta cuadrado y finito.

Entregables:
- `PlanetChunkGenerator` que extiende `NoiseBasedChunkGenerator` (o implementa `ChunkGenerator` directamente)
  - Genera terreno solo dentro del cuadrado `[0, 0]` a `[planetSize, planetSize]`
  - Fuera de ese rango: columnas vacías (solo aire) con un "borde de atmósfera" de neblina
- `PlanetDimension` registrada como dimensión tipo `overworld` con el nuevo generator
- El generador respeta el eje Y estándar de 1.21.1 (`-64` a `320`)
- Biomas básicos: pradera, desierto, bosque (reusar los de vanilla por ahora)

Criterio de prueba: al crear un mundo nuevo con el mod se ve un continente cuadrado rodeado de vacío.

---

## Fase 2 — Wrap-around de bordes (dar la vuelta al planeta)

**Objetivo:** Caminar recto hacia el norte y aparecer por el sur; igual en los otros ejes.

Entregables:
- `PlayerTickMixin` (mixin en `ServerPlayerEntity`) que en cada tick comprueba si `x < 0`, `x > planetSize`, `z < 0` o `z > planetSize`
  - Si cruza un borde, teleporta al jugador al borde opuesto conservando velocidad y orientación
- `ChunkLoadingHelper` que pre-carga los chunks del borde destino antes del teleporte para evitar el flash negro
- Tests manuales: colocar un bloque en `x=0, z=0` y caminar hacia `x=-1`; ese bloque debe estar visible en `x=planetSize`

Criterio de prueba: vuelta completa al planeta caminando en línea recta sin pantalla de carga.

---

## Fase 3 — Múltiples planetas en el mismo Level

**Objetivo:** Dos planetas físicos coexisten en el Overworld, separados por distancia.

Entregables:
- `PlanetRegistry` — lista de planetas con posición de origen en coordenadas absolutas
  - Planeta A: origen `(0, 0)`
  - Planeta B: origen `(200000, 200000)` (ajustable por config)
- `SectorTracker` — calcula a qué planeta pertenece el jugador según sus coordenadas; guarda el resultado en datos de jugador (NBT)
- El `PlanetChunkGenerator` consulta `SectorTracker` para saber qué planeta generar en qué rango de coordenadas
- Cada planeta puede tener semilla y biomas distintos (configurables por JSON)

Criterio de prueba: `/tp 200000 100 200000` lleva a un terreno diferente con otro bioma; wrap-around de Fase 2 funciona en ambos planetas.

---

## Fase 4 — Espacio (zona sobre Y=320)

**Objetivo:** Subir por encima de `spaceStartY` cambia la física.

Entregables:
- `SpacePhysicsMixin` — cuando el jugador supera `spaceStartY`:
  - Gravedad reducida al 10% (aplica `addVelocity` negativo menor)
  - Sin daño por caída
  - Oxígeno: barra de aire que baja al ritmo configurable; al llegar a 0 aplica daño de sofocación
  - Objetos en el suelo (entidades `ItemEntity`) flotan en lugar de caer
- `SpaceSuit` — ítem que cancela el consumo de oxígeno (ítem simple, sin modelo 3D en esta fase)

Criterio de prueba: saltar desde Y=320 con elítra, ver que la caída es lenta y que la barra de aire baja.

---

## Fase 5 — Skybox y render espacial (cliente)

**Objetivo:** El cielo cambia según la altitud y el sector.

Entregables:
- `SkyboxRenderer` (cliente) — reemplaza el skybox vanilla:
  - `Y < spaceStartY`: cielo normal de Minecraft
  - `Y >= spaceStartY`: fondo negro con estrellas procedurales (shader GLSL o textura cúbica)
  - En el rango `spaceStartY` a `spaceStartY + 200`: transición de opacidad entre los dos estados
- `PlanetSprite` — render de los otros planetas como esferas/cubos en el horizonte del espacio (billboards 2D por ahora)
  - Cada planeta registrado en `PlanetRegistry` aparece en la dirección y distancia correctas
- HUD: indicador de sector actual ("Planeta A", "Planeta B") en la esquina superior izquierda

Criterio de prueba: subir a Y=400, ver cielo negro con estrellas y un punto brillante en la dirección del planeta vecino.

---

## Fase 6 — Viaje entre planetas (nave / supercruise)

**Objetivo:** Volar hacia un planeta y aterrizar en él de forma continua, sin pantalla de carga.

Entregables:
- `Rocket` — entidad vehicular simple (sin modelo 3D por ahora, caja con hitbox)
  - Controles: `espacio` = empuje, `shift` = freno, mirar hacia donde se va
  - En espacio activa "supercruise": multiplica la velocidad por un factor configurable
- `InterplanetaryTravelSystem`:
  - Cuando la nave entra dentro del radio de un planeta (`< spaceStartY` relativo al origen del planeta), desactiva supercruise y aplica gravedad normal del planeta
  - El jugador sigue en el mismo Level y dimensión durante todo el trayecto
- Pre-carga de chunks del planeta destino cuando la nave está a menos de 2000 bloques

Criterio de prueba: salir de Planeta A en cohete, ver el espacio, llegar a Planeta B y aterrizar sin pantalla negra.

---

## Fase 7 — Generación procedural de planetas

**Objetivo:** Cada planeta tiene terreno único generado a partir de su semilla.

Entregables:
- `ProceduralPlanetConfig` — para cada planeta: semilla, tipo de bioma dominante, densidad de océanos, altura máxima
- `PlanetChunkGenerator` recibe la config y genera terreno distinto en cada planeta
- Tipos de planeta (al menos 3):
  - `TERRAN` — terreno con colinas, ríos y árboles
  - `DESERT` — dunas, sin agua
  - `ICE` — hielo, picos nevados
- Generación de estructuras básicas (ruinas simples de bloques de piedra)

Criterio de prueba: generar 3 planetas con tipos distintos y verificar que el terreno es diferente en cada uno.

---

## Fase 8 — Galaxias y viaje galáctico

**Objetivo:** Múltiples sistemas solares; viajar entre galaxias cuesta más tiempo.

Entregables:
- `GalaxyRegistry` — cada galaxia tiene un offset de coordenadas base y hasta `galaxyRadius` planetas
- `HyperspaceJump` — ítem o bloque que teletransporta la nave al offset de otra galaxia con una animación de "salto" (pantallazo blanco + distorsión de velocidad en el HUD)
- El espacio entre galaxias es vacío salvo por nubes de partículas (render cliente)
- Mapa galáctico: pantalla GUI simple (`Screen`) que muestra los planetas y galaxias conocidos como puntos en un grid

Criterio de prueba: saltar de Galaxia 1 a Galaxia 2 y aterrizar en un planeta nuevo.

---

## Fase 9 — Pulido y sistemas de juego

**Objetivo:** El ciclo jugable es completo.

Entregables:
- Recursos en planetas: minerales exclusivos por tipo de planeta (registrados con `Registry`)
- Crafting de cohete y traje espacial (recetas JSON)
- Señales de radio: escuchar una señal al aterrizar en un planeta nuevo (sonido + mensaje en chat)
- Guardado de planetas visitados por jugador (NBT en datos de jugador)
- Sistema de daño por reentrada (entrar a atmósfera muy rápido aplica daño de fuego)
- Localización: `en_us.json` para todos los textos

Criterio de prueba: partida nueva, construir cohete, viajar a otro planeta, encontrar un mineral nuevo, volver.

---

## Fase 10 — Optimización y compatibilidad

**Objetivo:** El mod no rompe el rendimiento ni mods populares.

Entregables:
- Profiling con Spark: identificar y corregir los 3 cuellos de botella principales
- Compatibilidad verificada con: Sodium, Iris, REI
- Level of Detail para planetas lejanos (reducir chunks cargados fuera del sector activo)
- Configuración de servidor dedicado documentada

Criterio de prueba: 20 TPS estables con 2 planetas cargados en servidor local.

---

## Estado actual

| Fase | Estado |
|------|--------|
| 0 — Scaffold | Pendiente |
| 1 — Mundo cuadrado | Pendiente |
| 2 — Wrap-around | Pendiente |
| 3 — Múltiples planetas | Pendiente |
| 4 — Física espacial | Pendiente |
| 5 — Skybox / render | Pendiente |
| 6 — Viaje entre planetas | Pendiente |
| 7 — Generación procedural | Pendiente |
| 8 — Galaxias | Pendiente |
| 9 — Sistemas de juego | Pendiente |
| 10 — Optimización | Pendiente |
