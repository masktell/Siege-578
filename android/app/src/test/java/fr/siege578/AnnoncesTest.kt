package fr.siege578

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import fr.siege578.donnees.prochaineVerification
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnnoncesTest {
    private val contexte = ApplicationProvider.getApplicationContext<Context>()
    private val systeme = shadowOf(contexte.getSystemService(NotificationManager::class.java))
    private val annonces = Annonces(contexte)

    private fun titres() = systeme.allNotifications.map { it.extras.getString("android.title") }

    @Test
    fun `l'annonce dit le nombre de lois, puis disparait une fois vue`() {
        annonces.annoncer(3)
        assertEquals(listOf("3 nouvelles lois à découvrir"), titres())
        annonces.annoncer(1)
        assertEquals(listOf("1 nouvelle loi à découvrir"), titres())
        annonces.vues(mapOf("2026-12-24" to 1))
        assertEquals(emptyList<String>(), titres())
    }

    @Test
    fun `une seule verification est prevue, a la prochaine heure, et la case l'arrete`() {
        WorkManager.initialize(contexte, Configuration.Builder().build())
        fun prevues() = WorkManager.getInstance(contexte).getWorkInfosForUniqueWork("nouvelles-lois").get().filter { !it.state.isFinished }
        repeat(2) { annonces.planifier() }
        val prochaine = prochaineVerification(LocalDateTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(listOf(prochaine), prevues().map { it.nextScheduleTimeMillis })
        annonces.voulues = false
        annonces.planifier()
        assertEquals(0, prevues().size)
    }

    @Test
    fun `rien n'est annonce si la case est decochee ou l'autorisation refusee`() {
        annonces.voulues = false
        annonces.annoncer(1)
        annonces.voulues = true
        systeme.setNotificationsEnabled(false)
        annonces.annoncer(1)
        assertEquals(emptyList<String>(), titres())
    }
}
