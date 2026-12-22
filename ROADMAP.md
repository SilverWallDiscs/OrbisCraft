# Roadmap de OrbisCraft (Fabric 26.4)

Actualizado el 22 de diciembre de 2026. Lo ~~tachado~~ ya está listo.

## Fase 0: Proyecto (0.2.0)

- **0.1** ~~Crear la plantilla Fabric 26.4 y abrir el juego.~~
- **0.2** ~~Registrar oxigenador, asiento, propulsor, puerta sellada, plataforma y traje, con pestaña creativa.~~
  - ~~Texturas de oxigenador, asiento y plataforma.~~
  - ~~Iconos del traje, tanque de oxígeno y cristal de combustible.~~
  - ~~Texturas del propulsor y de la puerta sellada.~~
  - ~~Texturas del traje puestas en el personaje.~~
  - ~~Modelos de bloques, estados, modelos de ítems y definiciones de ítems en JSON.~~
  - ~~Material equipable del traje y textura de equipo para el personaje.~~
  - ~~Nombres en inglés y español y objetos disponibles en la pestaña creativa de OrbisCraft.~~

**Listo cuando:** puedes colocar los cinco bloques y ponerte las cuatro piezas del traje. Fase implementada y CI aprobada; validación manual realizada.

## Fase 1: Oxígeno (0.4.0)

- **1.1** ~~Escanear el aire conectado al oxigenador con un límite máximo de 4.096 bloques; producir oxígeno solo en salas cerradas que tengan al menos 1 planta, hoja, árbol joven o musgo por cada 16 bloques de volumen. Guardar el volumen, vegetación y reserva de oxígeno en el mundo.~~
- **Corrección 0.3.1** ~~Usar únicamente bloques con colisión sólida completa como paredes; antorchas y demás bloques no sólidos dentro de la habitación no deben generar fugas.~~
- **Corrección 0.3.2** ~~Reconocer vegetación mediante un tag extensible antes de evaluar colisión: hojas (incluso con colisión completa), flores, saplings, cultivos, arbustos, bayas, enredaderas, plantas acuáticas, musgo y plantas en maceta.~~
- **1.2** ~~Definir las superficies herméticas: bloques de colisión completa y vidrio sellan la sala; la puerta sellada cerrada también sella, mientras que abierta y las puertas normales dejan escapar el aire.~~
  - ~~Burbuja translúcida blanca (5% de opacidad) que crece desde el oxigenador y se adapta al contorno de los bloques interiores, expandiéndose según la reserva de oxígeno.~~
  - ~~Porcentaje de llenado sobre el oxigenador, sincronizado desde el servidor.~~
  - ~~Puerta sellada de dos bloques de alto, con apertura/cierre manual y geometría de puerta. Cerrada cuenta como pared hermética; abierta permite el paso del aire.~~
- **Ajuste 0.4.1:** la reserva de oxígeno se actualiza cuatro veces por segundo para acelerar el llenado de la burbuja.
- **1.3** ~~Recalcular únicamente cuando cambie un bloque de la sala, sin temporizadores de escaneo periódicos en el servidor ni en el cliente.~~
  - ~~Registrar como dependencias las celdas interiores, las paredes herméticas inspeccionadas y las posiciones que pertenecen a chunks aún no cargados.~~
  - ~~Detectar cambios de estado del mundo y marcar únicamente los oxigenadores cuyos escaneos dependían de esa posición.~~
  - ~~Invalidar los escaneos cuando se carga un chunk pendiente y reconstruir el índice al cargar cada oxigenador.~~
  - ~~Usar el mismo sistema de invalidación para el contorno visual del cliente.~~
- **1.4** ~~Mostrar partículas donde esté la fuga.~~
  - ~~Detectar posiciones de fuga a partir de paredes herméticas que pasan a ser transitables.~~
  - ~~Localizar aperturas estrechas existentes al colocar el oxigenador en una habitación ya abierta.~~
  - ~~Emitir partículas blancas de forma local en el cliente, sin paquetes adicionales por partícula.~~
- **Corrección 0.4.5** ~~Excluir esquinas interiores de la detección de fugas: una abertura preexistente debe atravesar un plano de pared y tener sus cuatro vecinos laterales herméticos; reconocer por separado la puerta sellada abierta.~~
  - ~~Registrar y reproducir `Compressed_air_in_void.ogg` una sola vez al perderse de golpe el oxígeno almacenado, solo en biomas etiquetados sin atmósfera.~~
  - ~~Incluir los biomas del End en el tag `orbiscraft:no_atmosphere` y permitir que datapacks añadan biomas de planetas.~~
- **Corrección 0.4.6** ~~Evitar que romper un bloque interior cree una nueva fuente de partículas mientras ya existe una fuga exterior.~~
  - ~~Validar el marco de pared de cada apertura también en los eventos de cambios de bloque, incluidas las puertas selladas.~~
  - ~~Reconstruir las posiciones activas de partículas en cada escaneo y descartar marcadores obsoletos.~~

**Listo cuando:** la sala se llena a la vista y romper una pared cambia el estado a “no sellada”. Las fases 1.2 y 1.3 ya fueron validadas manualmente. La corrección 0.4.5 está implementada, tiene CI aprobada y fue validada manualmente. La corrección 0.4.6 está implementada, tiene CI aprobada y fue validada manualmente.

## Fase 2: Vacío y traje (0.5.0)

- **2.1** ~~Crear la dimensión de espacio, vacía y con cielo estrellado.~~
  - ~~Registrar `orbiscraft:space` y su tipo de dimensión con vacío, sin luz del cielo y sin generación de terreno.~~
  - ~~Añadir un generador plano sin capas usando el bioma vacío `minecraft:the_void`.~~
  - ~~Corregir y validar el renderizado del cielo con las seis caras originales de `assets/textures/environment/skybox_space/`.~~
  - ~~Corrección 0.5.1: ajustar la distancia del cubo al plano lejano y orientar las normales hacia el interior.~~
  - ~~Corrección 0.5.2: usar `OverlayTexture.NO_OVERLAY` en los vértices del skybox para evitar el overlay de entidades.~~
  - ~~Documentar el comando de acceso para pruebas: `/execute in orbiscraft:space run tp @s 0 100 0`.~~
  - ~~Reescritura 0.5.4: integrar el skybox en el pase `SkyRenderer` de Minecraft 26.4 mediante mixin, con pipeline de textura sin profundidad, niebla ni iluminación direccional.~~
  - ~~Corrección 0.5.5: crear el vertex buffer estático, preparar índices, texturas y transforms antes del pase; dibujar sin uploads dentro de `render()`.~~
  - ~~Corrección 0.5.6: añadir diagnóstico de una sola ejecución para `SkyRenderer.prepare()`, inventariar recursos nulos y conservar el cielo vanilla cuando el skybox no esté listo.~~
  - ~~Corrección 0.5.7: integrar el dibujo mediante `@WrapOperation` en las llamadas de `LevelRenderer` al cielo; capturar la matriz model-view del cielo en el punto de dibujo, quitar la traslación, dimensionar el índice secuencial antes del pase y usar pipeline/shaders `POSITION_TEX` dedicados inspirados en Nuit.~~
  - ~~Corrección del skybox: declarar `ColorTargetState.DEFAULT` en el pipeline para que el cielo se pinte.~~
- **2.2** ~~Comprobar si el jugador está en una sala con oxígeno.~~
  - ~~Mantener un índice de las posiciones interiores de cada sala sellada.~~
  - ~~Consultar si la posición del jugador pertenece a una sala sellada con reserva de oxígeno mayor que cero.~~
  - ~~Exponer `/orbiscraft air` para verificar dentro del juego si hay aire respirable en la posición del jugador, en inglés y español.~~
  - ~~Evitar volver a ejecutar el flood-fill cada vez que se consulta el aire del jugador.~~
- **2.3** Oxígeno y asfixia.
  - Sustituir la antigua reserva personal por oxígeno del traje (4.800 ticks / 4 minutos).
  - Recargar el oxígeno en 100 ticks / 5 segundos dentro de una burbuja con oxígeno.
  - Eliminar el daño gradual por falta de oxígeno y el sonido de burbujas/fuga.
  - Fase 1: 200 ticks / 10 segundos de oscurecimiento y ralentización progresivos.
  - Fase 2: 60 ticks / 3 segundos con pantalla negra y movimiento muy lento.
  - Al terminar la fase 2, matar al jugador instantáneamente sin importar vida ni armadura.
  - Recuperar la visión y la velocidad durante 20 ticks / 1 segundo al obtener oxígeno.
  - No afectar creativo ni espectador; reiniciar efectos al morir, reaparecer o salir de un ambiente sin atmósfera.
- **2.4** Casco espacial y respiración.
  - Requerir las cuatro piezas equipadas (casco, pechera, pantalones y botas) para activar la protección y el sistema de oxígeno.
  - Mostrar la barra de oxígeno únicamente con el traje completo.
  - ~~Mostrar el overlay visual al llevar el casco, aunque falten otras piezas; el overlay no concede protección ni oxígeno.~~
  - Reproducir calm_respiration cada 200 ticks / 10 segundos en el espacio, con casco y oxígeno.
  - Reproducir dispair_respiration una vez al comenzar la asfixia, solo si llevaba casco; detenerla al recuperarse.
  - Reproducir regain_air_after_almost_dying solo al recuperar oxígeno desde la fase 2 y con casco.
  - Sin casco, iniciar inmediatamente la fase 1 y continuar por las fases 2 y 3 sin sonidos.
  - Mantener sonido, overlay y oscurecimiento locales al jugador afectado mediante estado sincronizado individual.
  - ~~Barra de durabilidad visible en cada pieza y desgaste al recibir daño.~~

- **2.6** ~~Al llegar a cero de durabilidad, cada pieza permanece equipada y no desaparece.~~
  - ~~Una pieza rota deja de contar como pieza funcional del traje y desactiva la protección de soporte vital.~~
  - ~~Reparar las piezas dañadas con Cristales de combustible en un yunque, usando el tag extensible `orbiscraft:repairs_space_suit`.~~

**Estado:** las fases 2.1, 2.2 y 2.7 están implementadas y validadas. El sistema de oxígeno/asfixia, los audios, el overlay, la barra de durabilidad y la fase 2.6 están implementados con CI aprobada; la validación manual de esta entrega queda pendiente. Las fases 2.5 y siguientes siguen pendientes.

**Listo cuando:** sobrevives en la sala o con traje, sin ambos mueres, y puedes recargar y reparar el traje.

## Fase 3: Esclusa (0.6.0)

- **3.1** Tratar cada lado de una puerta sellada como una habitación distinta. Con la puerta abierta, el oxígeno pasa a la otra sala. Al cerrarla, la sala que no tiene oxigenador se queda sin oxígeno.
- **3.2** Despresurizar al conectar con el vacío.
- **3.3** Indicador y sonido de alarma.

**Listo cuando:** sales y entras sin vaciar la cabina.

## Fase 4: Nave (1.0.0)

- **4.1** Plataforma que delimita y muestra el área.
- **4.2** Validar asiento, oxigenador, sala sellada y propulsores (1 por cada 32 bloques, redondeando hacia arriba).
- **4.3** Copiar bloques con su orientación.
- **4.4** Copiar cofres, hornos y entidades.
- **4.5** Guardar el estado del viaje para recuperarlo si el juego se cierra.
- **4.6** Aterrizar, revisando que el destino esté libre.
- **4.7** Viajar a otro planeta en 4 pasos:
  1. Despegar del planeta hacia el espacio.
  2. Viajar hasta otro planeta.
  3. Quedarse en su órbita, sin obligación de aterrizar.
  4. Pulsar “Aterrizar” en el menú.
- **4.8** Secuencia de viaje de unos 60 segundos (por ejemplo, de la Tierra a la luna).
  - La nave no se mueve: se animan los astros en el cielo.
  - La Tierra, debajo de la nave, se aleja y se hace pequeña; la luna crece y termina debajo.
  - Mostrar en pantalla el destino y el tiempo restante.
  - El servidor guarda el inicio y la duración del viaje, para que todos vean lo mismo y se retome al volver a entrar.

Para probar esta fase basta con dos destinos fijos: el planeta inicial y una luna. El mapa completo llega en la fase 5.

**Listo cuando:** diez viajes seguidos dejan la nave idéntica.

## Fase 5: Mapa (1.1.0)

- **5.1** Generar sistemas y planetas a partir de la semilla.
- **5.2** Pantalla del mapa al usar el asiento.
- **5.3** Convertir la luna de prueba en el primer destino del mapa.
- **5.4** Añadir tipos de planeta.

**Listo cuando:** eliges un destino en el mapa y llegas a su órbita.

## Fase 6: Estaciones (1.2.0)

- **6.1** Bloque núcleo para fundar y nombrar la estación.
- **6.2** Guardarla en el mapa.
- **6.3** Acoplar la nave cerca de ella.

**Listo cuando:** puedes volver a una estación desde el mapa.

## Fase 7: Teletransporte (1.3.0)

- **7.1** Plataforma que te baja al planeta que estás orbitando.
- **7.2** Tecla de regreso a la nave desde cualquier lugar del planeta.
- **7.3** El servidor solo permite volver si no hay ningún bloque sobre tu cabeza.

**Listo cuando:** bajas y vuelves, y la tecla no funciona bajo techo.

## Fase 8: Progresión (1.4.0)

- **8.1** Combustible en lunas.
- **8.2** Motor FTL para cambiar de sistema.
- **8.3** Radiación, frío y calor, con mejoras del traje.
- **8.4** Minerales y criaturas por nivel.

**Listo cuando:** cada nivel da una razón para explorar.

## Versiones

Se usa SemVer (**Mayor.Menor.Parche**) y al final se añade la versión de Minecraft, por ejemplo `1.0.0+26.4`.

- **Parche** (`1.0.1`): corrige errores o ajustes pequeños.
- **Menor** (`1.1.0`): añade funciones sin romper mundos existentes.
- **Mayor** (`2.0.0`): cambios incompatibles.
- Para versiones de prueba: `0.4.0-alpha.1`.

## Siguiente paso

Validar en el juego el oxígeno, las tres fases de asfixia, la recuperación, los sonidos y el overlay. Después, validar la durabilidad cero, la pérdida de soporte vital y la reparación con Cristales de combustible; luego continuar con la fase 2.5.
