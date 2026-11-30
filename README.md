# Luminis Ambient

Mezclador de sonidos para Android 8 o posterior. El APK contiene la biblioteca completa y la aplicación usa almacenamiento local, sin permiso de Internet.

Toca el icono de cada pista para reproducirla o pausarla. Ajusta el volumen con su barra. En **Añadir** puedes incorporar un sonido integrado o copiar un archivo propio al almacenamiento privado de la aplicación. El límite por importación es 200 MiB. **Eliminar** permite seleccionar varias pistas antes de retirarlas de la mezcla. **Mezclas** guarda y recupera combinaciones con sus volúmenes y estados. **Temporizador** permite apagar la mezcla a los 15, 30, 60 o 120 minutos. La última configuración se guarda automáticamente.

## Audio

Las pistas integradas usan Ogg Vorbis estéreo a 32 kHz. Duran aproximadamente entre 14 y 80 segundos. Se seleccionaron fragmentos, se ajustaron niveles y se aplicó una transición circular de dos segundos para suavizar la unión. Vorbis reduce el tamaño frente a PCM y permite decodificación continua sin cargar toda la grabación en memoria. Cada pista activa usa un reproductor nativo y la suma de ganancias conserva margen para evitar saturación. Los archivos importados conservan su codificación y su unión original.

El servicio de reproducción sigue activo al cambiar de app o apagar la pantalla y muestra un control para detener la mezcla. Al quitar Luminis Ambient de aplicaciones recientes, se detiene el audio y se conservan las pistas y sus volúmenes. Quedan por medir en un teléfono la continuidad efectiva de los bucles, el comportamiento prolongado con la pantalla apagada y el consumo de batería.

## Compilación

Abre esta carpeta como proyecto en Android Studio con el SDK 35. El proyecto se ha compilado con Gradle 9.3.1 y el JBR de Android Studio. Ejecuta `gradle :app:assembleDebug :app:lintDebug` para generar un APK de prueba y el informe de análisis. El APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

Consulta [SOUNDS.md](app/src/main/assets/SOUNDS.md) para ver autores y licencias.
