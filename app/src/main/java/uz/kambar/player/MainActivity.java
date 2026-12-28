package uz.kambar.player;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;

public class MainActivity extends Activity {
    private PlayerService service;
    private ArrayAdapter<PlayerService.Song> adapter;
    private TextView now, time, empty;
    private SeekBar bar;
    private ImageButton playButton;
    private boolean dragging;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 500); }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            service = ((PlayerService.LocalBinder) b).get();
            service.listener = MainActivity.this::refresh;
            load();
        }
        @Override public void onServiceDisconnected(ComponentName n) { service = null; }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setFitsSystemWindows(true);
        root.setPadding(dp(12), dp(12), dp(12), dp(12));

        empty = text("Qo'shiqlar topilmadi. Musiqa faylini telefonga yuklang va ruxsat bering.", 16);
        ListView list = new ListView(this);
        adapter = new ArrayAdapter<PlayerService.Song>(this, android.R.layout.simple_list_item_2,
                android.R.id.text1) {
            @Override public View getView(int pos, View old, ViewGroup parent) {
                View v = super.getView(pos, old, parent);
                PlayerService.Song s = getItem(pos);
                TextView title = v.findViewById(android.R.id.text1);
                title.setText(s.title);
                title.setTextColor(service != null && service.index == pos
                    ? Color.rgb(30, 215, 96) : Color.WHITE);
                ((TextView) v.findViewById(android.R.id.text2)).setText(s.artist);
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> { if (service != null) service.playAt(pos); });

        now = text("Qo'shiq tanlang", 18);
        now.setSingleLine();
        time = text("0:00 / 0:00", 14);
        bar = new SeekBar(this);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {}
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (service != null) service.seek(s.getProgress());
            }
        });

        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        button(buttons, R.drawable.ic_prev, 60, "Oldingi", () -> service.prev());
        playButton = button(buttons, R.drawable.ic_play, 76, "Ijro", () -> service.toggle());
        button(buttons, R.drawable.ic_next, 60, "Keyingi", () -> service.next());

        root.addView(empty);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(now);
        root.addView(bar);
        root.addView(time);
        root.addView(buttons);
        setContentView(root);

        String read = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO
            : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (checkSelfPermission(read) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(Build.VERSION.SDK_INT >= 33
                ? new String[]{read, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{read}, 1);
        }
        bindService(new Intent(this, PlayerService.class), connection, BIND_AUTO_CREATE);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    private ImageButton button(LinearLayout row, int icon, int size, String label, Runnable action) {
        ImageButton b = new ImageButton(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(size > 70 ? Color.rgb(30, 215, 96) : Color.rgb(45, 45, 45));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x66FFFFFF), circle, null));
        b.setImageResource(icon);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setPadding(dp(size / 4), dp(size / 4), dp(size / 4), dp(size / 4));
        b.setContentDescription(label);
        b.setOnClickListener(v -> { if (service != null) action.run(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(size), dp(size));
        lp.setMargins(dp(14), dp(8), dp(14), dp(8));
        row.addView(b, lp);
        return b;
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { load(); }

    private void load() {
        if (service == null) return;
        if (service.index < 0) {
            service.songs.clear();
            String[] cols = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST};
            try (Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    cols, MediaStore.Audio.Media.IS_MUSIC + " != 0", null,
                    MediaStore.Audio.Media.TITLE + " COLLATE NOCASE")) {
                while (c != null && c.moveToNext()) {
                    Uri uri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
                    service.songs.add(new PlayerService.Song(uri, c.getString(1), c.getString(2)));
                }
            } catch (SecurityException e) {
                // Ruxsat hali berilmagan.
            }
        }
        adapter.clear();
        adapter.addAll(service.songs);
        empty.setVisibility(service.songs.isEmpty() ? View.VISIBLE : View.GONE);
        refresh();
    }

    private static String clock(int ms) {
        return String.format(java.util.Locale.US, "%d:%02d", ms / 60000, ms / 1000 % 60);
    }

    private void refresh() {
        if (service == null) return;
        if (service.index >= 0 && service.index < service.songs.size()) {
            String title = service.songs.get(service.index).title;
            if (!now.getText().toString().equals(title)) {
                now.setText(title);
                adapter.notifyDataSetChanged();
            }
        }
        bar.setMax(service.duration());
        if (!dragging) bar.setProgress(service.position());
        time.setText(clock(service.position()) + " / " + clock(service.duration()));
        playButton.setImageResource(service.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    @Override protected void onStart() { super.onStart(); load(); handler.post(tick); }
    @Override protected void onStop() { handler.removeCallbacks(tick); super.onStop(); }

    @Override protected void onDestroy() {
        if (service != null) service.listener = null;
        unbindService(connection);
        super.onDestroy();
    }
}
