package fr.siege578.donnees

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val LOGEMENT = "VTANR5L17V10446"
private const val FORETS = "VTANR5L17V10331"
private const val F_LOGEMENT = "$LOGEMENT-a1b2c3d4e5f6.json"
private const val F_FORETS = "$FORETS-0123456789ab.json"

/** Dossier en mémoire ; un contenu nul simule une panne pendant le téléchargement. */
private class FauxDossier(vararg fichiers: Pair<String, String?>) : Dossier {
    val fichiers = linkedMapOf(*fichiers)
    val lus = mutableListOf<String>()

    override fun lister() = fichiers.keys.withIndex().associate { (i, nom) -> nom to i.toLong() }

    override fun telecharger(fileid: Long): ByteArray {
        val nom = fichiers.keys.elementAt(fileid.toInt())
        lus += nom
        return fichiers[nom]?.toByteArray() ?: throw ErreurPcloud("panne", Raison.RESEAU)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ActualisationTest {
    private lateinit var base: Base
    private lateinit var actualisation: Actualisation

    @Before
    fun ouvrir() {
        base = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), Base::class.java)
            .allowMainThreadQueries().build()
        actualisation = Actualisation(base.votes())
    }

    @After
    fun fermer() = base.close()

    private fun dossier() = FauxDossier(
        "index-20261223T080000Z.json" to INDEX_JSON,
        "groupes-3f2a9c1d7e40.json" to GROUPES_JSON,
        F_LOGEMENT to scrutinJson(LOGEMENT),
        F_FORETS to scrutinJson(FORETS, "2026-12-03", "L2"),
    )

    private fun uids() = runBlocking { base.votes().scrutins().first().map { it.uid } }

    private fun voter(uid: String) = runBlocking { base.votes().voter(VoteEntite(uid, "pour", "2026-12-23")) }

    private fun raison(dossier: Dossier): Raison? = try {
        runBlocking { actualisation.lancer(dossier) }
        null
    } catch (e: ErreurPcloud) {
        e.raison
    }

    @Test
    fun `tout est enregistre, du plus recent au plus ancien, puis plus rien n'est telecharge`() = runBlocking {
        val dossier = dossier()
        assertEquals(Bilan(nouveaux = 2, manquants = 0), actualisation.lancer(dossier))
        assertEquals(listOf(LOGEMENT, FORETS), uids())
        assertEquals("Le logement", base.votes().scrutins().first()[0].loiTitre)
        assertEquals(3, base.votes().groupes().first().size)

        dossier.lus.clear()
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier))
        assertEquals(listOf("index-20261223T080000Z.json", "groupes-3f2a9c1d7e40.json"), dossier.lus)
    }

    @Test
    fun `le vote des deputes arrive ensuite, sans retelecharger la fiche`() = runBlocking {
        actualisation.lancer(dossier())
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_AVEC_VOTES
        // Annoncé mais absent, puis illisible : la fiche reste utilisable et rien n'est signalé.
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier))
        dossier.fichiers[F_VOTES] = "{"
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier))

        dossier.fichiers[F_VOTES] = votesJson()
        dossier.lus.clear()
        assertEquals(Bilan(0, 0, details = 1), actualisation.lancer(dossier))
        assertEquals(false, F_LOGEMENT in dossier.lus)
        val lu = base.votes().details().first().single().lire()
        assertEquals("Ana Élan", lu.deputes[0].nom)
        assertEquals(listOf("pour", "contre", "abstention", null, null), lu.deputes.map { it.vote })

        dossier.lus.clear()
        actualisation.lancer(dossier)
        assertEquals(false, F_VOTES in dossier.lus)
    }

    @Test
    fun `une seance n'arrive qu'une fois, avec la place de chaque debat`() = runBlocking {
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_AVEC_SEANCE
        assertEquals(Bilan(2, 0), actualisation.lancer(dossier)) // annoncée mais absente : rien n'est signalé
        assertEquals(emptyList<DebatEntite>(), base.votes().debats().first())

        dossier.fichiers[F_SEANCE] = SEANCE_JSON
        assertEquals(Bilan(0, 0, details = 1), actualisation.lancer(dossier))
        assertEquals(DebatEntite(LOGEMENT, F_SEANCE, 1, 4), base.votes().debat(LOGEMENT))
        assertEquals(DebatEntite(FORETS, F_SEANCE, null, null), base.votes().debat(FORETS))
        assertEquals("Mme la présidente", base.votes().seance(F_SEANCE)!!.lire().orateurs[0].nom)

        dossier.lus.clear()
        actualisation.lancer(dossier)
        assertEquals(false, F_SEANCE in dossier.lus)
        actualisation.lancer(FauxDossier(
            "index-20261225T080000Z.json" to """{"version":1,"genere_le":"x","groupes":"groupes-3f2a9c1d7e40.json","lois":[]}""",
            "groupes-3f2a9c1d7e40.json" to GROUPES_JSON,
        ))
        assertEquals(emptyList<String>(), base.votes().fichiersSeances())
    }

    @Test
    fun `l'index le plus recent est pris`() = runBlocking {
        val dossier = dossier()
        dossier.fichiers["index-20261222T235959Z.json"] = """{"ancien": true}"""
        assertEquals(2, actualisation.lancer(dossier).nouveaux)
    }

    @Test
    fun `une fiche corrigee remplace l'ancienne et garde le vote`() = runBlocking {
        actualisation.lancer(dossier())
        voter(LOGEMENT)
        val neuf = "2026-12-15_titre_$LOGEMENT-ffffffffffff.json"
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_JSON.replace(F_LOGEMENT, neuf)
        dossier.fichiers[neuf] = scrutinJson(LOGEMENT, titreSimple = "Corrigé")
        assertEquals(1, actualisation.lancer(dossier).nouveaux)
        assertEquals("Corrigé", base.votes().scrutins().first()[0].lire().fiche.titreSimple)
        assertEquals(LOGEMENT, base.votes().votes().first().single().scrutinUid)
    }

    @Test
    fun `une panne en cours de route ne change rien`() {
        val dossier = dossier().apply { fichiers[F_FORETS] = null }
        assertEquals(Raison.RESEAU, raison(dossier))
        assertEquals(emptyList<String>(), uids())
    }

    @Test
    fun `un fichier absent, illisible ou d'un autre scrutin est compte sans bloquer`() = runBlocking {
        for (contenu in listOf("{", scrutinJson("VTANR5L17V1"))) {
            assertEquals(Bilan(1, 1), actualisation.lancer(dossier().apply { fichiers[F_FORETS] = contenu }))
            assertEquals(listOf(LOGEMENT), uids())
            base.clearAllTables()
        }
        assertEquals(Bilan(1, 1), actualisation.lancer(dossier().apply { fichiers.remove(F_FORETS) }))
    }

    @Test
    fun `un scrutin retire de l'index ne reste que s'il a un vote`() = runBlocking {
        val vide = FauxDossier(
            "index-20261224T080000Z.json" to """{"version":1,"genere_le":"x","groupes":"groupes-3f2a9c1d7e40.json","lois":[]}""",
            "groupes-3f2a9c1d7e40.json" to GROUPES_JSON,
        )
        actualisation.lancer(dossier())
        voter(FORETS)
        actualisation.lancer(vide)
        assertEquals(listOf(FORETS), uids())
    }

    @Test
    fun `dossier sans index, version inconnue et index abime ont leur raison`() {
        assertEquals(Raison.DOSSIER_VIDE, raison(FauxDossier("groupes-3f2a9c1d7e40.json" to GROUPES_JSON)))
        val futur = """{"version": 2, "tout": "change"}"""
        assertEquals(Raison.VERSION, raison(dossier().apply { fichiers["index-20270101T000000Z.json"] = futur }))
        assertEquals(Raison.SERVICE, raison(dossier().apply { fichiers["index-20270101T000000Z.json"] = "{" }))
    }

    @Test
    fun `verifier ne telecharge que l'index et n'ecrit rien`() {
        val dossier = dossier()
        runBlocking { actualisation.verifier(dossier) }
        assertEquals(listOf("index-20261223T080000Z.json"), dossier.lus)
        assertEquals(emptyList<String>(), uids())
        try {
            runBlocking { actualisation.verifier(FauxDossier()) }
            fail("un dossier vide doit être refusé")
        } catch (e: ErreurPcloud) {
            assertEquals(Raison.DOSSIER_VIDE, e.raison)
        }
    }
}
