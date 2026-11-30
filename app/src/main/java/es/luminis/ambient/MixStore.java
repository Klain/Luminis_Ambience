package es.luminis.ambient;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.media.MediaPlayer;
import java.io.File;
import java.io.IOException;
import org.json.*;
import java.util.*;

final class MixStore {
    static final class Track {
        final String id, name, category, icon;
        Track(String id, String name, String category, String icon) {
            this.id = id;
            this.name = name;
            this.category = category;
            this.icon = icon;
        }

        void open(Context context, MediaPlayer player) throws IOException {
            if (id.startsWith("custom-")) {
                player.setDataSource(new File(context.getFilesDir(), id).getPath());
                return;
            }
            try (AssetFileDescriptor asset = context.getAssets().openFd("sounds/" + id + ".ogg")) {
                player.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
            }
        }
    }

    static final Track[] LIBRARY = {
        new Track("fire", "Chimenea", "Fuego y chimenea", "♨"),
        new Track("wind", "Viento", "Viento y ventisca", "〰"),
        new Track("rain", "Lluvia suave", "Lluvia y tormentas", "☂"),
        new Track("storm", "Tormenta", "Lluvia y tormentas", "ϟ"),
        new Track("birds", "Aves del bosque", "Bosques y animales", "♮"),
        new Track("river", "Río", "Ríos, cascadas y océanos", "≈"),
        new Track("ocean", "Océano", "Ríos, cascadas y océanos", "≋"),
        new Track("tavern", "Murmullo de taberna", "Tabernas y ambientes medievales", "♜"),
        new Track("city", "Ciudad nocturna", "Ambientes urbanos", "▥"),
        new Track("space", "Nave en calma", "Fantasía y ciencia ficción", "✧"),
        new Track("blizzard", "Ventisca", "Viento y ventisca", "❄"),
        new Track("waterfall", "Cascada", "Ríos, cascadas y océanos", "≈")
    };

    static final class Layer {
        final Track track;
        int volume;
        boolean active;
        Layer(Track track, int volume, boolean active) {
            this.track = track;
            this.volume = volume;
            this.active = active;
        }
    }

    final SharedPreferences preferences;

    MixStore(Context context) {
        preferences = context.getSharedPreferences("ambient", Context.MODE_PRIVATE);
    }

    List<Track> catalog() {
        List<Track> tracks = new ArrayList<>(Arrays.asList(LIBRARY));
        JSONObject imports = object("imports");
        imports.keys().forEachRemaining(id ->
            tracks.add(new Track(id, imports.optString(id), "Importados", "♪")));
        return tracks;
    }

    void register(String id, String name) {
        JSONObject imports = object("imports");
        put(imports, id, name);
        preferences.edit().putString("imports", imports.toString()).apply();
    }

    List<Layer> current() {
        if (!preferences.contains("mix")) {
            return new ArrayList<>(Arrays.asList(
                new Layer(LIBRARY[2], 65, false),
                new Layer(LIBRARY[0], 38, false),
                new Layer(LIBRARY[1], 48, false)
            ));
        }
        return decode(preferences.getString("mix", "[]"));
    }

    List<Layer> decode(String value) {
        List<Layer> layers = new ArrayList<>();
        Map<String, Track> catalog = new HashMap<>();
        for (Track track : catalog()) catalog.put(track.id, track);
        try {
            JSONArray array = new JSONArray(value);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                Track track = catalog.get(item.optString("id"));
                if (track != null) {
                    int volume = Math.max(0, Math.min(100, item.optInt("volume", 65)));
                    layers.add(new Layer(track, volume, item.optBoolean("active")));
                }
            }
        } catch (JSONException ignored) {}
        return layers;
    }

    String encode(List<Layer> layers) {
        JSONArray array = new JSONArray();
        for (Layer layer : layers) {
            JSONObject item = new JSONObject();
            put(item, "id", layer.track.id);
            put(item, "volume", layer.volume);
            put(item, "active", layer.active);
            array.put(item);
        }
        return array.toString();
    }

    void write(List<Layer> layers) {
        preferences.edit().putString("mix", encode(layers)).apply();
    }

    JSONObject object(String key) {
        try {
            return new JSONObject(preferences.getString(key, "{}"));
        } catch (JSONException ignored) {
            return new JSONObject();
        }
    }

    void writePreset(String name, List<Layer> layers) {
        JSONObject presets = object("presets");
        put(presets, name, encode(layers));
        preferences.edit().putString("presets", presets.toString()).apply();
    }

    private static void put(JSONObject target, String key, Object value) {
        try {
            target.put(key, value);
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }
}
