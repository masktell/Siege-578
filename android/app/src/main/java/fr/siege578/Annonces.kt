package fr.siege578

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.siege578.donnees.Actualisation
import fr.siege578.donnees.Base
import fr.siege578.donnees.ClientPcloud
import fr.siege578.donnees.ErreurPcloud
import fr.siege578.donnees.LIEN_LECTURE
import fr.siege578.donnees.Memoire
import fr.siege578.donnees.Veille
import fr.siege578.donnees.lireLien
import fr.siege578.ui.nouvellesLois
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

private const val CANAL = "nouvelles-lois"
private const val TACHE = "nouvelles-lois"
private const val NUMERO = 1

/** Présent dans l'intention quand l'application s'ouvre depuis la notification. */
const val DEPUIS_ANNONCE = "depuis-annonce"

/** Les notifications de nouvelles lois : le choix de l'utilisateur, les vérifications et l'affichage. */
class Annonces(private val contexte: Context) {
    private val reglages = contexte.getSharedPreferences("annonces", Context.MODE_PRIVATE)
    private val notifications = NotificationManagerCompat.from(contexte)

    val veille = Veille(object : Memoire {
        override var texte: String?
            get() = reglages.getString("veille", null)
            set(valeur) = reglages.edit { putString("veille", valeur) }
    })

    var voulues: Boolean
        get() = reglages.getBoolean("voulues", true)
        set(valeur) = reglages.edit { putBoolean("voulues", valeur) }

    /** L'autorisation n'est demandée d'office qu'une fois. */
    var demandees: Boolean
        get() = reglages.getBoolean("demandees", false)
        set(valeur) = reglages.edit { putBoolean("demandees", valeur) }

    val autorisees: Boolean get() = notifications.areNotificationsEnabled()
    val actives: Boolean get() = voulues && autorisees

    /** Lance ou arrête les vérifications, selon le choix et l'autorisation du moment. */
    fun planifier() {
        val travaux = WorkManager.getInstance(contexte)
        if (!actives) {
            travaux.cancelUniqueWork(TACHE)
            return
        }
        val demande = PeriodicWorkRequestBuilder<Verification>(1, TimeUnit.HOURS)
            .setInitialDelay(1, TimeUnit.HOURS) // l'application, ouverte, vient de chercher
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        travaux.enqueueUniquePeriodicWork(TACHE, ExistingPeriodicWorkPolicy.KEEP, demande)
    }

    /** Les lois en attente sont à l'écran : l'annonce n'a plus lieu d'être. */
    fun vues(attente: Map<String, Int>) {
        veille.retenir(attente)
        notifications.cancel(NUMERO)
    }

    /** Ni titre ni résultat : ils pourraient influencer le vote. */
    @SuppressLint("MissingPermission") // vérifiée par `actives`
    fun annoncer(nombre: Int) {
        if (!actives) return
        notifications.createNotificationChannel(
            NotificationChannel(CANAL, "Nouvelles lois", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val ouvrir = Intent(contexte, MainActivity::class.java).putExtra(DEPUIS_ANNONCE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        notifications.notify(
            NUMERO,
            NotificationCompat.Builder(contexte, CANAL)
                .setSmallIcon(R.drawable.icone_urne)
                .setContentTitle("${nouvellesLois(nombre)} à découvrir")
                .setContentText("Lisez, puis votez.")
                .setContentIntent(
                    PendingIntent.getActivity(contexte, 0, ouvrir, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                )
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        const val AUTORISATION = Manifest.permission.POST_NOTIFICATIONS
    }
}

/** Lancée toutes les heures par Android. Une panne attend simplement l'heure suivante. */
class Verification(contexte: Context, parametres: WorkerParameters) : CoroutineWorker(contexte, parametres) {
    override suspend fun doWork(): Result {
        val annonces = Annonces(applicationContext)
        if (!annonces.actives || !annonces.veille.doitVerifier(LocalDateTime.now())) return Result.success()
        val base = Base.ouvrir(applicationContext)
        try {
            val attente = Actualisation(base.votes()).attente(ClientPcloud(lireLien(LIEN_LECTURE)))
            val nombre = annonces.veille.aAnnoncer(attente, LocalDateTime.now())
            if (nombre > 0) annonces.annoncer(nombre)
        } catch (_: ErreurPcloud) {
        } finally {
            base.close()
        }
        return Result.success()
    }
}
