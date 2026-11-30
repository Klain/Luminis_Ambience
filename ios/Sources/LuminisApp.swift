import SwiftUI
import UniformTypeIdentifiers

@main
struct LuminisApp: App {
    var body: some Scene {
        WindowGroup {
            MixerView().preferredColorScheme(.dark)
        }
    }
}

struct MixerView: View {
    @StateObject private var mixer = Mixer()
    @Environment(\.scenePhase) private var scenePhase
    @State private var removing = false
    @State private var selection = Set<String>()
    @State private var confirmingRemoval = false
    @State private var namingPreset = false
    @State private var presetName = ""

    var body: some View {
        NavigationStack {
            List {
                ForEach(mixer.layers) { layer in
                    if let sound = mixer.sound(layer.id) {
                        if removing {
                            Button {
                                if !selection.insert(layer.id).inserted { selection.remove(layer.id) }
                            } label: {
                                Label(sound.name, systemImage: selection.contains(layer.id)
                                      ? "checkmark.circle.fill" : "circle")
                            }
                        } else {
                            layerRow(layer, sound: sound)
                        }
                    }
                }
                if mixer.layers.isEmpty {
                    Text("Añade un sonido de la biblioteca para empezar.")
                        .foregroundStyle(.secondary)
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle("Luminis Ambient")
            .toolbar {
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    Menu {
                        Button("Guardar mezcla actual") {
                            presetName = ""
                            namingPreset = true
                        }
                        ForEach(mixer.names, id: \.self) { name in
                            Button(name) { mixer.load(name) }
                        }
                    } label: {
                        Label("Mezclas", systemImage: "square.stack")
                    }
                    Menu {
                        Button("Desactivar") { mixer.setTimer(minutes: 0) }
                        ForEach([15, 30, 60, 120], id: \.self) { minutes in
                            Button("\(minutes) minutos") { mixer.setTimer(minutes: minutes) }
                        }
                    } label: {
                        if let deadline = mixer.deadline {
                            Text(deadline, style: .timer).monospacedDigit()
                        } else {
                            Label("Temporizador", systemImage: "timer")
                        }
                    }
                }
            }
            .safeAreaInset(edge: .bottom) {
                HStack {
                    if removing {
                        Button("Cancelar") { cancelRemoval() }
                        Spacer()
                        Button("Retirar (\(selection.count))", role: .destructive) {
                            confirmingRemoval = true
                        }
                        .disabled(selection.isEmpty)
                    } else {
                        NavigationLink {
                            LibraryView(mixer: mixer)
                        } label: {
                            Label("Añadir (\(mixer.catalog.count))", systemImage: "plus")
                        }
                        .buttonStyle(.borderedProminent)
                        Spacer()
                        Button("Eliminar") { removing = true }
                            .disabled(mixer.layers.isEmpty)
                    }
                }
                .padding()
                .frame(maxWidth: .infinity)
                .background(.bar)
            }
            .alert("Retirar pistas de la mezcla", isPresented: $confirmingRemoval) {
                Button("Retirar", role: .destructive) {
                    mixer.remove(selection)
                    cancelRemoval()
                }
                Button("Cancelar", role: .cancel) {}
            }
            .alert("Guardar mezcla", isPresented: $namingPreset) {
                TextField("Nombre", text: $presetName)
                Button("Guardar") { mixer.save(presetName) }
                Button("Cancelar", role: .cancel) {}
            } message: {
                Text("Si ya existe una mezcla con ese nombre, se actualizará.")
            }
        }
        .tint(.mint)
        .onChange(of: scenePhase) { phase in
            if phase != .active { mixer.stopPreview() }
        }
        .alert("Luminis Ambient", isPresented: Binding(get: { mixer.error != nil },
            set: { if !$0 { mixer.error = nil } })) {
            Button("Aceptar", role: .cancel) { mixer.error = nil }
        } message: {
            Text(mixer.error ?? "")
        }
    }

    private func layerRow(_ layer: Layer, sound: Sound) -> some View {
        HStack(spacing: 12) {
            Button {
                mixer.toggle(layer.id)
            } label: {
                Image(systemName: sound.icon)
                    .frame(width: 48, height: 48)
                    .background(layer.active ? Color.mint : Color.secondary.opacity(0.2),
                                in: RoundedRectangle(cornerRadius: 12))
                    .foregroundStyle(layer.active ? .black : .mint)
            }
            .buttonStyle(.borderless)
            .accessibilityLabel((layer.active ? "Desactivar " : "Activar ") + sound.name)

            VStack(alignment: .leading) {
                HStack {
                    Text(sound.name).fontWeight(.semibold)
                    Spacer()
                    Text(layer.gain, format: .percent.precision(.fractionLength(0)))
                        .foregroundStyle(.secondary)
                }
                Slider(value: Binding(get: { layer.gain }, set: { mixer.setGain(layer.id, $0) }))
                    .accessibilityLabel("Volumen de \(sound.name)")
            }
        }
    }

    private func cancelRemoval() {
        removing = false
        selection.removeAll()
    }
}

struct LibraryView: View {
    @ObservedObject var mixer: Mixer
    @State private var importing = false

    var body: some View {
        List(mixer.catalog) { sound in
            let added = mixer.layers.contains { $0.id == sound.id }
            let playing = mixer.previewID == sound.id
            HStack(spacing: 10) {
                Image(systemName: sound.icon)
                    .frame(width: 24)
                    .foregroundStyle(.mint)
                    .accessibilityHidden(true)
                VStack(alignment: .leading) {
                    Text(sound.name)
                    Text(sound.category).font(.caption).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                Button(playing ? "Parar" : "Probar") { mixer.togglePreview(sound) }
                    .buttonStyle(.bordered)
                    .accessibilityLabel((playing ? "Parar " : "Probar ") + sound.name)
                Button {
                    if playing { mixer.stopPreview() }
                    mixer.add(sound)
                } label: {
                    Image(systemName: added ? "checkmark" : "plus")
                        .frame(minWidth: 24, minHeight: 32)
                }
                .buttonStyle(.borderedProminent)
                .disabled(added)
                .accessibilityLabel(added ? sound.name + " en la mezcla" : "Añadir " + sound.name)
            }
        }
        .listStyle(.insetGrouped)
        .navigationTitle("Biblioteca de sonidos")
        .navigationBarTitleDisplayMode(.inline)
        .safeAreaInset(edge: .bottom) {
            Button {
                mixer.stopPreview()
                importing = true
            } label: {
                Label("Importar audio", systemImage: "square.and.arrow.down")
            }
            .buttonStyle(.bordered)
            .padding()
            .frame(maxWidth: .infinity)
            .background(.bar)
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.audio]) { result in
            switch result {
            case .success(let url): mixer.importAudio(url)
            case .failure: mixer.error = "No se pudo abrir el archivo de audio."
            }
        }
        .onDisappear { mixer.stopPreview() }
    }
}
