from siege578.pages import Paragraphe, paragraphes
from siege578.textes import articles, completer, decouper


def lire(*lignes):
    return decouper([Paragraphe(t) for t in lignes])


def test_mise_en_forme_des_paragraphes():
    html = """<html><head><title>non</title><style>p{}</style></head><body>
    <p class="a"><span style="font-weight:bold">Mme&#xa0;Anne Durand</span> (RN). Je suis pour ([12]).</p>
    <p><span style="font-style:italic">La commission <b>rejette</b> l’amendement.</span></p><p><b>Article 1<sup>er</sup></b></p><p> </p></body>"""
    a, b, c = paragraphes(html)
    assert a == Paragraphe("Mme Anne Durand (RN). Je suis pour.", "a", "Mme Anne Durand")
    assert b.italique and not b.gras and b.debut_gras == ""
    assert (c.texte, c.gras) == ("Article 1er", True)


def test_texte_du_senat_sans_ancienne_numerotation():
    html = """<p class="TCNumArticle"><span class="strikethrough">Article 2 bis</span><span>Article 3</span><span style="font-size: 7pt;">4</span></p>
    <p class="pastille">12</p><p class="TCTexte">Le prix est fixé.</p><p>Délibéré en séance publique, à Paris</p><p>Signé</p>"""
    assert decouper(paragraphes(html)) == [("article", "Article 3"), ("alinea", "Le prix est fixé.")]


def test_decoupage():
    blocs = lire(
        "PROPOSITION DE LOI", "– 1 –", "TITRE Ier", "Article 1er (nouveau)", "I. – Le code est modifié :", "« Article 5", "« Chapitre II",
        "– 2 –", "Article 2 (Supprimé)", "Article 3", "(Non modifié)", "Rien.",
    )
    assert blocs == [
        ("division", "TITRE Ier"), ("article", "Article 1er"), ("alinea", "I. – Le code est modifié :"), ("alinea", "« Article 5"),
        ("alinea", "« Chapitre II"), ("article", "Article 2"), ("mention", "(Supprimé)"), ("article", "Article 3"),
        ("mention", "(Non modifié)"), ("alinea", "Rien."),
    ]


def test_l_expose_des_motifs_n_est_pas_la_loi():
    assert lire("PROPOSITION DE LOI", "EXPOSÉ DES MOTIFS", "Article 1er", "Il fixe.", "PROPOSITION DE LOI", "Article 1er", "Le prix.") == [
        ("article", "Article 1er"), ("alinea", "Le prix."),
    ]
    assert lire("Une page sans article.") == []


def test_articles_deja_votes_remis_a_leur_place():
    ancien = lire("Article 1er", "Un, vieux.", "Article 2", "Deux.", "Article 2 bis", "Bis.", "Article 3", "Trois.")
    recent = lire("Article 1er", "Un.", "Article 2", "(Conforme)", "Article 2 bis", "(Supprimé)", "Article 3", "Trois, corrigé.")
    final = lire("………………", "Article 3", "Trois, final.", "………………")
    assert completer(final, [ancien, recent]) == [
        ("article", "Article 1er"), ("alinea", "Un."), ("article", "Article 2"), ("alinea", "Deux."),
        ("article", "Article 3"), ("alinea", "Trois, final."),
    ]


def test_mentions_de_procedure_retirees():
    final = lire("Article 1er", "(Non modifié)", "Un.", "Article 2", "(Conforme)", "Article 3", "(Suppression maintenue)")
    assert completer(final, [lire("Article 2", "Deux.")]) == [
        ("article", "Article 1er"), ("alinea", "Un."), ("article", "Article 2"), ("alinea", "Deux."),
        ("article", "Article 3"), ("mention", "(Supprimé)"),
    ]
    assert list(articles(final)) == ["article 1er", "article 2", "article 3"]
