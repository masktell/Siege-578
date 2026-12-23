# Siège 578 : le guide technique

Pour faire tourner le projet ou modifier le code. La présentation grand public est dans le [README](../README.md).

## Ce que contient le dépôt

- `preparateur/` : un programme Python qui tourne sur GitHub, fait rédiger les fiches par Claude, puis les dépose sur pCloud ;
- `android/` : l'application, qui lit les fiches et garde vos votes sur le téléphone ;
- `docs/` : la conception et les plans ;
- `outils/publier-apk.sh` : publie l'APK d'une nouvelle version, après les tests et une recherche de données personnelles.

Il ne contient ni lien de dépôt pCloud, ni clé, ni vote. Le lien de lecture du dossier pCloud est dans le code (`LIEN_LECTURE`, dans `LienPcloud.kt`) : il permet à tout le monde de lire les fiches, et rien d'autre. Ce dossier ne doit donc contenir que ce qui peut être public.

## Comment ça marche

```
Assemblée nationale (données ouvertes)
        |  scrutins, comptes rendus, députés
        v
GitHub Actions : le préparateur
   1. choisit les scrutins du jour, sans nombre fixe (1 par semaine, au hasard, en mode test)
   2. retrouve le passage de débat et la loi concernée
   3. demande à Claude de rédiger la fiche (en différé, moins cher)
   4. vérifie la fiche (longueur, équilibre pour/contre, relecture)
        |  lien de dépôt pCloud
        v
Dossier pCloud
        |  lien de lecture
        v
Application Android
```

GitHub ne garde que le code et un fichier d'état, `donnees/etat.json` : ce qui est déjà traité, les dépenses du mois, les fiches en cours. C'est ce fichier qui évite de payer deux fois la même fiche. Il ne contient aucun secret.

## Le choix des votes

En mode `normal` (`preparateur/siege578/tri.py`), une journée donne de 0 à 5 votes :

- un vote que le débat n'explique pas est écarté, même un texte entier ou une motion : débat de moins de 1 500 caractères (une simple mise aux voix), ou jugé insuffisant par l'IA qui rédige ;
- les votes sur un texte entier et les motions sont pris d'office, un seul par loi : le vote sur la loi passe avant la motion qui voulait l'écarter, et les motions de censure sur un même texte n'en donnent qu'une ;
- Claude Haiku 5.5 donne aux autres deux notes sur 4 : l'effet sur la vie de personnes (3 au moins) et la facilité à se représenter ce qui change (3 au moins). Entre deux votes sur la même question, même posée à l'envers, un seul est gardé ; une question déjà expliquée depuis moins de 60 jours n'est pas reprise.
- une même loi donne 3 votes au plus par jour ;
- au-delà de 5, il reste les votes pris d'office, puis les mieux notés.

Le modèle ne reçoit ni le résultat, ni le nom ou le groupe de ceux qui parlent. Une phrase, affichée en haut de la fiche, dit pourquoi le vote a été choisi. Une journée dont le tri échoue est reprise à l'exécution suivante.

## Les deux secrets

Dans GitHub : Settings, puis Secrets and variables, puis Actions, puis « New repository secret ». Deux secrets sont attendus, avec exactement ces noms :

| Nom | Contenu |
|---|---|
| `ANTHROPIC_API_KEY` | la clé d'API Claude, créée dans la Console Claude |
| `PCLOUD_LIEN_DEPOT` | le lien de dépôt du dossier pCloud (il permet seulement d'y ajouter des fichiers) |

Ne les écrivez jamais dans un fichier du dépôt ni dans un message. Le lien de lecture n'est pas un secret : il est dans le code de l'application, qui l'affiche dans ses Paramètres. S'il change, modifiez `LIEN_LECTURE` et publiez une nouvelle version.

## Lancer une exécution à la main

1. Sur GitHub, ouvrez l'onglet **Actions**, puis « Préparateur » dans la liste de gauche.
2. Cliquez sur **Run workflow**, laissez la branche `main`, choisissez le mode, puis validez.

Lancez toujours depuis `main` : l'état est propre à chaque branche, et le préparateur refuse de démarrer ailleurs. N'ajoutez pas de protection sur cette branche : elle empêcherait l'enregistrement de l'état.

| Mode | Ce qu'il fait | Dépense |
|---|---|---|
| `essai-pcloud` (par défaut) | dépose un petit fichier d'essai sur pCloud, pour vérifier le lien de dépôt | aucune |
| `test` | prépare 1 fiche par semaine sur les 30 derniers jours, 5 au maximum au total, relances comprises | oui, à mesurer au premier test ; plafond de 5 $ par mois |
| `normal` | choisit les votes de chaque jour de séance depuis la date d'activation, et prépare leurs fiches | oui : moins de 2 centimes par jour pour choisir, 4 à 6 centimes par fiche ; même plafond |
| `details` | ajoute le vote de chaque député et le compte rendu de la séance aux fiches déjà publiées qui ne les ont pas encore | aucune |

Le champ facultatif « depuis » (format `AAAA-MM-JJ`) ne sert qu'en mode `normal` : il fixe le premier jour traité, par exemple pour rattraper des jours plus anciens. S'il est rempli au tout premier lancement en mode `normal`, il devient la date d'activation. Laissez-le vide sinon.

Claude répond en différé. Le robot attend jusqu'à 5 heures. Si Claude tarde plus, la fiche est publiée à l'exécution suivante, sans être payée deux fois.

Chaque exécution commence par lancer les tests. Si un test échoue, rien n'est dépensé.

## Lire le bilan et le coût

Ouvrez l'exécution dans l'onglet Actions, puis l'étape « Lancer le préparateur ». La dernière ligne, qui commence par « Bilan », donne le nombre de scrutins choisis, de fiches déposées, de fiches à vérifier, d'erreurs, le coût de l'exécution, le cumul du mois et le plafond. Le plafond est de 5,00 $ par mois (7,00 $ en décembre 2026) : au-delà, le préparateur s'arrête proprement et reprend le mois suivant.

## Le rythme quotidien

Le robot se lance seul chaque jour à 3 h, heure de Paris, à partir du 25 décembre 2026, en mode `normal`. GitHub peut avoir un peu de retard.

- Il traite les votes de l'avant-veille, et tout jour plus ancien encore en attente. L'Assemblée met souvent ses fichiers à jour vers 4 h : la veille ne serait pas encore complète.
- Une journée attend que ses données soient complètes : l'archive des votes doit dater d'un jour suivant, et les comptes rendus être publiés (7 jours d'attente au plus).
- La date d'activation, enregistrée dans l'état, est le premier jour traité.
- Pour couper le lancement automatique : onglet Actions, « Préparateur », menu « ··· », « Disable workflow ». GitHub le coupe aussi de lui-même après 60 jours sans activité dans le dépôt ; « Enable workflow » le relance.

## En cas d'erreur

Une exécution en erreur n'est pas grave : l'état est enregistré quand même, et la suivante reprend où la précédente s'est arrêtée, sans repayer ce qui l'a déjà été.

- **Lien pCloud expiré ou supprimé** : le journal parle du secret `PCLOUD_LIEN_DEPOT`. Recréez le lien de dépôt dans pCloud, mettez à jour le secret, puis relancez `essai-pcloud`.
- **Crédits Claude épuisés** : le journal le signale à l'étape de Claude. Rechargez des crédits dans la Console Claude et relancez. Les fiches déjà prêtes sont déposées avant l'arrêt.
- **Clé Claude refusée ou absente** : même chose, mettez à jour le secret `ANTHROPIC_API_KEY`.
- **Plafond mensuel atteint** : le préparateur s'arrête sans rien dépenser de plus. Il reprend au mois suivant, ou après une décision de votre part sur le plafond.
- **L'état n'a pas pu être enregistré** : l'étape « Enregistrer l'état » échoue et affiche le contenu de `donnees/etat.json` dans son journal. Recopiez-le dans le dépôt, sinon des fiches déjà payées seront demandées une seconde fois.
- **Scrutin « à examiner »** : il est écarté pour cette fois ; les autres fiches sont traitées. Le journal en donne l'identifiant.
- **Scrutin abandonné** : Claude n'a pas réussi à rédiger la fiche, ou elle nommait encore un parti, un groupe ou une personne après correction. Elle n'est pas publiée, et la raison figure sous `abandons` dans `donnees/etat.json`. Pour la redemander (elle sera payée de nouveau), modifiez ce fichier sur GitHub, dans la branche `main`, quand aucune exécution n'est en cours : supprimez la ligne du scrutin sous `abandons`, puis ajoutez sous `en_cours` `"IDENTIFIANT": {"etape": "a_rediger", "fiche": null, "motifs": [], "echecs": 0}`. Attention aux virgules entre les lignes : un fichier mal écrit arrête l'exécution suivante avant toute dépense.

## Les fichiers pour l'application

Tous sont déposés dans le dossier pCloud, au format JSON (UTF-8). pCloud range chaque envoi dans un sous-dossier « Files from Preparateur on … », une centaine au plus par jour : le robot groupe donc ses fichiers, par envois de 4 Mo. L'application cherche dans tous les sous-dossiers. Un fichier n'est jamais modifié : chaque nom contient une empreinte du contenu, et un nouveau dépôt crée un nouveau fichier. L'application doit ignorer tout nom qui ne suit pas exactement ces formats.

**`index-AAAAMMJJTHHMMSSZ.json`**, déposé en dernier. L'application prend le plus récent.

```json
{
  "version": 2,
  "genere_le": "2026-12-18T05:10:00Z",
  "groupes": "groupes-3f2a9c1d7e40.json",
  "lois": [
    {
      "id": "...", "titre": "...", "dernier_vote": "2026-12-17",
      "scrutins": [ { "uid": "VTANR5L17V...", "date": "2026-12-17", "categorie": "sante",
                      "fichier": "2026-12-17_titre-court_VTANR5L17V...-a1b2c3d4e5f6.json",
                      "votes": "2026-12-17_titre-court_VTANR5L17V...-a1b2c3d4e5f6.json",
                      "seance": "2026-12-17_seance-RUANR5L17S...-9f8e7d6c5b4a.json", "debat": [262, 297] } ]
    }
  ]
}
```

**`groupes-EMPREINTE.json`** : pour chaque identifiant de groupe, son nom, son sigle et sa couleur. Un groupe dissous apparaît comme « Ancien groupe ».

```json
{ "PO000000": { "nom": "...", "sigle": "...", "couleur": "#RRGGBB" } }
```

**`AAAA-MM-JJ_TITRE-COURT_UID-EMPREINTE.json`** : un scrutin, par exemple `2026-12-15_interdire-de-deroger-aux-regles_VTANR5L17V10446-a1b2c3d4e5f6.json`. Les quatre fiches du premier test (23 décembre 2026) s'appellent seulement `UID-EMPREINTE.json` et restent valables.

```json
{
  "uid": "VTANR5L17V...", "date": "2026-12-17", "type": "...",
  "titre_officiel": "...",
  "loi": { "id": "...", "titre": "..." },
  "fiche": {
    "titre_simple": "...", "situation": "Imaginez...", "contexte": "...",
    "aujourdhui": "...", "si_pour": "...", "si_contre": "...", "en_chiffres": "...", "categorie": "sante",
    "arguments_pour": [ { "accroche": "...", "texte": "...", "groupes": ["SIGLE"] } ],
    "arguments_contre_fond": [ { "accroche": "...", "texte": "...", "groupes": ["SIGLE"] } ],
    "arguments_contre_insuffisant": [ { "accroche": "...", "texte": "...", "groupes": [] } ]
  },
  "debat_trouve": true,
  "a_verifier": false,
  "raison": "...",
  "resultat": { "sort": "adopté", "votants": 0, "pour": 0, "contre": 0, "abstentions": 0 },
  "groupes": [
    { "organe_ref": "PO000000", "position": "pour", "pour": 0, "contre": 0, "abstentions": 0 }
  ],
  "deputes": [
    { "id": "PA0000", "nom": "...", "groupe": "PO000000", "siege": 331, "vote": "pour", "delegation": true },
    { "id": "PA0001", "nom": "...", "groupe": "PO000000", "siege": 332 }
  ]
}
```

Dans les textes de la fiche, `**…**` marque un passage important, surligné, et `==…==` un chiffre à mettre en avant. `aujourdhui` et `en_chiffres` peuvent être vides. L'index est de version 2 ; les fiches des index de version 1 ont `quoi`, `pourquoi` et `contexte_loi` à la place des six textes après le titre, et l'application les lit toujours.

`categorie` vaut `sante`, `economie`, `logement`, `famille`, `environnement`, `ecole`, `justice` ou `etat`. `raison` dit pourquoi le vote a été choisi ; elle peut être vide.

`position` vaut `pour`, `contre`, `abstention` ou `null` (autant de pour que de contre, ou aucune voix) ; à égalité avec l'abstention, le pour ou le contre l'emporte. `a_verifier` à `true` signale une fiche qui n'a pas passé tous les contrôles (longueur, équilibre, relecture) : l'application peut l'indiquer. Les défauts restants sont gardés sous `remarques` dans `donnees/etat.json`. Une fiche où un nom de parti, de groupe ou de personne est détecté n'est jamais déposée. `debat_trouve` à `false` signale une fiche rédigée sans le débat.

`deputes` donne le vote de chaque député. L'index cite sous `votes` le fichier qui le contient : celui de la fiche. Si ces votes n'ont pas pu être lus au moment du dépôt, ils arrivent plus tard dans un fichier à part, **`AAAA-MM-JJ_votes-UID-EMPREINTE.json`**, avec seulement `uid` et `deputes`.

Sans `vote`, le député n'a pas voté. `cause` en donne la raison officielle quand elle existe : `PAN` (préside l'Assemblée) ou `PSE` (préside la séance). L'Assemblée ne publie les présences qu'en commission, jamais dans l'hémicycle : rien ne dit donc si un non-votant était absent. Les valeurs vides ou fausses sont omises.

**`AAAA-MM-JJ_seance-REFERENCE-EMPREINTE.json`** : le compte rendu complet d'une séance, déposé une seule fois et partagé par tous ses scrutins. L'index le cite sous `seance`. `debat` donne la place du débat de ce scrutin dans `paroles` (fin exclue) ; il manque si cette place n'a pas été retrouvée avec certitude.

```json
{
  "seance": "RUANR5L17S...",
  "orateurs": [ { "nom": "Mme la présidente", "id": "PA0000" }, { "nom": "M. ...", "id": "PA0001", "groupe": "PO000000" } ],
  "paroles": [
    { "titre": 2, "texte": "Article 1er" },
    { "orateur": 0, "texte": "..." },
    { "texte": "(L'amendement no 12 n'est pas adopté.)" }
  ]
}
```

`orateur` est la place dans la liste `orateurs`. Sans titre ni orateur, la parole est une note du compte rendu. Le groupe est celui du député au moment du dépôt ; il manque pour le gouvernement et pour qui préside.

**À cacher avant le vote**, pour ne pas influencer l'utilisateur :

- `titre_officiel` : il nomme souvent des élus ;
- les `groupes` à l'intérieur de chaque argument de la fiche ;
- `resultat` ;
- `groupes` (les positions et décomptes) et `deputes` du scrutin ;
- le compte rendu de la séance, qui nomme élus et groupes et donne le résultat.

Ils s'affichent seulement une fois le vote donné.

## Lancer les tests chez soi

Il faut Python 3.13 ou plus. Depuis le dossier `preparateur/` :

```
python -m venv .venv
.venv/Scripts/python -m pip install -e ".[dev]"
.venv/Scripts/python -m pytest -q -W error
```

(Sous Linux ou macOS, remplacez `.venv/Scripts/python` par `.venv/bin/python`.) Les tests n'utilisent ni clé ni réseau. Pour voir le tirage sans rien envoyer ni dépenser : `python -m siege578.cli --mode test --a-blanc`.
