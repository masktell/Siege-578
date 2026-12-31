package fr.siege578.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.siege578.R
import kotlinx.coroutines.launch

/** `icone` nulle : le logo. */
private class Etape(@DrawableRes val icone: Int?, val titre: String, val points: List<String>, val legende: Boolean = false)

private val ETAPES = listOf(
    Etape(
        null, "Bienvenue dans Siège 578",
        listOf("Votez les lois comme si vous étiez député.", "Découvrez ensuite quels partis et quels députés votent comme vous."),
    ),
    Etape(
        R.drawable.icone_urne, "Choisissez une loi",
        listOf(
            "La page «\u00A0À voter\u00A0» liste les lois qui vous attendent.",
            "Une nouvelle loi s’annonce en haut de cette page\u00A0: touchez «\u00A0Ajouter\u00A0».",
        ),
    ),
    Etape(
        R.drawable.icone_coche, "Lisez, puis votez",
        listOf(
            "Le résultat reste caché jusqu’à votre vote, pour ne pas vous influencer.",
            "Après, vous voyez qui a voté quoi, dans l’hémicycle.",
            "Vos lois votées sont dans «\u00A0Mes votes\u00A0». Vous pouvez y changer d’avis, et garder vos favoris avec l’étoile.",
        ),
        legende = true,
    ),
    Etape(
        R.drawable.icone_bilan, "Situez-vous",
        listOf(
            "«\u00A0Bilan\u00A0» montre les partis et les députés les plus proches de vous.",
            "Seuls vos votes pour et contre comptent, pas vos abstentions.",
            "Il faut une vingtaine de votes pour un résultat fiable.",
        ),
    ),
    Etape(
        R.drawable.icone_loupe, "Allez plus loin",
        listOf(
            "«\u00A0Direct\u00A0» montre ce que l’Assemblée filme en ce moment.",
            "«\u00A0Rechercher\u00A0» trouve une loi, un parti ou un député.",
            "Vos votes restent sur ce téléphone.",
            "Pour revoir ce tutoriel\u00A0: le menu en haut à droite, puis «\u00A0Paramètres\u00A0».",
        ),
    ),
)

/** Une étape par page, que l'on fait défiler du doigt ou avec les boutons. */
@Composable
fun EcranTutoriel(onFini: () -> Unit) {
    val pages = rememberPagerState { ETAPES.size }
    val portee = rememberCoroutineScope()
    val aller = { etape: Int -> portee.launch { pages.animateScrollToPage(etape) }; Unit }
    // La page visée : deux appuis rapides avancent de deux étapes.
    val etape = pages.targetPage
    val derniere = etape == ETAPES.lastIndex
    BackHandler { if (etape > 0) aller(etape - 1) else onFini() }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
            if (!derniere) TextButton(onFini, Modifier.heightIn(min = 48.dp)) { Text("Passer") }
        }
        HorizontalPager(pages, Modifier.weight(1f)) { PageEtape(ETAPES[it]) }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 16.dp).clearAndSetSemantics { contentDescription = "Étape ${etape + 1} sur ${ETAPES.size}" },
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            for (i in ETAPES.indices) Box(
                Modifier.size(9.dp).clip(CircleShape)
                    .background(if (i == etape) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (etape > 0) TextButton({ aller(etape - 1) }, Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Précédent") }
            Button({ if (derniere) onFini() else aller(etape + 1) }, Modifier.weight(1f).heightIn(min = 52.dp)) {
                Text(if (derniere) "Commencer" else "Suivant")
            }
        }
    }
}

private val NOTIFICATIONS = Etape(
    R.drawable.icone_cloche, "Être averti des nouveaux votes",
    listOf(
        "Votre téléphone va vous demander d’autoriser les notifications.",
        "Elles servent uniquement à vous avertir de l’arrivée d’un nouveau vote, soit 2 à 3 fois par semaine. Rien d’autre.",
        "Vous pourrez changer d’avis dans les paramètres.",
    ),
)

/** Juste avant la question d'Android : à quoi servent les notifications. */
@Composable
fun EcranNotifications(onContinuer: () -> Unit) = Column(Modifier.fillMaxSize().safeDrawingPadding()) {
    Box(Modifier.weight(1f)) { PageEtape(NOTIFICATIONS) }
    Button(onContinuer, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp).heightIn(min = 52.dp)) { Text("Continuer") }
}

@Composable
private fun PageEtape(etape: Etape) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    if (etape.icone == null) Logo(112.dp)
    else Box(
        Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer)
            .border(1.dp, MaterialTheme.colorScheme.primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(etape.icone), contentDescription = null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary) }
    Text(
        etape.titre, Modifier.padding(vertical = 8.dp).semantics { heading() }, textAlign = TextAlign.Center,
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
    )
    if (etape.legende) Legende()
    for (point in etape.points) Text(
        point, Modifier.fillMaxWidth().panneau().padding(16.dp), style = MaterialTheme.typography.bodyLarge,
    )
}
