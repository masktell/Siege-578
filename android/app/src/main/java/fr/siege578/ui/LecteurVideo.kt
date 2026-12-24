package fr.siege578.ui

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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

/** La vidéo d'une séance, lue sur le site de l'Assemblée. */
@OptIn(UnstableApi::class)
@Composable
fun LecteurVideo(adresse: String, saut: Saut, pleinEcran: Boolean, onPleinEcran: (Boolean) -> Unit, modifier: Modifier) {
    val contexte = LocalContext.current
    var panne by remember(adresse) { mutableStateOf(false) }
    val joueur = remember(adresse) {
        ExoPlayer.Builder(contexte).build().apply {
            // Sur un réseau payant, la qualité la plus légère : environ 230 Mo par heure.
            if (reseauPayant(contexte)) trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(640, 360).build()
            val parole = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build()
            setAudioAttributes(parole, true)
            setHandleAudioBecomingNoisy(true)
            setMediaItem(MediaItem.fromUri(adresse), saut.seconde * 1000L)
            playWhenReady = true
        }
    }
    DisposableEffect(joueur) {
        joueur.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { panne = true }
        })
        joueur.prepare()
        onDispose { joueur.release() }
    }
    LaunchedEffect(saut) {
        joueur.seekTo(saut.seconde * 1000L)
        if (panne) {
            panne = false
            joueur.prepare()
        }
        joueur.play()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { joueur.pause() }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            { PlayerView(it).apply { player = joueur; keepScreenOn = true; setShowNextButton(false); setShowPreviousButton(false) } },
            Modifier.fillMaxSize(),
            onRelease = { it.player = null },
        ) {
            it.setFullscreenButtonClickListener(onPleinEcran)
            it.setFullscreenButtonState(pleinEcran)
        }
        if (panne) Text(
            "Vidéo indisponible. Vérifiez la connexion. L’Assemblée retire aussi ses vidéos au bout d’un an environ.",
            Modifier.background(Color.Black).padding(20.dp), color = Color.White, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun reseauPayant(contexte: Context): Boolean =
    contexte.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true
