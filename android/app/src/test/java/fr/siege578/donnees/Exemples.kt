package fr.siege578.donnees

const val INDEX_JSON = """{
  "version": 3, "genere_le": "2026-12-23T08:00:00Z", "groupes": "groupes-3f2a9c1d7e40.json",
  "lois": [
    {"id": "L1", "titre": "Le logement", "dernier_vote": "2026-12-15", "scrutins": [
      {"uid": "VTANR5L17V10446", "date": "2026-12-15", "fichier": "VTANR5L17V10446-a1b2c3d4e5f6.json"}]},
    {"id": "L2", "titre": "Les forêts", "dernier_vote": "2026-12-03", "scrutins": [
      {"uid": "VTANR5L17V10331", "date": "2026-12-03", "fichier": "VTANR5L17V10331-0123456789ab.json"}]}
  ]
}"""

const val GROUPES_JSON = """{
  "PO1": {"nom": "Groupe Alpha", "sigle": "ALPHA", "couleur": "#AA0000"},
  "PO2": {"nom": "Groupe Bêta", "sigle": "BETA", "couleur": "#0000AA"},
  "PO3": {"nom": "Groupe Gamma", "sigle": "GAMMA", "couleur": "#00AA00"}
}"""

const val F_TEXTE = "2026-12-15_texte-VTANR5L17V10446-cccccccccccc.json"
const val F_DEBAT = "2026-12-15_debat-VTANR5L17V10446-01-bbbbbbbbbbbb.json"

fun scrutinJson(uid: String, date: String = "2026-12-15", loi: String = "L1", titreSimple: String = "Titre simple $uid") = """{
  "uid": "$uid", "date": "$date", "type": "scrutin public ordinaire",
  "titre_officiel": "l'ensemble de la proposition de loi de Mme Officielle", "champ_futur": 3,
  "loi": {"id": "$loi", "titre": "Titre de $loi"},
  "fiche": {
    "titre_simple": "$titreSimple", "resume": "La loi aide un **village isolé**.", "contexte": "Le texte vient du Sénat.",
    "en_chiffres": "", "aujourdhui": "Rien avant ==12 mois==.", "si_pour": "Le délai passe à ==10 ans==.", "si_contre": "Rien ne change.",
    "articles": [{"accroche": "Un délai plus long", "texte": "L'article 1 allonge le délai."}],
    "modifications": [
      {"accroche": "Un délai encore plus long", "texte": "Passer à 20 ans.", "sort": "refusée", "raison": "Trop long.",
       "auteurs": [{"nom": "Mme Demandeuse", "groupe": "ALPHA"}, {"nom": "Le Gouvernement", "groupe": ""}]}],
    "questions": [{"question": "Est-ce utile ?", "oui": {"texte": "Un argument pour.", "groupes": ["ALPHA"]},
      "non": {"texte": "Un argument **contre**.", "groupes": ["BETA"]}}]
  },
  "a_verifier": false, "texte": "$F_TEXTE",
  "debats": [{"titre": "En commission, première lecture", "date": "2026-12-01", "fichier": "$F_DEBAT"}, {"titre": "Vote final", "date": "$date", "fichier": "absent.json"}],
  "resultat": {"sort": "adopté", "votants": 136, "pour": 76, "contre": 60, "abstentions": 0},
  "groupes": [
    {"organe_ref": "PO1", "position": "pour", "pour": 70, "contre": 0, "abstentions": 0},
    {"organe_ref": "PO2", "position": "contre", "pour": 1, "contre": 55, "abstentions": 0},
    {"organe_ref": "PO3", "position": null, "pour": 5, "contre": 5, "abstentions": 0}
  ],
  "deputes": $DEPUTES_JSON
}"""

const val DEPUTES_JSON = """[
  {"id": "PA1", "nom": "Ana Élan", "groupe": "PO1", "siege": 331, "vote": "pour", "delegation": true},
  {"id": "PA2", "nom": "Bob Martin", "groupe": "PO1", "siege": 332, "vote": "contre"},
  {"id": "PA3", "nom": "Zoé Petit", "groupe": "PO2", "siege": 1, "vote": "abstention"},
  {"id": "PA4", "nom": "Luc Absent", "groupe": "PO2", "siege": 2, "present": true},
  {"id": "PA5"}
]"""

fun votesJson(uid: String = "VTANR5L17V10446") = """{"uid": "$uid", "deputes": $DEPUTES_JSON}"""

const val TEXTE_JSON = """{"uid": "VTANR5L17V10446", "titre": "proposition de loi sur les villages", "blocs": [
  {"t": "division", "x": "TITRE Ier"}, {"t": "article", "x": "Article 1er"}, {"t": "alinea", "x": "Le délai est de dix ans."},
  {"t": "article", "x": "Article 2"}, {"t": "mention", "x": "(Supprimé)"}]}"""

const val DEBAT_JSON = """{"uid": "VTANR5L17V10446", "titre": "En commission, première lecture", "date": "2026-12-01",
  "orateurs": [{"nom": "Mme la présidente", "id": "PA2"}, {"nom": "M. Jean Dupont", "id": "PA1", "groupe": "PO1"}],
  "paroles": [
    {"titre": 2, "texte": "Article 1er"},
    {"orateur": 0, "texte": "Je mets aux voix l’amendement no 12."},
    {"orateur": 0, "texte": "Voici le résultat du scrutin : Nombre de votants 135 Pour l’adoption 47 Contre 88"},
    {"texte": "(L’amendement no 12 n’est pas adopté.)"},
    {"orateur": 1, "texte": "Merci (Applaudissements sur les bancs du groupe Alpha) à tous (vraiment)."},
    {"texte": "(Les amendements nos 13 et 14 sont adoptés.)"}
  ]}"""
