package uz.kambar.player;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

public class MainActivity extends Activity {
    private PlayerService service;
    private ArrayAdapter<PlayerService.Song> adapter;
    private TextView now, time, empty;
    private SeekBar bar;
    private ImageButton playButton, heart, saveButton;
    private TextView back, savedCount;
    private boolean showSaved;
    private static final int GREEN = Color.rgb(7, 127, 56);
    private static final int YELLOW = Color.rgb(255, 235, 59);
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
        root.setBackgroundColor(GREEN);
        getWindow().setStatusBarColor(GREEN);
        getWindow().setNavigationBarColor(Color.BLACK);
        root.setFitsSystemWindows(true);
        root.setPadding(0, 0, 0, 0);

        empty = text("MP3 qo'shiqlar topilmadi. MP3 faylni telefonga yuklang va ruxsat bering.", 16);
        ListView list = new ListView(this);
        adapter = new ArrayAdapter<PlayerService.Song>(this, android.R.layout.simple_list_item_2,
                android.R.id.text1) {
            @Override public View getView(int pos, View old, ViewGroup parent) {
                View v = super.getView(pos, old, parent);
                PlayerService.Song s = getItem(pos);
                TextView title = v.findViewById(android.R.id.text1);
                title.setText(isFavorite(s) ? "\u2665 " + s.title : s.title);
                title.setTextColor(service != null && service.index >= 0 && service.index < service.songs.size()
                    && service.songs.get(service.index) == s ? YELLOW : Color.WHITE);
                TextView artist = v.findViewById(android.R.id.text2);
                artist.setText(s.artist);
                artist.setTextColor(0xCCFFFFFF);
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> { if (service != null) playFromList(pos); });

        now = text("Qo'shiq tanlang", 18);
        now.setSingleLine();
        now.setEllipsize(TextUtils.TruncateAt.END);
        time = text("0:00 / 0:00", 14);
        bar = new SeekBar(this);
        bar.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x99FFFFFF));
        bar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setPadding(dp(32), dp(10), dp(32), dp(10));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {}
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (service != null) service.seek(s.getProgress());
            }
        });

        LinearLayout buttons = new LinearLayout(this);
        heart = button(buttons, R.drawable.ic_heart, "Sevimli", () -> toggleFavorite());
        button(buttons, R.drawable.ic_prev, "Oldingi", () -> service.prev());
        playButton = button(buttons, R.drawable.ic_play, "Ijro", () -> {
            if (service.index < 0 && showSaved && !adapter.isEmpty()) playFromList(0);
            else service.toggle();
        });
        button(buttons, R.drawable.ic_next, "Keyingi", () -> service.next());
        ImageButton more = button(buttons, R.drawable.ic_more, "Yana", () -> {});
        more.setOnClickListener(this::showMenu);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.BLACK);
        panel.setPadding(0, dp(6), 0, dp(12));
        saveButton = new ImageButton(this);
        saveButton.setBackground(new RippleDrawable(ColorStateList.valueOf(0x66FFFFFF), null, null));
        saveButton.setScaleType(ImageView.ScaleType.FIT_CENTER);
        saveButton.setPadding(dp(8), dp(8), dp(8), dp(8));
        saveButton.setImageResource(R.drawable.ic_bookmark);
        saveButton.setContentDescription("Saqlash");
        saveButton.setOnClickListener(v -> toggleSaved());

        LinearLayout nowRow = new LinearLayout(this);
        nowRow.setGravity(Gravity.CENTER_VERTICAL);
        nowRow.setPadding(dp(16), 0, dp(16), 0);
        nowRow.addView(new View(this), new LinearLayout.LayoutParams(dp(48), 1));
        nowRow.addView(now, new LinearLayout.LayoutParams(0, -2, 1));
        nowRow.addView(saveButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        panel.addView(nowRow);
        panel.addView(bar);
        panel.addView(time);
        panel.addView(buttons);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(10), dp(16), dp(10));
        header.setBackground(new RippleDrawable(ColorStateList.valueOf(0x66FFFFFF),
            new ColorDrawable(0x33000000), null));
        header.setOnClickListener(v -> setSavedView(!showSaved));

        back = text("\u2190", 28);
        back.setPadding(0, 0, dp(16), 0);
        back.setVisibility(View.GONE);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.saved_icon);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(dp(14), 0, 0, 0);
        TextView heading = text("Saqlanganlar", 18);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setGravity(Gravity.START);
        heading.setPadding(0, 0, 0, 0);
        savedCount = text("0 ta qo'shiq", 14);
        savedCount.setTextColor(0xCCFFFFFF);
        savedCount.setGravity(Gravity.START);
        savedCount.setPadding(0, 0, 0, 0);
        labels.addView(heading);
        labels.addView(savedCount);

        header.addView(back);
        header.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));

        root.addView(header);
        root.addView(empty);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(panel);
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

    private ImageButton button(LinearLayout row, int icon, String label, Runnable action) {
        ImageButton b = new ImageButton(this);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x66FFFFFF), null, null));
        b.setImageResource(icon);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = label.equals("Sevimli") || label.equals("Yana") ? 18 : label.equals("Ijro") ? 8 : 12;
        b.setPadding(dp(pad), dp(pad), dp(pad), dp(pad));
        b.setContentDescription(label);
        b.setOnClickListener(v -> { if (service != null) action.run(); });
        row.addView(b, new LinearLayout.LayoutParams(0, dp(64), 1));
        return b;
    }

    private boolean isFavorite(PlayerService.Song s) {
        return getSharedPreferences("fav", MODE_PRIVATE).getBoolean(s.uri.toString(), false);
    }

    private void toggleFavorite() {
        if (service.index < 0 || service.index >= service.songs.size()) return;
        PlayerService.Song s = service.songs.get(service.index);
        getSharedPreferences("fav", MODE_PRIVATE).edit()
            .putBoolean(s.uri.toString(), !isFavorite(s)).apply();
        adapter.notifyDataSetChanged();
        refresh();
    }

    private void showMenu(View anchor) {
        if (service == null) return;
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Aralash ijro").setCheckable(true).setChecked(service.shuffle);
        menu.getMenu().add(0, 2, 1, "Bitta qo'shiqni takrorlash").setCheckable(true).setChecked(service.repeatOne);
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) service.shuffle = !service.shuffle;
            else service.repeatOne = !service.repeatOne;
            return true;
        });
        menu.show();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { load(); }

    private void load() {
        if (service == null) return;
        if (service.index < 0) {
            service.songs.clear();
            String[] cols = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DATA};
            // Faqat 30 soniyadan uzun mp3 musiqalar.
            String where = MediaStore.Audio.Media.IS_MUSIC + " != 0 AND "
                + MediaStore.Audio.Media.DATA + " LIKE '%.mp3' AND ("
                + MediaStore.Audio.Media.DURATION + " IS NULL OR "
                + MediaStore.Audio.Media.DURATION + " >= 30000)";
            try (Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    cols, where, null,
                    MediaStore.Audio.Media.TITLE + " COLLATE NOCASE")) {
                while (c != null && c.moveToNext()) {
                    if (isRecording(c.getString(3))) continue;
                    Uri uri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0));
                    service.songs.add(new PlayerService.Song(uri, c.getString(1), c.getString(2)));
                }
            } catch (SecurityException e) {
                // Ruxsat hali berilmagan.
            }
        }
        showList();
        refresh();
    }

    private void showList() {
        if (service == null) return;
        adapter.setNotifyOnChange(false);
        adapter.clear();
        int count = 0;
        for (PlayerService.Song s : service.songs) {
            boolean kept = service.isSaved(s);
            if (kept) count++;
            if (!showSaved || kept) adapter.add(s);
        }
        adapter.notifyDataSetChanged();
        savedCount.setText(count + " ta qo'shiq");
        back.setVisibility(showSaved ? View.VISIBLE : View.GONE);
        empty.setText(showSaved
            ? "Hali saqlangan qo'shiq yo'q. Qo'shiq nomi yonidagi belgini bosing."
            : "MP3 qo'shiqlar topilmadi. MP3 faylni telefonga yuklang va ruxsat bering.");
        empty.setVisibility(adapter.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void setSavedView(boolean value) {
        showSaved = value;
        showList();
    }

    private void playFromList(int pos) {
        service.savedQueue = showSaved;
        service.playAt(service.songs.indexOf(adapter.getItem(pos)));
    }

    private void toggleSaved() {
        if (service == null || service.index < 0 || service.index >= service.songs.size()) return;
        boolean added = service.toggleSaved(service.songs.get(service.index));
        Toast.makeText(this, added ? "Saqlanganlarga qo'shildi" : "Saqlanganlardan olib tashlandi",
            Toast.LENGTH_SHORT).show();
        showList();
        refresh();
    }

    @Override public void onBackPressed() {
        if (showSaved) setSavedView(false);
        else super.onBackPressed();
    }

    // Diktofon va qo'ng'iroq yozuvlari papkalari (fayl nomi tekshirilmaydi).
    private static boolean isRecording(String path) {
        if (path == null) return false;
        String[] parts = path.toLowerCase(java.util.Locale.US).split("/");
        for (int i = 0; i < parts.length - 1; i++) {
            if (parts[i].contains("record") || parts[i].contains("voice")
                    || parts[i].equals("call") || parts[i].equals("calls")) return true;
        }
        return false;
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
        boolean liked = service.index >= 0 && service.index < service.songs.size()
            && isFavorite(service.songs.get(service.index));
        heart.setColorFilter(liked ? Color.rgb(255, 64, 96) : Color.WHITE);
        boolean kept = service.index >= 0 && service.index < service.songs.size()
            && service.isSaved(service.songs.get(service.index));
        saveButton.setImageResource(kept ? R.drawable.saved_icon : R.drawable.ic_bookmark);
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
