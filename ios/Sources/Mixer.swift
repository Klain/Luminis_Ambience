import AVFoundation
import SwiftUI
import UniformTypeIdentifiers

struct Sound: Codable, Identifiable {
    let id: String
    let name: String
    let category: String
    let icon: String
    var filename: String? = nil

    static let builtIn = [
        Sound(id: "fire", name: "Chimenea", category: "Fuego", icon: "flame"),
        Sound(id: "wind", name: "Viento", category: "Viento", icon: "wind"),
        Sound(id: "blizzard", name: "Ventisca", category: "Viento", icon: "snowflake"),
        Sound(id: "rain", name: "Lluvia suave", category: "Lluvia", icon: "cloud.rain"),
        Sound(id: "storm", name: "Tormenta", category: "Lluvia", icon: "cloud.bolt.rain"),
        Sound(id: "birds", name: "Aves del bosque", category: "Bosques y animales", icon: "bird"),
        Sound(id: "river", name: "Río", category: "Agua", icon: "water.waves"),
        Sound(id: "waterfall", name: "Cascada", category: "Agua", icon: "drop"),
        Sound(id: "ocean", name: "Océano", category: "Agua", icon: "water.waves"),
        Sound(id: "tavern", name: "Murmullo de taberna", category: "Medieval", icon: "mug"),
        Sound(id: "city", name: "Ciudad nocturna", category: "Urbano", icon: "building.2"),
        Sound(id: "space", name: "Nave en calma", category: "Ciencia ficción", icon: "sparkles")
    ]
}

struct Layer: Codable, Identifiable {
    let id: String
    var gain = 0.65
    var active = false
}

final class Mixer: ObservableObject {
    @Published private(set) var layers: [Layer] = []
    @Published private(set) var imports: [Sound] = []
    @Published private(set) var presets: [String: [Layer]] = [:]
    @Published private(set) var previewID: String?
    @Published private(set) var deadline: Date?
    @Published var error: String?

    private var players: [String: AVAudioPlayer] = [:]
    private var preview: AVAudioPlayer?
    private var previewTimer: Timer?
    private var offTimer: Timer?
    private let defaults = UserDefaults.standard
    private let session = AVAudioSession.sharedInstance()

    var catalog: [Sound] { Sound.builtIn + imports }
    var names: [String] { presets.keys.sorted() }

    init() {
        imports = read("imports") ?? []
        presets = read("presets") ?? [:]
        let initial = [Layer(id: "rain", gain: 0.65), Layer(id: "fire", gain: 0.38),
                       Layer(id: "wind", gain: 0.48)]
        layers = (read("layers") ?? initial).map {
            var layer = $0
            layer.active = false
            return layer
        }
    }

    private func read<T: Decodable>(_ key: String) -> T? {
        guard let data = defaults.data(forKey: key) else { return nil }
        return try? JSONDecoder().decode(T.self, from: data)
    }

    private func write<T: Encodable>(_ value: T, key: String) {
        if let data = try? JSONEncoder().encode(value) { defaults.set(data, forKey: key) }
    }

    private func storage() throws -> URL {
        let directory = try FileManager.default.url(for: .applicationSupportDirectory,
            in: .userDomainMask, appropriateFor: nil, create: true)
            .appendingPathComponent("LuminisAudio", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return directory
    }

    private func makePlayer(_ sound: Sound) throws -> AVAudioPlayer {
        let url: URL
        if let filename = sound.filename {
            url = try storage().appendingPathComponent(filename)
        } else if let resource = Bundle.main.url(forResource: sound.id, withExtension: "m4a") {
            url = resource
        } else {
            throw CocoaError(.fileNoSuchFile)
        }
        let player = try AVAudioPlayer(contentsOf: url)
        player.prepareToPlay()
        return player
    }

    func sound(_ id: String) -> Sound? { catalog.first { $0.id == id } }

    func add(_ sound: Sound) {
        guard !layers.contains(where: { $0.id == sound.id }) else { return }
        layers.append(Layer(id: sound.id))
        write(layers, key: "layers")
    }

    func remove(_ ids: Set<String>) {
        layers.removeAll { ids.contains($0.id) }
        sync()
    }

    func toggle(_ id: String) {
        guard let index = layers.firstIndex(where: { $0.id == id }) else { return }
        layers[index].active.toggle()
        sync()
    }

    func setGain(_ id: String, _ gain: Double) {
        guard let index = layers.firstIndex(where: { $0.id == id }) else { return }
        layers[index].gain = gain
        updateGain()
        write(layers, key: "layers")
    }

    private func activateAudio() throws {
        try session.setCategory(.playback, mode: .default)
        try session.setActive(true)
    }

    private func sync() {
        let active = Set(layers.filter { $0.active }.map { $0.id })
        for id in Array(players.keys) where !active.contains(id) {
            players.removeValue(forKey: id)?.stop()
        }
        for index in layers.indices where layers[index].active && players[layers[index].id] == nil {
            let id = layers[index].id
            do {
                guard let track = sound(id) else { throw CocoaError(.fileNoSuchFile) }
                if players.isEmpty && preview == nil { try activateAudio() }
                let player = try makePlayer(track)
                player.numberOfLoops = -1
                player.volume = 0
                guard player.play() else { throw CocoaError(.fileReadUnknown) }
                players[id] = player
            } catch {
                layers[index].active = false
                self.error = "No se pudo reproducir \(sound(id)?.name ?? id)."
            }
        }
        if players.isEmpty { setTimer(minutes: 0) }
        updateGain()
        deactivateIfIdle()
        write(layers, key: "layers")
    }

    private func updateGain() {
        let total = layers.filter { $0.active }.reduce(0.0) { $0 + $1.gain * $1.gain }
        let scale = (preview == nil ? 0.88 : 0.4) / max(1, total)
        for layer in layers {
            players[layer.id]?.volume = Float(layer.gain * layer.gain * scale)
        }
    }

    private func deactivateIfIdle() {
        if players.isEmpty && preview == nil {
            try? session.setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    func togglePreview(_ sound: Sound) {
        let sameTrack = previewID == sound.id
        stopPreview()
        guard !sameTrack else { return }
        do {
            if players.isEmpty { try activateAudio() }
            let player = try makePlayer(sound)
            player.volume = 0.48
            preview = player
            updateGain()
            guard player.play() else { throw CocoaError(.fileReadUnknown) }
            previewID = sound.id
            previewTimer = Timer.scheduledTimer(withTimeInterval: min(10, player.duration),
                repeats: false) { [weak self] _ in self?.stopPreview() }
        } catch {
            stopPreview()
            deactivateIfIdle()
            self.error = "No se pudo probar \(sound.name)."
        }
    }

    func stopPreview() {
        guard preview != nil else { return }
        previewTimer?.invalidate()
        previewTimer = nil
        previewID = nil
        preview?.stop()
        preview = nil
        updateGain()
        deactivateIfIdle()
    }

    func save(_ name: String) {
        let key = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty else { return }
        presets[key] = layers
        write(presets, key: "presets")
    }

    func load(_ name: String) {
        guard let mix = presets[name] else { return }
        layers = mix.filter { sound($0.id) != nil }
        sync()
    }

    func setTimer(minutes: Int) {
        offTimer?.invalidate()
        offTimer = nil
        deadline = nil
        guard minutes > 0 else { return }
        guard !players.isEmpty else {
            error = "Activa una pista para iniciar el temporizador."
            return
        }
        let seconds = TimeInterval(minutes * 60)
        deadline = Date().addingTimeInterval(seconds)
        offTimer = Timer.scheduledTimer(withTimeInterval: seconds, repeats: false) { [weak self] _ in
            self?.stop()
        }
    }

    func stop() {
        layers = layers.map {
            var layer = $0
            layer.active = false
            return layer
        }
        sync()
    }

    func importAudio(_ source: URL) {
        let granted = source.startAccessingSecurityScopedResource()
        defer { if granted { source.stopAccessingSecurityScopedResource() } }
        do {
            let size = try source.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
            guard size <= 200 * 1024 * 1024 else { throw CocoaError(.fileReadTooLarge) }
            let id = UUID().uuidString
            let filename = id + "." + source.pathExtension
            let target = try storage().appendingPathComponent(filename)
            let sound = Sound(id: id, name: source.deletingPathExtension().lastPathComponent,
                category: "Importados", icon: "music.note", filename: filename)
            try FileManager.default.copyItem(at: source, to: target)
            do {
                _ = try makePlayer(sound)
            } catch {
                try? FileManager.default.removeItem(at: target)
                throw error
            }
            imports.append(sound)
            write(imports, key: "imports")
            add(sound)
        } catch {
            self.error = "No se pudo importar el archivo de audio."
        }
    }
}
