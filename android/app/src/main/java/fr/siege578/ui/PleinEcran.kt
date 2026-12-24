package fr.siege578.ui

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** `coucher` met la vidéo en plein écran, ou en sort. */
class PleinEcran(val actif: Boolean, val coucher: (Boolean) -> Unit)

/** Téléphone couché, une vidéo ouverte prend tout l'écran ; les barres du téléphone se cachent. */
@Composable
fun pleinEcran(videoOuverte: Boolean): PleinEcran {
    val activite = LocalActivity.current
    val actif = videoOuverte && LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val coucher = { oui: Boolean ->
        activite?.requestedOrientation =
            if (oui) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    DisposableEffect(activite) {
        onDispose { activite?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    DisposableEffect(activite, actif) {
        val barres = activite?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (actif) {
            barres?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            barres?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (actif) barres?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    BackHandler(actif) { coucher(false) }
    return PleinEcran(actif, coucher)
}
