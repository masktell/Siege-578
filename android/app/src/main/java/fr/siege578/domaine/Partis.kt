package fr.siege578.domaine

import fr.siege578.donnees.GroupeEntite
import fr.siege578.donnees.Scrutin
import fr.siege578.donnees.VoteDepute

/** Réunit un parti qui a changé de nom : tous ses votes portent sur le parti actuel. */
class Partis(connus: List<GroupeEntite>) {
    private val parRef = connus.associateBy { it.organeRef }
    private val suites = connus.mapNotNull { g -> g.suite?.takeIf { it in parRef }?.let { g.organeRef to it } }.toMap()

    /** Un ancien identifiant mène au parti actuel. */
    val groupes: Map<String, GroupeEntite> = parRef.mapValues { (ref, g) -> parRef[suites[ref]] ?: g }

    fun actuel(s: Scrutin): Scrutin =
        if (s.groupes.none { it.organeRef in suites }) s
        else s.copy(groupes = s.groupes.map { g -> suites[g.organeRef]?.let { g.copy(organeRef = it) } ?: g })

    fun actuels(deputes: List<VoteDepute>): List<VoteDepute> =
        if (deputes.none { it.groupe in suites }) deputes
        else deputes.map { d -> suites[d.groupe]?.let { d.copy(groupe = it) } ?: d }
}
