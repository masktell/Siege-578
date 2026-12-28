package fr.siege578.domaine

import fr.siege578.donnees.Choix
import fr.siege578.donnees.VoteEntite
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

class ErreurImport : Exception("Ce fichier n’est pas un export de vos votes, ou il est abîmé. Rien n’a été changé.")

private const val NOM_FORMAT = "siege578-votes"
private const val VERSION = 1
private val UID = Regex("[A-Z0-9]+")
private val JSON = Json { prettyPrint = true }

@Serializable
private data class Export(val format: String, val version: Int, val votes: List<VoteExporte>)

@Serializable
private data class VoteExporte(val scrutin: String, val choix: String, val date: String, val favori: Boolean = false)

fun exporter(votes: List<VoteEntite>): String =
    JSON.encodeToString(Export(NOM_FORMAT, VERSION, votes.map { VoteExporte(it.scrutinUid, it.choix, it.date, it.favori) }))

/** Tous les votes du fichier, ou `ErreurImport` au moindre défaut. */
fun importer(texte: String): List<VoteEntite> {
    val export = try {
        JSON.decodeFromString<Export>(texte)
    } catch (_: IllegalArgumentException) {
        throw ErreurImport()
    }
    val valide = export.format == NOM_FORMAT && export.version == VERSION &&
        export.votes.all { UID.matches(it.scrutin) && Choix.deCode(it.choix) != null && estUneDate(it.date) } &&
        export.votes.distinctBy { it.scrutin }.size == export.votes.size
    if (!valide) throw ErreurImport()
    return export.votes.map { VoteEntite(it.scrutin, it.choix, it.date, it.favori) }
}

private fun estUneDate(texte: String) = try {
    LocalDate.parse(texte)
    true
} catch (_: DateTimeParseException) {
    false
}
