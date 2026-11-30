# Luminis Ambient para iPhone

Proyecto nativo SwiftUI para iOS 16 o posterior. Incluye la biblioteca offline, preescucha, mezcla simultánea, volúmenes por pista, importación local, temporizador, mezclas guardadas y modo de audio en segundo plano. La aplicación arranca con las pistas recordadas en pausa para que reabrirla tras cerrarla no reproduzca audio por sí solo.

## Compilación

En un entorno macOS con Xcode y XcodeGen, desde esta carpeta:

```sh
xcodegen generate
xcodebuild -project LuminisAmbient.xcodeproj -scheme LuminisAmbient \
  -configuration Debug -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath build CODE_SIGNING_ALLOWED=NO build
```

Para compilar para un iPhone real, selecciona el equipo de Apple en **Signing & Capabilities** y usa el identificador de aplicación registrado para ese equipo. Archiva con destino **Any iOS Device** y exporta un IPA firmado con un perfil para el iPhone registrado, o sube el archivo a TestFlight desde Xcode Organizer. La compilación de simulador y la firma de dispositivo son procesos distintos.

Los originales CC0 y su procedencia están en [Resources/SOUNDS.md](Resources/SOUNDS.md). Las doce pistas se incluyen en formato AAC en contenedor M4A.

## Estado

Código y recursos preparados en Windows. El proyecto requiere una compilación con Xcode y una validación de mezcla, preescucha, importación y audio en segundo plano en iPhone.
