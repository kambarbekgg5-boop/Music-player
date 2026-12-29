package uz.kambar.player;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.media.session.*;
import android.net.Uri;
import android.os.*;
import java.util.ArrayList;

public class PlayerService extends Service {
    public static class Song {
        final Uri uri; final String title, artist;
        Song(Uri u, String t, String a) { uri = u; title = t; artist = a; }
    }
    public class LocalBinder extends Binder { PlayerService get() { return PlayerService.this; } }

    static final String PLAY = "play", NEXT = "next", PREV = "prev";
    final ArrayList<Song> songs = new ArrayList<>();
    int index = -1;
    Runnable listener;
    boolean shuffle, repeatOne, savedQueue;

    private MediaPlayer player;
    private boolean prepared, wantPlay, resumeAfterFocus;
    private int errors;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("music", "Music", NotificationManager.IMPORTANCE_LOW));
        audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener(change -> {
                if (change == AudioManager.AUDIOFOCUS_GAIN) {
                    if (resumeAfterFocus) play();
                } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
                    pause();
                } else if (isPlaying()) {
                    pause();
                    resumeAfterFocus = true;
                }
            }).build();
        session = new MediaSession(this, "player");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(); }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onSeekTo(long pos) { seek((int) pos); }
        });
        session.setActive(true);
        registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override public IBinder onBind(Intent i) { return new LocalBinder(); }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getAction();
        if (PLAY.equals(a)) toggle();
        else if (NEXT.equals(a)) next();
        else if (PREV.equals(a)) prev();
        else if (index >= 0) update();
        return START_NOT_STICKY;
    }

    void playAt(int i) {
        if (i < 0 || i >= songs.size()) return;
        index = i;
        release();
        wantPlay = true;
        player = new MediaPlayer();
        player.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
        player.setOnPreparedListener(p -> {
            prepared = true;
            errors = 0;
            if (wantPlay) play(); else update();
        });
        player.setOnCompletionListener(p -> { if (repeatOne) playAt(index); else next(); });
        player.setOnErrorListener((p, what, extra) -> {
            prepared = false;
            if (++errors < songs.size()) next(); else pause();
            return true;
        });
        try {
            player.setDataSource(this, songs.get(i).uri);
            player.prepareAsync();
        } catch (Exception e) {
            if (++errors < songs.size()) { next(); return; }
        }
        startForegroundService(new Intent(this, PlayerService.class));
        update();
    }

    void play() {
        if (!prepared) { wantPlay = true; return; }
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
        resumeAfterFocus = false;
        wantPlay = true;
        player.start();
        update();
    }

    void pause() {
        wantPlay = false;
        resumeAfterFocus = false;
        if (isPlaying()) player.pause();
        if (index >= 0) update();
    }

    void toggle() {
        if (index < 0) playAt(0);
        else if (isPlaying()) pause();
        else play();
    }

    void next() {
        if (songs.isEmpty()) return;
        if (shuffle) {
            ArrayList<Integer> others = new ArrayList<>();
            for (int i = 0; i < songs.size(); i++)
                if (i != index && inQueue(i)) others.add(i);
            if (!others.isEmpty()) {
                playAt(others.get(new java.util.Random().nextInt(others.size())));
                return;
            }
        }
        step(1);
    }
    void prev() {
        if (songs.isEmpty()) return;
        if (position() > 3000) seek(0);
        else step(-1);
    }

    private boolean inQueue(int i) { return !savedQueue || isSaved(songs.get(i)); }

    private void step(int dir) {
        int n = songs.size();
        int from = index >= 0 ? index : dir > 0 ? -1 : 0;
        for (int k = 1; k <= n; k++) {
            int i = Math.floorMod(from + dir * k, n);
            if (inQueue(i)) { playAt(i); return; }
        }
        savedQueue = false;
        playAt(Math.floorMod(from + dir, n));
    }

    boolean isSaved(Song s) {
        return getSharedPreferences("saved", MODE_PRIVATE).getBoolean(s.uri.toString(), false);
    }

    boolean toggleSaved(Song s) {
        boolean add = !isSaved(s);
        SharedPreferences.Editor e = getSharedPreferences("saved", MODE_PRIVATE).edit();
        if (add) e.putBoolean(s.uri.toString(), true);
        else e.remove(s.uri.toString());
        e.apply();
        return add;
    }

    void seek(int ms) { if (prepared) { player.seekTo(ms); update(); } }
    boolean isPlaying() { return prepared && player.isPlaying(); }
    int position() { return prepared ? player.getCurrentPosition() : 0; }
    int duration() { return prepared ? player.getDuration() : 0; }

    private PendingIntent action(String a) {
        return PendingIntent.getService(this, 0,
            new Intent(this, PlayerService.class).setAction(a), PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification.Action button(int icon, String title, String a) {
        return new Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, icon), title, action(a)).build();
    }

    private void update() {
        if (index < 0 || index >= songs.size()) return;
        Song s = songs.get(index);
        boolean playing = isPlaying();
        session.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration())
            .build());
        session.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
            .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                position(), playing ? 1f : 0f)
            .build());
        Notification n = new Notification.Builder(this, "music")
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(s.title)
            .setContentText(s.artist)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(button(R.drawable.ic_prev, "Oldingi", PREV))
            .addAction(button(playing ? R.drawable.ic_pause
                : R.drawable.ic_play, "Ijro", PLAY))
            .addAction(button(R.drawable.ic_next, "Keyingi", NEXT))
            .setStyle(new Notification.MediaStyle()
                .setMediaSession(session.getSessionToken())
                .setShowActionsInCompactView(0, 1, 2))
            .build();
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(1, n);
        if (listener != null) listener.run();
    }

    private void release() {
        prepared = false;
        if (player != null) { player.release(); player = null; }
    }

    @Override public void onTaskRemoved(Intent i) { if (!isPlaying()) stopSelf(); }

    @Override public void onDestroy() {
        unregisterReceiver(noisy);
        release();
        audio.abandonAudioFocusRequest(focus);
        session.release();
        super.onDestroy();
    }
}
