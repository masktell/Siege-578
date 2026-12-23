import logging
from datetime import date

from siege578.debats import Passage, bornes, extraire_passage
from siege578.modeles import Acteurs, Groupe, Parole, Scrutin

SEANCE = "S1"
PRESIDENT = "M. le président"
VIDE = Acteurs(groupes={}, groupe_par_acteur={})


def parole(texte, orateur=PRESIDENT, acteur=None):
    return Parole(acteur, orateur, texte, False, None)


def titre(texte, niveau):
    return Parole(None, "", texte, True, niveau)


def resultat(votants, pour, contre):
    return parole(
        f"Voici le résultat du scrutin : Nombre de votants {votants} Nombre de suffrages "
        f"exprimés {votants} Majorité absolue 26 Pour l'adoption {pour} Contre {contre}"
    )


def scrutin(numero, intitule, votants=50, pour=30, contre=20, type_code="SPO", seance=SEANCE):
    return Scrutin(
        uid=f"V{numero}", numero=numero, date=date(2026, 12, 1), type_code=type_code,
        type_libelle="", titre=intitule, sort="adopté", seance_ref=seance,
        dossier_ref="D1", dossier_libelle="Loi", votants=votants, pour=pour,
        contre=contre, abstentions=0, groupes=(),
    )


def amendement(numero, intitule=None):
    return scrutin(numero, intitule or f"l'amendement n° {numero} de M. X à l'article 2 de la loi.")


def passage(s, paroles, autres=(), acteurs=VIDE):
    return extraire_passage(s, paroles, [s, *autres], acteurs)


def test_amendement_trouve_sans_le_debat_du_voisin():
    paroles = [
        titre("Projet de loi", 1),
        titre("Article 2", 2),
        parole("Débat d'ouverture sur l'article."),
        parole("Je suis saisi de l'amendement n° 10."),
        parole("Il est défendu par M. Dupont."),
        resultat(50, 30, 20),
        parole("L'amendement n° 10 est adopté."),
        parole("Je suis saisi de l'amendement n° 11."),
        parole("Il est défendu par Mme Martin."),
        resultat(60, 10, 50),
        parole("L'amendement n° 11 est rejeté."),
    ]
    p10 = passage(amendement(10), paroles, [amendement(11, "l'amendement n° 11 de M. Y.")])
    assert p10.trouve
    assert "amendement n° 10" in p10.texte
    assert "Il est défendu par M. Dupont." in p10.texte
    assert p10.texte.endswith("Il est défendu par M. Dupont.")  # ni résultat, ni conclusion
    assert "Débat d'ouverture" not in p10.texte
    assert "n° 11" not in p10.texte

    p11 = passage(scrutin(2, "l'amendement n° 11 de M. Y.", 60, 10, 50), paroles)
    assert "Il est défendu par Mme Martin." in p11.texte
    assert "n° 10" not in p11.texte


def test_numero_du_sous_amendement_et_mention_rectifie():
    paroles = [
        titre("Article 2", 2),
        parole("Sous-amendement n° 88 de M. Falcon."),
        resultat(50, 30, 20),
        parole("Le sous-amendement est adopté."),
        parole("Reprise de l'amendement n° 36."),
        parole("Autre propos."),
        resultat(50, 30, 20),
        parole("L'amendement n° 36 (rect.) est rejeté."),
    ]
    s88 = scrutin(1, "le sous-amendement n° 88 (rect.) de M. F à l'amendement n° 36 de M. A.")
    s36 = scrutin(2, "l'amendement n° 36 de M. A à l'article 2.")
    p = passage(s88, paroles, [s36])
    assert "Sous-amendement n° 88" in p.texte
    assert "Reprise de l'amendement n° 36" not in p.texte
    p = passage(s36, paroles, [s88])
    assert "Reprise de l'amendement n° 36" in p.texte
    assert "Sous-amendement n° 88" not in p.texte


def test_un_sous_amendement_commence_a_la_presentation_de_l_amendement_modifie():
    paroles = [
        titre("Après l'article 1er", 3),
        parole("La parole est à M. A, pour soutenir l'amendement no 1."),
        parole("Un tout autre sujet."),
        parole("Je suis saisi de deux amendements identiques, nos 2 et 33. La parole est à M. B."),
        parole("Nous proposons cinq ans au lieu de douze mois."),
        parole("La parole est à M. C, pour soutenir le sous-amendement no 61."),
        parole("Il porte cinq ans à dix ans."),
        parole("Je mets aux voix le sous-amendement no 61."),
        resultat(50, 30, 20),
    ]
    s61 = scrutin(1, "le sous-amendement n° 61 de M. C à l'amendement n° 2 de M. B et l'amendement identique suivant.")
    texte = passage(s61, paroles).texte
    assert "au lieu de douze mois" in texte and "dix ans" in texte
    assert "tout autre sujet" not in texte
    assert bornes(s61, paroles, [s61]) == (3, 9)


def test_resultats_identiques_departages_par_numero():
    paroles = [
        titre("Article 2", 2),
        parole("Amendement n° 20 en discussion."),
        resultat(50, 30, 20),
        parole("Adopté."),
        parole("Intermède."),
        parole("Intermède bis."),
        parole("Intermède ter."),
        parole("Amendement n° 21 en discussion."),
        resultat(50, 30, 20),
        parole("Rejeté."),
    ]
    a20, a21 = amendement(20), amendement(21)
    assert "n° 20 en discussion" in passage(a20, paroles, [a21]).texte
    assert "n° 21 en discussion" not in passage(a20, paroles, [a21]).texte
    assert "n° 21 en discussion" in passage(a21, paroles, [a20]).texte


def test_resultats_identiques_departages_par_rang():
    paroles = [
        titre("Article 1er", 3),
        parole("Premier vote sur l'article 1er."),
        resultat(50, 30, 20),
        parole("Article 1er adopté."),
        titre("Article 2", 3),
        parole("Second vote sur l'article 2."),
        resultat(50, 30, 20),
        parole("Article 2 adopté."),
    ]
    a1 = scrutin(7, "l'article 1er de la loi.")
    a2 = scrutin(9, "l'article 2 de la loi.")
    p1 = passage(a1, paroles, [a2])
    p2 = passage(a2, paroles, [a1])
    assert "Premier vote" in p1.texte and "Second vote" not in p1.texte
    assert "Second vote" in p2.texte and "Premier vote" not in p2.texte


def test_candidat_deja_pris_par_un_scrutin_numerote_n_est_pas_compte_dans_le_rang():
    paroles = [
        titre("Article 1er", 3),
        parole("Amendement n° 5 en discussion."),
        resultat(50, 30, 20),
        parole("Adopté."),
        titre("Article 2", 3),
        parole("Vote de l'article 2."),
        resultat(50, 30, 20),
        parole("Article 2 adopté."),
    ]
    a5 = amendement(5)
    article = scrutin(9, "l'article 2 de la loi.")
    p = passage(article, paroles, [a5])
    assert "Vote de l'article 2." in p.texte
    assert "n° 5 en discussion" not in p.texte


def test_doute_sur_le_rang_donne_un_passage_vide_et_un_avertissement(caplog):
    paroles = [
        titre("Article 1er", 3),
        parole("Premier vote."),
        resultat(50, 30, 20),
        parole("Adopté."),
        titre("Article 2", 3),
        parole("Second vote."),
        resultat(50, 30, 20),
        parole("Adopté."),
    ]
    with caplog.at_level(logging.WARNING, logger="siege578.debats"):
        p = passage(scrutin(7, "l'article 1er de la loi."), paroles)
    assert p == Passage("", False)
    assert "V7" in caplog.text


def test_nombres_avec_espace():
    paroles = [
        titre("Article 3", 3),
        parole("Je mets aux voix l'article 3."),
        parole("Voici le résultat : Nombre de votants 1 234 Pour l'adoption 1 000 Contre 234"),
        parole("Adopté."),
    ]
    p = passage(scrutin(1, "l'article 3 de la loi.", 1234, 1000, 234), paroles)
    assert p.trouve
    assert "Je mets aux voix l'article 3." in p.texte


def test_article_sans_debat_complete_par_la_discussion_generale():
    paroles = [
        titre("Proposition de loi", 1),
        titre("Discussion générale", 2),
        parole("Exposé général des motifs du texte.", "Mme la ministre"),
        titre("Discussion des articles", 2),
        titre("Article 1er", 3),
        parole("Je mets aux voix l'article 1er."),
        resultat(69, 69, 0),
        parole("L'article 1er est adopté."),
    ]
    p = passage(scrutin(1, "l'article 1er de la loi.", 69, 69, 0), paroles)
    assert p.trouve
    assert p.texte.index("Exposé général") < p.texte.index("Je mets aux voix")
    assert p.texte.startswith("## Discussion générale")


def test_discussion_generale_d_un_autre_texte_ignoree():
    paroles = [
        titre("Premier texte", 1),
        titre("Discussion générale", 2),
        parole("Exposé du premier texte."),
        titre("Second texte", 1),
        titre("Article 1er", 3),
        parole("Je mets aux voix l'article 1er."),
        resultat(69, 69, 0),
    ]
    p = passage(scrutin(1, "l'article 1er de la loi.", 69, 69, 0), paroles)
    assert "Exposé du premier texte" not in p.texte


def test_discussion_generale_limitee_a_20000_caracteres():
    paroles = [titre("Discussion générale", 2)]
    paroles += [parole("m" * 5000, f"Orateur {i}") for i in range(10)]
    paroles += [titre("Article 1er", 3), resultat(69, 69, 0)]
    p = passage(scrutin(1, "l'article 1er de la loi.", 69, 69, 0), paroles)
    assert p.texte.count("Orateur") <= 4
    assert p.texte.endswith("## Article 1er")


def test_motion_de_censure_prend_la_section_de_la_motion():
    motion = scrutin(5, "la motion de censure déposée par Mme X.", 125, 125, 0, type_code="MOC")
    paroles = [
        titre("Projet de loi de finances", 1),
        parole("Propos étranger à la motion."),
        titre("Motions de censure", 1),
        titre("Discussion commune et votes", 2),
        parole("Monsieur le premier ministre, nous censurons."),
        titre("Suspension et reprise de la séance", 99),
        parole(
            "Voici le résultat du scrutin : Majorité requise pour l'adoption de la motion "
            "de censure : 288 Pour l'adoption 125 La majorité requise n'étant pas atteinte."
        ),
        titre("Ordre du jour de la prochaine séance", 1),
        parole("Suite de l'ordre du jour."),
    ]
    p = passage(motion, paroles)
    assert p.trouve
    assert "nous censurons" in p.texte
    assert "Pour l'adoption" not in p.texte and "majorité requise" not in p.texte
    assert "Propos étranger" not in p.texte
    assert "Suite de l'ordre du jour" not in p.texte


def test_limite_de_45000_caracteres_garde_la_fin_du_debat():
    corps = [parole(f"Parole numéro {i:03d} " + "x" * 980, f"Orateur {i}") for i in range(100)]
    paroles = [titre("Article 2", 2), *corps, resultat(50, 30, 20), parole("Adopté en fin.")]
    texte = passage(amendement(1, "l'article 2 de la loi."), paroles).texte
    assert len(texte) <= 45000
    assert "\n[…]\n" in texte
    assert texte.startswith("## Article 2")
    assert "Parole numéro 000" in texte
    assert texte.endswith(corps[-1].texte)
    assert "Pour l'adoption" not in texte and "Adopté en fin." not in texte
    # la coupe tombe entre deux paroles
    for ligne in texte.split("\n"):
        assert ligne in ("[…]", "## Article 2") or ligne.startswith("Orateur") or ligne.startswith(PRESIDENT)


def test_parole_unique_trop_longue_est_tronquee():
    paroles = [titre("Article 2", 2), parole("y" * 60000, "M. Long"), resultat(50, 30, 20)]
    texte = passage(scrutin(1, "l'article 2 de la loi."), paroles).texte
    assert len(texte) <= 45000
    assert texte.endswith("yyy")


def test_resultat_absent():
    paroles = [titre("Article 2", 2), parole("Rien à voir."), resultat(10, 5, 5)]
    assert passage(scrutin(1, "l'article 2 de la loi."), paroles) == Passage("", False)


def test_groupe_affiche_et_ministre_sans_groupe():
    acteurs = Acteurs(
        groupes={"PO1": Groupe("PO1", "La France insoumise", "LFI-NFP", "#c00")},
        groupe_par_acteur={"PA1": "PO1"},
    )
    paroles = [
        titre("Article 2", 2),
        parole("Je soutiens cet article.", "Mme Claire Martin", "PA1"),
        parole("Le Gouvernement y est favorable.", "M. le ministre", "PA9"),
        resultat(50, 30, 20),
    ]
    texte = passage(scrutin(1, "l'article 2 de la loi."), paroles, acteurs=acteurs).texte
    assert "Mme Claire Martin (LFI-NFP) : Je soutiens cet article." in texte
    assert "M. le ministre : Le Gouvernement y est favorable." in texte
    assert "## Article 2" in texte


def test_groupe_du_nom_remplace_par_le_sigle_connu():
    acteurs = Acteurs(
        groupes={"PO1": Groupe("PO1", "Écologiste et social", "ECOS", "#0a0")},
        groupe_par_acteur={"PA1": "PO1"},
    )
    paroles = [
        titre("Article 2", 2),
        parole("Je soutiens cet article.", "Mme Marie Garin (EcoS)", "PA1"),
        resultat(50, 30, 20),
    ]
    texte = passage(scrutin(1, "l'article 2 de la loi."), paroles, acteurs=acteurs).texte
    assert "Mme Marie Garin (ECOS) : Je soutiens cet article." in texte
    assert "(EcoS)" not in texte


def test_groupe_du_nom_conserve_quand_le_sigle_est_inconnu():
    paroles = [
        titre("Article 2", 2),
        parole("Je soutiens cet article.", "Mme Marie Garin (EcoS)", "PA1"),
        resultat(50, 30, 20),
    ]
    texte = passage(scrutin(1, "l'article 2 de la loi."), paroles).texte
    assert "Mme Marie Garin (EcoS) : Je soutiens cet article." in texte


def test_un_seul_resultat_lu_pour_deux_articles_identiques(caplog):
    paroles = [
        titre("Article 1er", 3),
        parole("Vote de l'article 1er."),
        resultat(50, 30, 20),
        parole("Adopté."),
        titre("Article 2", 3),
        parole("Vote de l'article 2, résultat non lu."),
    ]
    a1, a2 = scrutin(7, "l'article 1er de la loi."), scrutin(9, "l'article 2 de la loi.")
    with caplog.at_level(logging.WARNING, logger="siege578.debats"):
        assert passage(a1, paroles, [a2]) == Passage("", False)
        assert passage(a2, paroles, [a1]) == Passage("", False)
    assert "V7" in caplog.text and "V9" in caplog.text


def test_amendement_suivant_ne_prend_pas_le_resultat_du_precedent(caplog):
    paroles = [
        titre("Article 1er", 3),
        parole("Je mets aux voix l'amendement n° 8."),
        resultat(50, 30, 20),
        parole("L'amendement n° 8 est adopté."),
        parole("Je mets aux voix l'amendement n° 9."),
    ]
    a8, a9 = amendement(8), amendement(9)
    with caplog.at_level(logging.WARNING, logger="siege578.debats"):
        assert passage(a9, paroles, [a8]) == Passage("", False)
    assert "V9" in caplog.text
    p8 = passage(a8, paroles, [a9])
    assert p8.trouve
    assert p8.texte.endswith("Je mets aux voix l'amendement n° 8.")
    assert "amendement n° 9" not in p8.texte


def test_conclusion_retiree_meme_si_elle_cite_d_autres_amendements():
    paroles = [
        titre("Article 1er", 3),
        parole("Je mets aux voix l'amendement n° 8."),
        resultat(50, 30, 20),
        parole("L'amendement n° 8 est adopté ; les amendements nos 9 et 10 tombent."),
        parole("Je mets aux voix l'amendement n° 11."),
    ]
    texte = passage(amendement(8), paroles).texte
    assert texte.endswith("Je mets aux voix l'amendement n° 8.")


def test_mise_aux_voix_gardee_quand_elle_precede_le_resultat_dans_la_meme_parole():
    annonce = resultat(50, 30, 20)
    paroles = [
        titre("Article 1er", 3),
        parole("Je soutiens l'amendement n° 8.", "Mme Vos"),
        parole(f"Je mets aux voix l'amendement n° 8. {annonce.texte}"),
    ]
    texte = passage(amendement(8), paroles).texte
    assert texte.endswith("M. le président : Je mets aux voix l'amendement n° 8.")


def test_resultat_d_un_autre_amendement_conserve():
    paroles = [
        titre("Article 1er", 3),
        parole("La parole est à Mme Vos, pour soutenir l'amendement n° 8."),
        parole("Je mets aux voix l'amendement n° 7."),
        resultat(60, 10, 50),
        parole("L'amendement n° 7 n'est pas adopté."),
        parole("Je mets aux voix l'amendement n° 8."),
        resultat(50, 30, 20),
    ]
    texte = passage(amendement(8), paroles).texte
    assert "Pour l'adoption 10 Contre 50" in texte
    assert "Pour l'adoption 30" not in texte


def test_resultat_identique_d_un_autre_amendement_retire():
    paroles = [
        titre("Article 1er", 3),
        parole("La parole est à Mme Vos, pour soutenir l'amendement n° 9."),
        parole("Je mets aux voix l'amendement n° 8."),
        resultat(50, 30, 20),
        parole("L'amendement n° 8 est adopté."),
        parole("Je mets aux voix l'amendement n° 9."),
        resultat(50, 30, 20),
    ]
    texte = passage(amendement(9), paroles, [amendement(8)]).texte
    assert "pour soutenir l'amendement n° 9" in texte
    assert texte.endswith("Je mets aux voix l'amendement n° 9.")
    assert "Pour l'adoption" not in texte


def test_passage_sans_rien_avant_le_resultat_n_est_pas_trouve():
    assert passage(amendement(8, "l'article 2."), [resultat(50, 30, 20)]) == Passage("", False)


def test_motions_de_censure_sans_aucun_resultat_ni_reaction():
    def annonce(voix, suite=""):
        return parole(
            "La séance est reprise. Voici le résultat du scrutin : Majorité requise pour l'adoption de la "
            f"motion de censure 288 Pour l'adoption {voix} La majorité requise n'étant pas atteinte, la motion "
            f"de censure n'est pas adoptée. {suite}"
        )

    paroles = [
        titre("Motions de censure", 1),
        parole("Si la motion est adoptée, le Gouvernement démissionne.", "Mme Vos"),
        parole("Je vais maintenant mettre aux voix la motion de censure."),
        annonce(125, "Je vais maintenant mettre aux voix la seconde motion."),
        annonce(172),
        parole("À peu de voix près !", "M. Roc"),
        titre("Ordre du jour", 1),
    ]
    m1 = scrutin(5, "la motion de censure déposée par Mme X.", 125, 125, 0, type_code="MOC")
    m2 = scrutin(6, "la motion de censure déposée par M. Y.", 172, 172, 0, type_code="MOC")
    for motion, autre in ((m1, m2), (m2, m1)):
        texte = passage(motion, paroles, [autre]).texte
        assert "le Gouvernement démissionne" in texte
        assert "Je vais maintenant mettre aux voix la motion de censure." in texte
        for revele in ("125", "172", "pas adoptée", "voix près"):
            assert revele not in texte


def vote_apres_incidents(avant_presentation=True):
    """Article 1er interrompu par un rappel au règlement et une suspension."""
    paroles = [
        titre("Article 1er", 3),
        parole("Ouverture de l'article 1er.", "Mme la ministre"),
        parole("La parole est à M. Vos, pour soutenir l'amendement no 8." if avant_presentation
               else "Intervention sur un autre sujet."),
        titre("Suspension et reprise de la séance", 99),
        parole("La séance est suspendue."),
        titre("Rappel au règlement", 3),
        parole("Un rappel au règlement."),
        titre("Article 1er (suite)", 3),
        parole("Je mets aux voix l'amendement no 8."),
        resultat(50, 30, 20),
    ]
    return paroles


def test_debut_remonte_au_dessus_des_titres_incidents_jusqu_a_la_presentation():
    texte = passage(amendement(8), vote_apres_incidents()).texte
    assert texte.startswith("M. le président : La parole est à M. Vos, pour soutenir l'amendement no 8.")
    assert "Ouverture de l'article" not in texte
    assert "Un rappel au règlement." in texte


def test_sans_presentation_le_debut_est_la_premiere_citation_du_numero():
    paroles = vote_apres_incidents(False)
    paroles.insert(8, parole("Le sous-amendement n° 3 ne change rien ; l'amendement no 8 est défendu."))
    texte = passage(amendement(8), paroles).texte
    assert texte.startswith("M. le président : Le sous-amendement n° 3")
    assert "Ouverture" not in texte


def test_numero_cite_seulement_a_la_mise_aux_voix_le_passage_part_de_la_mise_aux_voix():
    texte = passage(amendement(8), vote_apres_incidents(False)).texte
    assert texte.startswith("M. le président : Je mets aux voix l'amendement no 8.")
    assert "Ouverture de l'article 1er." not in texte


def test_amendement_presente_avec_une_demande_de_scrutin_public():
    paroles = [
        titre("Article 3", 3),
        parole("Débat sur un autre amendement."),
        parole(
            "La parole est à Mme Valérie Létard, pour soutenir l\u2019amendement no 982, "
            "qui fait l\u2019objet d\u2019une demande de scrutin public."
        ),
        parole("Cet amendement est important.", "Mme Valérie Létard"),
        parole("Je mets aux voix l\u2019amendement no 982."),
        resultat(50, 30, 20),
    ]
    texte = passage(amendement(982), paroles).texte
    assert texte.startswith("M. le président : La parole est à Mme Valérie Létard")
    assert "Cet amendement est important." in texte
    assert "autre amendement" not in texte


def test_titre_suite_avec_espace_dans_la_parenthese():
    paroles = [
        titre("Article 1er", 3),
        parole("Début de l'article 1er."),
        titre("Rappel au règlement", 3),
        titre("Article 1er ( suite)", 3),
        parole("Je mets aux voix l'article 1er."),
        resultat(50, 30, 20),
    ]
    texte = passage(scrutin(1, "l'article 1er de la loi."), paroles).texte
    assert texte.startswith("## Article 1er\n")
    assert "Début de l'article 1er." in texte


def test_liste_de_numeros_citee_apres_un_n_seulement():
    paroles = [
        titre("Article 1er", 3),
        parole("Cela concerne 12 communes et 33 personnes, dit l'article."),
        parole("La parole est à M. Vos, pour soutenir l'amendement n° 33."),
        parole("Je mets aux voix l'amendement n° 33."),
        resultat(50, 30, 20),
    ]
    texte = passage(amendement(33), paroles).texte
    assert texte.startswith("M. le président : La parole est à M. Vos")


def test_liste_de_numeros_identiques_reconnue():
    paroles = [
        titre("Article 1er", 3),
        parole("Autre débat."),
        parole("Sur les amendements nos 30, 31 et 33, la parole est à M. Vos pour soutenir l'amendement."),
        parole("Je mets aux voix les amendements identiques nos 31 et 33."),
        resultat(50, 30, 20),
    ]
    texte = passage(amendement(33), paroles).texte
    assert texte.startswith("M. le président : Sur les amendements nos 30, 31 et 33")


def test_le_debut_ne_traverse_pas_un_autre_article():
    paroles = [
        titre("Article 1er", 3),
        parole("Texte de l'article premier."),
        titre("Article 2", 3),
        parole("Début de l'article 2."),
        titre("Rappel au règlement", 3),
        parole("Un rappel."),
        titre("Article 2 (suite)", 3),
        parole("Je mets aux voix l'article 2."),
        resultat(50, 30, 20),
    ]
    texte = passage(scrutin(1, "l'article 2 de la loi."), paroles).texte
    assert texte.startswith("## Article 2\n")
    assert "Texte de l'article premier." not in texte


def test_vote_sans_numero_apres_un_rappel_au_reglement_reprend_l_article():
    paroles = [
        titre("Article unique", 3),
        parole("Débat sur l'article unique."),
        titre("Rappel au règlement", 3),
        parole("Une demande de suspension."),
        resultat(50, 30, 20),
    ]
    texte = passage(scrutin(1, "la demande de suspension de séance."), paroles).texte
    assert texte.startswith("## Article unique")
