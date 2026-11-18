package app.bardo.letterboxd.extension;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Filtro «Bardo» de las watchlists: un servicio más en el filtro «Service» que deja solo las
 * películas que están en el servidor de Bardo.
 *
 * <p>Para Letterboxd es un servicio como otro cualquiera (se elige, se guarda con el resto de
 * filtros y la etiqueta dice «on Bardo»). Antes de pedir cada página, {@link #onRequest} cambia
 * ese servicio por la lista de películas de la watchlist que están en el servidor (el parámetro
 * {@code filmId} de la API): Letterboxd sigue ordenando, combinando con los otros filtros y
 * paginando él. La API admite hasta 100 ids, así que se usan las 100 primeras.
 *
 * <p>Solo en watchlists: en el resto de listas «Bardo» no sale entre los servicios.
 */
@SuppressWarnings("unused")
public final class BardoWatchlistFilter {

    private static final String TAG = "BardoFilter";

    /** Id del servicio falso. Nunca llega a la API: {@link #onRequest} lo quita antes. */
    static final String SERVICE_ID = "bardo";

    private static final int MAX_IDS = 100;

    /** Un LID que no existe: con la lista vacía la API devolvería la watchlist ENTERA. */
    private static final String NO_FILM = "bardo-none";

    private static volatile Object service;

    private BardoWatchlistFilter() {
    }

    /**
     * Punto de inyección: el return de {@code FilterViewModel.getFilteredServices()}.
     *
     * @param services   la lista de servicios que va a enseñar el filtro
     * @param viewModel  el FilterViewModel (su petición dice si es una watchlist)
     */
    public static List<?> onServices(List<?> services, Object viewModel) {
        try {
            Object request = viewModel.getClass().getMethod("getRequest").invoke(viewModel);
            if (request == null || !request.getClass().getName().endsWith(".WatchlistRequestBuilder")) {
                return services;
            }
            Object bardo = bardoService();
            if (bardo == null) return services;
            List<Object> out = new ArrayList<>();
            out.add(bardo);
            for (Object s : services) {
                if (!SERVICE_ID.equals(idOf(s))) out.add(s);
            }
            return out;
        } catch (Throwable t) {
            Log.w(TAG, "onServices falló", t);
            return services;
        }
    }

    /**
     * Punto de inyección: inicio de {@code WatchlistRequester$getObservableRequest$1.invokeSuspend}.
     * Corre en el hilo de la corrutina (no el principal): aquí se puede leer la watchlist.
     */
    public static void onRequest(Object coroutine) {
        try {
            Object params = field(coroutine, "$request");
            if (params == null || !SERVICE_ID.equals(field(params, "service"))) return;
            Object memberId = field(params, "id");

            List<String> lids;
            if (Looper.myLooper() == Looper.getMainLooper()) {
                // No debería pasar (la corrutina va en Dispatchers.Default); sin red en el
                // hilo principal, mejor una lista vacía que un bloqueo.
                Log.w(TAG, "onRequest en el hilo principal: sin filtrar");
                lids = new ArrayList<>();
            } else {
                lids = BardoBridgeProvider.watchlistOnServer(
                        memberId == null ? null : memberId.toString(), MAX_IDS + 1);
            }
            boolean truncated = lids.size() > MAX_IDS;
            Set<String> ids = new LinkedHashSet<>(truncated ? lids.subList(0, MAX_IDS) : lids);
            if (ids.isEmpty()) ids.add(NO_FILM);

            setField(params, "service", null);
            setField(params, "availabilityType", null);
            setField(params, "filmId", ids);
            if (truncated && field(params, "cursor") == null) {
                toast(isSpanish()
                        ? "En Bardo: se muestran las 100 primeras de tu watchlist"
                        : "On Bardo: showing the first 100 of the watchlist");
            }
        } catch (Throwable t) {
            Log.w(TAG, "onRequest falló", t);
        }
    }

    // ---------------------------------------------------------------------------------------------

    /** {@code Service("bardo", "Bardo", icono, icono)}, con el logo de Bardo como icono. */
    private static Object bardoService() throws Throwable {
        Object cached = service;
        if (cached != null) return cached;
        Class<?> type = Class.forName("com.letterboxd.api.model.Service");
        URL icon = logoUrl();
        Constructor<?> ctor = type.getConstructor(String.class, String.class, URL.class, URL.class);
        Object created = ctor.newInstance(SERVICE_ID, "Bardo", icon, icon);
        service = created;
        return created;
    }

    /** El logo de Bardo copiado a la caché de la app, como {@code file://}. */
    private static URL logoUrl() {
        try {
            Context context = (Context) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (context == null) return null;
            File file = new File(context.getCacheDir(), "bardo_service_logo.png");
            if (!file.exists()) {
                try (FileOutputStream out = new FileOutputStream(file)) {
                    BardoPatch.logo().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                }
            }
            return file.toURI().toURL();
        } catch (Throwable t) {
            Log.w(TAG, "No se pudo preparar el logo", t);
            return null;
        }
    }

    private static String idOf(Object service) {
        try {
            Object id = service.getClass().getMethod("getId").invoke(service);
            return id == null ? null : id.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object field(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static boolean isSpanish() {
        return "es".equals(java.util.Locale.getDefault().getLanguage());
    }

    private static void toast(final String message) {
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    Context context = (Context) Class.forName("android.app.ActivityThread")
                            .getMethod("currentApplication").invoke(null);
                    if (context != null) Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {
                }
            }
        });
    }
}
