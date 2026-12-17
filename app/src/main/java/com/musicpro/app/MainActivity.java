package com.musicpro.app;
import android.Manifest;
import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.*;
import androidx.media3.session.*;
import androidx.media3.session.MediaController;
import androidx.media3.ui.PlayerControlView;
import com.bumptech.glide.Glide;
import com.google.android.material.tabs.TabLayout;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.*;

public class MainActivity extends AppCompatActivity {
  static class Song { String id, title, artist, album, folder; long albumId, added; }
  private final List<Song> songs = new ArrayList<>();
  private final List<Song> shown = new ArrayList<>();
  private final List<String> groups = new ArrayList<>();
  private final String[] tabNames = {"الأغاني", "الجديدة", "الأكثر تشغيلاً", "المفضلة", "المجلدات", "الفنانون", "الألبومات", "القوائم"};
  private int tab = 0;
  private String group = null, query = "";
  private SharedPreferences prefs;
  private MediaController player;
  private ListenableFuture<MediaController> future;
  private BaseAdapter adapter;
  private boolean loaded;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    setContentView(R.layout.main);
    setVolumeControlStream(AudioManager.STREAM_MUSIC);
    prefs = getSharedPreferences("music", MODE_PRIVATE);
    TabLayout tabs = findViewById(R.id.tabs);
    for (String n : tabNames) tabs.addTab(tabs.newTab().setText(n));
    tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
      public void onTabSelected(TabLayout.Tab t) { tab = t.getPosition(); group = null; refresh(); }
      public void onTabUnselected(TabLayout.Tab t) {}
      public void onTabReselected(TabLayout.Tab t) { group = null; refresh(); }
    });
    ((EditText) findViewById(R.id.search)).addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
      public void onTextChanged(CharSequence s, int a, int c, int d) { query = s.toString().toLowerCase(); refresh(); }
      public void afterTextChanged(Editable e) {}
    });
    adapter = new BaseAdapter() {
      public int getCount() { return isGroups() ? groups.size() : shown.size(); }
      public Object getItem(int i) { return i; }
      public long getItemId(int i) { return i; }
      public View getView(int i, View v, ViewGroup p) {
        if (v == null) v = getLayoutInflater().inflate(R.layout.row, p, false);
        TextView name = v.findViewById(R.id.name);
        ImageView img = v.findViewById(R.id.thumb);
        if (isGroups()) { name.setText(groups.get(i)); Glide.with(img).clear(img); img.setImageResource(R.drawable.icon); }
        else {
          Song s = shown.get(i);
          name.setText(s.title + "\n" + s.artist);
          Glide.with(img).load(art(s.albumId)).error(R.drawable.icon).into(img);
        }
        return v;
      }
    };
    ListView list = findViewById(R.id.list);
    list.setAdapter(adapter);
    list.setOnItemClickListener((p, v, i, id) -> {
      if (isGroups()) { group = groups.get(i); refresh(); } else play(i);
    });
    list.setOnItemLongClickListener((p, v, i, id) -> {
      if (!isGroups()) songMenu(shown.get(i));
      else if (tab == 7) confirmDelete(groups.get(i));
      return true;
    });
    View page = findViewById(R.id.playerPage);
    findViewById(R.id.mini).setOnClickListener(v -> page.setVisibility(View.VISIBLE));
    getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
      public void handleOnBackPressed() {
        if (page.getVisibility() == View.VISIBLE) page.setVisibility(View.GONE);
        else if (group != null) { group = null; refresh(); }
        else moveTaskToBack(true);
      }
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
    findViewById(R.id.sleep).setOnClickListener(v -> {
      int[] m = {0, 10, 20, 30, 60};
      dialog("مؤقت الإيقاف", new String[]{"إلغاء المؤقت", "10 دقائق", "20 دقيقة", "30 دقيقة", "ساعة"}, i -> {
        if (PlaybackService.instance != null) PlaybackService.instance.sleep(m[i]);
      });
    });
    requestPermissions(new String[]{permission()}, 1);
  }
  private String permission() {
    return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
  }
  @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
    super.onRequestPermissionsResult(code, p, r);
    if (checkSelfPermission(permission()) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      toast("اسمح بالوصول إلى الموسيقى من إعدادات التطبيق");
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
      if (found.isEmpty()) toast("لا توجد ملفات موسيقى في الهاتف");
      refresh(); restore();
    });
  }
  @Override protected void onStart() {
    super.onStart();
    future = new MediaController.Builder(this, new SessionToken(this, new ComponentName(this, PlaybackService.class))).buildAsync();
    future.addListener(() -> {
      try { player = future.get(); } catch (Exception e) { return; }
      ((PlayerControlView) findViewById(R.id.controls)).setPlayer(player);
      player.addListener(new Player.Listener() {
        @Override public void onEvents(Player p, Player.Events e) { nowPlaying(); }
      });
      restore(); nowPlaying();
    }, androidx.core.content.ContextCompat.getMainExecutor(this));
  }
  @Override protected void onStop() {
    ((PlayerControlView) findViewById(R.id.controls)).setPlayer(null);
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
  private void play(int i) {
    if (player == null) return;
    List<MediaItem> items = new ArrayList<>();
    for (Song s : shown) items.add(item(s));
    player.setMediaItems(items, i, 0);
    player.prepare();
    player.play();
    findViewById(R.id.playerPage).setVisibility(View.VISIBLE);
  }
  private void nowPlaying() {
    Song s = current();
    if (s == null) return;
    ((TextView) findViewById(R.id.title)).setText(s.title);
    ((TextView) findViewById(R.id.artist)).setText(s.artist);
    ((Button) findViewById(R.id.mini)).setText("♫ " + s.title);
    ((Button) findViewById(R.id.fav)).setText(ids("favs").contains(s.id) ? "♥ إزالة من المفضلة" : "♡ إضافة إلى المفضلة");
    ImageView img = findViewById(R.id.art);
    Glide.with(this).load(art(s.albumId)).error(R.drawable.icon).into(img);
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
  private boolean isGroups() { return tab >= 4 && group == null; }
  private List<String> playlists() {
    List<String> names = new ArrayList<>();
    for (String k : prefs.getAll().keySet()) if (k.startsWith("pl_")) names.add(k.substring(3));
    Collections.sort(names);
    return names;
  }
  private String key(Song s) { return tab == 4 ? s.folder : tab == 5 ? s.artist : s.album; }
  private void refresh() {
    shown.clear(); groups.clear();
    if (isGroups()) {
      Set<String> set = new TreeSet<>();
      if (tab == 7) set.addAll(playlists());
      else for (Song s : songs) set.add(String.valueOf(key(s)));
      for (String g : set) if (g.toLowerCase().contains(query)) groups.add(g);
    } else {
      List<String> wanted = tab == 3 ? ids("favs") : tab == 7 ? ids("pl_" + group) : null;
      for (Song s : songs) {
        if (wanted != null && !wanted.contains(s.id)) continue;
        if (tab >= 4 && tab <= 6 && !String.valueOf(key(s)).equals(group)) continue;
        if (tab == 2 && prefs.getInt("count_" + s.id, 0) == 0) continue;
        if ((s.title + " " + s.artist).toLowerCase().contains(query)) shown.add(s);
      }
      if (tab == 1) shown.sort((a, b) -> Long.compare(b.added, a.added));
      if (tab == 2) shown.sort((a, b) -> prefs.getInt("count_" + b.id, 0) - prefs.getInt("count_" + a.id, 0));
    }
    adapter.notifyDataSetChanged();
  }
  private interface Pick { void at(int i); }
  private void dialog(String title, String[] items, Pick pick) {
    new AlertDialog.Builder(this).setTitle(title).setItems(items, (d, i) -> pick.at(i)).show();
  }
  private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
  private void songMenu(Song s) {
    List<String> items = new ArrayList<>(Arrays.asList(ids("favs").contains(s.id) ? "إزالة من المفضلة" : "إضافة إلى المفضلة", "إضافة إلى قائمة تشغيل"));
    if (tab == 7) items.add("حذف من هذه القائمة");
    dialog(s.title, items.toArray(new String[0]), i -> {
      if (i == 0) toggleFav(s);
      else if (i == 1) addToPlaylist(s);
      else { List<String> l = ids("pl_" + group); l.remove(s.id); put("pl_" + group, l); refresh(); }
    });
  }
  private void addToPlaylist(Song s) {
    List<String> names = playlists();
    names.add("+ قائمة جديدة");
    dialog("قوائم التشغيل", names.toArray(new String[0]), i -> {
      if (i < names.size() - 1) { add(names.get(i), s); return; }
      EditText input = new EditText(this);
      new AlertDialog.Builder(this).setTitle("اسم القائمة").setView(input).setPositiveButton("حفظ", (d, w) -> {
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
    new AlertDialog.Builder(this).setTitle("حذف القائمة " + name + "؟").setNegativeButton("إلغاء", null)
        .setPositiveButton("حذف", (d, w) -> { prefs.edit().remove("pl_" + name).apply(); refresh(); }).show();
  }
  private void queueDialog() {
    if (player == null || player.getMediaItemCount() == 0) return;
    String[] names = new String[player.getMediaItemCount()];
    for (int i = 0; i < names.length; i++) names[i] = String.valueOf(player.getMediaItemAt(i).mediaMetadata.title);
    dialog("قائمة التشغيل الحالية", names, i -> { player.seekTo(i, 0); player.play(); });
  }
  private void eqDialog() {
    if (PlaybackService.eq == null) { toast("المعادل غير مدعوم على هذا الجهاز"); return; }
    int n = PlaybackService.eq.getNumberOfPresets();
    String[] items = new String[n + 1];
    items[0] = prefs.getBoolean("bass", false) ? "Bass Boost: إيقاف" : "Bass Boost: تشغيل";
    for (short i = 0; i < n; i++) items[i + 1] = PlaybackService.eq.getPresetName(i);
    dialog("المعادل", items, i -> {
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
