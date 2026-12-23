package fr.siege578.domaine

import fr.siege578.donnees.Scrutin
import kotlin.math.roundToInt

/** `nombre` sur `total` ; le total n'est jamais nul. */
data class Part(val nombre: Int, val total: Int) {
    val taux: Int get() = (100.0 * nombre / total).roundToInt()
}

/** Une ligne d'un classement. `groupe` : celui du député, ou le groupe lui-même. */
data class Rang(val id: String, val nom: String?, val groupe: String?, val part: Part)

/** Classements sur tous les scrutins reçus, que l'utilisateur y ait voté ou non. */
data class Statistiques(
    val scrutins: Int = 0,
    val participationGroupes: List<Rang> = emptyList(),
    val abstentionsGroupes: List<Rang> = emptyList(),
    val cohesionGroupes: List<Rang> = emptyList(),
    val abstentionsDeputes: List<Rang> = emptyList(),
    val differentsDeputes: List<Rang> = emptyList(),
    val nonVotantsDeputes: List<Rang> = emptyList(),
)

private class Ligne(val depute: String, val groupe: String?, val vote: String?, val position: String?)

/**
 * `sansConsigne` : les non-inscrits, qui ne forment pas un groupe ; ni cohésion, ni écart avec lui.
 * Un scrutin dont le vote des députés n'est pas encore reçu ne compte pas.
 */
fun statistiques(scrutins: List<Scrutin>, details: Details, sansConsigne: Set<String>): Statistiques {
    val connus = scrutins.filter { it.uid in details }
    val personnes = annuaire(connus, details).associateBy { it.id }
    val lignes = connus.flatMap { s ->
        val positions = s.groupes.associate { it.organeRef to it.position }
        details.getValue(s.uid)
            // Qui préside ne peut pas voter : ce n'est pas un vote manqué.
            .filter { it.cause == null || it.vote != null }
            .map { Ligne(it.id, it.groupe, it.vote, positions[it.groupe].takeIf { _ -> it.groupe !in sansConsigne }) }
    }
    val decomptes = connus.flatMap { it.groupes }.groupBy { it.organeRef }

    fun groupes(part: (String) -> Part?) = decomptes.keys
        .mapNotNull { ref -> part(ref)?.let { Rang(ref, null, ref, it) } }
        .sortedWith(compareByDescending<Rang> { it.part.nombre.toDouble() / it.part.total }.thenBy { it.id })

    val parGroupe = lignes.groupBy { it.groupe }
    val parDepute = lignes.groupBy { it.depute }

    /**
     * Seuls les députés concernés, du plus au moins, puis par ordre de l'annuaire.
     * Le total est partout le même : les scrutins où le député pouvait voter.
     */
    fun deputes(compter: (Ligne) -> Boolean) = personnes.values.mapNotNull { d ->
        val possibles = parDepute[d.id].orEmpty()
        val nombre = possibles.count(compter)
        if (nombre == 0) null else Rang(d.id, d.nom, d.groupe, Part(nombre, possibles.size))
    }.sortedWith(compareByDescending<Rang> { it.part.nombre }.thenBy { it.part.total })

    return Statistiques(
        scrutins = connus.size,
        participationGroupes = groupes { ref -> parGroupe[ref]?.let { l -> part(l.count { it.vote != null }, l.size) } },
        abstentionsGroupes = groupes { ref ->
            val d = decomptes.getValue(ref)
            part(d.sumOf { it.abstentions }, d.sumOf { it.pour + it.contre + it.abstentions })
        },
        cohesionGroupes = groupes { ref ->
            val d = decomptes.getValue(ref)
            if (ref in sansConsigne) null
            else part(d.sumOf { maxOf(it.pour, it.contre, it.abstentions) }, d.sumOf { it.pour + it.contre + it.abstentions })
        },
        abstentionsDeputes = deputes { it.vote == "abstention" },
        differentsDeputes = deputes { it.vote != null && it.position != null && it.vote != it.position },
        nonVotantsDeputes = deputes { it.vote == null },
    )
}

private fun part(nombre: Int, total: Int): Part? = if (total == 0) null else Part(nombre, total)
