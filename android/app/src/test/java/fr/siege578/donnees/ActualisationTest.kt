package fr.siege578.donnees

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

private val JOURS = setOf("2026-12-15", "2026-12-03")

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
        runBlocking { actualisation.lancer(dossier, JOURS) }
        null
    } catch (e: ErreurPcloud) {
        e.raison
    }

    @Test
    fun `tout est enregistre, du plus recent au plus ancien, puis plus rien n'est telecharge`() = runBlocking {
        val dossier = dossier()
        assertEquals(Bilan(nouveaux = 2, manquants = 0), actualisation.lancer(dossier, JOURS))
        assertEquals(listOf(LOGEMENT, FORETS), uids())
        assertEquals("Le logement", base.votes().scrutins().first()[0].loiTitre)
        assertEquals(3, base.votes().groupes().first().size)

        dossier.lus.clear()
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier, JOURS))
        assertEquals(listOf("index-20261223T080000Z.json", "groupes-3f2a9c1d7e40.json"), dossier.lus)
    }

    @Test
    fun `le vote des deputes arrive ensuite, sans retelecharger la fiche`() = runBlocking {
        actualisation.lancer(dossier(), JOURS)
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_AVEC_VOTES
        // Annoncé mais absent, puis illisible : la fiche reste utilisable et rien n'est signalé.
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier, JOURS))
        dossier.fichiers[F_VOTES] = "{"
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier, JOURS))

        dossier.fichiers[F_VOTES] = votesJson()
        dossier.lus.clear()
        assertEquals(Bilan(0, 0, details = 1), actualisation.lancer(dossier, JOURS))
        assertEquals(false, F_LOGEMENT in dossier.lus)
        val lu = base.votes().details().first().single().lire()
        assertEquals("Ana Élan", lu.deputes[0].nom)
        assertEquals(listOf("pour", "contre", "abstention", null, null), lu.deputes.map { it.vote })

        dossier.lus.clear()
        actualisation.lancer(dossier, JOURS)
        assertEquals(false, F_VOTES in dossier.lus)
    }

    @Test
    fun `une fiche qui contient le vote des deputes n'est telechargee qu'une fois`() = runBlocking {
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_JSON.replace("\"$F_LOGEMENT\"", "\"$F_LOGEMENT\", \"votes\": \"$F_LOGEMENT\"")
        val deputes = FORMAT.parseToJsonElement(votesJson()).jsonObject.getValue("deputes")
        dossier.fichiers[F_LOGEMENT] = scrutinJson(LOGEMENT).trimEnd().removeSuffix("}") + ", \"deputes\": $deputes}"
        assertEquals(Bilan(2, 0, details = 1), actualisation.lancer(dossier, JOURS))
        assertEquals(1, dossier.lus.count { it == F_LOGEMENT })
        assertEquals("Ana Élan", base.votes().details().first().single().lire().deputes[0].nom)
        assertEquals(false, "deputes" in base.votes().scrutins().first()[0].json)
        dossier.lus.clear()
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier, JOURS))
        assertEquals(false, F_LOGEMENT in dossier.lus)
    }

    @Test
    fun `seule la place de chaque debat est gardee, et la seance se lit en ligne`() = runBlocking {
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_AVEC_SEANCE
        assertEquals(Bilan(2, 0), actualisation.lancer(dossier, JOURS)) // annoncée mais absente : rien n'est signalé
        assertEquals(emptyList<DebatEntite>(), base.votes().debats().first())

        dossier.fichiers[F_SEANCE] = SEANCE_JSON
        dossier.lus.clear()
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier, JOURS))
        assertEquals(false, F_SEANCE in dossier.lus)
        assertEquals(DebatEntite(LOGEMENT, F_SEANCE, 1, 4), base.votes().debat(LOGEMENT))
        assertEquals(DebatEntite(FORETS, F_SEANCE, null, null), base.votes().debat(FORETS))
        assertEquals("Mme la présidente", actualisation.seance(dossier, F_SEANCE).orateurs[0].nom)

        dossier.fichiers[F_SEANCE] = "{"
        assertEquals(Raison.SERVICE, runCatching { actualisation.seance(dossier, F_SEANCE) }.exceptionOrNull().let { (it as ErreurPcloud).raison })
        actualisation.lancer(FauxDossier(
            "index-20261225T080000Z.json" to """{"version":1,"genere_le":"x","groupes":"groupes-3f2a9c1d7e40.json","lois":[]}""",
            "groupes-3f2a9c1d7e40.json" to GROUPES_JSON,
        ), JOURS)
        assertEquals(emptyList<DebatEntite>(), base.votes().debats().first())
    }

    @Test
    fun `la mise a jour de la base garde les votes`() = runBlocking {
        val contexte = ApplicationProvider.getApplicationContext<android.content.Context>()
        val schema = FORMAT.parseToJsonElement(java.io.File("schemas/fr.siege578.donnees.Base/1.json").readText())
            .jsonObject.getValue("database").jsonObject
        contexte.openOrCreateDatabase("siege578.db", 0, null).use { db ->
            for (table in schema.getValue("entities").jsonArray) {
                val nom = table.jsonObject.getValue("tableName").jsonPrimitive.content
                db.execSQL(table.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", nom))
            }
            for (requete in schema.getValue("setupQueries").jsonArray) db.execSQL(requete.jsonPrimitive.content)
            db.execSQL("INSERT INTO vote VALUES ('V1', 'pour', '2026-12-23')")
            db.version = 1
        }
        val ouverte = Base.ouvrir(contexte)
        assertEquals("V1", ouverte.votes().votes().first().single().scrutinUid)
        ouverte.close()
    }

    @Test
    fun `l'index le plus recent est pris`() = runBlocking {
        val dossier = dossier()
        dossier.fichiers["index-20261222T235959Z.json"] = """{"ancien": true}"""
        assertEquals(2, actualisation.lancer(dossier, JOURS).nouveaux)
    }

    @Test
    fun `seuls les votes des jours choisis arrivent, et les autres restent annonces`() = runBlocking {
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_AVEC_SEANCE
        dossier.fichiers[F_SEANCE] = SEANCE_JSON
        assertEquals(Bilan(0, 0, attente = mapOf("2026-12-15" to 2)), actualisation.lancer(dossier, emptySet()))
        assertEquals(false, dossier.lus.any { it == F_LOGEMENT || it == F_SEANCE })

        val dates = INDEX_JSON.replace("\"uid\": \"$FORETS\"", "\"uid\": \"$FORETS\", \"date\": \"2026-12-02\"")
        dossier.fichiers["index-20261225T080000Z.json"] = dates
        assertEquals(Bilan(1, 0, attente = mapOf("2026-12-15" to 1)), actualisation.lancer(dossier, setOf("2026-12-02")))
        assertEquals(listOf(FORETS), uids())
        assertEquals(Bilan(0, 0, attente = mapOf("2026-12-15" to 1)), actualisation.lancer(dossier, emptySet()))
        assertEquals(Bilan(1, 0), actualisation.lancer(dossier, setOf("2026-12-15")))
    }

    @Test
    fun `la categorie de l'index est gardee, aussi pour un vote deja importe`() = runBlocking {
        fun index(code: String) = INDEX_JSON.replace("\"uid\": \"$LOGEMENT\"", "\"uid\": \"$LOGEMENT\", \"categorie\": \"$code\"")
        fun categories() = runBlocking { base.votes().scrutins().first().map { Categorie.deCode(it.lire().categorie) } }
        actualisation.lancer(dossier(), JOURS)
        voter(LOGEMENT)
        assertEquals(listOf(Categorie.AUTRE, Categorie.AUTRE), categories())
        val dossier = dossier().apply { fichiers["index-20261224T080000Z.json"] = index("logement") }
        assertEquals(Bilan(0, 0), actualisation.lancer(dossier, emptySet()))
        assertEquals(listOf(Categorie.LOGEMENT, Categorie.AUTRE), categories())
        assertEquals("Titre simple $LOGEMENT", base.votes().scrutins().first()[0].lire().fiche.titreSimple)
        assertEquals("pour", base.votes().votes().first().single().choix)
        base.clearAllTables()
        actualisation.lancer(dossier.apply { fichiers["index-20261225T080000Z.json"] = index("sante") }, JOURS)
        assertEquals(listOf(Categorie.SANTE, Categorie.AUTRE), categories())
    }

    @Test
    fun `une fiche deja importee est corrigee sans choisir son jour`() = runBlocking {
        actualisation.lancer(dossier(), JOURS)
        val neuf = "2026-12-15_titre_$LOGEMENT-ffffffffffff.json"
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_JSON.replace(F_LOGEMENT, neuf)
        dossier.fichiers[neuf] = scrutinJson(LOGEMENT, titreSimple = "Corrigé")
        assertEquals(Bilan(1, 0), actualisation.lancer(dossier, emptySet()))
    }

    @Test
    fun `une fiche corrigee remplace l'ancienne et garde le vote`() = runBlocking {
        actualisation.lancer(dossier(), JOURS)
        voter(LOGEMENT)
        val neuf = "2026-12-15_titre_$LOGEMENT-ffffffffffff.json"
        val dossier = dossier()
        dossier.fichiers["index-20261224T080000Z.json"] = INDEX_JSON.replace(F_LOGEMENT, neuf)
        dossier.fichiers[neuf] = scrutinJson(LOGEMENT, titreSimple = "Corrigé")
        assertEquals(1, actualisation.lancer(dossier, JOURS).nouveaux)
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
            assertEquals(Bilan(1, 1, attente = mapOf("2026-12-03" to 1)), actualisation.lancer(dossier().apply { fichiers[F_FORETS] = contenu }, JOURS))
            assertEquals(listOf(LOGEMENT), uids())
            base.clearAllTables()
        }
        assertEquals(Bilan(1, 1, attente = mapOf("2026-12-03" to 1)), actualisation.lancer(dossier().apply { fichiers.remove(F_FORETS) }, JOURS))
    }

    @Test
    fun `un scrutin retire de l'index ne reste que s'il a un vote`() = runBlocking {
        val vide = FauxDossier(
            "index-20261224T080000Z.json" to """{"version":1,"genere_le":"x","groupes":"groupes-3f2a9c1d7e40.json","lois":[]}""",
            "groupes-3f2a9c1d7e40.json" to GROUPES_JSON,
        )
        actualisation.lancer(dossier(), JOURS)
        voter(FORETS)
        actualisation.lancer(vide, JOURS)
        assertEquals(listOf(FORETS), uids())
    }

    @Test
    fun `un index de version 2 se lit aussi`() = runBlocking {
        val index = INDEX_JSON.replace("\"version\": 1", "\"version\": 2")
        assertEquals(2, actualisation.lancer(dossier().apply { fichiers["index-20261223T080000Z.json"] = index }, JOURS).nouveaux)
    }

    @Test
    fun `dossier sans index, version inconnue et index abime ont leur raison`() {
        assertEquals(Raison.DOSSIER_VIDE, raison(FauxDossier("groupes-3f2a9c1d7e40.json" to GROUPES_JSON)))
        val futur = """{"version": 3, "tout": "change"}"""
        assertEquals(Raison.VERSION, raison(dossier().apply { fichiers["index-20270101T000000Z.json"] = futur }))
        assertEquals(Raison.SERVICE, raison(dossier().apply { fichiers["index-20270101T000000Z.json"] = "{" }))
    }
}
