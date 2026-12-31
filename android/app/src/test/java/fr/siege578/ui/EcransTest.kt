package fr.siege578.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import fr.siege578.domaine.Accord
import fr.siege578.domaine.annuaire
import fr.siege578.domaine.statistiques
import fr.siege578.donnees.Choix
import fr.siege578.donnees.DEBAT_JSON
import fr.siege578.donnees.Diffusion
import fr.siege578.donnees.Direct
import fr.siege578.donnees.FORMAT
import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.HOTE_EUROPE
import fr.siege578.donnees.LIEN_APK
import fr.siege578.donnees.LIEN_LECTURE
import fr.siege578.donnees.Orateur
import fr.siege578.donnees.Parole
import fr.siege578.donnees.PositionGroupe
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.Seance
import fr.siege578.donnees.TEXTE_JSON
import fr.siege578.donnees.TexteLoi
import fr.siege578.donnees.Transcription
import fr.siege578.donnees.VotesDeputes
import fr.siege578.donnees.lireLien
import fr.siege578.donnees.scrutinJson
import fr.siege578.donnees.votesJson
import java.time.LocalDate
import java.time.LocalTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h914dp") // la taille du téléphone d'essai
class EcransTest {
    @get:Rule
    val page = createComposeRule()

    @After
    fun remettreSombre() {
        modeClair = false
    }

    private val scrutin = FORMAT.decodeFromString<Scrutin>(scrutinJson("VTANR5L17V10446"))
    private val groupes = mapOf(
        "PO1" to GroupeEntite("PO1", "Groupe Alpha", "ALPHA", "#AA0000"),
        "PO2" to GroupeEntite("PO2", "Groupe Bêta", "BETA", "couleur abîmée"),
    )

    private val deputes = FORMAT.decodeFromString<VotesDeputes>(votesJson()).deputes
    private val vote = EtatApp(
        charge = true, groupes = groupes, votes = mapOf("VTANR5L17V10446" to Choix.POUR),
        lois = listOf(LoiVotes("L1", "Le logement", listOf(scrutin))),
        deputes = mapOf("VTANR5L17V10446" to deputes), accords = listOf(Accord("PO1", 1, 1)),
        annuaire = annuaire(listOf(scrutin), mapOf("VTANR5L17V10446" to deputes)),
    )

    /** Tout ce qui pourrait influencer le vote. */
    private val secrets = listOf("Officielle", "ALPHA", "BETA", "Alpha", "Bêta", "dopté", "76", "60", "Résultat", "Groupe", "Demandeuse", "Demandé par", "Porté par", "débats")

    private fun bouton(texte: String) = page.onNode(hasText(texte) and isSelectable())

    private fun compte(texte: String, attendu: Int) =
        page.onAllNodesWithText(texte, substring = true).assertCountEquals(attendu)

    @Test
    fun `rien n'influence le vote avant qu'il soit donne, tout s'affiche apres`() {
        var choisi: Choix? = null
        page.setContent {
            var choix by remember { mutableStateOf<Choix?>(null) }
            EcranVote(scrutin, "Le logement", groupes, choix, onVoter = { choix = it; choisi = it }, onRetour = {}, deputes = deputes)
        }
        page.onNodeWithText("Titre simple VTANR5L17V10446").assertExists()
        page.onNodeWithText("Un argument contre.", substring = true).assertExists()
        for (secret in secrets + listOf("Élan", "Martin")) compte(secret, 0)
        page.onNode(hasContentDescription("Hémicycle", substring = true)).assertDoesNotExist()

        bouton("Pour").assertIsDisplayed().performClick() // sans avoir à descendre
        assertEquals(Choix.POUR, choisi)
        page.onNodeWithText("Votre vote : pour").assertIsDisplayed()
        page.onNodeWithText("Adopté", substring = true).assertIsDisplayed()
        page.onNodeWithText("Relire la loi, avec les partis").performScrollTo().performClick()
        page.onNodeWithText("Demandé par : Mme Demandeuse (ALPHA), Le Gouvernement").assertExists()
        page.onNodeWithText("Porté par : BETA").assertExists()
        page.onNodeWithText("‹ Retour").performClick()
        page.onNode(hasContentDescription("Hémicycle", substring = true)).assertExists()
        // Tout le détail est replié au départ.
        for (replie in listOf("Mme Officielle", "Groupe Alpha", "Élan")) compte(replie, 0)
        page.onNodeWithText("Titre officiel").performScrollTo().performClick()
        page.onNodeWithText("Mme Officielle", substring = true).assertExists()
        page.onNodeWithText("Qui a voté quoi ?").performScrollTo().performClick()
        page.onNodeWithText("Groupe Alpha", substring = true).assertExists()
        compte("Élan", 0)
        page.onNodeWithText("Groupe Alpha", substring = true).performScrollTo().performClick()
        compte("Ana Élan", 1)
        page.onNodeWithText("Groupe inconnu", substring = true).assertExists() // PO3 n'est pas dans la base

        page.onNodeWithText("Modifier").performScrollTo().performClick()
        bouton("Pour").assertIsSelected()
        bouton("Abstention").performClick()
        assertEquals(Choix.ABSTENTION, choisi)
        page.onNodeWithText("Votre vote : abstention").assertExists()
    }

    @Test
    fun `la page explique la loi avant le vote, sans marques ni parties vides`() {
        var texte = false
        page.setContent { EcranVote(scrutin.copy(aVerifier = true), "Le logement", groupes, null, {}, {}, onTexte = { texte = true }) }
        for (attendu in listOf(
            "La loi aide un village isolé.", "D’où vient cette loi", "Rien avant \u202F12\u00A0mois\u202F.", "Si le pour gagne", "Ce que dit la loi",
            "Un délai plus long", "Les changements demandés", "Refusée", "Est-ce utile ?", "Un argument pour.", "Un argument contre.",
        )) page.onNodeWithText(attendu).assertExists()
        for (absent in listOf("**", "==", "En chiffres", "vérifier")) compte(absent, 0)
        compte("Trop long.", 0)
        page.onNodeWithText("Pourquoi ?").performScrollTo().performClick()
        compte("Trop long.", 1)
        page.onNodeWithText("Lire le texte de loi en entier").performScrollTo().performClick()
        assertEquals(true, texte)
    }

    @Test
    fun `la rangee du haut mene a chaque partie de la loi`() {
        page.setContent { EcranVote(scrutin, "Le logement", groupes, null, {}, {}) }
        bouton("L’essentiel").assertIsSelected()
        bouton("Arguments").performClick()
        page.waitForIdle()
        bouton("Arguments").assertIsSelected()
        page.onNodeWithText("Les arguments, face à face").assertIsDisplayed()
        bouton("L’essentiel").performClick()
        page.waitForIdle()
        bouton("L’essentiel").assertIsSelected()
    }

    @Test
    fun `la loi suivante suit l'ordre de la liste, puis reprend au debut`() {
        fun loi(uid: String, date: String, code: String) = FORMAT.decodeFromString<Scrutin>(scrutinJson(uid, date)).copy(categorie = code)
        val lois = listOf(loi("A", "2026-12-01", "etat"), loi("B", "2026-12-09", "sante"), loi("C", "2026-12-05", "sante"))
        val etat = EtatApp(charge = true, lois = listOf(LoiVotes("L1", "Loi", lois)))
        assertEquals("C", etat.suivante("B"))
        assertEquals("A", etat.suivante("C"))
        assertEquals("B", etat.suivante("A"))
        assertEquals("A", etat.copy(votes = mapOf("C" to Choix.POUR)).suivante("B"))
        assertEquals(null, etat.copy(votes = mapOf("A" to Choix.POUR, "C" to Choix.POUR)).suivante("B"))
    }

    @Test
    fun `la barre du bas mene aux cinq pages et dit combien de lois restent`() {
        var actif by mutableStateOf(0)
        page.setContent { BarreOnglets(actif, 12) { actif = it } }
        page.onNode(hasText("À voter") and hasContentDescription("À voter, 12")).assertIsSelected()
        for ((i, nom) in listOf("À voter", "Mes votes", "Bilan", "Direct", "Rechercher").withIndex()) {
            bouton(nom).performClick()
            assertEquals(i, actif)
            bouton(nom).assertIsSelected()
        }
    }

    @Test
    fun `les votes plus anciens que le dernier importe ne sont pas signales`() {
        val jour = scrutin.date
        val attente = mapOf("2020-01-01" to 40, jour to 2, "2099-01-01" to 3)
        assertEquals(5, vote.copy(attente = attente).nouveaux)
        assertEquals(45, EtatApp(charge = true, attente = attente).nouveaux) // première installation
        assertEquals(0, vote.nouveaux)
        assertEquals(setOf(jour, "2099-01-01"), vote.copy(attente = attente).joursNouveaux)
    }

    @Test
    fun `le calendrier n'importe que les jours coches`() {
        var importes: Set<String>? = null
        val attente = mapOf("2026-12-15" to 3, "2026-12-03" to 1, "2026-11-26" to 2)
        page.setContent { EcranCalendrier(EtatApp(charge = true, attente = attente), {}) { importes = it } }
        page.onNodeWithText("Ajouter").assertIsNotEnabled()
        page.onNodeWithText("Décembre 2026").assertExists()
        page.onNodeWithContentDescription("15/12/26 : 3 lois").performClick()
        page.onNodeWithContentDescription("03/12/26 : 1 loi").performClick()
        page.onNodeWithText("Ajouter 4 lois").assertExists()
        page.onNodeWithContentDescription("15/12/26 : 3 lois").performClick()
        page.onNodeWithText("Ajouter 1 loi").performClick()
        assertEquals(setOf("2026-12-03"), importes)
        page.onNodeWithText("Tout choisir").performClick()
        page.onNodeWithText("Ajouter 6 lois").performClick()
        assertEquals(attente.keys, importes)
    }

    @Test
    fun `les semaines vont du lundi au dimanche`() {
        val decembre = semaines(java.time.YearMonth.of(2026, 12))
        assertEquals(listOf(null, 1, 2, 3, 4, 5, 6), decembre.first().map { it?.dayOfMonth })
        assertEquals(listOf(28, 29, 30, 31, null, null, null), decembre.last().map { it?.dayOfMonth })
    }

    @Test
    fun `le lien du dossier se lit dans les parametres sans pouvoir etre change`() {
        page.setContent { EcranParametres(vote, onDisparus = {}, onRetour = {}) }
        compte("partis disparus", 0) // aucun parti n'a disparu
        page.onNodeWithText(LIEN_LECTURE).assertExists().assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
        assertEquals(HOTE_EUROPE, lireLien(LIEN_LECTURE).hote)
    }

    @Test
    fun `la liste cache les votes faits dans a voter`() {
        val autre = FORMAT.decodeFromString<Scrutin>(scrutinJson("VTANR5L17V2", titreSimple = "Déjà voté"))
        val etat = EtatApp(
            charge = true,
            lois = listOf(LoiVotes("L1", "Le logement", listOf(scrutin, autre))),
            votes = mapOf("VTANR5L17V2" to Choix.CONTRE),
        )
        var aVoter by mutableStateOf(true)
        page.setContent { if (aVoter) EcranAVoter(etat, {}) else EcranVotes(etat, {}) }
        compte("Titre simple VTANR5L17V10446", 1)
        compte("Déjà voté", 0)
        compte("1 loi vous attend", 1)
        compte("min de lecture", 1)
        aVoter = false
        compte("Titre simple VTANR5L17V10446", 0)
        compte("Déjà voté", 1)
        compte("Votre vote : contre", 1)
        page.onNode(hasText("Déjà voté") and hasStateDescription("Contre")).assertExists()
        compte("15/12/26", 1)
        for (secret in secrets) compte(secret, 0)
    }

    @Test
    fun `une liste vide propose la suite`() {
        val touches = mutableListOf<String>()
        val vide = EtatApp(charge = true)
        var etat by mutableStateOf(vide)
        page.setContent {
            EcranAVoter(etat, {}, { touches += "ajouter" }, { touches += "jours" }, { touches += "réessayer" }) { touches += "bilan" }
        }
        page.onNodeWithText("Réessayer").performClick()
        etat = vide.copy(attente = mapOf("2026-12-15" to 3))
        page.onNodeWithText("Tout ajouter").performClick()
        page.onNodeWithText("Choisir par date").performClick()
        etat = vote
        page.onNodeWithText("Voir mon bilan").performClick()
        etat = vote.copy(attente = mapOf("2099-01-01" to 1))
        compte("1 nouvelle loi", 1)
        page.onNodeWithText("Ajouter").performClick()
        etat = vote.copy(votes = emptyMap(), attente = mapOf("2099-01-01" to 2))
        compte("2 nouvelles lois", 1)
        page.onNodeWithText("Ajouter").performClick()
        assertEquals(listOf("réessayer", "ajouter", "jours", "bilan", "ajouter", "ajouter"), touches)
    }

    @Test
    fun `sans aucun vote fait, mes votes renvoie vers les lois a voter`() {
        var clic = false
        page.setContent { EcranVotes(vote.copy(votes = emptyMap()), {}) { clic = true } }
        page.onNodeWithText("Voir les lois à voter").performClick()
        assertEquals(true, clic)
    }

    @Test
    fun `les lois se rangent par categorie, de la plus recente a la plus ancienne, et se filtrent`() {
        fun vote(uid: String, date: String, code: String?) =
            FORMAT.decodeFromString<Scrutin>(scrutinJson(uid, date, titreSimple = "Texte $uid")).copy(categorie = code)
        val lois = listOf(
            LoiVotes("L1", "Loi une", listOf(vote("A", "2026-12-01", "etat"), vote("B", "2026-12-09", "sante"))),
            LoiVotes("L2", "Loi deux", listOf(vote("C", "2026-12-05", "sante"), vote("D", "2026-12-04", null))),
        )
        val votes = listOf("A", "B", "C", "D").associateWith { Choix.POUR }
        page.setContent { EcranVotes(EtatApp(charge = true, lois = lois, votes = votes), {}) }
        fun ordre() = listOf("A", "B", "C", "D").sortedBy { page.onNodeWithText("Texte $it").fetchSemanticsNode().positionInRoot.y }
        compte("Par date", 0)
        assertEquals(listOf("B", "C", "A", "D"), ordre())
        bouton("Santé 2").performClick()
        bouton("Santé 2").assertIsSelected()
        compte("Texte", 2)
        compte("Texte A", 0)
        bouton("Toutes 4").performScrollTo().performClick()
        compte("Texte", 4)
    }

    @Test
    fun `le tableau de bord donne taux et votes communs, et ouvre un groupe`() {
        var touche: String? = null
        page.setContent {
            EcranTableau(EtatApp(charge = true, votes = mapOf("V1" to Choix.POUR), groupes = groupes, accords = listOf(Accord("PO1", 2, 3))), onGroupe = { touche = it })
        }
        compte("D’après votre seul vote", 1)
        compte("67 %", 1)
        compte("Groupe Alpha", 1)
        compte("2 votes identiques sur 3", 1)
        page.onNodeWithText("Groupe Alpha").performClick()
        assertEquals("PO1", touche)
    }

    @Test
    fun `chaque categorie montre ses trois partis les plus proches, puis tous`() {
        val partis = listOf("Alpha", "Beta", "Gamma", "Delta").associateWith { GroupeEntite(organeRef = it, nom = it, sigle = it.take(3).uppercase(), couleur = "#00AAFF") }
        val vote = scrutin.copy(categorie = "sante", groupes = partis.keys.map { PositionGroupe(it, if (it == "Delta") "contre" else "pour", 1, 0, 0) })
        var touche: String? = null
        page.setContent {
            EcranDomaines(
                EtatApp(charge = true, lois = listOf(LoiVotes("L1", "Loi", listOf(vote))), votes = mapOf(vote.uid to Choix.POUR), groupes = partis),
                onGroupe = { touche = it }, onRetour = {},
            )
        }
        page.onNode(hasText("Santé") and hasText("1 · 100\u00A0%")).assertIsDisplayed()
        compte("Santé", 2)
        compte("Logement et transports", 0)
        page.onNodeWithContentDescription("Alpha : 100 %, 1 vote identique sur 1").assertExists()
        page.onNodeWithContentDescription("Delta : 0 %, 0 vote identique sur 1").assertDoesNotExist()
        page.onNodeWithText("Voir les 4 partis").performClick()
        page.onNodeWithContentDescription("Delta : 0 %, 0 vote identique sur 1").performClick()
        assertEquals("Delta", touche)
    }

    @Test
    fun `le bilan montre les trois partis les plus proches, les ex aequo, puis tous`() {
        val partis = (1..5).associate { "P$it" to GroupeEntite("P$it", "Parti $it", "P$it", "#00AAFF") }
        fun etat(vararg taux: Int) = EtatApp(
            charge = true, votes = mapOf("V1" to Choix.POUR), groupes = partis, accords = taux.mapIndexed { i, t -> Accord("P${i + 1}", t, 10) },
        )
        var montre by mutableStateOf(etat(9, 8, 7, 7, 2))
        var domaines = false
        page.setContent { EcranTableau(montre, {}, onDomaines = { domaines = true }) }
        compte("Parti ", 4)
        page.onNodeWithText("Voir les 5 partis").performClick()
        compte("Parti ", 5)
        page.onNodeWithText("Voir moins").performScrollTo().performClick()
        montre = etat(9, 8, 7, 6, 2)
        compte("Parti ", 3)
        page.onNodeWithText("Domaine par domaine").performClick()
        assertEquals(true, domaines)
    }

    @Test
    fun `les classements portent sur tous les votes, meme sans avoir vote`() {
        val touches = mutableListOf<String>()
        val sansVote = vote.copy(
            votes = emptyMap(), accords = emptyList(),
            statistiques = statistiques(listOf(scrutin), vote.deputes, emptySet()),
        )
        page.setContent { EcranTableau(sansVote, { touches += it }, { touches += it }) }
        compte("Votez une première fois", 1)
        page.onNodeWithText("Partis").performClick()
        compte("Groupe Alpha", 0)
        page.onNodeWithText("Votent-ils tous pareil ?").performClick()
        compte("Groupe Alpha", 1)
        compte("98 %", 1)
        compte("la majorité du parti, sur", 3)
        page.onNodeWithText("Députés").performClick()
        page.onNodeWithText("Abstentions et non-votes").performClick()
        compte("1 abstention ou non-vote sur 1", 2)
        page.onNodeWithText("Luc Absent").performClick()
        assertEquals(listOf("PA4"), touches)
    }

    @Test
    fun `un vote s'annule, et les debats ne s'ouvrent qu'apres le vote`() {
        var choix by mutableStateOf<Choix?>(null)
        var ouvert: Int? = null
        page.setContent {
            EcranVote(scrutin, "Le logement", groupes, choix, { choix = it }, {}, deputes, onAnnuler = { choix = null }, onDebat = { ouvert = it })
        }
        compte("Annuler mon vote", 0)
        bouton("Contre").performClick()
        page.onNodeWithText("Les débats et les vidéos").performScrollTo().performClick()
        page.onNodeWithText("01/12/26 · En commission, première lecture").assertExists()
        page.onNodeWithText("15/12/26 · Vote final").performScrollTo().performClick()
        assertEquals(1, ouvert)
        page.onNodeWithText("Modifier").performScrollTo().performClick()
        page.onNodeWithText("Annuler mon vote").performScrollTo().performClick()
        assertEquals(null, choix)
        for (secret in secrets) compte(secret, 0)
    }

    @Test
    fun `un debat introuvable se redemande`() {
        var essais = 0
        page.setContent {
            EcranDebat(Lecture.Echec("Pas de connexion."), "Titre", groupes, {}) { essais++ }
        }
        page.onNodeWithText("Pas de connexion.").assertExists()
        page.onNodeWithText("Réessayer").performClick()
        assertEquals(1, essais)
    }

    @Test
    fun `les credits menent a github et a buy me a coffee`() {
        val ouverts = mutableListOf<String>()
        val navigateur = object : androidx.compose.ui.platform.UriHandler {
            override fun openUri(uri: String) { ouverts += uri }
        }
        page.setContent {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalUriHandler provides navigateur) {
                Column {
                    BarreAccueil("Bilan", listOf("Sauvegarde" to {}, "Crédits" to { ouverts += "crédits" }))
                    EcranCredits {}
                }
            }
        }
        page.onNodeWithContentDescription("Menu").performClick()
        page.onNodeWithText("Sauvegarde").assertExists()
        page.onAllNodesWithText("Crédits").onLast().performClick()
        page.onNodeWithText("github.com/masktell").performClick()
        page.onNodeWithText("M’offrir un café avec Buy Me a Coffee").performClick()
        assertEquals(listOf("crédits", "https://github.com/masktell", "https://buymeacoffee.com/masktell"), ouverts)
    }

    @Test
    fun `un debat montre sa date, ses orateurs et leur groupe`() {
        page.setContent { EcranDebat(Lecture.Pret(FORMAT.decodeFromString<Transcription>(DEBAT_JSON)), "Titre", groupes, {}) }
        compte("En commission, première lecture · 01/12/26", 1)
        compte("Mme la présidente", 1)
        compte("n’est pas adopté", 1)
        compte("Jean Dupont", 1)
        compte("ALPHA", 1)
    }

    @Test
    fun `le texte de loi s'affiche en entier, et mene a un article`() {
        page.setContent { EcranTexte(Lecture.Pret(FORMAT.decodeFromString<TexteLoi>(TEXTE_JSON)), {}) }
        for (attendu in listOf("Proposition de loi sur les villages", "TITRE Ier", "Article 1er", "Le délai est de dix ans.", "Article 2", "(Supprimé)"))
            compte(attendu, 1)
        page.onNodeWithText("Aller à un article ▾").performClick()
        compte("Article 2", 2)
        page.onAllNodesWithText("Article 2").onLast().performClick()
        compte("Article 2", 1)
    }

    @Test
    fun `sans vote pour ou contre, le bilan dit pourquoi il est vide`() {
        page.setContent { EcranTableau(EtatApp(charge = true, votes = mapOf("V1" to Choix.ABSTENTION), groupes = groupes), onGroupe = {}) }
        compte("Vous vous êtes abstenu à chaque fois", 1)
        compte("%", 0)
    }

    @Test
    fun `la page Direct montre ce qui est filme, puis ce qui est annonce`() {
        val hemicycle = Diffusion(36, "Séance dans l’hémicycle", 540, "Questions au Gouvernement", listOf("Un sujet"))
        val soir = Diffusion(36, "Séance dans l’hémicycle", 1290, null, listOf("Un", "Deux", "Trois", "Quatre"))
        var lecture: Lecture<Direct> by mutableStateOf(Lecture.Pret(Direct(listOf(hemicycle), listOf(soir))))
        var regarde = 0
        page.setContent { EcranDirect(lecture, { regarde = it }) {} }
        compte("Questions au Gouvernement", 1)
        compte("21 h 30", 1)
        compte("Et 1 autre sujet.", 1)
        page.onNodeWithText("▶ Regarder").performClick()
        assertEquals(36, regarde)
        lecture = Lecture.Pret(Direct(emptyList(), emptyList(), listOf(Seance(LocalDate.of(2027, 1, 5), LocalTime.of(15, 0), listOf("Un débat")))))
        compte("Pas de direct en ce moment", 1)
        compte("Mardi 05/01/27 à 15 h 00", 1)
        compte("Regarder", 0)
    }

    @Test
    fun `la video d'un direct reste ouverte quand il se termine`() {
        val d = Diffusion(36, "Séance dans l’hémicycle", 540, null, listOf("Un sujet"), LocalDate.of(2026, 12, 16))
        var lecture: Lecture<Direct> by mutableStateOf(Lecture.Pret(Direct(emptyList(), emptyList())))
        var video = ""
        page.setContent { EcranDiffusion(36, lecture, {}, {}) { adresse, _, _, _ -> video = adresse } }
        compte("Ce direct est terminé.", 1)
        assertEquals("", video)
        lecture = Lecture.Pret(Direct(listOf(d), emptyList()))
        compte("Un sujet", 1)
        compte("Prévu le 16/12/26 à 9 h 00", 1)
        assertEquals("https://videos.assemblee-nationale.fr/live/live36/playlist36.m3u8", video)
        lecture = Lecture.Pret(Direct(emptyList(), emptyList()))
        compte("Ce direct vient de se terminer.", 1)
        compte("Un sujet", 1)
    }

    @Test
    fun `la page d'un groupe montre les votes communs puis les opposes`() {
        val autre = FORMAT.decodeFromString<Scrutin>(scrutinJson("VTANR5L17V2", titreSimple = "Vote opposé")).copy(categorie = "sante")
        val etat = EtatApp(
            charge = true, groupes = groupes, lois = listOf(LoiVotes("L1", "Le logement", listOf(autre, scrutin.copy(categorie = "sante")))),
            votes = mapOf("VTANR5L17V10446" to Choix.POUR, "VTANR5L17V2" to Choix.CONTRE),
        )
        var ouvert: String? = null
        page.setContent { EcranGroupe("PO1", etat, onOuvrir = { ouvert = it }, onRetour = {}) }
        compte("Groupe Alpha", 1)
        compte("50 %", 1)
        compte("Vote opposé", 0)
        compte("Titre simple", 0)
        page.onNodeWithText("Même choix que vous").performClick()
        page.onNodeWithText("Choix différent").performClick()
        compte("Vous :", 0)
        page.onNode(hasText("Santé") and hasText("1 identique, 1 différent")).assertExists()
        page.onNode(hasText("Vote opposé") and hasStateDescription("Pour")).assertExists()
        val communs = page.onNodeWithText("Titre simple VTANR5L17V10446").fetchSemanticsNode().positionInRoot.y
        val opposes = page.onNodeWithText("Vote opposé").fetchSemanticsNode().positionInRoot.y
        assertEquals(true, communs < opposes)
        page.onNodeWithText("Vote opposé").performClick()
        assertEquals("VTANR5L17V2", ouvert)
    }

    @Test
    fun `la page d'un depute donne ses statistiques et ses votes replies`() {
        page.setContent { EcranDepute("PA4", vote, onOuvrir = {}, onRetour = {}, chargerPhoto = { null }) }
        compte("Luc Absent", 1)
        page.onNode(hasContentDescription("Photo", substring = true)).assertDoesNotExist() // introuvable : rien ne manque
        page.onNode(hasContentDescription("Abstention / non-vote : 1")).assertExists()
        page.onNode(hasContentDescription("Votes au total : 1")).assertExists()
        for (choix in listOf("Pour", "Contre")) page.onNode(hasContentDescription("$choix : ", substring = true)).assertDoesNotExist()
        compte("Titre simple", 0)
        val menu = hasText("Choix différent") and hasStateDescription("Fermé")
        page.onNode(hasScrollAction()).performScrollToNode(menu)
        page.onNode(menu).performClick()
        compte("Titre simple", 1)
    }

    @Test
    fun `la page d'un parti place ses membres, celle d'un depute son siege`() {
        var parti by mutableStateOf(true)
        page.setContent {
            if (parti) EcranGroupe("PO1", vote, {}, {}) else EcranDepute("PA1", vote, {}, {}, chargerPhoto = { null })
        }
        page.onNode(hasContentDescription("les sièges des députés du parti", substring = true)).assertExists()
        compte("Touchez un siège en couleur", 1)
        parti = false
        page.onNode(hasContentDescription("le siège n° 331", substring = true)).assertExists()
        compte("Siège n°\u00A0331", 1)
    }

    @Test
    fun `un depute qui ne siege plus n'a pas d'hemicycle`() {
        val parti = vote.copy(annuaire = vote.annuaire.map { it.copy(siege = null) })
        page.setContent { EcranDepute("PA1", parti, {}, {}, chargerPhoto = { null }) }
        compte("Ana Élan", 1)
        page.onNode(hasContentDescription("Hémicycle", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `la photo officielle s'affiche sur la page du depute`() {
        val image = java.io.ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
                .compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val demandes = mutableListOf<String>()
        page.setContent { EcranDepute("PA1", vote, {}, {}, chargerPhoto = { demandes += it; image }) }
        page.waitUntil(5_000) { page.onAllNodes(hasContentDescription("Photo de Ana Élan")).fetchSemanticsNodes().size == 1 }
        assertEquals(listOf("https://www.assemblee-nationale.fr/dyn/static/tribun/17/photos/carre/1.jpg"), demandes)
    }

    @Test
    fun `seul un identifiant de depute donne une adresse de photo`() {
        for (id in listOf("PO1", "PA", "PA1/../x", "")) assertEquals(null, adressePhoto(id))
    }

    @Test
    fun `la recherche trouve lois, partis et deputes`() {
        val touches = mutableListOf<String>()
        page.setContent { EcranRecherche(vote, onGroupe = { touches += it }, onDepute = { touches += it }) { touches += it } }
        compte("Groupe Alpha", 1)
        compte("Ana Élan", 0)
        page.onNode(hasSetTextAction()).performTextInput("elan")
        compte("Groupe Alpha", 0)
        page.onNodeWithText("Ana Élan").performClick()
        page.onNode(hasSetTextAction()).performTextInput(" zzz")
        compte("Aucun résultat", 1)
        page.onNodeWithText("Effacer").performClick()
        page.onNode(hasSetTextAction()).performTextInput("vtanr5")
        page.onNodeWithText("Titre simple VTANR5L17V10446").performClick()
        assertEquals(listOf("PA1", "VTANR5L17V10446"), touches)
    }

    @Test
    fun `un parti disparu ne revient dans les listes que si la case est cochee`() {
        val disparu = vote.copy(groupes = groupes + ("PO1" to groupes.getValue("PO1").copy(disparu = true)))
        var etat by mutableStateOf(disparu)
        page.setContent {
            Column {
                Box(Modifier.weight(1f)) { EcranParametres(etat, onDisparus = { etat = etat.copy(disparusVisibles = it) }) {} }
                Box(Modifier.weight(1f)) { EcranRecherche(etat, {}, {}) }
            }
        }
        compte("Groupe Alpha", 0)
        compte("Groupe Bêta", 1)
        page.onNodeWithText("Afficher les partis disparus").performScrollTo().performClick()
        compte("Groupe Alpha", 1)
        page.onNodeWithText("Afficher les partis disparus").performScrollTo().performClick()
        compte("Groupe Alpha", 0)
    }

    @Test
    fun `la case des notifications se coche dans les parametres`() {
        var annonces by mutableStateOf(false)
        page.setContent { EcranParametres(vote, onDisparus = {}, annonces = annonces, onAnnonces = { annonces = it }) {} }
        page.onNodeWithText("M’avertir des nouveaux votes").performClick()
        assertEquals(true, annonces)
    }

    @Test
    fun `les notifications sont expliquees avant la question d'Android`() {
        var suite = false
        page.setContent { EcranNotifications { suite = true } }
        page.onNodeWithText("uniquement à vous avertir de l’arrivée d’un nouveau vote, soit 2 à 3 fois par semaine", substring = true).assertIsDisplayed()
        page.onNodeWithText("Continuer").performClick()
        assertEquals(true, suite)
    }

    @Test
    fun `une egalite dans un parti n'est pas comptee avec ses abstentions`() {
        val egalite = scrutin.copy(groupes = listOf(PositionGroupe("PO1", null, 2, 2, 0)))
        page.setContent { EcranGroupe("PO1", vote.copy(lois = listOf(LoiVotes("L1", "Le logement", listOf(egalite)))), {}, {}) }
        page.onNode(hasContentDescription("Abstention / non-vote : 0")).assertExists()
        page.onNode(hasContentDescription("Votes au total : 1")).assertExists()
        page.onNode(hasScrollAction()).performScrollToNode(hasText("Choix différent"))
        page.onNodeWithText("Choix différent").performClick()
        page.onNode(hasScrollAction()).performScrollToNode(hasText("Titre simple", substring = true))
        page.onNode(hasText("Titre simple", substring = true) and hasStateDescription("Égalité")).assertExists()
    }

    @Test
    fun `mes votes se cherchent par titre ou par date`() {
        val ancien = FORMAT.decodeFromString<Scrutin>(scrutinJson("V2", titreSimple = "Aider les écoles")).copy(date = "2025-03-09")
        val etat = vote.copy(
            lois = vote.lois + LoiVotes("L2", "Loi scolaire", listOf(ancien)), votes = vote.votes + ("V2" to Choix.CONTRE),
        )
        page.setContent { EcranVotes(etat, {}) }
        compte("Titre simple", 1)
        for (saisie in listOf("ecoles", "scolaire", "09/03/25")) {
            page.onNode(hasSetTextAction()).performTextInput(saisie)
            compte("Aider les écoles", 1)
            compte("Titre simple", 0)
            page.onNodeWithText("Effacer").performClick()
        }
        page.onNode(hasSetTextAction()).performTextInput("zzz")
        compte("Aucun vote trouvé.", 1)
        page.onNodeWithText("Effacer").performClick()
        compte("Titre simple", 1)
    }

    @Test
    fun `la salle en fond se coupe dans les parametres`() {
        var salle by mutableStateOf(true)
        page.setContent { EcranParametres(vote, onDisparus = {}, salle = salle, onSalle = { salle = it }) {} }
        page.onNodeWithText("Salle en fond").performClick()
        assertEquals(false, salle)
    }

    @Test
    fun `l'apparence est sombre au depart, et change des qu'on la choisit`() {
        page.setContent { ThemeSiege578 { EcranParametres(vote, onDisparus = {}, onModeClair = { modeClair = it }) {} } }
        bouton("Sombre").assertIsSelected()
        bouton("Clair").performClick().assertIsSelected()
        assertEquals(true, modeClair)
        bouton("Sombre").performClick().assertIsSelected()
        assertEquals(false, modeClair)
    }

    @Test
    fun `les classements se disent generaux`() {
        val general = vote.copy(statistiques = statistiques(vote.scrutins, vote.deputes, emptySet()))
        page.setContent { EcranTableau(general, {}) }
        page.onNodeWithText("Partis").performClick()
        compte("Statistiques générales", 1)
        page.onNodeWithText("Députés").performClick()
        compte("Vos votes personnels ne comptent pas ici", 1)
    }

    @Test
    fun `l'etoile garde un vote en favori, et un bouton ne montre que les favoris`() {
        val autre = FORMAT.decodeFromString<Scrutin>(scrutinJson("VTANR5L17V2", titreSimple = "Autre loi"))
        var etat by mutableStateOf(vote.copy(
            lois = listOf(LoiVotes("L1", "Le logement", listOf(scrutin, autre))),
            votes = mapOf("VTANR5L17V10446" to Choix.POUR, "VTANR5L17V2" to Choix.CONTRE),
        ))
        var ouvert = false
        page.setContent {
            EcranVotes(etat, { ouvert = true }, { uid, favori -> etat = etat.copy(favoris = if (favori) etat.favoris + uid else etat.favoris - uid) })
        }
        compte("Favoris", 0)
        page.onAllNodes(hasContentDescription("Favori")).onLast().performClick()
        assertEquals(1, etat.favoris.size)
        assertEquals(false, ouvert)
        bouton("Favoris 1").performClick()
        page.onAllNodes(hasContentDescription("Favori")).assertCountEquals(1)
        page.onNode(hasContentDescription("Favori")).performClick() // plus aucun favori : toutes les lois reviennent
        page.onAllNodes(hasContentDescription("Favori")).assertCountEquals(2)
        compte("Favoris", 0)
    }

    @Test
    fun `l'etoile n'est sur la page d'une loi qu'apres le vote`() {
        var choix by mutableStateOf<Choix?>(null)
        var favori by mutableStateOf(false)
        page.setContent { EcranVote(scrutin, "Le logement", groupes, choix, {}, {}, favori = favori, onFavori = { favori = it }) }
        page.onNodeWithContentDescription("Favori").assertDoesNotExist()
        choix = Choix.POUR
        page.onNodeWithContentDescription("Favori").performClick()
        assertEquals(true, favori)
    }

    @Test
    fun `le tutoriel se lit etape par etape, ou se passe`() {
        var fins = 0
        page.setContent { EcranTutoriel { fins++ } }
        page.onNodeWithText("Bienvenue dans Siège 578").assertIsDisplayed()
        page.onNodeWithText("Passer").performClick()
        assertEquals(1, fins)
        page.onNodeWithText("Suivant").performClick()
        page.onNodeWithText("Choisissez une loi").assertIsDisplayed()
        page.onNodeWithText("Précédent").performClick()
        page.onNodeWithText("Bienvenue dans Siège 578").assertIsDisplayed()
        repeat(4) { page.onNodeWithText("Suivant").performClick() }
        compte("Passer", 0)
        page.onNodeWithText("Commencer").performClick()
        assertEquals(2, fins)
    }

    @Test
    fun `l'aide ouvre ses reponses`() {
        page.setContent { EcranAide {} }
        compte("restent sur ce téléphone", 0)
        page.onNodeWithText("Qui voit mes votes\u00A0?").performScrollTo().performClick()
        compte("restent sur ce téléphone", 1)
    }

    @Test
    fun `la recherche marche avant tout vote`() {
        page.setContent { EcranRecherche(vote.copy(votes = emptyMap(), accords = emptyList()), {}, {}) }
        compte("Groupe Alpha", 1)
    }

    @Test
    fun `la page d'un depute compte un texte a voter sans dire son choix`() {
        page.setContent { EcranDepute("PA1", vote.copy(votes = emptyMap()), {}, {}, chargerPhoto = { null }) }
        page.onNode(hasContentDescription("Votes au total : 1")).assertExists()
        compte("d’accord avec vous", 0)
        compte("Accord avec vous", 0)
        compte("Ses votes en général", 1)
        compte("Vos votes personnels ne comptent pas ici", 1)
        page.onNodeWithText("Pas encore votés par vous").performClick()
        page.onNode(hasText("Titre simple", substring = true) and hasStateDescription("À voter")).assertExists()
    }

    @Test
    fun `chaque siege du plan officiel a une place dans le dessin`() {
        val sieges = lireSieges(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        assertEquals(582, sieges.size)
        assertEquals(true, sieges.values.all { it.x in 0f..LARGEUR_PLAN && it.y in 0f..HAUTEUR_PLAN })
    }

    @Test
    fun `le bandeau de nouvelle version ouvre le telechargement`() {
        val ouverts = mutableListOf<String>()
        val navigateur = object : UriHandler { override fun openUri(uri: String) { ouverts += uri } }
        page.setContent { CompositionLocalProvider(LocalUriHandler provides navigateur) { BandeauVersion("3.1") } }
        page.onNodeWithText("Nouvelle version 3.1 disponible").assertIsDisplayed()
        page.onNodeWithText("Télécharger").performClick()
        assertEquals(listOf(LIEN_APK), ouverts)
    }

    @Test
    fun `la video d'un debat s'ouvre a son debut, puis a l'instant touche`() {
        val sauts = mutableListOf<Int>()
        val paroles = listOf(Parole("Article 1er", titre = 1), Parole("Merci.", 0, debut = 920), Parole("Non.", 1, debut = 3907), Parole("Si.", 0))
        val debat = Transcription("Vote final", "2026-12-15", listOf(Orateur("Mme A"), Orateur("M. B")), paroles, "https://v/master.m3u8")
        var lu by mutableStateOf(debat)
        page.setContent {
            EcranDebat(Lecture.Pret(lu), "Titre", groupes, {}, { _, saut, _, _, _ -> androidx.compose.runtime.LaunchedEffect(saut) { sauts += saut.seconde } })
        }
        compte("▶", 3) // le bouton et deux prises de parole
        page.onNodeWithText("▶ Voir la vidéo de ce débat").performClick()
        page.onNodeWithText("▶ 1:05:07").performClick()
        page.waitForIdle()
        assertEquals(listOf(920, 3907), sauts)
        page.onNodeWithText("Fermer la vidéo").performClick()
        compte("Voir la vidéo", 1)
        lu = debat.copy(video = null)
        compte("▶", 0)
    }
}
