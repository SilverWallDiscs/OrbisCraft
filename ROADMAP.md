# Roadmap de OrbisCraft (Fabric 26.4)

Actualizado el 24 de diciembre de 2026. Lo ~~tachado~~ ya está listo.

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
- **Ajuste 0.4.1:** ~~la reserva de oxígeno se actualiza cuatro veces por segundo para acelerar el llenado de la burbuja.~~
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

**Listo cuando:** la sala se llena a la vista y romper una pared cambia el estado a “no sellada”. Las fases 1.2 y 1.3 ya fueron validadas manualmente. Las correcciones 0.4.5 y 0.4.6 tienen CI aprobada y fueron validadas manualmente.

## Fase 2: Vacío y traje (0.5.0)

- **2.1** ~~Dimensión de espacio vacía, sin generación de terreno, con cielo estrellado y skybox corregido para Minecraft 26.4.~~
- **2.2** ~~Detección eficiente de salas selladas con oxígeno respirable, índice de interiores y comando `/orbiscraft air`.~~
- **2.3** ~~Oxígeno personal del traje (4.800 ticks / 4 minutos), recarga en 5 segundos dentro de una sala con oxígeno, asfixia progresiva, recuperación y muerte al terminar la fase crítica. Creativo y espectador quedan excluidos.~~
- **2.4** ~~Casco visual independiente de la protección, overlay con casco, HUD solo con traje completo y sonidos de respiración, angustia y recuperación.~~
- **2.5** ~~Recargar el tanque del traje dentro de una habitación con oxigenador operativo y oxígeno disponible.~~
- **2.6** ~~Durabilidad visible y desgaste de las cuatro piezas; al llegar a cero permanecen equipadas, dejan de proteger y se reparan con Cristales de combustible en un yunque.~~
- **2.7** ~~Sol, Tierra y luna visibles sobre el cielo estrellado mediante texturas transparentes.~~

**Estado:** fase 2 completa. Implementada, CI aprobada y validada manualmente por el usuario el 22 de diciembre de 2026.
**Listo cuando:** sobrevives en la sala o con traje, sin ambos mueres, y puedes recargar y reparar el traje.

## Fase 3: Esclusa (0.6.0)

- **3.1** ~~Tratar cada lado de una puerta sellada como una habitación distinta. Con la puerta abierta, el oxígeno pasa a la otra sala. Al cerrarla, la sala que no tiene oxigenador se queda sin oxígeno.~~
- **3.2** ~~Despresurizar al conectar con el vacío.~~
- **3.3** ~~Indicador HUD de pérdida de presión para los jugadores afectados. El sonido espacial `Compressed_air_in_void.ogg` se reproduce una sola vez en el bloque roto, únicamente cuando una pared hermética se rompe y el siguiente escaneo confirma que la sala con oxígeno quedó abierta al vacío; no se reproduce por abrir una puerta ni durante escaneos posteriores.~~

**Estado:** fase 3 completa, con implementación, CI aprobada y validación manual confirmada por el usuario el 22 de diciembre de 2026.
**Listo cuando:** sales y entras sin vaciar la cabina.

## Fase 4: Nave (1.0.0)

- **4.1** ~~Plataforma de construcción formada por bloques contiguos en un mismo nivel; los bordes compartidos se ocultan y un borde luminoso cian muestra el perímetro exterior del área.~~
- **4.2** ~~Validar la nave como una estructura 3D conectada a un único bloque de anclaje.~~
  - ~~Recorrer únicamente bloques no aire conectados por sus seis caras, en cualquier altura; no usar una caja ni contar espacios vacíos.~~
  - ~~Usar el asiento de piloto como punto de validación y localizar el bloque de anclaje dentro de la estructura.~~
  - ~~Ignorar únicamente el bloque inmediatamente debajo del anclaje para no incluir el suelo que lo sostiene.~~
  - ~~Contar asiento, oxigenador con sala sellada y propulsores en cualquier posición conectada; exigir un propulsor por cada 32 bloques de nave, redondeando hacia arriba.~~
  - ~~Si la estructura supera 4.096 bloques conectados, marcar el anclaje en rojo por conexión al mundo; recorrer solo bloques ocupados y no forzar la carga de chunks.~~
- **4.3** ~~Copiar bloques con su orientación.~~
  - ~~Capturar la estructura conectada desde el asiento de piloto y guardar cada bloque respecto al anclaje.~~
  - ~~Copiar el estado de bloque original sin perder propiedades de orientación ni estados de bloques multipartes.~~
  - ~~Permitir probar la copia hacia un anclaje de destino indicado por coordenadas; no sobrescribir bloques existentes.~~
  - ~~Capturar la estructura conectada y copiarla respecto al anclaje de destino.~~
  - ~~Conservar estados, orientaciones y partes múltiples de los bloques.~~
  - ~~No sobrescribir bloques existentes ni forzar la carga de chunks.~~
  - ~~Validación manual completada por el usuario.~~
- **4.4** ~~Copiar cofres, hornos y entidades.~~
  - ~~Copiar los datos de bloques de entidad: inventarios, nombres, contenido y estado interno.~~
  - ~~Restaurar esos datos después de colocar todos los bloques, sin modificar la nave original.~~
  - ~~Copiar entidades no jugador y sus pasajeros manteniendo posición y orientación relativas.~~
  - ~~Generar UUID nuevos y excluir jugadores para evitar duplicados de usuarios.~~
  - ~~Prevalidar los chunks de destino y revertir la copia si falla la restauración de bloques de entidad o entidades.~~
  - ~~Validación manual completada por el usuario.~~
- **4.5** ~~Guardar el estado del viaje para recuperarlo si el juego se cierra.~~ (referir a 4.6.1)
  - ~~Persistir fase, dimensiones, anclajes, duración y progreso en datos compartidos del mundo.~~
  - ~~Usar el tiempo de juego del mundo para que el progreso se pause cuando el servidor está apagado.~~
  - ~~Actualizar y marcar como modificados los datos del viaje durante el progreso, para que el guardado normal los escriba.~~
  - ~~Restaurar el viaje activo al reiniciar el servidor y notificar a los jugadores que vuelvan a entrar.~~
  - ~~Añadir comandos de operador para iniciar una simulación, consultar el estado y limpiar el registro.~~
  - ~~Validación manual completada: tras reiniciar el mundo, el viaje, el destino, los anclajes, la fase y el progreso se recuperaron correctamente.~~
- **4.6** Aterrizar, revisando que el destino esté libre.
  - ~~Capturar la nave conectada desde su plataforma de lanzamiento y confirmar que contiene un asiento de piloto.~~
  - ~~Revisar el espacio ocupado por todos los bloques de la nave en la dimensión de destino, incluidos bloques de entidad como cofres y máquinas.~~
  - ~~Comprobar límites del mundo para cada bloque y posición de entidad; preparar solo los chunks necesarios del destino con tickets temporales y retirarlos al terminar (sin /forceload permanente).~~
  - ~~Exigir que el operador ejecute la comprobación desde la dimensión de origen, cerca de la nave, para capturar sus chunks sin depender de otra dimensión.~~
  - ~~Rechazar el inicio del viaje si alguna posición está ocupada o no puede validarse; el origen y el destino deben permanecer intactos.~~
  - ~~Informar cuántos bloques, bloques de entidad y entidades se validaron cuando el destino esté despejado.~~
  - ~~Validación manual completada por el usuario el 22 de diciembre de 2026: la comprobación desde la dimensión de origen, la carga temporal del destino y el rechazo/aceptación de zonas funcionan correctamente.~~

**Estado de la fase 4:** 4.1, 4.2, 4.3, 4.4, 4.5 y 4.6 implementadas, con CI aprobada y validadas manualmente por el usuario el 22 de diciembre de 2026. La subfase 4.7.1 fue implementada y validada manualmente por el usuario en 0.12.0+26.4. La 4.7.2 (réplica visual agrupada, incluyendo bloques con entidad y entidades rastreadas por UUID) quedó implementada y validada manualmente por el usuario en 0.13.4+26.4. La 4.7.3 (ascenso cinematográfico) está implementada en 0.14.3+26.4 y fue validada manualmente por el usuario; la 4.7.4 tiene implementación de reubicación vertical en 0.14.5+26.4 validada manualmente por el usuario. La primera recuperación del ascenso en 0.14.6+26.4 no conservó el progreso al reiniciar (fallo confirmado por el usuario). La corrección de persistencia explícita del progreso está implementada y validada manualmente por el usuario en 0.14.7+26.4. El journal transaccional de materialización quedó implementado en 0.14.8+26.4 con CI aprobada y validación manual completada por el usuario el 23 de diciembre de 2026. La colisión física continua se implementa en 0.15.0+26.4; el usuario reportó que el jugador no era transportado. La corrección de detección 0.15.1+26.4 no resolvió el transporte según la prueba del usuario; el teletransporte relativo y el transporte local de 0.15.2+26.4 tampoco eliminaron el jittering. La resolución posterior a la física del jugador está implementada en 0.15.3+26.4 y validada por el usuario en cuanto a eliminación del jittering. La colisión continua con paredes, techo y suelo está implementada en 0.15.4+26.4 con build y CI aprobadas; validación manual de esas colisiones pendiente. La supresión de colisiones fantasma en las posiciones originales está implementada en 0.15.5+26.4 con build y CI aprobadas; validación manual pendiente. La corrección de descriptores de las dos sobrecargas está implementada en 0.15.6+26.4 con build y CI aprobadas y validada manualmente por el usuario el 23 de diciembre de 2026 (arranque correcto y ausencia de colisión fantasma en el origen). La corrección 0.15.7+26.4 pasó build y CI, pero el usuario confirmó que la física siguió rota y fue reemplazada. La corrección 0.15.8+26.4 implementa un resolvedor común Create-style, colisiones en servidor para entidades, transporte de árboles capturados y recuperación de sus posiciones. El usuario confirmó que su rama `arreglo-fisicas` soluciona el acompañamiento del jugador y las entidades; esa rama ya estaba integrada en `main` (commit `8fb365a`). Quedan pendientes las pruebas manuales restantes de colisión fina, saltos, cancelación y aterrizaje.

**4.6.1 Cómo cambiar de dimensión (Fabric 1.21.4, nombres de Yarn)**

**Paso A: precargar en el servidor.** Un *chunk ticket* le pide al servidor que cargue los chunks del destino. El ticket `PORTAL` caduca a los 15 segundos, así que se renueva mientras dura la cinemática.

```java
public static void precargar(ServerWorld destino, BlockPos pos) {
    destino.getChunkManager().addTicket(
        ChunkTicketType.PORTAL, new ChunkPos(pos), 3, pos);
}

public static boolean listo(ServerWorld destino, BlockPos pos) {
    ChunkPos c = new ChunkPos(pos);
    return destino.isChunkLoaded(c.x, c.z); // revisa solo el chunk central
}
```

Llama a `precargar` al empezar y cada 100 ticks desde `ServerTickEvents.END_SERVER_TICK`. Si la nave ocupa varios chunks, revísalos todos antes de pegarla.

**Paso B: capturar el último fotograma en el cliente.** Antes, oculta el HUD con `mc.options.hudHidden = true` y espera a que se dibuje al menos un fotograma. Después restaura el valor anterior.

```java
NativeImage img = ScreenshotRecorder.takeScreenshot(mc.getFramebuffer());
mc.getTextureManager().registerTexture(
    FOTO, new NativeImageBackedTexture(img));
activo = true;
```

**Paso C: teletransportar.** El cliente avisa con un paquete (`CustomPayload`) que ya capturó la imagen. El servidor teletransporta solo cuando recibió ese aviso y `listo` devuelve `true`.

```java
player.teleportTo(new TeleportTarget(
    destino, Vec3d.ofBottomCenter(pos), Vec3d.ZERO,
    player.getYaw(), player.getPitch(), TeleportTarget.NO_OP));
```

**Paso D: usar la foto como pantalla de carga.** Un mixin en `DownloadingTerrainScreen.render` dibuja la imagen a pantalla completa y cancela el dibujo original.

```java
ctx.drawTexture(RenderLayer::getGuiTextured, FOTO,
    0, 0, 0, 0, w, h, w, h);
ci.cancel();
```

**Paso E: llegar.** Cuando `client.currentScreen == null`, empieza la cinemática de llegada y pon `activo = false`.

- **4.7** Despegar la nave y viajar a otro planeta, en entregas verificables:
  - **4.7.1 Ignición sincronizada**:
    - ~~Capturar la nave conectada desde el anclaje, contar bloques y localizar todos los propulsores sin forzar chunks.~~
    - ~~Guardar fase, dimensión, anclaje, temporizador y posiciones de propulsores en datos del mundo; reanudar tras reiniciar el servidor.~~
    - ~~Emitir llamas y humo desde cada propulsor con autoridad del servidor, sincronizados para todos los jugadores y sin modificar bloques, inventarios ni entidades de la nave original.~~
    - ~~Validación manual completada por el usuario: ignición, estado/progreso, preservación de cofres y bloques, multijugador y recuperación tras reinicio.~~
  - **4.7.2 Réplica visual agrupada**:
    - ~~Registrar `/orbiscraft ship launch replica start <x> <y> <z>` y conservar el alias anterior bajo `travel`.~~
    - ~~Capturar todos los estados de bloque y sus posiciones relativas al anclaje, respetando orientaciones y propiedades.~~
    - ~~Enviar una instantánea de réplica a los clientes compatibles y dibujarla con los modelos de bloque del juego bajo una transformación de grupo.~~
    - ~~Mostrar la réplica elevada sobre la nave original; mantener intactos los bloques, inventarios y entidades reales.~~
    - ~~Renderizar cofres, hornos, carteles y otros `BlockEntity` mediante sus renderizadores en la posición elevada, reutilizando la instancia original sin duplicar inventarios.~~
    - ~~Respetar la política `shouldRenderOffScreen()` de cada renderizador al extraer su estado; el cofre no se debe descartar por forzar el modo global.~~
    - ~~Evitar recursión del renderizador de la plataforma de lanzamiento: su modelo ya se dibuja como bloque y su `BlockEntityRenderer` no se vuelve a invocar desde la réplica.~~
    - ~~Enviar UUID de entidades de la nave y dibujar sus estados visuales en la réplica sin insertarlas ni duplicarlas en el mundo.~~
    - ~~Validación manual completada por el usuario el 22 de diciembre de 2026: comparación de forma/orientaciones, cofres e inventarios, bloques con entidad, entidades, ausencia de recursión/crash, multijugador y confirmación de que la nave original no se modifica.~~
  - **4.7.3 Ascenso cinematográfico (0.14.3+26.4)**:
    - ~~Sincronizar inicio, duración y altura desde el servidor mediante un payload versionado; los jugadores que se conectan durante el ascenso reciben el progreso correcto.~~
    - ~~Aplicar una transformación vertical de grupo interpolada por fotograma: mantener la nave inmóvil durante el 18% inicial de la secuencia y después acelerar progresivamente mediante una curva cúbica ease-in compartida entre cliente y servidor; la nave completa sube continuamente sin teletransportar bloques reales.~~
    - ~~Ocultar la geometría original, los bloques con entidad y las entidades originales mientras se muestra la réplica elevada.~~
    - ~~Emitir llamas y humo desde cada propulsor siguiendo exactamente la misma curva de ascenso que la réplica visual.~~
    - ~~Añadir comandos de operador para iniciar y detener la vista previa; al detenerla, restaurar el render original sin cambiar bloques ni inventarios.~~
    - ~~Pausa de ignición del 18% de la duración y aceleración progresiva con una curva cúbica ease-in compartida por render y partículas.~~
    - ~~Validación manual completada por el usuario: inicio sin crash, pausa inicial, aceleración continua, partículas sincronizadas y cancelación restaurando la nave original.~~
    - **Corrección 0.14.2:** ~~corregir el descriptor de `BlockStateModel` en el `@WrapOperation` de `SectionCompiler`; el paquete correcto es `net.minecraft.client.renderer.block.dispatch`.~~
    - Cámara de observación: pendiente de decidir si se necesita seguimiento automático durante el vuelo.
  - **4.7.4 Reubicación física al finalizar el ascenso (0.14.4+26.4)**:
    - ~~Comprobar antes del despegue que todas las posiciones de la altura final estén dentro del mundo, cargadas y libres; no forzar chunks ni sobrescribir bloques.~~
    - ~~Mantener la réplica visual interpolada durante todo el ascenso y conservar intacta la nave original mientras la animación está en curso.~~
    - ~~Al llegar al último fotograma, colocar primero todos los bloques reales en la altura final, restaurar los datos de bloques de entidad e inventarios y recrear las entidades con UUID nuevos.~~
    - ~~Eliminar los bloques y entidades de origen únicamente después de confirmar que toda la copia final se restauró correctamente.~~
    - ~~Si falla la colocación o la restauración, retirar la copia parcial y mantener/restaurar la nave de origen; `/stop` antes del final cancela sin moverla.~~
    - ~~**Corrección 0.14.5:** retirar bloques con `UPDATE_CLIENTS | UPDATE_SKIP_ALL_SIDEEFFECTS`, que suprime `BlockEntity.preRemoveSideEffects`, evita drops y omite las actualizaciones intermedias de forma; aplicar los mismos flags a colocación, rollback y restauración. Validación manual completada por el usuario: cofres, hornos, carteles y traslado conservan su estado.~~
    - ~~Validación manual completada por el usuario: la nave aparece en la altura final y el origen queda vacío; cofres e inventarios conservan su contenido; bloques orientados/puertas mantienen estados; entidades se trasladan sin duplicados; destino ocupado y cancelación no dañan la nave.~~
    - ~~Colisión física continua durante el vuelo mediante el proxy móvil de la nave, con transporte de jugadores y entidades y sin duplicar la estructura real.~~ Implementado en 0.15.0–0.15.8 y validado por el usuario el 23 de diciembre de 2026.
  - **4.7.5 Recuperación**: reanudar o revertir el proceso tras reinicios sin duplicar la nave.
    - ~~**0.14.6 Persistencia del ascenso:** guardar dimensión, anclaje, tiempo de inicio, duración, altura y huella SHA-256 del snapshot completo antes de iniciar la cinemática.~~ Implementado; CI aprobada.
    - ~~Comparar la nave restaurada (estados, datos de bloques de entidad/inventarios y árboles de entidades) con la huella guardada; si cambió, cancelar sin modificar el origen.~~ Implementado; CI aprobada.
    - ~~Si los chunks requeridos no están cargados, esperar y reintentar sin forzar su carga; volver a comprobar el destino antes de reanudar.~~ Implementado; CI aprobada.
    - ~~Limpiar el registro al completar el movimiento o ejecutar `/orbiscraft ship launch ascent stop`.~~ Implementado; CI aprobada.
    - **Corrección 0.14.7 (recuperación real del progreso):** ~~trasladar el journal al `SavedDataStorage` global del servidor; guardar `elapsed_ticks` explícitamente; escribir un checkpoint cada segundo y hacer flush al iniciar/cerrar el servidor; reanudar la animación desde los ticks guardados y exponer `/orbiscraft ship launch ascent status` para comprobar el valor persistido. Validación manual completada por el usuario el 23 de diciembre de 2026.~~
    - **Corrección 0.14.8 (journal transaccional de materialización):** ~~registrar de forma durable la fase de copia, clonación y confirmación; conservar posiciones, estados, huella de bloques con inventarios y UUID de entidades originales/clonadas; guardar y verificar el destino antes de retirar el origen; revertir automáticamente una copia interrumpida antes de la fase de confirmación; completar de forma idempotente la retirada del origen después de una confirmación durable.~~ Implementado y CI aprobada.
    - ~~Validación manual completada por el usuario el 23 de diciembre de 2026: recuperación de cierres durante la materialización sin duplicados, pérdidas de inventarios ni eliminación de la única copia de la nave.~~
  - **4.7.6 Colisión física continua durante el ascenso (0.15.0+26.4):**
    - ~~Añadir las formas de colisión reales de cada bloque de la nave como geometría dinámica en la misma altura interpolada que la réplica visual, tanto en servidor como en cliente.~~ Implementado y CI aprobada.
    - ~~Transportar a los jugadores apoyados sobre la nave mediante el delta vertical de la curva de ascenso, sin convertirlos en pasajeros ni modificar su control.~~ Implementado y CI aprobada.
    - ~~Conservar los bloques e inventarios reales en el origen durante el vuelo; retirar la geometría de colisión dinámica al cancelar, aterrizar o desconectar.~~ Implementado y CI aprobada.
    - ~~Validación manual: jugadores sobre plataformas y superficies irregulares, movimiento lateral/salto, sincronización multijugador, puertas y ausencia de colisiones fantasma al cancelar/aterrizar.~~ Confirmado por el usuario el 23 de diciembre de 2026.
    - **Corrección 0.15.1+26.4:** ~~reemplazar la búsqueda genérica de entidades por la lista autoritativa de jugadores del nivel; ampliar la detección de apoyo a jugadores sobre la huella de la nave, incluidos saltos y cabina; preservar la velocidad vertical ascendente; ampliar la tolerancia al sincronizar incorporaciones tardías.~~ Implementación y CI aprobadas, pero la validación del usuario confirmó que el jugador seguía sin ascender.
    - **Corrección 0.15.2+26.4:** se probaron el teletransporte relativo del servidor y el transporte local del cliente. Ninguna variante eliminó el jittering; quedan sustituidas por la resolución posterior al movimiento de 0.15.3.
    - **Corrección 0.15.3+26.4 (inspirada en Create):**
      - ~~Resolver el contacto con la cubierta al final del tick del cliente, después de la física normal del jugador, no antes.~~
      - ~~Calcular el cruce real de la superficie durante el desplazamiento vertical usando cada caja de colisión de los `VoxelShape`, respetando escalones, losas y formas parciales.~~
      - ~~Conservar el movimiento horizontal y los saltos que ya se separaron de la cubierta; cancelar solo la velocidad descendente cuando la plataforma alcanza los pies.~~
      - ~~Sincronizar al servidor la velocidad y el estado de suelo del jugador mediante un paquete cliente-servidor validado contra la superficie activa.~~
      - ~~Mantener las colisiones geométricas de la nave en ambos lados y reservar los teletransportes relativos para la corrección única de jugadores que se conectan tarde o cancelan el ascenso.~~
      - ~~Estabilidad visual sin jittering, saltos, caminata fuera/regreso a cubierta, superficies irregulares, multijugador, cancelación y aterrizaje.~~ Validado por el usuario el 23 de diciembre de 2026.
    - **Corrección 0.15.4+26.4 (colisión continua con paredes, techo y suelo):**
      - ~~Capturar posición y caja del jugador antes de la física vanilla y resolver su recorrido completo al final del tick.~~ Implementado; build y CI aprobadas en 0.15.4+26.4.
      - ~~Convertir el desplazamiento del jugador al marco local de la nave restando el ascenso vertical del mismo tick.~~ Implementado; build y CI aprobadas en 0.15.4+26.4.
      - ~~Barrer la caja del jugador contra cada subcaja de las formas de colisión de los bloques; detener el movimiento en el primer contacto y conservar el deslizamiento por los otros ejes.~~ Implementado; build y CI aprobadas en 0.15.4+26.4.
      - ~~Permitir el paso por escalones hasta la altura máxima vanilla sin permitir atravesar paredes completas.~~ Implementado; build y CI aprobadas en 0.15.4+26.4.
      - ~~Incluir el movimiento intentado en la búsqueda amplia de colisionadores vanilla y validar en servidor contactos laterales además del apoyo superior.~~ Implementado; build y CI aprobadas en 0.15.4+26.4.
      - ~~Validación manual: paredes de cabina, esquinas, techos, puertas, escalones/losas, saltos y multijugador.~~ Confirmado por el usuario el 23 de diciembre de 2026.
    - **Corrección 0.15.5+26.4 (colisión fantasma en el origen de la nave):**
      - ~~Suprimir por posición la colisión de los bloques fuente mientras la réplica está activa, sin destruir ni modificar los estados originales.~~ Implementado; build y CI aprobadas en 0.15.5+26.4.
      - ~~Recuperar las formas originales con una vía interna segura para construir el proxy móvil sin reactivar la colisión fantasma.~~ Implementado; build y CI aprobadas en 0.15.5+26.4.
      - ~~Mantener el proxy de colisión activo desde elevación cero y retirar la supresión al cancelar o completar el ascenso.~~ Implementado; build y CI aprobadas en 0.15.5+26.4.
      - ~~Validación manual: subir desde la huella original, colisionar con paredes y techos de la réplica, cancelar y aterrizar sin colisiones fantasma.~~ Confirmado por el usuario el 23 de diciembre de 2026.
    - **Corrección 0.15.6+26.4 (descriptor de mixin en Minecraft 26.4):**
      - ~~Especificar el descriptor completo de la sobrecarga de colisión sin contexto para suprimir la forma de la posición original.~~ Implementado; build y CI aprobadas en 0.15.6+26.4.
      - ~~Especificar el descriptor completo de la sobrecarga que recibe `CollisionContext`, conservando la vía interna usada por la réplica móvil.~~ Implementado; build y CI aprobadas en 0.15.6+26.4.
      - ~~Validación manual completada por el usuario el 23 de diciembre de 2026: Minecraft 26.4 inicia sin `InvalidInjectionException` y la colisión fantasma en la posición original ya no aparece.~~
    - **Corrección 0.15.7+26.4 (restaurar la colisión de la cubierta móvil):**
      - ~~Hacer que el resolvedor posfísica del jugador obtenga la forma de cada bloque del snapshot mediante `ShipCollisionManager.getSourceCollisionShape`, omitiendo solo la supresión de la huella original al construir la geometría móvil.~~ Implementado; build y CI aprobadas en 0.15.7+26.4.
      - Mantener la transformación al marco local de la nave, el barrido continuo de la caja del jugador y la resolución de contacto posterior a la física, siguiendo el enfoque de `ContraptionCollider` de Create.
      - Validación manual del usuario, 23 de diciembre de 2026: 0.15.7 no corrigió las físicas; el jugador sigue sin acompañar la estructura. La solución queda reemplazada por la corrección 0.15.8.
    - **Corrección 0.15.8+26.4 (colisión y transporte de entidades siguiendo el ciclo de Create):**
      - ~~Compartir un resolvedor de colisión barrida/depenetración para jugador local y entidades del servidor, usando las formas del snapshot y el movimiento relativo al casco.~~ Implementado; build y CI aprobadas en 0.15.8+26.4.
      - ~~Resolver también los ticks de ignición con elevación cero; no omitir el contacto cuando la nave aún está en pausa.~~ Implementado; build y CI aprobadas en 0.15.8+26.4.
      - ~~Procesar en servidor las entidades cercanas al casco después de su tick, con respuesta de contacto, deslizamiento, suelo y reinicio de caída.~~ Implementado; build y CI aprobadas en 0.15.8+26.4.
      - ~~Transportar los árboles de entidades capturados como pasajeros de la nave; restaurar sus posiciones de origen antes de materialización y guardado, y persistir UUID/estado para recuperación.~~ Implementado; build y CI aprobadas en 0.15.8+26.4.
      - ~~Ajustar el render de entidades capturadas para no aplicar dos veces la elevación cuando la entidad real ya acompaña la nave.~~ Implementado; build y CI aprobadas en 0.15.8+26.4.
      - ~~Validación del usuario, 23 de diciembre de 2026: la solución de la rama `arreglo-fisicas` mantiene al jugador y a las entidades sobre la nave durante el ascenso; las pruebas de pared/techo, cancelación, aterrizaje, saltos, superficies parciales y recorrido multijugador tampoco dejaron entidades, bloques ni inventarios duplicados.~~
    - **Corrección 0.15.9+26.4 (bloques de origen transparentes a la cámara):**
      - ~~Desactivar `isSuffocating` solo para las posiciones originales de la nave durante el ascenso, replicando el comportamiento del cristal sin cambiar los estados de bloque.~~ Implementado; `./gradlew build` y CI de `main` aprobadas en 0.15.9+26.4.
      - ~~Desactivar `isViewBlocking` en esas mismas posiciones para evitar el overlay oscuro cuando la cámara atraviesa el techo invisible.~~ Implementado; `./gradlew build` y CI de `main` aprobadas en 0.15.9+26.4.
      - ~~Mantener intactas las formas de colisión de la réplica móvil y restaurar el comportamiento normal de los bloques al cancelar o completar el ascenso.~~ Implementado; `./gradlew build` y CI de `main` aprobadas en 0.15.9+26.4.
      - ~~Validación manual completada por el usuario, 23 de diciembre de 2026: atravesar techo y paredes originales sin pantalla negra ni asfixia; mantener colisión del casco elevado; restaurar el comportamiento al cancelar o completar el ascenso.~~
  - Viajar hasta el otro planeta (4.8), quedarse en órbita o aterrizar (4.6).
- **4.8** Viaje de unos 60 segundos:
  - ~~El servidor guarda inicio y duración del trayecto y sincroniza el estado con todos los jugadores de la dimensión de origen; al reconectar o reiniciar se restaura el progreso guardado.~~ Implementado; `./gradlew build` y CI de la implementación aprobadas en `0.16.0+26.4`.
  - ~~Mostrar el destino y el tiempo restante en un HUD compartido, actualizado desde el reloj autoritativo del servidor.~~ Implementado; `./gradlew build` y CI de la implementación aprobadas en `0.16.0+26.4`.
  - ~~Animar el cielo sin mover la nave: la Tierra comienza grande debajo de la nave y se aleja descendiendo y reduciéndose; la Luna permanece fija durante todo el trayecto.~~ Implementado en `0.16.1+26.4`; `./gradlew build` y CI de `main` aprobadas en la ejecución #282 (`9c3a7f3`). Validación manual confirmada por el usuario el 23 de diciembre de 2026.
  - ~~Al completar o limpiar el viaje, retirar el HUD y restaurar las posiciones originales de los astros.~~ Implementado; `./gradlew build` y CI de la implementación aprobadas en `0.16.0+26.4`.
  - ~~Validación manual: viaje de 60 segundos; confirmar que la Tierra empieza grande y debajo de la nave, que se aleja y se reduce, que la Luna y el Sol no se mueven, y que HUD/sincronización/reconexión/finalización siguen funcionando.~~ Validado por el usuario el 23 de diciembre de 2026.
  - Integración en `main`: commit `f29f9a9`; `./gradlew build` y CI aprobadas en la ejecución #271. Validación manual confirmada por el usuario el 23 de diciembre de 2026.
  - ~~**Corrección visual 0.16.1+26.4:** la Tierra inicia abajo y al doble de tamaño; durante el viaje desciende y se reduce. La Luna y el Sol permanecen fijos.~~ Validado por el usuario el 23 de diciembre de 2026.
  - ~~**Herramientas de ajuste del cielo (0.16.2+26.4):** comandos `space move` y `space info`.~~ La primera versión tuvo un error de registro; corregido en 0.16.3 y validado por el usuario el 23 de diciembre de 2026.
  - ~~**Corrección de comandos 0.16.3+26.4:** reemplazar el argumento `StringArgumentType` por nodos literales `earth`, `moon` y `sun`; usar `DoubleArgument` serializable de Minecraft 26.4 para valores decimales; conservar todos los subcomandos y las firmas.~~ Implementado; `./gradlew build` y CI de `main` aprobadas en la ejecución #306. El usuario confirmó el inicio y consultó `space info` el 23 de diciembre de 2026; el usuario confirmó las pruebas de `size`, `pos`, `by`, `here`, `spin`, `reset` e `info` el 23 de diciembre de 2026.

  - **Ajuste de órbita 0.16.4+26.4:** establecer los defaults exactos de Sol (yaw 22.48°, pitch -18.77°, size 4.80, spin 0°), Tierra (yaw 0°, pitch 90°, size 140, spin -87°) y Luna (yaw -38.40°, pitch -11.55°, size 12, spin 0°), tanto en el estado autoritativo del servidor como en el render inicial del cliente. Durante el viaje, mantener fijos la orientación y el giro de los tres cuerpos; animar únicamente el tamaño de la Tierra de 200 a 140 con la curva suave existente. Implementado; `./gradlew build` y CI aprobadas en la ejecución #314 (commit `c1deaf7b2b229300c2914f8eb5cffd7336ebc5cd`). El usuario confirmó y utilizó los valores predeterminados de órbita; la validación completa de HUD, sincronización, reconexión y finalización del viaje fue confirmada por el usuario el 23 de diciembre de 2026.
  - ~~**Transición atmosférica 0.16.5+26.4:** iniciar el fundido del cielo espacial según la altura real Y del jugador/cámara: 0% en Y=450, 50% en Y=525 y 100% en Y=600. Mantener el cielo atmosférico de Minecraft debajo del skybox espacial translúcido; usar interpolación smoothstep y revertirla al descender. La dimensión `orbiscraft:space` permanece al 100%.~~ Implementado; `./gradlew build` y CI aprobadas en la ejecución #324 (commit `77d2fa207e72ff260f3359ca33bdb0cfb3f9eb3d`). Validación manual completada por el usuario el 23 de diciembre de 2026.

- **4.9** Cambio de dimensión entre destinos fijos y cinemática de viaje, retomable tras reiniciar el servidor.
  - **4.9.1 Transferencia estructural segura (0.17.0+26.4):**
    - ~~Copiar la nave conectada entre dos dimensiones conservando estados, orientaciones, bloques de entidad e inventarios.~~
    - ~~Clonar las entidades no jugador con UUID nuevos y conservar sus árboles de pasajeros.~~
    - ~~No retirar el origen hasta verificar y guardar la estructura y las entidades del destino.~~
    - ~~Guardar en el journal tanto la dimensión como el anclaje de origen y de destino; recuperar copias incompletas mediante rollback y completar de forma idempotente la retirada si ya se confirmó el destino.~~
    - ~~Preparar los chunks de destino con tickets temporales, sin usar `/forceload` permanente.~~
    - ~~Al finalizar el temporizador de viaje existente, materializar la nave automáticamente en el destino.~~
    - ~~Implementar la transferencia transaccional de bloques, bloques de entidad/inventarios y árboles de entidades no jugador; verificar el destino antes de retirar el origen; guardar el journal con ambas dimensiones y recuperar por rollback/commit idempotente; cargar chunks mediante tickets temporales; iniciar la materialización al finalizar el temporizador.~~ Implementado en código desde 0.17.0+26.4. La primera prueba real detectó congelación al comenzar la materialización. Hotfix 0.17.1+26.4 añadió telemetría y timeout de carga; la segunda prueba delimitó el bloqueo a `ChunkSource.save(true)`, que fuerza un flush global de chunks y espera en el hilo del servidor. **Corrección 0.17.2+26.4:** agendar mediante el invoker de `ChunkMap.save(ChunkAccess)` únicamente los chunks de bloques modificados por la nave; ejecutar `EntityManager.autoSave()` y esperar sin bloquear el hilo del servidor a `ChunkMap.synchronize(true)` y `EntityStorage` por separado. El origen no se retira hasta que el destino (chunks, bloques con entidad y entidades no jugador) queda persistido; la retirada del origen también usa barrera asíncrona. La recuperación entre dimensiones revierte una copia pre-commit o finaliza un commit ya persistido con el mismo mecanismo. Timeout de 60 s limitado a la adquisición de chunks. **Build y CI aprobadas:** branch CI #389 y `main` CI #391 sobre merge commit `8c29f561c5105fe86df5cca71934ee8dca13f2cb`; artefacto `orbiscraft-0.17.2-26.4` subido. Validación manual confirmada por el usuario (2026-12-23): la nave llegó completa y la transferencia terminó sin congelar el servidor. El traslado de jugadores quedó completado y validado en 4.9.2.
  - **4.9.2 Traslado de jugadores (0.18.0+26.4):**
    - ~~Detectar al finalizar el viaje solo a los jugadores a bordo, según las superficies de la estructura y los vehículos contenidos en ella; capturar posición relativa al anclaje, orientación, velocidad y vehículo actual.~~ Implementado.
    - ~~Añadir tickets temporales para los chunks donde aparecerán los ocupantes, sin cargar chunks permanentemente.~~ Implementado.
    - ~~Trasladar a los jugadores solo después de confirmar la copia durable de la nave, usando el teletransporte servidor-servidor para mantener la conexión y sincronizar a los clientes.~~ Implementado.
    - ~~Clonar vehículos con pasajeros jugadores sin serializar ni duplicar al jugador; restablecer los pasajeros en los vehículos clonados del destino.~~ Implementado.
    - ~~`./gradlew build` y CI aprobadas en push #412, pull request #413 y `main` CI #416 (Java 25); artefacto `orbiscraft-0.18.0-26.4` generado. Validación manual confirmada por el usuario al continuar el 23 de diciembre de 2026.~~
  - **4.9.3 Cinemática de cambio de dimensión (0.19.0+26.4):**
    - ~~Mostrar las cinco etapas A–E del viaje sincronizadas con el progreso autoritativo del servidor: salida, crucero, tránsito espacial, aproximación y llegada.~~ Implementado.
    - ~~Mostrar un fundido de transición mientras se materializa y guarda la nave en el destino, sin bloquear la vista con un estado permanente.~~ Implementado.
    - ~~Mostrar una pantalla de llegada solo a los jugadores trasladados y una pantalla de fallo a quienes permanecen en origen; sincronizar estados terminales sin afectar a otros jugadores en la dimensión destino.~~ Implementado.
    - ~~Conservar la cámara del jugador y restaurar la entidad de cámara si otra ruta la reemplaza; retirar la capa cinematográfica al llegar, fallar, limpiar o desconectar.~~ Implementado.
    - ~~`./gradlew build` y CI aprobadas en push #433, pull request #434 y `main` CI #435 (Java 25); artefacto `orbiscraft-0.19.0-26.4` generado. Validación manual confirmada por el usuario el 23 de diciembre de 2026.~~
  - **Corrección 0.19.1+26.4 — sustituir la pantalla vanilla de carga durante el cambio de dimensión:**
    - ~~Reemplazar únicamente el render visual de `LevelLoadingScreen` mientras OrbisCraft está en `MATERIALIZING` o el jugador trasladado está entrando en `ARRIVAL`.~~ Implementado.
    - ~~Mantener intactos el tick de la pantalla, `LevelLoadTracker` y el cierre vanilla al completar la carga de chunks; no cancelar ni alterar la carga del mundo.~~ Implementado.
    - ~~Conservar la pantalla de transición de OrbisCraft de forma continua, sin mostrar después la pantalla gráfica de carga de Minecraft.~~ Implementado y validado manualmente por el usuario el 23 de diciembre de 2026.
    - ~~`./gradlew build` y CI aprobadas en push #447, pull request #448 y `main` CI #449 (Java 25); artefacto `orbiscraft-0.19.1-26.4` generado.~~
  - **4.9.4 Recuperación y estabilidad (0.20.0+26.4):**
    - ~~Persistir el manifiesto de ocupantes antes de iniciar cualquier escritura del destino: UUID, posición relativa, velocidad, orientación, estado de suelo/caída y vehículo.~~ Implementado en `ShipTravelSavedData`.
    - ~~Tras reiniciar, resolver el journal de materialización idempotentemente: revertir copias pre-commit o terminar el commit durable; no volver a copiar ni duplicar bloques, bloques de entidad o entidades.~~ Integrado con el recovery write-ahead existente.
    - ~~Reanudar la entrega de pasajeros desconectados cuando regresen; reconocer jugadores que ya estén en destino y no teletransportarlos dos veces; mantener pendientes a los pasajeros hasta restaurar su vehículo clonado.~~ Implementado.
    - ~~Guardar el progreso del temporizador durante el apagado normal y reanudarlo con el tiempo de juego sin avanzar mientras el servidor está detenido.~~ Implementado.
    - ~~Persistir el contador total y la racha de viajes completados; exponer viajes completados, racha y pasajeros pendientes en `/orbiscraft ship travel status`. Reiniciar la racha si un traslado falla.~~ Implementado.
    - ~~`./gradlew build` y CI aprobadas en push #470, pull request #471 y `main` CI #472 (Java 25); artefacto `orbiscraft-0.20.0-26.4` generado. Validación manual confirmada por el usuario el 23 de diciembre de 2026.~~
    - ~~Validación manual: reiniciar durante el temporizador y comprobar que continúa; interrumpir durante materialización en fases pre-commit y commit; verificar que pasajeros online/offline llegan una sola vez; completar diez viajes consecutivos y comprobar `consecutive successful trips: 10`.~~ Validado por el usuario el 23 de diciembre de 2026.
  - **4.10 Ascenso orbital y transferencia al Espacio (0.22.3+26.4):**
    - ~~Mantener suficiente altura técnica en el Overworld para mover temporalmente la réplica y sus ocupantes durante el vuelo, pero bloquear cualquier colocación de bloques no aire en Y=1500 o superior.~~ Implementado mediante el control de `Level.setBlock`; el límite de construcción es independiente del volumen temporal de vuelo.
    - ~~Registrar `/orbiscraft ship ascent orbit <x> <y> <z>` bajo `/orbiscraft ship`, iniciando únicamente desde el Overworld un ascenso autoritativo de exactamente 1200 ticks (60 segundos).~~ Implementado; se conserva el alias antiguo bajo `ship launch`.
    - ~~Reutilizar durante los 1200 ticks la réplica visual, curva de aceleración, propulsores, colisión móvil y sincronización de pasajeros.~~ Implementado.
    - ~~Ejecutar la cinemática A–E de viaje dimensional al mismo tiempo que el ascenso; al finalizar, preparar `orbiscraft:space` y materializar la nave de forma transaccional en el mismo X/Z y anclaje Y=1500. No materializar bloques en el Overworld.~~ Implementado mediante `ShipTravelSavedData` y el journal de materialización existente.
    - ~~Trasladar jugadores y pasajeros a bordo con su posición relativa capturada antes del despegue, orientación, velocidad y vehículo; preservar pasajeros desconectados para reconexión y no duplicar vehículos ni bloques.~~ Implementado con el manifiesto persistente de salida; 0.22.3 lo conserva como autoridad hasta el destino, aunque el jugador pierda contacto con la cubierta.
    - ~~Mantener visible la réplica completa aunque el chunk del anclaje se descargue del cliente o quede fuera del frustum.~~ Corregido en 0.22.1+26.4 mediante `LevelRenderEvents.COLLECT_SUBMITS`; corregido el origen de pantalla en 0.22.2+26.4 aplicando `anchor - camera.pos` antes de las coordenadas locales, siguiendo el patrón cámara-relativo de Create.
    - ~~Persistir el indicador de transferencia orbital y el estado de preparación del aterrizaje; reanudar la subida/transferencia después de reiniciar y devolver a los ocupantes al origen si el traslado falla.~~ Implementado en `ShipAscentSavedData` y el journal de viaje.
    - `0.22.0+26.4`: `./gradlew build` y CI aprobadas en push #524, PR #525 y `main` CI #526 (Java 25); artefacto `orbiscraft-0.22.0-26.4` generado desde el commit `789cf939`.
    - ~~`0.22.1+26.4`: `./gradlew build` y CI aprobadas en push #536 y PR #537 (Java 25); artefacto `orbiscraft-0.22.1-26.4` generado.~~
    - ~~`0.22.2+26.4`: corrección de matriz cámara-relativa basada en el patrón de Create; `./gradlew build` y CI aprobadas en push #545, PR #546 y `main` CI #547 (Java 25); artefacto `orbiscraft-0.22.2-26.4` generado desde merge `10604209`.~~
    - ~~`0.22.3+26.4`: corrección integrada en PR #12 (`209fea89`); `./gradlew build` y CI aprobadas en push #555 y `main` CI #557 (Java 25). Artefacto `orbiscraft-0.22.3-26.4` generado. El manifiesto conserva UUID y posición relativa de salida incluso si el jugador cae; los quads se renderizan por capa SOLID/CUTOUT/TRANSLUCENT. Validación manual confirmada por el usuario al continuar, 23 de diciembre de 2026.~~
    - ~~Validación manual del ascenso orbital, transferencia a `orbiscraft:space`, manifiesto de pasajeros y renderizado confirmada por el usuario al continuar, 23 de diciembre de 2026.~~

El ascenso orbital se inicia desde el Overworld usando el anclaje de la nave. Al terminar, la estructura y sus ocupantes se trasladan a `orbiscraft:space` y el anclaje queda en Y=1500; en el Overworld no se pueden colocar bloques desde Y=1500. El mapa de destinos llega en la fase 5.

**Listo cuando:** la nave y sus ocupantes llegan al destino sin pérdidas ni duplicados, y diez viajes seguidos dejan la nave idéntica.

## Fase 5: Mapa (1.1.0)

**5.1 Generación de galaxia (0.23.0+26.4):**
- ~~Generar 24 sistemas deterministas a partir de la semilla del mundo, con Sol como sistema de origen y 23 sistemas procedurales.~~
- ~~Cada sistema contiene identificadores estables, posición 2D de mapa, clase estelar, planetas, órbitas y lunas; los metadatos no crean dimensiones ni chunks por adelantado.~~
- ~~Persistir la semilla, la versión del generador y el catálogo completo en `SavedData`; no regenerarlo al reiniciar un mundo ya creado.~~
- ~~Exponer el catálogo con `/orbiscraft map`, `/orbiscraft map systems`, `/orbiscraft map system <index>` y `/orbiscraft map verify`.~~
- ~~`0.23.0+26.4`: `./gradlew build` y CI aprobadas en push #568, PR #569 (reintento 2) y `main` CI #570 (Java 25); PR #13 integrada en `62dc5e0`; artefacto `orbiscraft-0.23.0-26.4` generado.~~
- ~~Validación manual: consultar las 24 entradas y los detalles de Sol; ejecutar `/orbiscraft map verify`; reiniciar el servidor y comprobar que seed, IDs, nombres y coordenadas permanecen iguales; crear otro mundo con una semilla distinta y verificar que se genera otro catálogo.~~ Validado por el usuario al continuar el 23 de diciembre de 2026.

- ~~**5.1** Generar sistemas y planetas a partir de la semilla.~~ Implementado en `0.23.0+26.4`.
**5.2 Pantalla orbital desde el asiento de piloto (0.24.0+26.4):**
- ~~Integrar el modelo Blockbench de 26 piezas y su textura original de 128×128 en el bloque e ítem del asiento.~~
- ~~Sentar al jugador en el asiento mediante un vehículo invisible, inmóvil y controlado por el servidor; usar Shift para levantarse y Shift + clic derecho para conservar la validación estructural.~~
- ~~Enviar al jugador sentado el catálogo del sistema local desde el servidor, sin abrir el mapa a jugadores que no estén en el asiento.~~
- ~~Dibujar planetas cuadrados, sus órbitas, lunas con órbitas propias y un marcador pequeño de nave en la órbita de Terra; animar las posiciones con el tiempo del cliente.~~
- ~~`0.24.0+26.4`: `./gradlew build` y CI aprobadas en push #579 y PR #580 (Java 25); ambos artefactos generados. PR #14 pendiente de integrar en `main`.~~
- ~~Corrección `0.24.1+26.4`: reemplazar el HUD no interactivo por una pantalla real con cursor visible y selección mediante clic de planetas/lunas; conservar el mapa sincronizado y animado.~~
- ~~Corrección `0.24.1+26.4`: marcar el asiento de piloto con `.noOcclusion()` para que la geometría parcial no oculte las caras de los bloques vecinos.~~
- ~~`0.24.1+26.4`: `./gradlew build` y CI aprobadas en push #587, PR #588 y `main` CI #591 (Java 25); PR #15 integrada mediante el commit `f82964b`; artefacto `orbiscraft-0.24.1-26.4` generado.~~
- Validación manual pendiente: comprobar cursor visible y selección de planetas/lunas, cierre con ESC, desmontaje con Shift después de cerrar el mapa y bloques vecinos completamente visibles alrededor del asiento.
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

Validar manualmente `0.25.5+26.4`: comprobar la orientación correcta de la screenshot sin girar el rectángulo de LevelLoadingScreen y que el rescate desde Space conserva el último frame antes de regresar al Overworld.


## 0.25.0+26.4 — lanzamiento desde cabina y seguridad orbital

- [x] Reemplazar el minecart del asiento de piloto por un soporte invisible sin modelo.
- [ ] Transportar vehículos y árboles completos de pasajeros junto con la nave durante el ascenso: la implementación inicial de `0.25.0` rompió la física de los pasajeros; corregido en `0.25.1`, pendiente de validación manual.
- [ ] Dejar al piloto alineado sobre el cojín del asiento al materializar la nave en Space: ajuste incluido en `0.25.1`, pendiente de validación manual.
- [x] Mostrar la Tierra, la nave y el botón LANZAR en la cabina del Overworld.
- [x] Aplicar gravedad de jugador 0.004 en Space y conservar 0.08 en el resto de dimensiones.
- [x] Rescatar a jugadores que caigan por debajo de Y=-48 en Space al Overworld en el mismo X/Z y Y=2200.
- [x] `0.25.0+26.4`: `./gradlew build` y CI aprobadas; la build compilaba, pero las pruebas del usuario detectaron regresiones de física y transferencia.
- [ ] Pruebas manuales pendientes: montar Cushions/Boats/Mounts; ascender con pasajeros montados; llegada alineada sobre el asiento; transferencia completa a Space sin `UNLOADED_CHUNK`; botón de lanzamiento; gravedad y rescate al caer.

## 0.25.1+26.4 — restauración de físicas y transferencia orbital

- [ ] (Retirado en 0.25.3) Ejecutar el tick normal en servidor para las entidades capturadas durante el vuelo; se volvió a congelar su simulación hasta la materialización para conservar su aspecto original.
- [ ] (Retirado en 0.25.3) Recolocar manualmente raíces y árboles de pasajeros durante cada tick del vuelo; se restauró el render original de la réplica sin alterar las posiciones reales de las entidades durante el ascenso.
- [x] Alinear el soporte invisible del asiento de piloto con la superficie real del cojín del modelo Blockbench (Y=7.5/16).
- [x] Verificar el destino usando las posiciones exactas guardadas en el journal, sin exigir chunks vacíos vecinos.
- [x] `0.25.1+26.4`: `./gradlew build` y CI aprobadas en push #51495161001, PR #51495177159 y `main` #51495343474 (Java 25); PR #17 fusionada en `141a3e9`; artefacto de `main` generado.
- [ ] Pruebas manuales del usuario pendientes: Cushions/Boats/Mounts y pasajeros; asiento de piloto; llegada a Space; confirmación de que la nave original desaparece solo después de verificar el destino.

## 0.25.2+26.4 — transición de dimensión invisible

- [x] Capturar el último frame visible de la cinemática antes de que el cliente reciba el cambio de dimensión.
- [x] Mantener ese frame como imagen a pantalla completa mientras `LevelLoadingScreen` completa su carga real.
- [x] Quitar el título `Dimension transfer`, el fondo tintado y los overlays de materialización/llegada; no sustituirlos por otra pantalla de texto.
- [ ] `0.25.2+26.4`: `./gradlew build` y CI de PR/main aprobadas.
- [ ] Prueba manual pendiente: confirmar que solo se aprecia un pequeño tirón, que la última imagen permanece estable durante el cambio y que el mundo de Space aparece sin parpadeo ni pantalla de carga vanilla.


## 0.25.3+26.4 — restaurar la representación original de entidades durante el ascenso

- [x] Volver a congelar las entidades capturadas en cliente y servidor mientras la nave asciende.
- [x] Renderizar cada entidad desde su posición de origen bajo la transformación compartida de la réplica, sin restar el ascenso una segunda vez.
- [x] Retirar el desplazamiento manual de raíces y el reposicionamiento por tick de cada pasajero; mantener intacta la transferencia transaccional al llegar a Space.
- [ ] `0.25.3+26.4`: `./gradlew build` y CI de PR/main aprobadas.
- [ ] Prueba manual pendiente: item frames, mobs, armor stands de Cushions y demás entidades visibles deben conservar tamaño, orientación y posición relativa durante todo el ascenso.


## 0.25.4+26.4 — transportar únicamente árboles de montura con jugadores

- [x] Mantener item frames, mobs, armor stands y demás entidades decorativas capturadas en su pose de origen durante la cinemática.
- [x] Mantener activos los ticks de vehículos/árboles que llevan jugadores; mover una sola vez la raíz y recolocar pasajeros con la implementación nativa de cada montura.
- [x] Registrar el árbol transportado y devolverlo al origen antes de la captura transaccional para materializar la nave en Space; conservar la marca durante un apagado limpio.
- [x] Aplicar el desplazamiento visual solo a los árboles de montura que realmente acompañan al jugador, evitando sumar dos veces la altura de ascenso a las entidades estáticas.
- [ ] `0.25.4+26.4`: `./gradlew build` y CI de PR/main aprobadas.
- [ ] Prueba manual pendiente: despegar sentado en el asiento piloto y en Boats/Mounts; confirmar que el jugador viaja junto con su vehículo, y que item frames/mobs/armor stands conservan su apariencia hasta la llegada a Space.


## 0.25.5+26.4 — orientación de screenshot y rescate desde Space

- [x] Rotar 180° únicamente los UV de la screenshot; mantener la geometría y orientación de `LevelLoadingScreen` intactas.
- [x] Capturar el último frame del espacio antes del teletransporte de rescate al Overworld.
- [x] Añadir confirmación cliente-servidor: esperar la captura o un timeout de seguridad antes de teletransportar.
- [x] Reutilizar la misma screenshot durante la pantalla de carga y el estado de llegada; liberar la textura al finalizar.
- [ ] `0.25.5+26.4`: `./gradlew build` y CI de PR/main aprobadas.
- [ ] Prueba manual pendiente: verificar rotación de la imagen en el cambio Overworld→Space; caer por debajo de Y=-48 en Space y confirmar que se congela el último frame del espacio hasta que carga el Overworld, sin girar la pantalla de carga.
