package fr.siege578.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import fr.siege578.donnees.GroupeEntite
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val DEPUTE = Regex("PA(\\d+)")
private const val TAILLE_MAXIMUM = 2 * 1024 * 1024

/** Photo officielle, sur le site de l'Assemblée. Le « 17 » est la législature, à changer à la prochaine. */
fun adressePhoto(id: String): String? =
    DEPUTE.matchEntire(id)?.let { "https://www.assemblee-nationale.fr/dyn/static/tribun/17/photos/carre/${it.groupValues[1]}.jpg" }

/** Rien n'est enregistré sur le téléphone : les dernières photos vues restent seulement en mémoire. */
private val vues = LruCache<String, ImageBitmap>(30)

fun telechargerPhoto(adresse: String): ByteArray? = try {
    val connexion = URL(adresse).openConnection() as HttpURLConnection
    try {
        connexion.connectTimeout = 10_000
        connexion.readTimeout = 10_000
        if (connexion.responseCode != 200 || connexion.contentLength > TAILLE_MAXIMUM) null
        else connexion.inputStream.use { it.readBytes() }
    } finally {
        connexion.disconnect()
    }
} catch (_: IOException) {
    null
}

/** La photo, ou la pastille du groupe tant qu'elle manque. */
@Composable
fun PhotoDepute(id: String, nom: String, groupe: GroupeEntite?, charger: (String) -> ByteArray?) {
    val photo by produceState(vues[id], id) {
        if (value == null) value = withContext(Dispatchers.IO) {
            adressePhoto(id)?.let(charger)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
        }?.also { vues.put(id, it) }
    }
    when (val image = photo) {
        null -> Pastille(groupe)
        else -> Image(
            image, "Photo de $nom",
            Modifier.size(76.dp).clip(FORME).border(1.5.dp, couleurGroupe(groupe?.couleur), FORME), contentScale = ContentScale.Crop,
        )
    }
}
