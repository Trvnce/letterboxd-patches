# Letterboxd patches

Parches para [Letterboxd](https://letterboxd.com) (Android) que la conectan con Bardo, un
cliente de Plex.
Compatibles con [Morphe](https://github.com/MorpheApp); no son un proyecto de Morphe.

*Patches for the Letterboxd Android app that connect it with Bardo, a Plex client. Compatible with Morphe.*

## Añadir a Morphe Manager

Abre este enlace en el móvil con Morphe Manager instalado:

**[Añadir a Morphe](https://morphe.software/add-source?github=Trvnce/letterboxd-patches)**

O en Morphe Manager › Repositorios, añade `https://github.com/Trvnce/letterboxd-patches`.

La Letterboxd parcheada va firmada por Morphe, no por Letterboxd: hay que desinstalar la de
Play Store antes de instalarla (y volver a iniciar sesión), y actualizarla desde Morphe en vez
de desde Play Store.

## Qué hacen

| Parche | Efecto |
|---|---|
| **Bardo buttons** | En la ficha de una película, el logo de Bardo junto al botón del tráiler: abre la película en Bardo. |
| **Bardo where to watch** | El logo de Bardo en «Dónde verlo» cuando la película está en tu servidor de Plex. |
| **Bardo bridge** | Deja que Bardo use Letterboxd con tu sesión: notas, amigos, reseñas y diario, y actualizar tu watchlist y tu diario. |

<!-- PATCHES_START -->
<!-- PATCHES_END -->

## Privacidad

- El puente usa el cliente de la propia app de Letterboxd, que pone tu sesión. El parche no
  guarda ni lee contraseñas, tokens ni cookies.
- Solo responde a Bardo: comprueba el nombre del paquete que llama **y** su firma (la de
  Google Play o la de las builds de desarrollo). Ninguna otra app puede usarlo.
- Lo que Bardo deja en el puente (qué películas tienes en tu servidor) se guarda solo en el
  móvil.

## Compilar

Hace falta JDK 21 y el SDK de Android. El patcher y el plugin de Morphe se descargan de
GitHub Packages: necesitas un token de GitHub con `read:packages` en
`~/.gradle/gradle.properties` (`gpr.user` y `gpr.key`).

```bash
./gradlew :patches:buildAndroid
```

El resultado es `patches/build/libs/patches-<versión>.mpp`. Al hacer push a `main`, el workflow
`Release` publica una release con el `.mpp` y actualiza `patches-bundle.json`, que es lo que lee
Morphe Manager.

Hecho a partir de [morphe-patches-template](https://github.com/MorpheApp/morphe-patches-template).
Licencia GPLv3 (ver `LICENSE` y `NOTICE`).
