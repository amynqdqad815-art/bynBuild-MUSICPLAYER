package com.musicpro.app;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.audiofx.*;
import android.os.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.*;
import com.google.common.util.concurrent.*;
import java.util.*;

public class PlaybackService extends MediaSessionService {
  static Equalizer eq;
  static BassBoost bass;
  static PlaybackService instance;
  private ExoPlayer player;
  private MediaSession session;
  private SharedPreferences prefs;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable stop = () -> player.pause();
  private final Runnable tick = new Runnable() {
    public void run() { save(); handler.postDelayed(this, 5000); }
  };

  @Override public void onCreate() {
    super.onCreate();
    prefs = getSharedPreferences("music", MODE_PRIVATE);
    player = new ExoPlayer.Builder(this).build();
    player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true);
    player.setHandleAudioBecomingNoisy(true);
    player.setWakeMode(C.WAKE_MODE_LOCAL);
    int id = ((AudioManager) getSystemService(AUDIO_SERVICE)).generateAudioSessionId();
    player.setAudioSessionId(id);
    try {
      eq = new Equalizer(0, id);
      short preset = (short) prefs.getInt("preset", -1);
      if (preset >= 0) eq.usePreset(preset);
      eq.setEnabled(true);
      bass = new BassBoost(0, id);
      bass.setStrength((short) 800);
      bass.setEnabled(prefs.getBoolean("bass", false));
    } catch (RuntimeException ignored) {}
    player.addListener(new Player.Listener() {
      @Override public void onMediaItemTransition(MediaItem item, int reason) {
        if (item != null && player.getPlayWhenReady())
          prefs.edit().putInt("count_" + item.mediaId, prefs.getInt("count_" + item.mediaId, 0) + 1).apply();
        save();
      }
      @Override public void onIsPlayingChanged(boolean playing) { save(); }
      @Override public void onPlayerError(PlaybackException e) {
        if (player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); }
      }
    });
    session = new MediaSession.Builder(this, player).setCallback(new MediaSession.Callback() {
      @Override public ListenableFuture<List<MediaItem>> onAddMediaItems(MediaSession s, MediaSession.ControllerInfo c, List<MediaItem> items) {
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem m : items) out.add(m.buildUpon().setUri(m.requestMetadata.mediaUri).build());
        return Futures.immediateFuture(out);
      }
    }).build();
    instance = this;
    handler.post(tick);
  }
  private void save() {
    int n = player.getMediaItemCount();
    if (n == 0) return;
    StringBuilder q = new StringBuilder();
    for (int i = 0; i < n; i++) q.append(player.getMediaItemAt(i).mediaId).append(',');
    prefs.edit().putString("queue", q.toString()).putInt("index", player.getCurrentMediaItemIndex())
        .putLong("pos", player.getCurrentPosition()).apply();
  }
  void sleep(int minutes) {
    handler.removeCallbacks(stop);
    if (minutes > 0) handler.postDelayed(stop, minutes * 60000L);
  }
  @Override public MediaSession onGetSession(MediaSession.ControllerInfo info) { return session; }
  @Override public void onDestroy() {
    save();
    handler.removeCallbacksAndMessages(null);
    if (eq != null) eq.release();
    if (bass != null) bass.release();
    session.release();
    player.release();
    instance = null;
    super.onDestroy();
  }
}
