# Siège 578 : le guide technique

Pour faire tourner le projet ou modifier le code. La présentation grand public est dans le [README](../README.md).

## Ce que contient le dépôt

- `preparateur/` : un programme Python qui tourne sur GitHub, fait rédiger une page par loi à Claude, puis les dépose sur pCloud ;
- `android/` : l'application, qui lit ces pages et garde vos votes sur le téléphone ;
- `docs/` : la conception et les plans ;
- `outils/salle/` : construit la salle des séances dans Blender et en tire le fond des pages principales ([photos, contenus et commandes](../outils/salle/photos.md)).
- `outils/publier-apk.sh` : publie l'APK d'une nouvelle version, après les tests et une recherche de données personnelles.

Il ne contient ni lien de dépôt pCloud, ni clé, ni vote. Le lien de lecture du dossier pCloud est dans le code (`LIEN_LECTURE`, dans `LienPcloud.kt`) : il permet à tout le monde de lire les fiches, et rien d'autre. Ce dossier ne doit donc contenir que ce qui peut être public.

## Comment ça marche

```
Assemblée nationale (données ouvertes)
        |  scrutins, dossiers, amendements, rapports, comptes rendus, députés
        v
GitHub Actions : le préparateur
   1. garde les votes qui ont fixé pour de bon le sort d'une loi
   2. réunit l'historique de chaque loi, du dépôt au vote final
   3. demande à Claude d'écrire la page (en différé, moins cher)
   4. vérifie la page (aucun nom, aucun parti, aucun champ vide)
        |  lien de dépôt pCloud
        v
Dossier pCloud
        |  lien de lecture
        v
Application Android
```

GitHub ne garde que le code et un fichier d'état, `donnees/etat.json` : ce qui est déjà traité, les dépenses du mois, les pages en cours. C'est ce fichier qui évite de payer deux fois la même page. Il ne contient aucun secret.

## Le choix des votes

Un vote est retenu (`preparateur/siege578/dossiers.py`) s'il porte sur l'ensemble d'un texte, ou sur son article unique, et s'il a fixé son sort pour de bon :

- une résolution, adoptée ou rejetée ;
- une loi adoptée dans les mêmes termes par les deux chambres, dans un sens ou dans l'autre ;
- le texte d'une commission mixte paritaire, une fois voté par l'Assemblée et par le Sénat ;
- une lecture définitive ;
- une proposition de loi rejetée par l'Assemblée en première lecture, quand elle y a été déposée.

Un texte qui doit encore être examiné est revu à chaque exécution, jusqu'à ce que son sort soit connu. Seuls comptent les votes dont l'Assemblée publie le détail par député.

## Ce que lit Claude

`preparateur/siege578/historique.py` réunit, pour chaque loi : son parcours, le texte de départ et son exposé des motifs, les versions suivantes, les amendements débattus et leur sort, le rapport de la commission mixte paritaire, les débats en commission et en séance, le texte final. Un débat très long est allégé : il garde son début, sa fin et ses passages les plus discutés. Le résultat du vote final n'est jamais donné.

Le texte final est complet : un article que l'Assemblée ne réimprime pas, parce qu'il était déjà voté, est repris de la version précédente.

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
| `normal` | prépare les lois dont le sort est définitif depuis la date d'activation | oui : environ 25 centimes par loi en moyenne ; plafonds de 1 $ par jour et 7 $ par mois |

Le champ facultatif « depuis » (format `AAAA-MM-JJ`) ne sert qu'en mode `normal` : il fixe le premier jour de vote traité, par exemple pour rattraper des lois plus anciennes. S'il est rempli au tout premier lancement en mode `normal`, il devient la date d'activation. Laissez-le vide sinon.

Claude répond en différé. Le robot attend jusqu'à 5 heures. Si Claude tarde plus, les pages sont publiées à l'exécution suivante, sans être payées deux fois.

Chaque exécution commence par lancer les tests. Si un test échoue, rien n'est dépensé.

Une loi n'est jamais payée deux fois :

- une loi déjà publiée, en cours ou abandonnée n'est pas redemandée ;
- une seule exécution travaille à la fois, avec une seule demande à Claude à la fois ;
- l'état est envoyé sur GitHub avant chaque demande, puis dès que Claude l'a acceptée. Si l'envoi échoue avant la demande, rien n'est dépensé ;
- si la machine s'arrête juste au moment de la demande, son coût maximal est compté dans le plafond du mois.

## Lire le bilan et le coût

Ouvrez l'exécution dans l'onglet Actions, puis l'étape « Lancer le préparateur ». La dernière ligne, qui commence par « Bilan », donne le nombre de lois retenues, de pages déposées, de pages à vérifier, d'erreurs, d'abandons, le coût de l'exécution, les cumuls du jour et du mois et leurs plafonds. Le plafond du jour est de 1,00 $ ; celui du mois, de 7,00 $ : au-delà, le préparateur s'arrête proprement et reprend le lendemain ou le mois suivant.

## Le rythme

Le robot tourne sur GitHub Actions. Le Worker Cloudflare `siege578-declencheur` (dossier `declencheur/`) le lance toutes les heures, jour et nuit, en mode `normal`. Si GitHub ne répond pas, il fait trois essais au plus. Un passage sans loi nouvelle ne coûte rien.

Le Worker a besoin d'un secret `GITHUB_JETON` : un jeton GitHub limité à ce dépôt, avec la seule permission « Actions : Read and write ». Il est à remplacer avant son expiration (tableau de bord Cloudflare, Workers, `siege578-declencheur`, Settings, Variables and Secrets). Pour mettre le Worker en ligne : `npm run deploy`, depuis `declencheur/`.

- Il regarde tous les votes depuis la date d'activation, enregistrée dans l'état, et prépare ceux qui viennent de devenir définitifs.
- Une loi attend que le compte rendu de son vote final soit publié.
- Pour couper le lancement automatique : onglet Actions, « Préparateur », menu « ··· », « Disable workflow ». « Enable workflow » le relance.

## En cas d'erreur

Une exécution en erreur n'est pas grave : l'état est enregistré quand même, et la suivante reprend où la précédente s'est arrêtée, sans repayer ce qui l'a déjà été.

- **Lien pCloud expiré ou supprimé** : le journal parle du secret `PCLOUD_LIEN_DEPOT`. Recréez le lien de dépôt dans pCloud, mettez à jour le secret, puis relancez `essai-pcloud`.
- **Crédits Claude épuisés** : l'exécution est en erreur et l'accueil de l'application affiche un bandeau rouge, avec la date. Les pages déjà prêtes sont déposées. À chaque passage, les nouvelles lois rejoignent celles qui attendent, sans limite de durée et sans compter d'échec. Rechargez des crédits dans la Console Claude : l'exécution suivante prépare toutes les lois en attente, dans la limite des plafonds, puis retire le bandeau. Le robot ne découvre le manque de crédits que lorsqu'une loi est à préparer.
- **Site de l'Assemblée en maintenance** : le robot attend le passage suivant, sans erreur. L'exécution n'est en erreur, avec un mail de GitHub, qu'une fois toutes les 24 heures. Au retour du site, les votes manqués sont rattrapés.
- **Clé Claude refusée ou absente** : même chose, mettez à jour le secret `ANTHROPIC_API_KEY`.
- **Limite de dépenses atteinte** : 1 $ par jour (heure UTC) ou le plafond du mois. Le préparateur s'arrête sans rien dépenser de plus et l'accueil de l'application affiche un bandeau rouge avec la date de reprise. Les lois qui attendent sont préparées le lendemain, ou le mois suivant. L'exécution n'est pas en erreur. Une limite fixée dans la Console Claude donne le même bandeau que le plafond du mois. Les montants sont dans `preparateur/siege578/budget.py`.
- **L'état n'a pas pu être enregistré** : l'étape « Enregistrer l'état » échoue et affiche le contenu de `donnees/etat.json` dans son journal. Recopiez-le dans le dépôt, sinon des pages déjà payées seront demandées une seconde fois.
- **Scrutin « à examiner »** : il est écarté pour cette fois ; les autres lois sont traitées. Le journal en donne l'identifiant.
- **Scrutin abandonné** : Claude n'a pas réussi à écrire la page, ou elle nommait encore un parti, un groupe ou une personne après correction. Elle n'est pas publiée, et la raison figure sous `abandons` dans `donnees/etat.json`. Pour la redemander (elle sera payée de nouveau), modifiez ce fichier sur GitHub, dans la branche `main`, quand aucune exécution n'est en cours : supprimez la ligne du scrutin sous `abandons`, puis ajoutez sous `en_cours` `"IDENTIFIANT": {"etape": "a_rediger", "fiche": null, "motifs": [], "echecs": 0}`. Attention aux virgules entre les lignes : un fichier mal écrit arrête l'exécution suivante avant toute dépense.

## Les fichiers pour l'application

Tous sont déposés dans le dossier pCloud, au format JSON (UTF-8). pCloud range chaque envoi dans un sous-dossier « Files from Preparateur on … », une centaine au plus par jour : le robot groupe donc ses fichiers, par envois de 4 Mo. L'application cherche dans tous les sous-dossiers. Un fichier n'est jamais modifié : chaque nom contient une empreinte du contenu, et un nouveau dépôt crée un nouveau fichier. L'application doit ignorer tout nom qui ne suit pas exactement ces formats.

**`index-AAAAMMJJTHHMMSSZ.json`**, déposé en dernier. L'application prend le plus récent.

```json
{
  "version": 3,
  "genere_le": "2026-12-18T05:10:00Z",
  "groupes": "groupes-3f2a9c1d7e40.json",
  "lois": [
    {
      "id": "...", "titre": "...", "dernier_vote": "2026-12-17",
      "scrutins": [ { "uid": "VTANR5L17V...", "date": "2026-12-17", "categorie": "sante",
                      "fichier": "2026-12-17_titre-court_VTANR5L17V...-a1b2c3d4e5f6.json" } ]
    }
  ]
}
```

Quand le robot n'a plus de crédits, l'index porte en plus `"alerte": { "type": "credits", "depuis": "2026-12-18" }`. Quand des lois attendent à cause du plafond du mois, `type` vaut `plafond` ; à cause de celui du jour, `plafond_jour`. Il est redéposé à l'apparition de l'alerte et à sa disparition.

**`groupes-EMPREINTE.json`** : pour chaque identifiant de groupe, son nom, son sigle et sa couleur. L'Assemblée donne un nouvel identifiant à un groupe qui change de nom : `suite` mène alors au groupe actuel, et l'application réunit leurs votes sous le nouveau nom. Un groupe en continue un autre s'il apparaît après son dernier vote et s'ils ont en commun plus de la moitié de leurs membres (`partis.py`). `disparu` signale un groupe qui n'existe plus et que rien ne continue. Les deux champs sont absents pour un groupe actuel, et un groupe dont le nom n'a jamais été lu s'appelle « Ancien groupe ».

```json
{ "PO000000": { "nom": "...", "sigle": "...", "couleur": "#RRGGBB" } }
```

**`AAAA-MM-JJ_TITRE-COURT_UID-EMPREINTE.json`** : une loi, sa page et son vote final.

```json
{
  "uid": "VTANR5L17V...", "date": "2026-12-17", "type": "...",
  "titre_officiel": "...",
  "loi": { "id": "...", "titre": "..." },
  "fiche": {
    "titre_simple": "...", "resume": "...", "contexte": "...", "en_chiffres": "...",
    "aujourdhui": "...", "si_pour": "...", "si_contre": "...", "categorie": "sante",
    "articles": [ { "accroche": "...", "texte": "..." } ],
    "modifications": [ { "accroche": "...", "texte": "...", "sort": "refusée", "raison": "...",
                         "auteurs": [ { "nom": "...", "groupe": "SIGLE" } ] } ],
    "questions": [ { "question": "...", "oui": { "texte": "...", "groupes": ["SIGLE"] },
                     "non": { "texte": "...", "groupes": ["SIGLE"] } } ]
  },
  "a_verifier": false,
  "texte": "2026-12-17_texte-VTANR5L17V...-0a1b2c3d4e5f.json",
  "debats": [ { "titre": "En commission, première lecture", "date": "2026-01-21",
                "fichier": "2026-01-21_debat-VTANR5L17V...-01-9f8e7d6c5b4a.json" } ],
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

Dans les textes de la page, `**…**` marque un passage important, surligné, et `==…==` un chiffre à mettre en avant. `en_chiffres` peut être vide. `sort` vaut `acceptée`, `refusée`, `retirée` ou `sans objet`. `categorie` vaut `sante`, `economie`, `logement`, `famille`, `environnement`, `ecole`, `justice` ou `etat`.

`position` vaut `pour`, `contre`, `abstention` ou `null` (autant de pour que de contre, ou aucune voix) ; à égalité avec l'abstention, le pour ou le contre l'emporte. `a_verifier` à `true` signale une page qui n'a pas passé tous les contrôles, même corrigée. Les défauts restants sont gardés sous `remarques` dans `donnees/etat.json`. Une page où un nom de parti, de groupe ou de personne est détecté n'est jamais déposée.

`deputes` donne le vote de chaque député. Sans `vote`, le député n'a pas voté. `cause` en donne la raison officielle quand elle existe : `PAN` (préside l'Assemblée) ou `PSE` (préside la séance). L'Assemblée ne publie les présences qu'en commission, jamais dans l'hémicycle : rien ne dit donc si un non-votant était absent. Les valeurs vides ou fausses sont omises.

**`AAAA-MM-JJ_texte-UID-EMPREINTE.json`** : le texte complet de la loi. `t` vaut `division` (titre, chapitre…), `article`, `mention` (« (Supprimé) ») ou `alinea`.

```json
{ "uid": "VTANR5L17V...", "titre": "...", "blocs": [ { "t": "article", "x": "Article 1er" }, { "t": "alinea", "x": "..." } ] }
```

**`AAAA-MM-JJ_debat-UID-RANG-EMPREINTE.json`** : les débats sur cette loi dans une réunion de commission ou une séance.

```json
{
  "uid": "VTANR5L17V...", "titre": "En séance, première lecture", "date": "2026-01-28",
  "video": "https://videos-diffusion.assemblee-nationale.fr/....smil/master.m3u8",
  "orateurs": [ { "nom": "Mme la présidente", "id": "PA0000" }, { "nom": "M. ...", "id": "PA0001", "groupe": "PO000000" } ],
  "paroles": [
    { "titre": 2, "texte": "Article 1er" },
    { "orateur": 0, "texte": "...", "debut": 920 },
    { "texte": "(L'amendement no 12 n'est pas adopté.)" }
  ]
}
```

`orateur` est la place dans la liste `orateurs`. Sans titre ni orateur, la parole est une note du compte rendu. Le groupe est celui du député au moment du dépôt ; il manque pour le gouvernement et pour qui préside.

`video` et `debut` sont facultatifs. `video` est l'adresse donnée par la page du compte rendu de la séance, gardée si la vidéo est encore en ligne (`preparateur/siege578/videos.py`). `debut` est la seconde de la vidéo où commence la parole : c'est l'attribut `stime` du compte rendu. Les réunions de commission n'en ont pas.

**À cacher avant le vote**, pour ne pas influencer l'utilisateur :

- `titre_officiel` : il nomme souvent des élus ;
- les `auteurs` des modifications et les `groupes` des réponses ;
- `resultat` ;
- `groupes` (les positions et décomptes) et `deputes` du scrutin ;
- les débats, qui nomment élus et groupes et donnent les résultats.

Ils s'affichent seulement une fois le vote donné.

## La salle en fond

Derrière les cinq pages principales, l'application montre la salle des séances depuis le siège 343. Tout vient de `android/app/src/main/assets/salle` :

- `px`, `nx`, `py`, `ny`, `pz`, `nz` : les six faces d'une image à 360°, calculées par Blender ;
- `personnes.mp4` : une boucle muette de 10 secondes qui contient, côte à côte, une vignette par personne ou par groupe en mouvement ;
- `personnes.json` : pour chaque vignette, sa direction dans la salle, sa taille et sa place dans la vidéo.

`FondSalle.kt` dessine l'image, puis pose les vignettes par-dessus. La salle garde sa lumière ; `surSalle()` et `hautSurSalle()` (`Composants.kt`) mettent une ombre douce derrière les textes posés sur elle. `Regard.kt` suit le capteur de rotation : 1° réel donne 1° dans la salle, l'inclinaison est la vraie, et l'estrade est toujours devant soi au départ. La première mesure du capteur, vide, est ignorée. Les images et la vidéo ne sont confiées à OpenGL que pendant un dessin : quitter la page le coupe à tout moment. Le capteur, la vidéo et le dessin s'arrêtent dès que la salle ne se voit plus. Si le téléphone n'a pas OpenGL ES 3.0, ou si une image est illisible, le fond habituel reste.

## Lancer les tests chez soi

Il faut Python 3.13 ou plus. Depuis le dossier `preparateur/` :

```
python -m venv .venv
.venv/Scripts/python -m pip install -e ".[dev]"
.venv/Scripts/python -m pytest -q -W error
```

(Sous Linux ou macOS, remplacez `.venv/Scripts/python` par `.venv/bin/python`.) Les tests n'utilisent ni clé ni réseau. Pour voir les lois retenues sans rien envoyer ni dépenser : `python -m siege578.cli --mode normal --a-blanc`.
