package app.bardo.letterboxd.extension;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fila «Recién llegado a Bardo» del inicio de Letterboxd.
 *
 * <p>Va justo después del carrusel del Video Store (que el parche «Hide Video Store» deja
 * oculto): una cabecera con el estilo de las otras filas y los pósters, los de Letterboxd, de
 * las últimas películas que Bardo dejó en el puente ({@code setLibrary} con «recent»). Bardo
 * solo pasa ids de TMDB; las fichas y los pósters se piden a la API de Letterboxd, como
 * cualquier otra fila.
 *
 * <p>Tocar abre la ficha de Letterboxd (con el botón de Bardo); mantener pulsado abre la
 * película directamente en Bardo. Sin recientes (Bardo antiguo, o nunca los mandó) la fila no
 * aparece.
 */
@SuppressWarnings("unused")
public final class BardoHome {

    private static final String TAG = "BardoHome";
    private static final String TAG_SECTION = "bardo_recent_section";
    private static final int MAX_FILMS = 20;
    private static final long REFRESH_MS = 6 * 60 * 60 * 1000L;

    private static final ExecutorService IO = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> POSTERS = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    /** Las películas ya resueltas y para qué biblioteca (sello) y cuándo. */
    private static volatile List<Object> films;
    private static volatile long filmsStamp = -1;
    private static volatile long filmsAt;

    private BardoHome() {
    }

    /**
     * Punto de inyección: inicio de
     * {@code SignedInPopularFilmsFragment.configureVideoStoreProducts(binding)}, una vez por vista.
     */
    public static void onHome(Object fragment, Object binding) {
        try {
            Object scrollContent = BardoPatch.field(binding, "scrollViewLinearLayout");
            Object anchor = BardoPatch.field(binding, "videoStoreProductsLayout");
            if (!(scrollContent instanceof LinearLayout) || !(anchor instanceof View)) {
                Log.w(TAG, "El inicio ya no tiene la estructura esperada");
                return;
            }
            LinearLayout content = (LinearLayout) scrollContent;
            View existing = content.findViewWithTag(TAG_SECTION);
            final Section section;
            if (existing != null) {
                section = (Section) existing.getTag(R_KEY);
            } else {
                section = new Section(content.getContext(), binding);
                int at = content.indexOfChild((View) anchor);
                content.addView(section.root, at < 0 ? content.getChildCount() : at + 1,
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            load(section);
        } catch (Throwable t) {
            Log.e(TAG, "onHome falló", t);
        }
    }

    /** Clave de la etiqueta con la que la vista raíz recuerda su {@link Section}. */
    private static final int R_KEY = 0x7f_ba_7d_01;

    private static void load(final Section section) {
        final List<String> recent = BardoBridgeProvider.recentOnServer();
        if (recent.isEmpty()) {
            section.root.setVisibility(View.GONE);
            return;
        }
        final long stamp = BardoBridgeProvider.libraryStamp();
        List<Object> ready = films;
        boolean fresh = ready != null && filmsStamp == stamp
                && System.currentTimeMillis() - filmsAt < REFRESH_MS;
        if (ready != null) section.show(ready);
        if (fresh) return;
        IO.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<String> ids = recent.size() > MAX_FILMS ? recent.subList(0, MAX_FILMS) : recent;
                    final List<Object> loaded = BardoBridgeProvider.filmsByTmdb(new ArrayList<>(ids));
                    films = loaded;
                    filmsStamp = stamp;
                    filmsAt = System.currentTimeMillis();
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            section.show(loaded);
                        }
                    });
                } catch (Throwable t) {
                    Log.w(TAG, "No se pudieron cargar los recientes de Bardo", t);
                }
            }
        });
    }

    /** La sección: cabecera + fila horizontal de pósters. */
    private static final class Section {
        final LinearLayout root;
        final LinearLayout row;
        final int posterWidth;
        final int posterHeight;
        final int gap;

        Section(Context context, Object binding) {
            root = new LinearLayout(context);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setTag(TAG_SECTION);
            root.setTag(R_KEY, this);
            root.setVisibility(View.GONE);

            int side = BardoPatch.dp(context, 16);
            gap = BardoPatch.dp(context, 8);
            int screen = context.getResources().getDisplayMetrics().widthPixels;
            posterWidth = (screen - side * 2 - gap * 3) / 4;
            posterHeight = posterWidth * 3 / 2;

            root.addView(header(context, binding, side));

            HorizontalScrollView scroll = new HorizontalScrollView(context);
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setClipToPadding(false);
            scroll.setPadding(side, 0, side, BardoPatch.dp(context, 20));
            row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            scroll.addView(row);
            root.addView(scroll);
        }

        /** Cabecera calcada de «Popular this week» (mismo texto, márgenes y color). */
        private View header(Context context, Object binding, int side) {
            TextView title = new TextView(context);
            title.setText(BardoPatch.isSpanish() ? "Recién llegado a Bardo" : "New on Bardo");
            View model = null;
            View modelHeader = null;
            try {
                model = (View) BardoPatch.field(binding, "popularThisWeekTitle");
                modelHeader = (View) BardoPatch.field(binding, "popularThisWeekHeader");
            } catch (Throwable ignored) {
            }
            if (model instanceof TextView) {
                TextView source = (TextView) model;
                title.setTextSize(TypedValue.COMPLEX_UNIT_PX, source.getTextSize());
                title.setTextColor(source.getTextColors());
                title.setTypeface(source.getTypeface());
                title.setLetterSpacing(source.getLetterSpacing());
                title.setAllCaps(source.isAllCaps());
            } else {
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                title.setTextColor(0xFF99AABB);
            }
            LinearLayout header = new LinearLayout(context);
            header.setOrientation(LinearLayout.HORIZONTAL);
            if (modelHeader != null) {
                header.setPadding(modelHeader.getPaddingLeft(), modelHeader.getPaddingTop(),
                        modelHeader.getPaddingRight(), modelHeader.getPaddingBottom());
                header.setMinimumHeight(modelHeader.getMinimumHeight());
            } else {
                header.setPadding(side, BardoPatch.dp(context, 12), side, BardoPatch.dp(context, 8));
            }
            header.setGravity(android.view.Gravity.CENTER_VERTICAL);
            header.addView(title);
            return header;
        }

        void show(List<Object> list) {
            Context context = row.getContext();
            row.removeAllViews();
            for (int i = 0; i < list.size(); i++) {
                final Object film = list.get(i);
                final ImageView poster = new ImageView(context);
                poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
                final int radius = BardoPatch.dp(context, 4);
                GradientDrawable placeholder = new GradientDrawable();
                placeholder.setColor(0xFF2C3440);
                placeholder.setCornerRadius(radius);
                poster.setBackground(placeholder);
                GradientDrawable border = new GradientDrawable();
                border.setColor(0x00000000);
                border.setStroke(Math.max(1, BardoPatch.dp(context, 1) / 2), 0x33DDEEFF);
                border.setCornerRadius(radius);
                poster.setForeground(border);
                poster.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View v, Outline outline) {
                        outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
                    }
                });
                poster.setClipToOutline(true);
                poster.setContentDescription(nameOf(film));
                final BardoPatch.FilmRef ref = BardoPatch.FilmRef.from(film);
                poster.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openInLetterboxd(v.getContext(), ref);
                    }
                });
                poster.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        BardoPatch.openInBardo(v.getContext(), ref, false);
                        return true;
                    }
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(posterWidth, posterHeight);
                if (i > 0) params.setMarginStart(gap);
                row.addView(poster, params);
                loadPoster(poster, BardoBridgeProvider.posterOf(film));
            }
            root.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    /** La ficha de Letterboxd: su propio enlace, abierto dentro de la app. */
    private static void openInLetterboxd(Context context, BardoPatch.FilmRef ref) {
        try {
            if (ref.letterboxdUrl == null) {
                BardoPatch.openInBardo(context, ref, false);
                return;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(ref.letterboxdUrl));
            intent.setPackage(context.getPackageName());
            context.startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "No se pudo abrir la ficha", t);
        }
    }

    private static String nameOf(Object film) {
        try {
            Object name = film.getClass().getMethod("getName").invoke(film);
            return name == null ? null : name.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static void loadPoster(final ImageView view, final String url) {
        if (url == null) return;
        view.setTag(url);
        Bitmap cached = POSTERS.get(url);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        IO.execute(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(url).openConnection();
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(15000);
                    final Bitmap bitmap;
                    try (InputStream in = connection.getInputStream()) {
                        bitmap = BitmapFactory.decodeStream(in);
                    }
                    if (bitmap == null) return;
                    POSTERS.put(url, bitmap);
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            if (url.equals(view.getTag())) view.setImageBitmap(bitmap);
                        }
                    });
                } catch (Throwable t) {
                    Log.w(TAG, "Póster no cargado", t);
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        });
    }
}
