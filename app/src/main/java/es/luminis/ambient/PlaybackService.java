package es.luminis.ambient;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.*;
import android.widget.Toast;
import java.io.IOException;
import java.util.*;

public final class PlaybackService extends Service {
    static final String SYNC = "sync";
    static final String STOP = "stop";
    static final String TIMER = "timer";
    private static final String CHANNEL = "ambient-playback";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, MediaPlayer> players = new HashMap<>();
    private final Set<MediaPlayer> prepared = new HashSet<>();
    private final Runnable expire = this::stopMix;
    private MixStore store;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private boolean hasFocus;
    private boolean duck;
    private boolean pausedByFocus;
    private final SharedPreferences.OnSharedPreferenceChangeListener gainObserver = (prefs, key) -> {
        if ("mix".equals(key)) applyGains(store.current());
    };

    private final BroadcastReceiver disconnect = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            stopMix();
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        store = new MixStore(this);
        audio = getSystemService(AudioManager.class);
        store.preferences.registerOnSharedPreferenceChangeListener(gainObserver);
        AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(this::focusChanged, handler).build();
        session = new MediaSession(this, "Luminis Ambient");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPause() { stopMix(); }
            @Override public void onStop() { stopMix(); }
        });
        session.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP)
            .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1)
            .build());
        session.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Luminis Ambient").build());
        session.setActive(true);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL, "Reproducción ambiental", NotificationManager.IMPORTANCE_LOW));
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(disconnect, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(disconnect, filter);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, notification());
        if (intent != null && STOP.equals(intent.getAction())) {
            stopMix();
            return START_NOT_STICKY;
        }
        sync();
        scheduleTimer();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0,
            new Intent(this, MainActivity.class), flags);
        PendingIntent stop = PendingIntent.getService(this, 1,
            new Intent(this, PlaybackService.class).setAction(STOP), flags);
        return new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.luminis)
            .setContentTitle("Luminis Ambient")
            .setContentText("Mezcla en reproducción")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(new Notification.Action.Builder(null, "Detener", stop).build())
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken())
                .setShowActionsInCompactView(0))
            .build();
    }

    private void sync() {
        List<MixStore.Layer> layers = store.current();
        Set<String> selected = new HashSet<>();
        for (MixStore.Layer layer : layers) if (layer.active) selected.add(layer.track.id);
        for (String id : new ArrayList<>(players.keySet())) {
            if (!selected.contains(id)) release(id);
        }
        if (selected.isEmpty()) {
            finishPlayback();
            return;
        }
        if (!hasFocus) {
            hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (!hasFocus) {
                stopMix();
                Toast.makeText(this, "El audio está ocupado", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        for (MixStore.Layer layer : layers) {
            if (layer.active && !players.containsKey(layer.track.id)) prepare(layer.track);
        }
        applyGains(layers);
        if (players.isEmpty()) finishPlayback();
    }

    private void prepare(MixStore.Track track) {
        MediaPlayer player = new MediaPlayer();
        players.put(track.id, player);
        try {
            player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            track.open(this, player);
            player.setOnPreparedListener(ready -> {
                if (players.get(track.id) != ready) return;
                ready.setLooping(true);
                prepared.add(ready);
                applyGains(store.current());
                if (!pausedByFocus) ready.start();
            });
            player.setOnErrorListener((failed, what, extra) -> {
                if (players.get(track.id) == failed) {
                    fail(track);
                    sync();
                }
                return true;
            });
            player.prepareAsync();
        } catch (IOException | RuntimeException error) {
            fail(track);
        }
    }

    private void fail(MixStore.Track track) {
        release(track.id);
        List<MixStore.Layer> layers = store.current();
        for (MixStore.Layer layer : layers) if (layer.track.id.equals(track.id)) layer.active = false;
        store.write(layers);
        Toast.makeText(this, "No se pudo reproducir " + track.name, Toast.LENGTH_SHORT).show();
    }

    private void applyGains(List<MixStore.Layer> layers) {
        float total = 0;
        for (MixStore.Layer layer : layers) {
            if (layer.active) total += gain(layer.volume);
        }
        float headroom = (duck ? 0.18f : 0.88f) / Math.max(1f, total);
        for (MixStore.Layer layer : layers) {
            MediaPlayer player = players.get(layer.track.id);
            if (prepared.contains(player)) {
                float volume = gain(layer.volume) * headroom;
                player.setVolume(volume, volume);
            }
        }
    }

    private static float gain(int volume) {
        float fraction = volume / 100f;
        return fraction * fraction;
    }

    private void focusChanged(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                stopMix();
                return;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                pausedByFocus = true;
                for (MediaPlayer player : prepared) player.pause();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                duck = true;
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                duck = false;
                if (pausedByFocus) {
                    pausedByFocus = false;
                    for (MediaPlayer player : prepared) player.start();
                }
                break;
            default:
                return;
        }
        applyGains(store.current());
    }

    private void scheduleTimer() {
        handler.removeCallbacks(expire);
        long deadline = store.preferences.getLong(TIMER, 0);
        if (deadline > 0) handler.postDelayed(expire,
            Math.max(0, deadline - SystemClock.elapsedRealtime()));
    }

    private void stopMix() {
        List<MixStore.Layer> layers = store.current();
        for (MixStore.Layer layer : layers) layer.active = false;
        store.write(layers);
        finishPlayback();
    }

    private void finishPlayback() {
        store.preferences.edit().remove(TIMER).apply();
        for (String id : new ArrayList<>(players.keySet())) release(id);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void release(String id) {
        MediaPlayer player = players.remove(id);
        if (player != null) {
            prepared.remove(player);
            player.release();
        }
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        stopMix();
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        unregisterReceiver(disconnect);
        store.preferences.unregisterOnSharedPreferenceChangeListener(gainObserver);
        if (hasFocus) audio.abandonAudioFocusRequest(focus);
        for (String id : new ArrayList<>(players.keySet())) release(id);
        session.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
