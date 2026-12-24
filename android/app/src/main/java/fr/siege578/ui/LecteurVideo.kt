package fr.siege578.ui

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** Demande d'aller à une seconde de la vidéo. Chaque demande est différente, même vers la même seconde. */
class Saut(val seconde: Int)

/** La vidéo d'une séance, lue sur le site de l'Assemblée ; `saut` nul : un direct, pris à l'instant présent. */
@OptIn(UnstableApi::class)
@Composable
fun LecteurVideo(adresse: String, saut: Saut?, pleinEcran: Boolean, onPleinEcran: (Boolean) -> Unit, modifier: Modifier) {
    val contexte = LocalContext.current
    var panne by remember(adresse) { mutableStateOf(false) }
    val joueur = remember(adresse) {
        ExoPlayer.Builder(contexte).build().apply {
            // Sur un réseau payant, la qualité la plus légère : environ 230 Mo par heure.
            if (reseauPayant(contexte)) trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(640, 360).build()
            val parole = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()
            setAudioAttributes(parole, true)
            setHandleAudioBecomingNoisy(true)
            if (saut == null) setMediaItem(MediaItem.fromUri(adresse)) else setMediaItem(MediaItem.fromUri(adresse), saut.seconde * 1000L)
            playWhenReady = true
        }
    }
    fun relancer() {
        panne = false
        if (saut == null) joueur.seekToDefaultPosition()
        joueur.prepare()
    }
    DisposableEffect(joueur) {
        joueur.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Après une longue pause, l'instant quitté n'est plus en ligne : le direct reprend au présent.
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) relancer() else panne = true
            }
        })
        joueur.prepare()
        onDispose { joueur.release() }
    }
    LaunchedEffect(saut) {
        if (saut == null) return@LaunchedEffect
        joueur.seekTo(saut.seconde * 1000L)
        if (panne) {
            panne = false
            joueur.prepare()
        }
        joueur.play()
    }
    // Hors de l'écran, Android coupe le réseau : le lecteur s'arrête, puis se prépare de nouveau au retour, en pause.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        joueur.pause()
        joueur.stop()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { relancer() }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            { PlayerView(it).apply { player = joueur; keepScreenOn = true; setShowNextButton(false); setShowPreviousButton(false) } },
            Modifier.fillMaxSize(),
            onRelease = { it.player = null },
        ) {
            // Le lecteur appelle aussi pour un simple changement d'état : seul un appui sur le bouton doit tourner l'écran.
            it.setFullscreenButtonClickListener { demande -> if (demande != pleinEcran) onPleinEcran(demande) }
            it.setFullscreenButtonState(pleinEcran)
        }
        if (panne) Column(Modifier.background(Color.Black).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (saut == null) "Le direct ne répond pas. Vérifiez la connexion. Il est peut-être suspendu ou terminé."
                else "Vidéo indisponible. Vérifiez la connexion. L’Assemblée retire aussi ses vidéos au bout d’un an environ.",
                color = Color.White, style = MaterialTheme.typography.bodyMedium,
            )
            TextButton({ relancer(); joueur.play() }) { Text("Réessayer") }
        }
    }
}

private fun reseauPayant(contexte: Context): Boolean =
    contexte.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
