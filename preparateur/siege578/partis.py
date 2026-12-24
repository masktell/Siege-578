"""Suivi des groupes politiques : l'Assemblée donne un nouvel identifiant à un groupe qui change de nom."""
from __future__ import annotations

from .modeles import Depute, VotesDeputes


def successeurs(votes: list[VotesDeputes], deputes: dict[str, Depute]) -> dict[str, str]:
    """Groupe disparu -> groupe actuel qui le continue. `votes` : tous les scrutins, du plus ancien au plus récent.

    Un groupe en continue un autre s'il apparaît après son dernier vote et si plus de la moitié des membres de
    chacun ont appartenu aux deux. Un groupe n'a donc jamais deux prédécesseurs dans un même scrutin.
    """
    premier: dict[str, int] = {}
    dernier: dict[str, int] = {}
    membres: dict[str, set[str]] = {}
    for rang, v in enumerate(votes):
        for acteur, voix in v.voix.items():
            premier.setdefault(voix.organe_ref, rang)
            dernier[voix.organe_ref] = rang
            membres.setdefault(voix.organe_ref, set()).add(acteur)
    for acteur, d in deputes.items():  # tous n'ont pas encore voté dans un groupe tout récent
        if d.organe_ref in membres:
            membres[d.organe_ref].add(acteur)

    suite: dict[str, str] = {}
    for ancien in membres:
        suivants = [
            g for g in membres
            if premier[g] > dernier[ancien] and 2 * len(membres[g] & membres[ancien]) > max(len(membres[g]), len(membres[ancien]))
        ]
        if suivants:
            suite[ancien] = min(suivants, key=premier.__getitem__)

    def actuel(ref: str) -> str:
        while ref in suite:  # chaque pas avance dans le temps : la boucle finit
            ref = suite[ref]
        return ref

    return {ancien: actuel(ancien) for ancien in suite}
