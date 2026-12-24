package fr.siege578.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.siege578.donnees.BlocLoi
import fr.siege578.donnees.TexteLoi
import kotlinx.coroutines.launch

private val ENCRE = Color(0xFF111111)
private val CORPS = TextStyle(
    color = ENCRE, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 26.sp, lineBreak = LineBreak.Paragraph, hyphens = Hyphens.Auto,
)

/** Le texte de loi complet, présenté comme un document imprimé : noir sur une page blanche. */
@Composable
fun EcranTexte(lecture: Lecture<TexteLoi>, onRetour: () -> Unit, onReessayer: () -> Unit = {}) = Column(Modifier.fillMaxSize()) {
    if (lecture !is Lecture.Pret) {
        Retour(onRetour)
        contenuLu(lecture, "Téléchargement du texte de loi…", onReessayer)
        return@Column
    }
    val loi = lecture.contenu
    val liste = rememberLazyListState()
    val portee = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth()) {
        Retour(onRetour)
        Spacer(Modifier.weight(1f))
        // La place de chaque article dans la page, après le titre.
        val articles = remember(loi) { loi.blocs.withIndex().filter { it.value.t == "article" } }
        if (articles.size > 1) Sommaire(articles) { place -> portee.launch { liste.scrollToItem(place + 1) } }
    }
    SelectionContainer(Modifier.fillMaxSize().background(Color.White)) {
        LazyColumn(Modifier.fillMaxSize(), liste, contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 56.dp)) {
            item { Titre(loi.titre) }
            itemsIndexed(loi.blocs) { _, bloc -> LigneLoi(bloc) }
        }
    }
}

@Composable
private fun Sommaire(articles: List<IndexedValue<BlocLoi>>, onAller: (Int) -> Unit) = Box {
    var ouvert by remember { mutableStateOf(false) }
    TextButton({ ouvert = true }, Modifier.padding(end = 4.dp)) { Text("Aller à un article ▾") }
    DropdownMenu(ouvert, { ouvert = false }, Modifier.heightIn(max = 420.dp)) {
        for ((place, article) in articles) DropdownMenuItem({ Text(article.x) }, { ouvert = false; onAller(place) })
    }
}

@Composable
private fun Titre(titre: String) = Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
    Text(
        titre.replaceFirstChar { it.uppercase() }, Modifier.fillMaxWidth().semantics { heading() }, textAlign = TextAlign.Center,
        style = CORPS.copy(fontSize = 22.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold, hyphens = Hyphens.None, lineBreak = LineBreak.Heading),
    )
    HorizontalDivider(Modifier.padding(top = 20.dp), color = ENCRE)
}

@Composable
private fun LigneLoi(bloc: BlocLoi) = when (bloc.t) {
    "division" -> Text(
        bloc.x, Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 4.dp).semantics { heading() }, textAlign = TextAlign.Center,
        style = CORPS.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold, hyphens = Hyphens.None),
    )
    "article" -> Text(
        bloc.x, Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 10.dp).semantics { heading() }, textAlign = TextAlign.Center,
        style = CORPS.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold, hyphens = Hyphens.None),
    )
    "mention" -> Text(
        bloc.x, Modifier.fillMaxWidth().padding(bottom = 10.dp), textAlign = TextAlign.Center, style = CORPS.copy(fontStyle = FontStyle.Italic),
    )
    else -> Text(bloc.x, Modifier.fillMaxWidth().padding(bottom = 12.dp), textAlign = TextAlign.Justify, style = CORPS)
}
