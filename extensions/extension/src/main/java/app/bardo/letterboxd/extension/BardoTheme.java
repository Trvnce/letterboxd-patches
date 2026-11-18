package app.bardo.letterboxd.extension;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.Application;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Tema «Negro puro (OLED)», opcional y apagado por defecto.
 *
 * <p>Se elige en Ajustes de Letterboxd (la rueda del perfil), en una sección «Bardo» al final.
 * Al arrancar la app, si está encendido (Android 12+), se carga un overlay de recursos que
 * repinta los grises oscuros de Letterboxd en negro; las superficies elevadas quedan en grises
 * muy oscuros para que se sigan distinguiendo. Cambiarlo pide reiniciar la app.
 *
 * <p>La técnica (un {@code .arsc} mínimo con {@link MiniArsc} cargado con
 * {@code ResourcesLoader}) y la tabla de colores vienen de mvaishak/letterboxd-morphe-patches,
 * que a su vez la adaptó de Piko (GPL-3.0). Ver NOTICE.
 */
@SuppressWarnings("unused")
public final class BardoTheme {

    private static final String TAG = "BardoTheme";
    private static final String PREFS = "bardo_patch";
    private static final String KEY_OLED = "oled";
    private static final String TAG_SECTION = "bardo_settings_section";

    /** Grises de Letterboxd → tonos OLED (los nombres son ids públicos de color de la app). */
    private static final String[][] OLED = {
            {"gray0D1012", "#FF000000"},
            {"gray14181C", "#FF000000"},
            {"gray181C20", "#FF000000"},
            {"windowBackground", "#FF000000"},
            {"gray1C242C", "#FF121212"},
            {"gray202830", "#FF121212"},
            {"gray283038", "#FF121212"},
            {"gray223344", "#FF1C1C1C"},
            {"gray2C3440", "#FF1C1C1C"},
            {"gray303840", "#FF1C1C1C"},
            {"gray334455", "#FF2E2E2E"},
            {"gray445566", "#FF2E2E2E"},
            {"colorPrimaryDark", "#FF4A4A4A"},
    };

    private static final List<Object> LOADERS = new ArrayList<>();
    private static final Set<Resources> APPLIED =
            Collections.newSetFromMap(new WeakHashMap<Resources, Boolean>());

    private BardoTheme() {
    }

    static boolean isSupported() {
        return Build.VERSION.SDK_INT >= 31;
    }

    static boolean isOled(Context context) {
        return prefs(context).getBoolean(KEY_OLED, false);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------------------------------------------------------------------------------------
    // Arranque
    // ---------------------------------------------------------------------------------------------

    /** Punto de inyección: inicio de {@code LetterboxdApplication.onCreate()}. */
    public static void onApplicationCreate(Context app) {
        try {
            if (!isSupported() || app == null || !isOled(app)) return;
            if (!buildOverlay(app)) return;
            applyTo(app.getResources());
            ((Application) app).registerActivityLifecycleCallbacks(new Lifecycle());
        } catch (Throwable t) {
            Log.w(TAG, "No se pudo aplicar el tema OLED", t);
        }
    }

    private static boolean buildOverlay(Context app) throws Throwable {
        String pkg = app.getPackageName();
        Map<Integer, Integer> colors = new LinkedHashMap<>();
        for (String[] entry : OLED) {
            int id = app.getResources().getIdentifier(entry[0], "color", pkg);
            if (id != 0) colors.put(id, (int) Long.parseLong(entry[1].substring(1), 16));
        }
        if (colors.isEmpty()) return false;
        int packageId = (colors.keySet().iterator().next() >> 24) & 0xff;
        byte[] table = MiniArsc.colorOverlay(pkg, packageId, colors);
        File file = new File(app.getCodeCacheDir(), "bardo-oled.arsc");
        try (FileOutputStream out = new FileOutputStream(file, false)) {
            out.write(table);
        }
        android.content.res.loader.ResourcesProvider provider;
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) {
            provider = android.content.res.loader.ResourcesProvider.loadFromTable(fd, null);
        }
        android.content.res.loader.ResourcesLoader loader = new android.content.res.loader.ResourcesLoader();
        loader.addProvider(provider);
        LOADERS.add(loader);
        return true;
    }

    private static synchronized void applyTo(Resources resources) {
        if (resources == null || LOADERS.isEmpty() || APPLIED.contains(resources)) return;
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            android.content.res.loader.ResourcesLoader[] loaders =
                    new android.content.res.loader.ResourcesLoader[LOADERS.size()];
            for (int i = 0; i < loaders.length; i++) {
                loaders[i] = (android.content.res.loader.ResourcesLoader) LOADERS.get(i);
            }
            resources.addLoaders(loaders);
            APPLIED.add(resources);
        } catch (Throwable t) {
            Log.w(TAG, "addLoaders falló", t);
        }
    }

    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityPreCreated(Activity activity, Bundle savedInstanceState) {
            if (activity != null) applyTo(activity.getResources());
        }

        @Override public void onActivityCreated(Activity a, Bundle b) {}
        @Override public void onActivityStarted(Activity a) {}
        @Override public void onActivityResumed(Activity a) {}
        @Override public void onActivityPaused(Activity a) {}
        @Override public void onActivityStopped(Activity a) {}
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        @Override public void onActivityDestroyed(Activity a) {}
    }

    // ---------------------------------------------------------------------------------------------
    // Ajustes
    // ---------------------------------------------------------------------------------------------

    /** Punto de inyección: inicio de {@code SettingsFragment.onViewCreated(View, Bundle)}. */
    public static void onSettings(Object fragment) {
        try {
            Object binding = BardoPatch.field(fragment, "binding");
            if (binding == null) return;
            Object content = BardoPatch.field(binding, "content");
            if (!(content instanceof LinearLayout)) {
                Log.w(TAG, "Ajustes ya no tiene el contenedor esperado");
                return;
            }
            LinearLayout list = (LinearLayout) content;
            if (list.findViewWithTag(TAG_SECTION) != null) return;
            View version = null;
            try {
                version = (View) BardoPatch.field(binding, "versionLabel");
            } catch (Throwable ignored) {
            }
            int at = version == null ? -1 : list.indexOfChild(version);
            View section = section(list.getContext());
            if (at >= 0) list.addView(section, at);
            else list.addView(section);
        } catch (Throwable t) {
            Log.e(TAG, "onSettings falló", t);
        }
    }

    private static View section(final Context context) {
        boolean es = BardoPatch.isSpanish();
        int side = BardoPatch.dp(context, 16);

        LinearLayout section = new LinearLayout(context);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setTag(TAG_SECTION);
        section.setPadding(0, BardoPatch.dp(context, 16), 0, BardoPatch.dp(context, 8));

        TextView heading = new TextView(context);
        heading.setText("BARDO");
        heading.setTextColor(0xFF99AABB);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        heading.setLetterSpacing(0.08f);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        heading.setPadding(side, 0, side, BardoPatch.dp(context, 8));
        section.addView(heading);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(side, BardoPatch.dp(context, 8), side, BardoPatch.dp(context, 8));
        row.setMinimumHeight(BardoPatch.dp(context, 56));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(context);
        title.setText(es ? "Negro puro (OLED)" : "Pure black (OLED)");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        TextView hint = new TextView(context);
        hint.setTextColor(0xFF99AABB);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setText(isSupported()
                ? (es ? "Fondo negro en toda la app. Se aplica al reiniciar."
                      : "Black background across the app. Applies after a restart.")
                : (es ? "Necesita Android 12 o superior." : "Needs Android 12 or later."));
        texts.addView(title);
        texts.addView(hint);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        CompoundButton toggle = materialSwitch(context);
        toggle.setChecked(isOled(context));
        toggle.setEnabled(isSupported());
        toggle.setContentDescription(title.getText());
        toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean checked) {
                prefs(context).edit().putBoolean(KEY_OLED, checked).apply();
                askRestart(button.getContext());
            }
        });
        row.addView(toggle);
        final CompoundButton target = toggle;
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (target.isEnabled()) target.toggle();
            }
        });
        section.addView(row);
        return section;
    }

    /** El interruptor de Material de la propia app; si no está, el del sistema. */
    private static CompoundButton materialSwitch(Context context) {
        try {
            Class<?> type = Class.forName("com.google.android.material.materialswitch.MaterialSwitch");
            return (CompoundButton) type.getConstructor(Context.class).newInstance(context);
        } catch (Throwable ignored) {
            return new Switch(context);
        }
    }

    private static void askRestart(final Context context) {
        boolean es = BardoPatch.isSpanish();
        try {
            new AlertDialog.Builder(context)
                    .setTitle(es ? "Reiniciar Letterboxd" : "Restart Letterboxd")
                    .setMessage(es ? "El tema cambia al volver a abrir la app."
                            : "The theme changes when the app opens again.")
                    .setPositiveButton(es ? "Reiniciar" : "Restart",
                            new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface d, int w) {
                                    restart(context);
                                }
                            })
                    .setNegativeButton(es ? "Más tarde" : "Later", null)
                    .show();
        } catch (Throwable t) {
            Log.w(TAG, "No se pudo preguntar por el reinicio", t);
        }
    }

    /** Vuelve a lanzar la app en un instante y termina este proceso. */
    private static void restart(Context context) {
        try {
            Context app = context.getApplicationContext();
            Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                PendingIntent pending = PendingIntent.getActivity(app, 0, launch,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_CANCEL_CURRENT);
                AlarmManager alarms = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
                if (alarms != null) alarms.set(AlarmManager.RTC, System.currentTimeMillis() + 200L, pending);
            }
        } catch (Throwable t) {
            Log.w(TAG, "No se pudo programar el reinicio", t);
        }
        Runtime.getRuntime().exit(0);
    }
}
