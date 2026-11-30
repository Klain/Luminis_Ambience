package es.luminis.ambient;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int IMPORT = 30;
    private static final int BACKGROUND = 0xff0e131b;
    private static final int PANEL = 0xff19232d;
    private static final int TEXT = 0xffedf5f6;
    private static final int MUTED = 0xffa3b4be;
    private static final int MINT = 0xffa7e5d7;
    private static final int DANGER = 0xffffb9ad;
    private MixStore store;
    private List<MixStore.Layer> layers;
    private final Set<String> selected = new HashSet<>();
    private boolean removing, writing;
    private LinearLayout list, footer;
    private ScrollView scroll;
    private FrameLayout pages;
    private LinearLayout mixerPage, libraryPage, libraryList;
    private MediaPlayer preview;
    private Button previewButton;
    private final Runnable previewTimeout = this::stopPreview;
    private TextView status, timer;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable clock = new Runnable() {
        @Override public void run() {
            updateStatus();
            handler.postDelayed(this, 1000);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener observer = (prefs, key) -> {
        if (!writing && "mix".equals(key)) {
            layers = store.current();
            render();
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        store = new MixStore(this);
        layers = store.current();
        buildScreen();
        render();
        if (state != null && state.getBoolean("library")) showLibrary();
        if (state == null && activeCount() > 0) sync();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("library", libraryPage != null);
        super.onSaveInstanceState(state);
    }

    @Override protected void onPause() {
        stopPreview();
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (libraryPage != null) hideLibrary();
        else super.onBackPressed();
    }

    @Override protected void onStart() {
        super.onStart();
        store.preferences.registerOnSharedPreferenceChangeListener(observer);
        layers = store.current();
        render();
        clock.run();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(clock);
        store.preferences.unregisterOnSharedPreferenceChangeListener(observer);
        super.onStop();
    }

    private void buildScreen() {
        LinearLayout root = vertical();
        root.setBackgroundColor(BACKGROUND);
        root.setPadding(dp(20), dp(12), dp(20), dp(12));
        LinearLayout heading = horizontal();
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.luminis);
        mark.setBackground(box(0xff172830, 14));
        mark.setClipToOutline(true);
        heading.addView(mark, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout identity = vertical();
        identity.setPadding(dp(12), 0, 0, 0);
        identity.addView(label("Luminis Ambient", 27, TEXT, true));
        status = label("", 13, MUTED, false);
        identity.addView(status);
        heading.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(heading);

        LinearLayout actions = horizontal();
        actions.setPadding(0, dp(18), 0, dp(20));
        action(actions, "Mezclas", PANEL, TEXT, this::showPresets);
        timer = action(actions, "Temporizador", PANEL, TEXT, this::showTimer);
        root.addView(actions);
        root.addView(label("Mi ambiente", 20, TEXT, true));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        list = vertical();
        list.setPadding(0, dp(12), 0, dp(4));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        footer = horizontal();
        footer.setPadding(0, dp(12), 0, 0);
        root.addView(footer);
        mixerPage = root;
        pages = new FrameLayout(this);
        pages.addView(root, new FrameLayout.LayoutParams(-1, -1));
        setContentView(pages);
    }

    private void render() {
        if (list == null) return;
        int previousScroll = scroll.getScrollY();
        list.removeAllViews();
        if (layers.isEmpty()) {
            TextView empty = label("Añade un sonido de la biblioteca para empezar.", 16, MUTED, false);
            empty.setPadding(dp(16), dp(30), dp(16), dp(30));
            list.addView(empty);
        }
        for (MixStore.Layer layer : layers) addCard(layer);
        scroll.post(() -> scroll.scrollTo(0, previousScroll));
        renderFooter();
        updateStatus();
    }

    private void addCard(MixStore.Layer layer) {
        LinearLayout card = horizontal();
        card.setPadding(dp(12), dp(12), dp(14), dp(10));
        card.setBackground(box(layer.active ? 0xff213932 : PANEL, 18));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.bottomMargin = dp(10);
        list.addView(card, cardParams);
        if (removing) {
            CheckBox check = new CheckBox(this);
            check.setText(layer.track.name);
            check.setTextColor(TEXT);
            check.setChecked(selected.contains(layer.track.id));
            check.setOnCheckedChangeListener((view, checked) -> {
                if (checked) selected.add(layer.track.id);
                else selected.remove(layer.track.id);
                renderFooter();
            });
            card.addView(check, new LinearLayout.LayoutParams(-1, -2));
            return;
        }

        TextView icon = label(layer.track.icon, 28, layer.active ? BACKGROUND : MINT, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(box(layer.active ? MINT : 0xff273841, 13));
        icon.setContentDescription((layer.active ? "Desactivar " : "Activar ") + layer.track.name);
        icon.setFocusable(true);
        icon.setOnClickListener(v -> {
            layer.active = !layer.active;
            saveAndSync();
            render();
        });
        card.addView(icon, new LinearLayout.LayoutParams(dp(54), dp(54)));

        LinearLayout info = vertical();
        info.setPadding(dp(12), 0, 0, 0);
        LinearLayout headline = horizontal();
        headline.addView(label(layer.track.name, 16, TEXT, true),
            new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = label(layer.volume + "%", 13, layer.active ? MINT : MUTED, true);
        headline.addView(value);
        info.addView(headline);
        SeekBar slider = new SeekBar(this);
        slider.setMax(100);
        slider.setProgress(layer.volume);
        slider.setContentDescription("Volumen de " + layer.track.name);
        slider.setProgressTintList(ColorStateList.valueOf(layer.active ? MINT : MUTED));
        slider.setThumbTintList(ColorStateList.valueOf(layer.active ? MINT : MUTED));
        slider.setPadding(0, 0, 0, 0);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                layer.volume = progress;
                value.setText(progress + "%");
                save();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        info.addView(slider, new LinearLayout.LayoutParams(-1, dp(46)));
        card.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void renderFooter() {
        footer.removeAllViews();
        if (removing) {
            action(footer, "Cancelar", PANEL, TEXT, this::cancelRemoval);
            TextView remove = action(footer, "Retirar (" + selected.size() + ")", DANGER, BACKGROUND,
                this::confirmRemoval);
            remove.setEnabled(!selected.isEmpty());
            remove.setAlpha(selected.isEmpty() ? .5f : 1f);
        } else {
            action(footer, "+ Añadir (" + store.catalog().size() + ")", MINT, BACKGROUND, this::showLibrary);
            TextView remove = action(footer, "Eliminar", PANEL, TEXT, () -> {
                removing = true;
                render();
            });
            remove.setEnabled(!layers.isEmpty());
            remove.setAlpha(layers.isEmpty() ? .5f : 1f);
        }
    }

    private void showLibrary() {
        libraryPage = vertical();
        libraryPage.setBackgroundColor(BACKGROUND);
        libraryPage.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout heading = horizontal();
        Button back = libraryButton("‹", "Volver a mi ambiente", PANEL, TEXT);
        back.setOnClickListener(v -> hideLibrary());
        heading.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = label("Biblioteca de sonidos", 22, TEXT, true);
        title.setPadding(dp(10), 0, 0, 0);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        libraryPage.addView(heading);

        ScrollView libraryScroll = new ScrollView(this);
        libraryList = vertical();
        libraryList.setPadding(0, dp(12), 0, dp(4));
        libraryScroll.addView(libraryList);
        libraryPage.addView(libraryScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = horizontal();
        footer.setPadding(0, dp(8), 0, 0);
        action(footer, "Importar audio", PANEL, TEXT, () -> {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*");
            startActivityForResult(picker, IMPORT);
        });
        libraryPage.addView(footer);
        mixerPage.setVisibility(View.GONE);
        pages.addView(libraryPage, new FrameLayout.LayoutParams(-1, -1));
        renderLibrary();
    }

    private void hideLibrary() {
        stopPreview();
        pages.removeView(libraryPage);
        libraryPage = null;
        libraryList = null;
        mixerPage.setVisibility(View.VISIBLE);
    }

    private void renderLibrary() {
        if (libraryList == null) return;
        libraryList.removeAllViews();
        Set<String> inMix = new HashSet<>();
        for (MixStore.Layer layer : layers) inMix.add(layer.track.id);
        for (MixStore.Track track : store.catalog()) {
            LinearLayout row = horizontal();
            row.setBackground(box(PANEL, 14));
            row.setPadding(dp(10), dp(8), dp(8), dp(8));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = dp(8);
            libraryList.addView(row, rowParams);

            TextView icon = label(track.icon, 22, MINT, true);
            icon.setGravity(Gravity.CENTER);
            row.addView(icon, new LinearLayout.LayoutParams(dp(28), dp(44)));
            LinearLayout info = vertical();
            info.setPadding(dp(6), 0, dp(6), 0);
            info.addView(label(track.name, 15, TEXT, true));
            info.addView(label(track.category, 12, MUTED, false));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

            Button play = libraryButton("Probar", "Probar " + track.name, 0xff273841, TEXT);
            play.setOnClickListener(v -> togglePreview(track, play));
            row.addView(play, new LinearLayout.LayoutParams(dp(70), dp(48)));

            boolean added = inMix.contains(track.id);
            Button add = libraryButton(added ? "✓" : "+",
                added ? track.name + " en la mezcla" : "Añadir " + track.name,
                added ? 0xff273841 : MINT, added ? MINT : BACKGROUND);
            add.setTextSize(21);
            add.setEnabled(!added);
            add.setOnClickListener(v -> {
                if (previewButton == play) stopPreview();
                addLayer(track);
                add.setText("✓");
                add.setContentDescription(track.name + " en la mezcla");
                add.setTextColor(MINT);
                add.setBackground(box(0xff273841, 12));
                add.setEnabled(false);
                toast(track.name + " añadido a la mezcla");
            });
            LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(dp(48), dp(48));
            addParams.leftMargin = dp(6);
            row.addView(add, addParams);
        }
    }

    private Button libraryButton(String caption, String description, int color, int foreground) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(caption);
        button.setContentDescription(description);
        button.setTextColor(foreground);
        button.setTextSize(13);
        button.setPadding(0, 0, 0, 0);
        button.setBackground(box(color, 12));
        return button;
    }

    private void togglePreview(MixStore.Track track, Button button) {
        boolean stop = previewButton == button;
        stopPreview();
        if (stop) return;

        MediaPlayer player = new MediaPlayer();
        preview = player;
        previewButton = button;
        button.setTag(button.getContentDescription());
        button.setText("Parar");
        button.setContentDescription("Detener prueba de " + track.name);
        try {
            player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            track.open(this, player);
            player.setOnPreparedListener(ready -> {
                if (preview != ready) return;
                float volume = activeCount() == 0 ? 0.6f : 0.12f;
                ready.setVolume(volume, volume);
                ready.start();
                handler.postDelayed(previewTimeout, 10000);
            });
            player.setOnCompletionListener(ready -> {
                if (preview == ready) stopPreview();
            });
            player.setOnErrorListener((failed, what, extra) -> {
                if (preview == failed) {
                    stopPreview();
                    toast("No se pudo probar " + track.name);
                }
                return true;
            });
            player.prepareAsync();
        } catch (IOException | RuntimeException error) {
            stopPreview();
            toast("No se pudo probar " + track.name);
        }
    }

    private void stopPreview() {
        handler.removeCallbacks(previewTimeout);
        if (preview != null) {
            preview.release();
            preview = null;
        }
        if (previewButton != null) {
            previewButton.setText("Probar");
            previewButton.setContentDescription((CharSequence) previewButton.getTag());
            previewButton = null;
        }
    }

    private void addLayer(MixStore.Track track) {
        layers.add(new MixStore.Layer(track, 65, false));
        save();
        render();
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void cancelRemoval() {
        removing = false;
        selected.clear();
        render();
    }

    private void confirmRemoval() {
        new AlertDialog.Builder(this).setTitle("Retirar pistas de la mezcla")
            .setMessage("Se retirarán " + selected.size() + " pistas. Seguirán disponibles en la biblioteca.")
            .setPositiveButton("Retirar", (dialog, which) -> {
                layers.removeIf(layer -> selected.contains(layer.track.id));
                saveAndSync();
                cancelRemoval();
            }).setNegativeButton("Cancelar", null).show();
    }

    private void showPresets() {
        JSONObject presets = store.object("presets");
        List<String> names = new ArrayList<>();
        presets.keys().forEachRemaining(names::add);
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        List<String> choices = new ArrayList<>(names);
        choices.add(0, "Guardar mezcla actual…");
        new AlertDialog.Builder(this).setTitle("Mezclas guardadas")
            .setItems(choices.toArray(new String[0]), (dialog, index) -> {
                if (index == 0) {
                    EditText name = new EditText(this);
                    name.setSingleLine(true);
                    name.setHint("Nombre de la mezcla");
                    AlertDialog save = new AlertDialog.Builder(this).setTitle("Guardar mezcla")
                        .setView(name).setPositiveButton("Guardar", null)
                        .setNegativeButton("Cancelar", null).create();
                    save.setOnShowListener(ignored -> save.getButton(AlertDialog.BUTTON_POSITIVE)
                        .setOnClickListener(view -> {
                            String key = name.getText().toString().trim();
                            if (key.isEmpty()) {
                                name.setError("Escribe un nombre");
                                return;
                            }
                            if (presets.has(key)) {
                                new AlertDialog.Builder(this).setTitle("Sustituir «" + key + "»")
                                    .setPositiveButton("Sustituir", (confirm, which) -> {
                                        store.writePreset(key, layers);
                                        save.dismiss();
                                    }).setNegativeButton("Cancelar", null).show();
                            } else {
                                store.writePreset(key, layers);
                                save.dismiss();
                            }
                        }));
                    save.show();
                } else {
                    layers = store.decode(presets.optString(choices.get(index)));
                    saveAndSync();
                    cancelRemoval();
                }
            }).setNegativeButton("Cerrar", null).show();
    }

    private void showTimer() {
        String[] times = {"Desactivar", "15 minutos", "30 minutos", "60 minutos", "120 minutos"};
        int[] minutes = {0, 15, 30, 60, 120};
        new AlertDialog.Builder(this).setTitle("Apagar la mezcla en…")
            .setItems(times, (dialog, index) -> {
                if (index > 0 && activeCount() == 0) {
                    toast("Activa un sonido para iniciar el temporizador");
                    return;
                }
                long deadline = index == 0 ? 0 : SystemClock.elapsedRealtime() + minutes[index] * 60000L;
                store.preferences.edit().putLong(PlaybackService.TIMER, deadline).apply();
                if (activeCount() > 0) sync();
                updateStatus();
            }).setNegativeButton("Cerrar", null).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != IMPORT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        Context context = getApplicationContext();
        toast("Importando audio…");
        new Thread(() -> {
            String id = "custom-" + UUID.randomUUID();
            File target = new File(context.getFilesDir(), id);
            try {
                String name = importName(context, uri);
                try (InputStream input = context.getContentResolver().openInputStream(uri);
                     OutputStream output = new FileOutputStream(target)) {
                    if (input == null) throw new IOException("Archivo inaccesible");
                    byte[] buffer = new byte[32768];
                    long total = 0;
                    for (int count; (count = input.read(buffer)) != -1;) {
                        total += count;
                        if (total > 200L * 1024 * 1024) throw new IOException("Límite de 200 MB");
                        output.write(buffer, 0, count);
                    }
                }
                validateAudio(target);
                handler.post(() -> {
                    store.register(id, name);
                    if (!isDestroyed()) {
                        addLayer(new MixStore.Track(id, name, "Importados", "♪"));
                        stopPreview();
                        renderLibrary();
                        toast("Audio importado");
                    }
                });
            } catch (IOException | RuntimeException error) {
                target.delete();
                handler.post(() -> toast("No se pudo importar el audio. Límite: 200 MB."));
            }
        }, "Luminis audio import").start();
    }

    private static void validateAudio(File file) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getPath());
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) return;
            }
            throw new IOException("Sin pista de audio");
        } finally {
            extractor.release();
        }
    }

    private static String importName(Context context, Uri uri) {
        try (android.database.Cursor cursor = context.getContentResolver().query(uri,
            new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        }
        return "Audio importado";
    }

    private void save() {
        writing = true;
        store.write(layers);
        writing = false;
    }

    private void saveAndSync() {
        save();
        sync();
    }

    private void sync() {
        Intent command = new Intent(this, PlaybackService.class).setAction(PlaybackService.SYNC);
        if (activeCount() > 0) startForegroundService(command);
        else {
            store.preferences.edit().remove(PlaybackService.TIMER).apply();
            stopService(command);
        }
    }

    private long activeCount() {
        return layers.stream().filter(layer -> layer.active).count();
    }

    private void updateStatus() {
        long count = activeCount();
        status.setText(count == 0 ? "En pausa" : count == 1 ? "1 pista activa" : count + " pistas activas");
        long deadline = store.preferences.getLong(PlaybackService.TIMER, 0);
        long seconds = Math.max(0, (deadline - SystemClock.elapsedRealtime() + 999) / 1000);
        timer.setText(deadline == 0 ? "Temporizador" :
            String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60));
    }

    private TextView action(LinearLayout row, String caption, int color, int foreground, Runnable callback) {
        Button button = new Button(this);
        button.setText(caption);
        button.setAllCaps(false);
        button.setTextColor(foreground);
        button.setTextSize(15);
        button.setPadding(dp(6), 0, dp(6), 0);
        button.setGravity(Gravity.CENTER);
        button.setBackground(box(color, 14));
        button.setFocusable(true);
        button.setOnClickListener(view -> callback.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(49), 1);
        if (row.getChildCount() != 0) params.leftMargin = dp(10);
        row.addView(button, params);
        return button;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout horizontal() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private GradientDrawable box(int color, int radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(radius));
        return background;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
