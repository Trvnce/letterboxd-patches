package app.bardo.letterboxd.patches

import app.bardo.letterboxd.patches.shared.Constants.COMPATIBILITY_LETTERBOXD
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val EXTENSION_FILE = "extensions/extension.mpe"
private const val HOME_CLASS = "Lapp/bardo/letterboxd/extension/BardoHome;"
private const val FILTER_CLASS = "Lapp/bardo/letterboxd/extension/BardoWatchlistFilter;"
private const val THEME_CLASS = "Lapp/bardo/letterboxd/extension/BardoTheme;"

// -------------------------------------------------------------------------------------------------
// Fingerprints
// -------------------------------------------------------------------------------------------------

/** Inicio: `SignedInPopularFilmsFragment.configureVideoStoreProducts(binding)`, una vez por vista. */
internal object PopularConfigureVideoStoreFingerprint : Fingerprint(
    definingClass = "Lcom/letterboxd/letterboxd/ui/fragments/popular/SignedInPopularFilmsFragment;",
    name = "configureVideoStoreProducts",
    returnType = "V",
    parameters = listOf("Lcom/letterboxd/letterboxd/databinding/FragmentSignedInPopularFilmsBinding;"),
)

/** Filtros: la lista de servicios que enseña el filtro «Service». */
internal object FilterGetFilteredServicesFingerprint : Fingerprint(
    definingClass = "Lcom/letterboxd/letterboxd/ui/activities/filter/FilterViewModel;",
    name = "getFilteredServices",
    returnType = "Ljava/util/List;",
    parameters = listOf(),
)

/** La corrutina que pide cada página de una watchlist, con sus parámetros ya montados. */
internal object WatchlistRequestInvokeSuspendFingerprint : Fingerprint(
    definingClass = "Lcom/letterboxd/letterboxd/api/requester/WatchlistRequester\$getObservableRequest\$1;",
    name = "invokeSuspend",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
)

internal object ApplicationOnCreateFingerprint : Fingerprint(
    definingClass = "Lcom/letterboxd/letterboxd/LetterboxdApplication;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf(),
)

internal object SettingsOnViewCreatedFingerprint : Fingerprint(
    definingClass = "Lcom/letterboxd/letterboxd/ui/fragments/user/SettingsFragment;",
    name = "onViewCreated",
    returnType = "V",
    parameters = listOf("Landroid/view/View;", "Landroid/os/Bundle;"),
)

// -------------------------------------------------------------------------------------------------
// Parches
// -------------------------------------------------------------------------------------------------

@Suppress("unused")
val bardoRecentlyAddedPatch = bytecodePatch(
    name = "Bardo recently added",
    description = "Añade al inicio una fila «Recién llegado a Bardo» con las últimas películas de " +
        "tu servidor (en el hueco del Video Store). Bardo solo deja ids de TMDB en el puente; los " +
        "pósters son los de Letterboxd. Necesita «Bardo bridge».",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LETTERBOXD)
    extendWith(EXTENSION_FILE)

    execute {
        // p0 = SignedInPopularFilmsFragment, p1 = FragmentSignedInPopularFilmsBinding
        PopularConfigureVideoStoreFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p1 }, $HOME_CLASS->onHome(Ljava/lang/Object;Ljava/lang/Object;)V",
        )
    }
}

@Suppress("unused")
val bardoWatchlistFilterPatch = bytecodePatch(
    name = "Bardo watchlist filter",
    description = "En los filtros de una watchlist, «Service» ofrece Bardo: deja solo las películas " +
        "que están en tu servidor (según lo que Bardo deja en el puente). Necesita «Bardo bridge».",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LETTERBOXD)
    extendWith(EXTENSION_FILE)

    execute {
        // getFilteredServices(): un único return-object al final; se cambia la lista que devuelve.
        val method = FilterGetFilteredServicesFingerprint.method
        val last = method.instructions.lastIndex
        val ret = method.instructions[last]
        if (ret.opcode != Opcode.RETURN_OBJECT) {
            throw PatchException("getFilteredServices ya no acaba en return-object")
        }
        val register = (ret as OneRegisterInstruction).registerA
        method.addInstructions(
            last,
            """
                invoke-static { v$register, p0 }, $FILTER_CLASS->onServices(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;
                move-result-object v$register
            """,
        )

        // p0 = la corrutina; su campo $request son los parámetros de la página que va a pedir.
        WatchlistRequestInvokeSuspendFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p0 }, $FILTER_CLASS->onRequest(Ljava/lang/Object;)V",
        )
    }
}

@Suppress("unused")
val bardoOledThemePatch = bytecodePatch(
    name = "Bardo OLED theme",
    description = "Añade a Ajustes (rueda del perfil) un interruptor «Negro puro (OLED)», apagado " +
        "por defecto. Android 12 o superior; se aplica al reiniciar la app.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LETTERBOXD)
    extendWith(EXTENSION_FILE)

    execute {
        ApplicationOnCreateFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p0 }, $THEME_CLASS->onApplicationCreate(Landroid/content/Context;)V",
        )
        // p0 = SettingsFragment
        SettingsOnViewCreatedFingerprint.method.addInstructions(
            0,
            "invoke-static/range { p0 .. p0 }, $THEME_CLASS->onSettings(Ljava/lang/Object;)V",
        )
    }
}
