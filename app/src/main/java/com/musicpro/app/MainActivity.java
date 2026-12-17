package com.musicpro.app;
import android.Manifest;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.palette.graphics.Palette;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class MainActivity extends AppCompatActivity {
  static class Song { String id, title, artist, album, folder; long albumId, added; }
  private final List<Song> songs = new ArrayList<>();
  private SharedPreferences prefs;
  private MediaController player;
  private ListenableFuture<MediaController> future;
  private boolean loaded;
  private int page = R.id.n_home, kind = 0;
  private String group = null, query = "", artFor = "";
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable tick = new Runnable() {
    public void run() { progress(); handler.postDelayed(this, 500); }
  };

  @Override protected void onCreate(Bundle b) {
    setTheme(R.style.Amoled);
    super.onCreate(b);
    setContentView(R.layout.main);
    setVolumeControlStream(AudioManager.STREAM_MUSIC);
    prefs = getSharedPreferences("music", MODE_PRIVATE);
    if (b != null) { page = b.getInt("page", page); kind = b.getInt("kind"); group = b.getString("group"); }
    BottomNavigationView nav = findViewById(R.id.nav);
    nav.setSelectedItemId(page);
    nav.setOnItemSelectedListener(m -> { page = m.getItemId(); group = null; refresh(); return true; });
    ChipGroup chips = findViewById(R.id.chips);
    int[] names = {R.string.albums, R.string.artists, R.string.playlists, R.string.folders};
    for (int i = 0; i < names.length; i++) {
      final int k = i;
      Chip c = new Chip(this);
      c.setId(View.generateViewId());
      c.setText(names[i]);
      c.setCheckable(true);
      c.setChecked(i == kind);
      c.setOnClickListener(v -> { c.setChecked(true); kind = k; group = null; refresh(); });
      chips.addView(c);
    }
    ((EditText) findViewById(R.id.search)).addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
      public void onTextChanged(CharSequence s, int a, int c, int d) { query = s.toString().toLowerCase(); refresh(); }
      public void afterTextChanged(Editable e) {}
    });
    View sheet = findViewById(R.id.playerPage);
    findViewById(R.id.mini).setOnClickListener(v -> open());
    findViewById(R.id.close).setOnClickListener(v -> sheet.setVisibility(View.GONE));
    getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
      public void handleOnBackPressed() {
        if (sheet.getVisibility() == View.VISIBLE) sheet.setVisibility(View.GONE);
        else if (group != null) { group = null; refresh(); }
        else if (page != R.id.n_home) nav.setSelectedItemId(R.id.n_home);
        else moveTaskToBack(true);
      }
    });
    for (int id : new int[]{R.id.playBtn, R.id.miniPlay}) findViewById(id).setOnClickListener(v -> {
      if (player == null) return;
      if (player.isPlaying()) player.pause();
      else {
        if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0);
        player.prepare(); player.play();
      }
    });
    for (int id : new int[]{R.id.next, R.id.miniNext}) findViewById(id).setOnClickListener(v -> { if (player != null) player.seekToNext(); });
    for (int id : new int[]{R.id.prev, R.id.miniPrev}) findViewById(id).setOnClickListener(v -> { if (player != null) player.seekToPrevious(); });
    findViewById(R.id.shuffle).setOnClickListener(v -> { if (player != null) player.setShuffleModeEnabled(!player.getShuffleModeEnabled()); });
    findViewById(R.id.repeat).setOnClickListener(v -> { if (player != null) player.setRepeatMode((player.getRepeatMode() + 1) % 3); });
    ((SeekBar) findViewById(R.id.seek)).setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar s, int v, boolean user) { if (user && player != null) player.seekTo(v * 1000L); }
      public void onStartTrackingTouch(SeekBar s) {}
      public void onStopTrackingTouch(SeekBar s) {}
    });
    AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
    SeekBar vol = findViewById(R.id.volume);
    vol.setMax(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
    vol.setProgress(am.getStreamVolume(AudioManager.STREAM_MUSIC));
    vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0); }
      public void onStartTrackingTouch(SeekBar s) {}
      public void onStopTrackingTouch(SeekBar s) {}
    });
    findViewById(R.id.fav).setOnClickListener(v -> { Song s = current(); if (s != null) toggleFav(s); });
    findViewById(R.id.queue).setOnClickListener(v -> queueDialog());
    findViewById(R.id.eq).setOnClickListener(v -> eqDialog());
    findViewById(R.id.sleep).setOnClickListener(v -> sleepDialog());
    refresh();
    requestPermissions(new String[]{permission()}, 1);
  }
  @Override protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    b.putInt("page", page); b.putInt("kind", kind); b.putString("group", group);
  }
  private String permission() {
    return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
  }
  @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
    super.onRequestPermissionsResult(code, p, r);
    if (checkSelfPermission(permission()) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      toast(getString(R.string.no_perm));
      return;
    }
    new Thread(this::scan).start();
  }
  private void scan() {
    List<Song> found = new ArrayList<>();
    String[] cols = {"_id", "title", "artist", "album", "album_id", "date_added", "_data"};
    try (Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, "is_music!=0", null, "title")) {
      while (c != null && c.moveToNext()) {
        Song s = new Song();
        s.id = c.getString(0); s.title = c.getString(1); s.artist = c.getString(2); s.album = c.getString(3);
        s.albumId = c.getLong(4); s.added = c.getLong(5);
        String path = c.getString(6);
        java.io.File parent = path == null ? null : new java.io.File(path).getParentFile();
        s.folder = parent == null ? "/" : parent.getName();
        found.add(s);
      }
    } catch (RuntimeException e) { runOnUiThread(() -> toast("تعذرت قراءة الملفات")); }
    runOnUiThread(() -> {
      songs.clear(); songs.addAll(found); loaded = true;
      if (found.isEmpty()) toast(getString(R.string.empty));
      refresh(); restore();
    });
  }
  @Override protected void onStart() {
    super.onStart();
    future = new MediaController.Builder(this, new SessionToken(this, new ComponentName(this, PlaybackService.class))).buildAsync();
    future.addListener(() -> {
      try { player = future.get(); } catch (Exception e) { return; }
      player.addListener(new Player.Listener() {
        @Override public void onEvents(Player p, Player.Events e) { nowPlaying(); }
      });
      restore(); nowPlaying(); handler.post(tick);
    }, ContextCompat.getMainExecutor(this));
  }
  @Override protected void onStop() {
    handler.removeCallbacks(tick);
    MediaController.releaseFuture(future);
    player = null;
    super.onStop();
  }
  private static Uri art(long albumId) { return Uri.parse("content://media/external/audio/albumart/" + albumId); }
  private MediaItem item(Song s) {
    Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Long.parseLong(s.id));
    return new MediaItem.Builder().setMediaId(s.id).setUri(uri)
        .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(new MediaMetadata.Builder().setTitle(s.title).setArtist(s.artist).setArtworkUri(art(s.albumId)).build()).build();
  }
  private Song find(String id) {
    for (Song s : songs) if (s.id.equals(id)) return s;
    return null;
  }
  private Song current() {
    return player == null || player.getCurrentMediaItem() == null ? null : find(player.getCurrentMediaItem().mediaId);
  }
  private void restore() {
    if (!loaded || player == null || player.getMediaItemCount() > 0) return;
    List<MediaItem> items = new ArrayList<>();
    String[] ids = prefs.getString("queue", "").split(",");
    int saved = prefs.getInt("index", 0), index = 0;
    long pos = 0;
    for (int i = 0; i < ids.length; i++) {
      Song s = find(ids[i]);
      if (s == null) continue;
      if (i == saved) { index = items.size(); pos = prefs.getLong("pos", 0); }
      items.add(item(s));
    }
    if (items.isEmpty()) return;
    player.setMediaItems(items, index, pos);
    player.prepare();
  }
  private void play(List<Song> from, int i) {
    if (player == null) return;
    List<MediaItem> items = new ArrayList<>();
    for (Song s : from) items.add(item(s));
    player.setMediaItems(items, i, 0);
    player.prepare();
    player.play();
    open();
  }
  private void open() {
    View v = findViewById(R.id.playerPage);
    v.setVisibility(View.VISIBLE);
    v.setTranslationY(findViewById(R.id.nav).getRootView().getHeight());
    v.animate().translationY(0).setDuration(300).start();
  }
  private static String time(long ms) {
    long t = Math.max(0, ms) / 1000;
    return String.format(java.util.Locale.US, "%d:%02d", t / 60, t % 60);
  }
  private void progress() {
    if (player == null) return;
    long d = Math.max(0, player.getDuration()), pos = player.getCurrentPosition();
    SeekBar bar = findViewById(R.id.seek);
    bar.setMax((int) (d / 1000));
    bar.setProgress((int) (pos / 1000));
    ((TextView) findViewById(R.id.now)).setText(time(pos));
    ((TextView) findViewById(R.id.total)).setText(time(d));
  }
  private void tint(int id, boolean on) { ((ImageButton) findViewById(id)).setColorFilter(on ? 0xFFF5D77A : 0xFF9E9A92); }
  private void nowPlaying() {
    Song s = current();
    findViewById(R.id.mini).setVisibility(s == null ? View.GONE : View.VISIBLE);
    if (s == null) return;
    ((TextView) findViewById(R.id.title)).setText(s.title);
    ((TextView) findViewById(R.id.artist)).setText(s.artist);
    ((TextView) findViewById(R.id.miniTitle)).setText(s.title + "\n" + s.artist);
    int icon = player.isPlaying() ? R.drawable.pause : R.drawable.play;
    ((ImageButton) findViewById(R.id.playBtn)).setImageResource(icon);
    ((ImageButton) findViewById(R.id.miniPlay)).setImageResource(icon);
    ((ImageButton) findViewById(R.id.repeat)).setImageResource(player.getRepeatMode() == Player.REPEAT_MODE_ONE ? R.drawable.repeat1 : R.drawable.repeat);
    tint(R.id.repeat, player.getRepeatMode() != Player.REPEAT_MODE_OFF);
    tint(R.id.shuffle, player.getShuffleModeEnabled());
    tint(R.id.fav, ids("favs").contains(s.id));
    progress();
    if (s.id.equals(artFor)) return;
    artFor = s.id;
    Glide.with(this).load(art(s.albumId)).error(R.drawable.icon).into((ImageView) findViewById(R.id.miniArt));
    Glide.with(this).load(art(s.albumId)).error(R.drawable.icon).into((ImageView) findViewById(R.id.art));
    background(0xFF2B2208);
    final String wanted = s.id;
    Glide.with(this).asBitmap().load(art(s.albumId)).into(new CustomTarget<Bitmap>(200, 200) {
      @Override public void onResourceReady(Bitmap bm, Transition<? super Bitmap> t) {
        if (wanted.equals(artFor)) background(Palette.from(bm).generate().getDarkVibrantColor(0xFF2B2208));
      }
      @Override public void onLoadCleared(Drawable d) {}
    });
  }
  private void background(int color) {
    findViewById(R.id.playerPage).setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{color, 0xFF000000}));
  }
  private List<String> ids(String key) {
    return new ArrayList<>(Arrays.asList(prefs.getString(key, "").split(",")));
  }
  private void put(String key, List<String> ids) { prefs.edit().putString(key, TextUtils.join(",", ids)).apply(); }
  private void toggleFav(Song s) {
    List<String> f = ids("favs");
    if (!f.remove(s.id)) f.add(s.id);
    put("favs", f); refresh(); nowPlaying();
  }
  private List<String> playlists() {
    List<String> names = new ArrayList<>();
    for (String k : prefs.getAll().keySet()) if (k.startsWith("pl_")) names.add(k.substring(3));
    Collections.sort(names);
    return names;
  }
  private String key(Song s) { return String.valueOf(kind == 0 ? s.album : kind == 1 ? s.artist : s.folder); }
  private boolean match(Song s) { return (s.title + " " + s.artist).toLowerCase().contains(query); }
  private List<TileAdapter.Tile> tiles(List<Song> from) {
    List<TileAdapter.Tile> out = new ArrayList<>();
    for (int i = 0; i < from.size(); i++) {
      final int at = i;
      Song s = from.get(i);
      out.add(new TileAdapter.Tile(s.title, s.artist, art(s.albumId), () -> play(from, at), () -> songMenu(s)));
    }
    return out;
  }
  private TileAdapter.Tile groupTile(String name, Song cover, Runnable hold) {
    return new TileAdapter.Tile(name, cover == null ? "" : cover.artist, cover == null ? null : art(cover.albumId),
        () -> { group = name; refresh(); }, hold);
  }
  private void row(int id, List<TileAdapter.Tile> t) {
    RecyclerView r = findViewById(id);
    r.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
    r.setAdapter(new TileAdapter(t, R.layout.card, 156));
  }
  private void home() {
    List<Song> recent = new ArrayList<>(songs);
    recent.sort((a, b) -> Long.compare(b.added, a.added));
    row(R.id.recent, tiles(new ArrayList<>(recent.subList(0, Math.min(15, recent.size())))));
    List<Song> most = new ArrayList<>();
    for (Song s : songs) if (prefs.getInt("count_" + s.id, 0) > 0) most.add(s);
    most.sort((a, b) -> prefs.getInt("count_" + b.id, 0) - prefs.getInt("count_" + a.id, 0));
    row(R.id.most, tiles(new ArrayList<>(most.subList(0, Math.min(15, most.size())))));
    Map<String, Song> albums = new LinkedHashMap<>();
    for (Song s : recent) albums.putIfAbsent(String.valueOf(s.album), s);
    List<TileAdapter.Tile> t = new ArrayList<>();
    for (Map.Entry<String, Song> e : albums.entrySet())
      t.add(new TileAdapter.Tile(e.getKey(), e.getValue().artist, art(e.getValue().albumId), () -> {
        kind = 0;
        ChipGroup chips = findViewById(R.id.chips);
        ((Chip) chips.getChildAt(0)).setChecked(true);
        ((BottomNavigationView) findViewById(R.id.nav)).setSelectedItemId(R.id.n_lib);
        group = e.getKey(); refresh();
      }, null));
    row(R.id.albums, t);
  }
  private TileAdapter.Tile option(int text, Runnable r) {
    return new TileAdapter.Tile(getString(text), "", null, r, null);
  }
  private void refresh() {
    boolean isHome = page == R.id.n_home, lib = page == R.id.n_lib;
    findViewById(R.id.homePage).setVisibility(isHome ? View.VISIBLE : View.GONE);
    findViewById(R.id.list).setVisibility(isHome ? View.GONE : View.VISIBLE);
    findViewById(R.id.search).setVisibility(isHome || page == R.id.n_set ? View.GONE : View.VISIBLE);
    findViewById(R.id.chips).setVisibility(lib ? View.VISIBLE : View.GONE);
    int title = isHome ? R.string.home : page == R.id.n_songs ? R.string.songs : lib ? R.string.library : page == R.id.n_fav ? R.string.favorites : R.string.settings;
    ((TextView) findViewById(R.id.header)).setText(group != null ? group : getString(title));
    if (isHome) { home(); return; }
    List<TileAdapter.Tile> t = new ArrayList<>();
    boolean grid = false;
    if (page == R.id.n_set) {
      t.add(option(R.string.language, () -> dialog(getString(R.string.language), new String[]{"العربية", "English"},
          i -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(i == 0 ? "ar" : "en")))));
      t.add(option(R.string.equalizer, this::eqDialog));
      t.add(option(R.string.sleep, this::sleepDialog));
      t.add(option(R.string.about, () -> toast(getString(R.string.about_text))));
      t.add(option(R.string.privacy, () -> toast(getString(R.string.privacy_text))));
    } else if (lib && group == null) {
      grid = kind < 2;
      Set<String> set = new TreeSet<>();
      if (kind == 2) set.addAll(playlists());
      else for (Song s : songs) set.add(key(s));
      for (String g : set) {
        if (!g.toLowerCase().contains(query)) continue;
        Song cover = null;
        List<String> in = kind == 2 ? ids("pl_" + g) : null;
        for (Song s : songs) if (in != null ? in.contains(s.id) : key(s).equals(g)) { cover = s; break; }
        t.add(groupTile(g, cover, kind == 2 ? () -> confirmDelete(g) : null));
      }
    } else {
      List<String> wanted = page == R.id.n_fav ? ids("favs") : lib && kind == 2 ? ids("pl_" + group) : null;
      List<Song> shown = new ArrayList<>();
      for (Song s : songs) {
        if (wanted != null && !wanted.contains(s.id)) continue;
        if (lib && kind != 2 && !key(s).equals(group)) continue;
        if (match(s)) shown.add(s);
      }
      t = tiles(shown);
    }
    RecyclerView list = findViewById(R.id.list);
    int span = Math.max(2, getResources().getConfiguration().screenWidthDp / 180);
    list.setLayoutManager(grid ? new GridLayoutManager(this, span) : new LinearLayoutManager(this));
    list.setAdapter(new TileAdapter(t, grid ? R.layout.card : R.layout.row, 0));
    list.setAlpha(0);
    list.animate().alpha(1).setDuration(220).start();
  }
  private interface Pick { void at(int i); }
  private void dialog(String title, String[] items, Pick pick) {
    new AlertDialog.Builder(this).setTitle(title).setItems(items, (d, i) -> pick.at(i)).show();
  }
  private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
  private void songMenu(Song s) {
    List<String> items = new ArrayList<>(Arrays.asList(getString(ids("favs").contains(s.id) ? R.string.remove_fav : R.string.add_fav), getString(R.string.add_pl)));
    boolean inList = page == R.id.n_lib && kind == 2 && group != null;
    if (inList) items.add(getString(R.string.remove_pl));
    dialog(s.title, items.toArray(new String[0]), i -> {
      if (i == 0) toggleFav(s);
      else if (i == 1) addToPlaylist(s);
      else { List<String> l = ids("pl_" + group); l.remove(s.id); put("pl_" + group, l); refresh(); }
    });
  }
  private void addToPlaylist(Song s) {
    List<String> names = playlists();
    names.add(getString(R.string.new_pl));
    dialog(getString(R.string.playlists), names.toArray(new String[0]), i -> {
      if (i < names.size() - 1) { add(names.get(i), s); return; }
      EditText input = new EditText(this);
      new AlertDialog.Builder(this).setTitle(R.string.name).setView(input).setPositiveButton(R.string.save, (d, w) -> {
        String n = input.getText().toString().trim();
        if (!n.isEmpty()) add(n, s);
      }).show();
    });
  }
  private void add(String name, Song s) {
    List<String> l = ids("pl_" + name);
    if (!l.contains(s.id)) l.add(s.id);
    put("pl_" + name, l); refresh();
  }
  private void confirmDelete(String name) {
    new AlertDialog.Builder(this).setTitle(name).setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.delete, (d, w) -> { prefs.edit().remove("pl_" + name).apply(); refresh(); }).show();
  }
  private void queueDialog() {
    if (player == null || player.getMediaItemCount() == 0) return;
    String[] names = new String[player.getMediaItemCount()];
    for (int i = 0; i < names.length; i++) names[i] = String.valueOf(player.getMediaItemAt(i).mediaMetadata.title);
    dialog(getString(R.string.queue), names, i -> { player.seekTo(i, 0); player.play(); });
  }
  private void sleepDialog() {
    int[] m = {0, 10, 20, 30, 60};
    String[] names = new String[m.length];
    names[0] = getString(R.string.off);
    for (int i = 1; i < m.length; i++) names[i] = m[i] + " " + getString(R.string.min);
    dialog(getString(R.string.sleep), names, i -> {
      if (PlaybackService.instance != null) PlaybackService.instance.sleep(m[i]);
    });
  }
  private void eqDialog() {
    if (PlaybackService.eq == null) { toast(getString(R.string.no_eq)); return; }
    int n = PlaybackService.eq.getNumberOfPresets();
    String[] items = new String[n + 1];
    items[0] = getString(prefs.getBoolean("bass", false) ? R.string.bass_off : R.string.bass_on);
    for (short i = 0; i < n; i++) items[i + 1] = PlaybackService.eq.getPresetName(i);
    dialog(getString(R.string.equalizer), items, i -> {
      if (i == 0) {
        boolean on = !prefs.getBoolean("bass", false);
        prefs.edit().putBoolean("bass", on).apply();
        if (PlaybackService.bass != null) PlaybackService.bass.setEnabled(on);
      } else {
        PlaybackService.eq.usePreset((short) (i - 1));
        prefs.edit().putInt("preset", i - 1).apply();
      }
    });
  }
}
