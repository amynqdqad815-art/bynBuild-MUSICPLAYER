package com.musicpro.app;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import java.util.List;

final class TileAdapter extends RecyclerView.Adapter<TileAdapter.Holder> {
  static final class Tile {
    final String name, sub; final Uri art; final Runnable click, hold;
    Tile(String n, String s, Uri a, Runnable c, Runnable h) { name = n; sub = s; art = a; click = c; hold = h; }
  }
  static final class Holder extends RecyclerView.ViewHolder { Holder(View v) { super(v); } }
  private final List<Tile> tiles;
  private final int layout, width;
  TileAdapter(List<Tile> t, int layout, int widthDp) { tiles = t; this.layout = layout; width = widthDp; }
  @Override public Holder onCreateViewHolder(ViewGroup p, int type) {
    View v = LayoutInflater.from(p.getContext()).inflate(layout, p, false);
    if (width > 0) v.getLayoutParams().width = Math.round(width * p.getResources().getDisplayMetrics().density);
    return new Holder(v);
  }
  @Override public void onBindViewHolder(Holder h, int i) {
    Tile t = tiles.get(i);
    View v = h.itemView;
    ((TextView) v.findViewById(R.id.name)).setText(t.name);
    ((TextView) v.findViewById(R.id.sub)).setText(t.sub);
    ImageView img = v.findViewById(R.id.thumb);
    Glide.with(img).load(t.art).placeholder(R.drawable.icon).error(R.drawable.icon).into(img);
    v.setOnClickListener(x -> t.click.run());
    v.setOnLongClickListener(x -> { if (t.hold != null) t.hold.run(); return true; });
  }
  @Override public int getItemCount() { return tiles.size(); }
}
