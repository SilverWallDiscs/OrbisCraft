Aquí va cada fase dividida en pasos pequeños, para que puedas probar cada uno antes de seguir.

### Fase 0: Proyecto
- **0.1** Crear la plantilla Fabric 26.4 y abrir el juego.
- **0.2** Registrar oxigenador, asiento y traje, con texturas provisionales y pestaña creativa.
- **Listo cuando:** puedes colocar los bloques y ponerte el traje.

### Fase 1: Oxígeno
- **1.1** Escanear el aire conectado al oxigenador, con un límite máximo de bloques. y nesecitara tener cerca cosas que produzcan oxigeno como plantas arboles ojas o coasa asi
- **1.2** Definir qué sella: caras completas, vidrio y puertas cerradas. pero que se vea como el oxigeno va llenando la sala de alguna manera
- **1.3** Recalcular solo cuando cambie un bloque de la sala.
- **1.4** Mostrar partículas donde se detecte la fuga.
- **Listo cuando:** romper una pared cambia el estado a "no sellada".

### Fase 2: Vacío y traje
- **2.1** Crear la dimensión de espacio: vacía y con cielo estrellado.
- **2.2** Comprobar si el jugador está en una sala con oxígeno.
- **2.3** Barra de aire y daño gradual.
- **2.4** Traje con reserva de oxígeno recargable.
- **Listo cuando:** sobrevives dentro de la sala o con traje, y sin ambos mueres.

### Fase 3: Esclusa
- **3.1** Tratar cada lado de una puerta como una habitación distinta.
- **3.2** Despresurizar al conectar con el vacío.
- **3.3** Indicador o sonido de alarma.
- **Listo cuando:** sales y entras sin vaciar la cabina.

### Fase 4: Nave
- **4.1** Plataforma que delimita y muestra el área.
- **4.2** Validar: asiento, oxigenador y sala sellada.
- **4.3** Copiar bloques con su orientación.
- **4.4** Copiar cofres, hornos y entidades.
- **4.5** Guardar el estado del viaje para recuperarlo si el juego se cierra.
- **4.6** Aterrizar, revisando que el destino esté libre.
- **4.7** Asegurarse que sean 4 pasos para ir a un planeta (1 salir del planeta hacia el espacio 2 viajar a la orbita del otro planeta y poder orbitar sin tener que aterrizar obligatoriamente 3 apretar un boton de el menu para para aterrizar)
- **Listo cuando:** diez viajes seguidos dejan la nave idéntica.

### Fase 5: Mapa
- **5.1** Generar sistemas y planetas a partir de la semilla.
- **5.2** Pantalla del mapa al usar el asiento.
- **5.3** Primer destino: una luna.
- **5.4** Añadir tipos de planeta.

### Fase 6: Estaciones
- **6.1** Bloque núcleo para fundar y nombrar la estación.
- **6.2** Guardarla en el mapa.
- **6.3** Acoplar la nave cerca de ella.

### Fase 7: Teletransporte
- **7.1** Plataforma que te teletransporta al planeta que estes orbitando.
- **7.2** Tecla de regreso en cualquier lado del planeta.
- **7.3** Validar en el servidor que no haya ningún bloque encima para volver a la nave con la tecla.

### Fase 8: Progresión
- **8.1** Combustible en lunas.
- **8.2** Motor FTL para cambiar de sistema.
- **8.3** Radiación, frío y calor, con mejoras del traje.
- **8.4** Minerales y criaturas por nivel.

Empieza por **0.1, 0.2 y 1.1**. Prueba el escaneo en el mundo normal, así no dependes todavía de la dimensión de espacio.

Sí. En SemVer (**Mayor.Menor.Parche**), lo habitual es empezar en `0.x` mientras el mod está en desarrollo y reservar `1.0.0` para la primera versión completa y estable.

| Versión | Fase | Subfases | Qué trae |
|---|---|---|---|
| `0.1.0` | 0. Proyecto | 0.1–0.2 | Bloques y traje de prueba |
| `0.2.0` | 1. Oxígeno | 1.1–1.4 | Detección de salas selladas |
| `0.3.0` | 2. Vacío y traje | 2.1–2.4 | Espacio y asfixia |
| `0.4.0` | 3. Esclusa | 3.1–3.3 | Dos puertas y presión |
| **`1.0.0`** | 4. Nave | 4.1–4.6 | **Primera versión completa:** construyes, despegas y regresas |
| `1.1.0` | 5. Mapa | 5.1–5.4 | Planetas y lunas |
| `1.2.0` | 6. Estaciones | 6.1–6.3 | Estaciones espaciales |
| `1.3.0` | 7. Teletransporte | 7.1–7.3 | Bajar y volver con una tecla |
| `1.4.0` | 8. Progresión | 8.1–8.4 | Combustible, FTL, peligros y criaturas |

Cómo subir cada número:

- **Parche** (`1.0.1`): corriges errores, como un cofre que se duplica al despegar.
- **Menor** (`1.1.0`): añades funciones sin romper los mundos existentes.
- **Mayor** (`2.0.0`): haces cambios incompatibles, por ejemplo una nueva forma de guardar naves que no carga las anteriores.

IMPORTANTE... ASEGURATE DE TACHAR LO QUE TENGAS LISTO

Las subfases no necesitan número propio. Si quieres publicar una para que la prueben, usa algo como `0.2.0-alpha.1`. También conviene añadir la versión de Minecraft al final: `1.0.0+26.4`.
