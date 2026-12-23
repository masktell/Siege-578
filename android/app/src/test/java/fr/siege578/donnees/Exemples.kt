package fr.siege578.donnees

const val INDEX_JSON = """{
  "version": 1, "genere_le": "2026-12-23T08:00:00Z", "groupes": "groupes-3f2a9c1d7e40.json",
  "lois": [
    {"id": "L1", "titre": "Le logement", "dernier_vote": "2026-12-15", "scrutins": [
      {"uid": "VTANR5L17V10446", "fichier": "VTANR5L17V10446-a1b2c3d4e5f6.json"}]},
    {"id": "L2", "titre": "Les forêts", "dernier_vote": "2026-12-03", "scrutins": [
      {"uid": "VTANR5L17V10331", "fichier": "VTANR5L17V10331-0123456789ab.json"}]}
  ]
}"""

const val GROUPES_JSON = """{
  "PO1": {"nom": "Groupe Alpha", "sigle": "ALPHA", "couleur": "#AA0000"},
  "PO2": {"nom": "Groupe Bêta", "sigle": "BETA", "couleur": "#0000AA"},
  "PO3": {"nom": "Groupe Gamma", "sigle": "GAMMA", "couleur": "#00AA00"}
}"""

fun scrutinJson(uid: String, date: String = "2026-12-15", loi: String = "L1", titreSimple: String = "Titre simple $uid") = """{
  "uid": "$uid", "date": "$date", "type": "scrutin public ordinaire",
  "titre_officiel": "l'amendement n° 167 de Mme Officielle", "champ_futur": 3,
  "loi": {"id": "$loi", "titre": "Titre de $loi"},
  "fiche": {
    "titre_simple": "$titreSimple", "quoi": "Ce qui est voté.", "pourquoi": "Le but.", "contexte_loi": "Le contexte.",
    "arguments_pour": [{"texte": "Un argument pour.", "groupes": ["ALPHA"]}],
    "arguments_contre_fond": [{"texte": "Un argument contre.", "groupes": ["BETA"]}],
    "arguments_contre_insuffisant": []
  },
  "debat_trouve": true, "a_verifier": false,
  "resultat": {"sort": "adopté", "votants": 136, "pour": 76, "contre": 60, "abstentions": 0},
  "groupes": [
    {"organe_ref": "PO1", "position": "pour", "pour": 70, "contre": 0, "abstentions": 0},
    {"organe_ref": "PO2", "position": "contre", "pour": 1, "contre": 55, "abstentions": 0},
    {"organe_ref": "PO3", "position": null, "pour": 5, "contre": 5, "abstentions": 0}
  ]
}"""

/** Le même scrutin, avec une fiche écrite autour d'un exemple. */
fun scrutinExempleJson(uid: String) = scrutinJson(uid).replace(
    "\"quoi\": \"Ce qui est voté.\", \"pourquoi\": \"Le but.\", \"contexte_loi\": \"Le contexte.\",",
    """"situation": "Imaginez un **village isolé**.", "contexte": "On vote un changement.", "aujourdhui": "Rien avant ==12 mois==.", "si_pour": "Le délai passe à ==10 ans==.",
    "si_contre": "Le délai reste à voter.", "en_chiffres": "",""",
).replace("{\"texte\": \"Un argument pour.\"", "{\"accroche\": \"Du temps en plus\", \"texte\": \"Un argument **pour**.\"")

const val F_VOTES = "2026-12-15_votes-VTANR5L17V10446-aaaaaaaaaaaa.json"

/** Le même index, où le premier scrutin a le vote de chaque député. */
val INDEX_AVEC_VOTES = INDEX_JSON.replace(
    "\"VTANR5L17V10446-a1b2c3d4e5f6.json\"", "\"VTANR5L17V10446-a1b2c3d4e5f6.json\", \"votes\": \"$F_VOTES\"",
)

fun votesJson(uid: String = "VTANR5L17V10446") = """{"uid": "$uid", "deputes": [
  {"id": "PA1", "nom": "Ana Élan", "groupe": "PO1", "siege": 331, "vote": "pour", "delegation": true},
  {"id": "PA2", "nom": "Bob Martin", "groupe": "PO1", "siege": 332, "vote": "contre"},
  {"id": "PA3", "nom": "Zoé Petit", "groupe": "PO2", "siege": 1, "vote": "abstention"},
  {"id": "PA4", "nom": "Luc Absent", "groupe": "PO2", "siege": 2, "present": true},
  {"id": "PA5"}
]}"""

const val F_SEANCE = "2026-12-15_seance-RUANR5L17S1-bbbbbbbbbbbb.json"

/** Deux scrutins de la même séance ; le débat du second n'est pas situé. */
val INDEX_AVEC_SEANCE = INDEX_JSON
    .replace("a1b2c3d4e5f6.json\"", "a1b2c3d4e5f6.json\", \"seance\": \"$F_SEANCE\", \"debat\": [1, 4]")
    .replace("0123456789ab.json\"", "0123456789ab.json\", \"seance\": \"$F_SEANCE\"")

const val SEANCE_JSON = """{"seance": "RUANR5L17S1",
  "orateurs": [{"nom": "Mme la présidente", "id": "PA2"}, {"nom": "M. Jean Dupont", "id": "PA1", "groupe": "PO1"}],
  "paroles": [
    {"titre": 2, "texte": "Article 1er"},
    {"orateur": 0, "texte": "Je mets aux voix l’amendement no 12."},
    {"orateur": 0, "texte": "Voici le résultat du scrutin : Nombre de votants 135 Pour l’adoption 47 Contre 88"},
    {"texte": "(L’amendement no 12 n’est pas adopté.)"},
    {"orateur": 1, "texte": "Merci (Applaudissements sur les bancs du groupe Alpha) à tous (vraiment)."},
    {"texte": "(Les amendements nos 13 et 14 sont adoptés.)"}
  ]}"""
