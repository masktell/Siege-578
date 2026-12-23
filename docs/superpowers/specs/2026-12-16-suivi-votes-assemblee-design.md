# Siège 578 — Conception

Identité Android : `fr.siege578` ; base locale : `siege578.db` ; format d'export des votes : `siege578-votes`.

## 1. Intention

L'application permet de **voter soi-même, au fil de l'année, sur les mêmes textes que les députés**, puis de découvrir dans un tableau de bord **de quel groupe politique on est le plus proche**, d'après des votes réels plutôt que des discours.

Le nombre de votes par jour **n'est pas fixé** : il dépend de ce que l'Assemblée a voté. Chaque vote doit se comprendre en **1 à 2 minutes de lecture** : ce qu'on vote, pourquoi, les arguments pour et contre. Le tout est résumé par IA à partir des débats officiels.

L'application tourne sur un téléphone Android. Chacun vote pour soi, sur son propre téléphone (§7).

## 2. Objectifs, non-objectifs, anti-objectifs

**Objectifs (v1)**
- Chaque jour de séance, **choisir les votes** (scrutins publics) de l'Assemblée nationale (17e législature) qui changent quelque chose de concret dans la vie des gens, sans nombre fixe.
- Pour chaque vote sélectionné : une fiche IA lisible en 1 à 2 minutes.
- Afficher ces votes **par catégorie**.
- Permettre à l'utilisateur de voter Pour, Contre ou Abstention. Le vote est stocké **uniquement sur le téléphone**.
- Après son vote, montrer le résultat et la position de chaque groupe politique.
- Un tableau de bord qui donne le taux d'accord avec chaque groupe.
- À l'ouverture, l'application compte les nouveaux votes ; un bouton ouvre un calendrier pour choisir les jours à importer.
- Pour la phase de test : **1 vote par semaine, tiré au hasard, sur le dernier mois, 5 au maximum au total**. Le choix des votes du jour commence après la phase de test.
- La phase de test se fait avec 4 fiches.
- Un coût IA visé de **1 à 2 € par mois**, avec un **plafond strict de 5 € par mois**.

**Non-objectifs (v1)**
- Pas d'affichage des votes non sélectionnés.
- Pas de compte, pas de synchronisation, pas de version web ou iOS.
- Pas de Sénat, pas de votes en commission.
- Pas de notifications.
- Pas de rattrapage de toute la législature.

**Anti-objectifs (échec même si « ça marche »)**
- **Des fiches orientées.** Si les résumés penchent d'un côté, le tableau de bord est faussé. La neutralité prime sur l'élégance du texte.
- **Montrer les positions des partis avant que l'utilisateur ait voté.** Elles influenceraient son vote.
- **Des votes qui quittent le téléphone**, y compris par la sauvegarde Google.
- **Une fiche trop longue** : au-delà de 2 minutes de lecture, elle ne sert plus.
- **Une facture IA qui dépasse 5 € par mois.**
- **Une actualisation lente ou gourmande en données mobiles.**

## 3. Données sources (vérifiées le 2026-12-16)

Source : données ouvertes officielles, `https://data.assemblee-nationale.fr/static/openData/repository/17/…`. Ce sont des archives ZIP complètes, régénérées environ une fois par jour, sans téléchargement incrémental possible.

| Fichier | Taille ZIP | Contenu |
|---|---|---|
| `loi/scrutins/Scrutins.json.zip` | 32 Mo | 10 459 scrutins, un JSON par scrutin |
| `loi/dossiers_legislatifs/Dossiers_Legislatifs.json.zip` | 12 Mo | 3 535 dossiers et 8 039 documents |
| `vp/syceronbrut/syseron.xml.zip` | 66 Mo | 702 comptes rendus de séance (XML) |
| `amo/deputes_actifs_mandats_actifs_organes/AMO10_….json.zip` | 5 Mo | Députés, groupes (`organeRef` → nom) |

**Ce que contient un scrutin** (exemple `VTANR5L17V9999`) :
- `uid`, `numero`, `dateScrutin`, `typeVote.libelleTypeVote`, `sort.code` (adopté ou rejeté) et `titre` ;
- `seanceRef`, qui fait le lien avec le compte rendu de la séance ;
- `objet.dossierLegislatif.dossierRef` (par exemple `DLR5L17N54608`) et son `libelle`, qui font le lien avec la loi ;
- `ventilationVotes.organe.groupes.groupe[]`, avec pour chaque groupe `organeRef`, `vote.positionMajoritaire` (pour, contre ou abstention) et `decompteVoix`.

**Volumes observés :**
- Environ **5 000 scrutins par an**.
- Répartition par type : 10 345 « scrutin public ordinaire » (surtout des amendements), 85 « solennel », 29 « motion de censure ».
- **56 % des scrutins n'ont pas de `dossierRef`.** Leur titre nomme pourtant le texte, par exemple « l'amendement n° X de M. Y à l'article 4 du projet de loi visant la relance… ».

**Comptes rendus :**
- Environ 40 000 mots par séance (≈ 55 000 tokens). Le texte est découpé en `<point>` (intitulé, numéro d'article, `lienAdt` vers les amendements) et en `<paragraphe>` avec l'orateur et son groupe.
- On rattache un compte rendu à un scrutin par la `seanceRef` commune.

## 4. Principe

Un **préparateur** automatique tourne sur GitHub Actions et fait tout le travail lourd : téléchargement, sélection, fiches IA. Il dépose des fichiers JSON légers dans un dossier pCloud, et l'application ne télécharge que ces fichiers.
- L'actualisation est rapide, la clé d'IA reste côté serveur (secret GitHub) et les votes restent sur le téléphone.
- Les données ont jusqu'à 24 h de retard, ce qui est sans conséquence puisque la source est elle-même quotidienne.
- Chaque fiche porte sur un vote sélectionné et s'appuie sur le seul passage de débat qui le concerne.
- Le dépôt GitHub ne contient aucune donnée personnelle.

## 5. Architecture

```
data.assemblee-nationale.fr ──(1×/jour)──▶ Préparateur (GitHub Actions, Python)
                                              │  télécharge, choisit les votes,     
                                              │  extrait le débat, rédige la fiche (Claude)
                                              ▼
                                   Dossier pCloud (JSON)
                                              │  HTTPS, quelques centaines de Ko
                                              ▼
                                   App Android (Kotlin + Jetpack Compose)
                                   base locale Room : données + VOS votes
```

Le préparateur et l'application vivent dans un même dépôt GitHub, dans deux dossiers : `preparateur/` et `android/`.

## 6. Le préparateur

### 6.1 Déclenchement et état
- Exécution planifiée chaque jour à 3 h (heure de Paris), pour les votes de l'avant-veille : leurs données ont eu le temps d'être publiées. Un lancement manuel est possible (`workflow_dispatch`).
- **État versionné** dans le dépôt :
  - les scrutins déjà sélectionnés et traités ;
  - les jours de séance déjà traités ;
  - le cumul des dépenses IA du mois.
- Chaque exécution ne traite que les **nouveaux jours de séance**. Les archives source ne sont pas versionnées.
- **Phase de test** : le mode `--mode test`, lancé à la main, traite le dernier mois à raison de 1 vote par semaine, 5 au maximum au total.
- **Passage au rythme normal** : il commence à la date d'activation. Les votes de test sont conservés. Un paramètre `--depuis AAAA-MM-JJ` permet de rattraper des jours plus anciens, sur demande.

### 6.2 Sélection des votes
- **Mode test** : pour chaque semaine (lundi à dimanche) du dernier mois, on tire **1 scrutin au hasard** parmi tous ceux de la semaine, 5 au maximum au total. Une semaine sans scrutin est ignorée.
- Ce tirage est **reproductible** : la graine est dérivée de la semaine.
- **Mode normal** : pour chaque jour de séance, sans nombre fixe, 5 votes au plus, tous expliqués par le débat : ceux pris d'office, puis les mieux notés.
  - Les votes sur un texte entier et les motions sont pris d'office, avec une seule motion par sujet.
  - Claude Haiku 5.5 note les autres sur 4 : l'effet sur la vie de personnes, quel que soit leur métier ou leur situation (3 au moins), et la facilité à se représenter ce qui change (3 au moins).
  - Il ne connaît ni le résultat, ni le nom, ni le groupe des orateurs. Deux votes sur la même question ne donnent qu'une fiche.
  - Une phrase dit au lecteur pourquoi ce vote a été choisi.
- Coût du tri : moins de 2 centimes par jour de séance. Le plafond mensuel s'applique aussi au tri.

### 6.3 Rattachement à la loi
Le rattachement ne concerne que les scrutins sélectionnés.
1. Si le scrutin a un `dossierRef`, on l'utilise.
2. Sinon, on extrait du `titre` le nom du texte et on le compare aux titres des dossiers législatifs, en s'appuyant aussi sur les scrutins de la même séance qui ont un `dossierRef`.
3. Si rien ne correspond, le scrutin va dans « Autres votes ».

Le préparateur journalise les rattachements incertains.

### 6.4 Extraction du passage de débat
Dans le compte rendu de la séance (`seanceRef`), on repère le passage qui concerne le scrutin :
- pour un amendement, le point qui porte le numéro de l'amendement (`lienAdt`) ;
- pour un sous-amendement, le débat à partir de la présentation de l'amendement qu'il modifie ;
- pour un article, le point de l'article ;
- pour l'ensemble d'un texte, les explications de vote.

On garde ce passage, avec un peu de contexte autour, limité à environ **15 000 tokens**. Si on ne trouve rien, la fiche est rédigée à partir du titre et du dossier seuls, et elle est marquée `debat_trouve: false`.

### 6.5 La fiche IA
- **Modèle : Claude Sonnet 5.6** (`claude-sonnet-5-6`), via le SDK Python officiel `anthropic`, avec sorties structurées (`output_config.format`, schéma JSON).
- **API Batch** (−50 % sur le prix).
- **Connexion au compte Claude Console** : une clé d'API dédiée au projet, enregistrée en secret GitHub (`ANTHROPIC_API_KEY`). Elle n'est jamais dans le code, dans l'application Android ni dans les journaux. Les tests tournent aussi sur GitHub Actions : aucune clé n'est nécessaire sur le PC.
- Second garde-fou côté Console : crédits prépayés, rechargement automatique désactivé.

**Contenu d'une fiche**, environ 320 à 370 mots, 400 au plus, pour un lecteur qui n'y connaît rien :
- `titre_simple` : un titre qui fait comprendre ce qui est voté ;
- `situation` : un exemple imaginé et développé (« Imaginez… »), qui montre les personnes concernées des deux côtés ;
- `contexte` : ce qu'on vote exactement (loi, article, amendement, sous-amendement), dans quelle loi, et ce que prévoyait la proposition de départ ;
- `aujourdhui`, `si_pour`, `si_contre` : la règle actuelle, puis ce qui se passe selon le résultat ;
- `en_chiffres` : les chiffres cités dans le débat, avec leur période et leur source ;
- `categorie` : santé, économie et travail, logement et transports, famille et solidarité, environnement et agriculture, école et culture, justice et sécurité, État et international ;
- `arguments_pour` : chaque argument a une accroche, une explication et le ou les groupes qui le portent ;
- `arguments_contre_fond` : opposés sur le principe ;
- `arguments_contre_insuffisant` : favorables à l'idée mais jugeant la mesure insuffisante ou mal conçue ; cette liste peut être vide.

`aujourdhui` et `en_chiffres` restent vides si le débat n'en dit rien. Dans les textes, `**…**` marque le gras et `==…==` un chiffre à mettre en avant.

**Neutralité :**
- Le prompt impose l'absence de jugement et de recommandation, l'attribution de chaque argument à un groupe, et le vocabulaire chargé rapporté entre guillemets.
- Côté équilibre, la liste « pour » et l'ensemble des listes « contre » doivent avoir à peu près le même nombre de puces (écart de 1 au plus).
- Une **seconde lecture automatique** est faite par Claude avec un prompt de relecteur. En cas d'échec, la fiche est régénérée une fois. Si elle échoue encore, elle est publiée avec `a_verifier: true`, sauf si elle nomme encore un parti, un groupe ou un élu : elle est alors abandonnée, avec sa raison dans l'état.

**Coût :**
- Environ 45 votes/mois × (≈ 15 000 tokens d'entrée + relecture), soit ≈ 0,8 M tokens d'entrée et ≈ 0,1 M de sortie.
- Au tarif Batch de Sonnet 5.6 (1 $/M en entrée, 5 $/M en sortie), une fiche relue coûte **≈ 0,04 à 0,06 $**, corrections comprises. La relecture se fait à effort réduit (`low`).
- **Plafond : 5 €/mois.** Avant chaque lot, le préparateur estime le coût (comptage de tokens). Il s'arrête proprement si le cumul mensuel dépasserait le plafond. Les jours non traités sont repris le mois suivant.
- Le coût réel de chaque appel (champ `usage`) est enregistré dans l'état.
- **Phase de test** : 5 votes au plus, soit **≈ 0,15 à 0,25 $** au total.
- Coût mesuré pendant la phase de test : 0,24 $ pour 4 fiches.

### 6.6 Stockage sur pCloud

```
GitHub Actions ──(lien de dépôt)──▶ pCloud / dossier du projet ──(lien public de lecture)──▶ application
```

**Deux liens limités à un dossier** : aucun ne donne accès au reste du compte.
- **Lien de dépôt** : secret GitHub `PCLOUD_LIEN_DEPOT`. Il permet seulement d'ajouter des fichiers dans ce dossier (`uploadtolink`, sans compte).
- **Lien de lecture** : lien public du dossier (`showpublink`, puis `getpublinkdownload`, sans compte). Il est inscrit dans le code de l'application (`LIEN_LECTURE`) et donc public. Tout le monde peut lire les fiches, jamais les votes des utilisateurs ni le reste du compte pCloud.
- Serveur selon la région du compte : `api.pcloud.com` (États-Unis) ou `eapi.pcloud.com` (Europe).

**Un dépôt n'écrase jamais un fichier** : pCloud renomme en cas de conflit. Chaque nom est donc unique et lié au contenu, dans un dossier plat :
- `{date}_{titre-court}_{uid}-{empreinte}.json` : la fiche, la date, le type, le titre officiel, le résultat, la position et le décompte par groupe ;
- `groupes-{empreinte}.json` : `organeRef` → nom, sigle, couleur ;
- `index-{AAAAMMJJTHHMMSSZ}.json` : déposé **en dernier**. Il liste les lois, leurs scrutins et le nom exact de chaque fichier.

L'application liste le dossier, prend l'index le plus récent, puis ne télécharge que les fichiers qu'elle n'a pas. Les anciennes versions restent dans le dossier ; elles sont très légères et l'utilisateur peut les supprimer.

GitHub ne garde que le code et l'état du préparateur : scrutins traités, dépenses, brouillons en cours et liste des fichiers déposés. Une fiche n'est marquée terminée qu'après le dépôt réussi de son index.

**Avant le vote**, l'application n'affiche ni le titre officiel (il nomme souvent des élus), ni les groupes qui portent les arguments, ni le résultat.

## 7. L'application Android

**Technique :** Kotlin, Jetpack Compose, Room pour le stockage local et un client HTTP simple. On vise Android 8 ou plus (API 26). L’application s’installe à partir d’un APK signé (voir « Partage de l’APK »), sans passer par le Play Store. L’APK de debug ne sert qu’au développement.

**Actualisation :** à l'ouverture, l'application tient à jour les votes déjà importés et compte les nouveaux. Le bouton « Actualiser », une flèche ronde, ouvre un calendrier : chaque jour porte le nombre de votes absents de l'application, on touche les jours voulus (ils passent au vert), puis « Importer ». Si elle échoue, l'application reste utilisable hors ligne avec les dernières données. Le nombre affiché sur la flèche ne compte que les votes manquants à partir du jour le plus récent déjà importé ; les plus anciens restent dans le calendrier.

**Écrans :**

```
┌ À voter ──────────────────────── ⟳ ┐   ┌ Vote ────────────────────────────┐
│ Relance du logement                 │   │ Supprimer l'exonération …        │
│   • Amendement – article 4  ● à voter│  │ Loi : relance du logement        │
│ Budget 2027                         │   │ Ce qu'on vote · Pourquoi         │
│   • Vote final            ✔ Contre  │   │ Pour · Contre (fond)             │
│─────────────────────────────────────│   │ Contre (insuffisant)             │
│ [À voter] [Votés] [Tableau de bord] │   │ [ Pour ] [ Contre ] [ Abstention ]│
└─────────────────────────────────────┘   │ — après votre vote —             │
                                          │ Adopté 76–60 · positions groupes │
┌ Tableau de bord ────────────────────┐   └──────────────────────────────────┘
│ Vous avez voté 37 fois              │
│ Groupe A   ███████████░  81 % (37)  │
│ Groupe B   ███████░░░░░  58 % (37)  │
│ Groupe C   ███░░░░░░░░░  24 % (35)  │
└─────────────────────────────────────┘
```

1. **Liste** : « À voter » (les textes sans réponse) et « Votés » (ceux où l'utilisateur a voté), chacun rangé par catégorie, du plus récent au plus ancien dans chacune. En haut, un camembert donne la part de chaque catégorie.
2. **Vote** : la fiche, les trois boutons, puis, **seulement après le vote**, le résultat et la position de chaque groupe. L'utilisateur peut modifier son vote ensuite.
3. **Tableau de bord** : le taux d'accord avec chaque groupe.

4. **Paramètres** : le lien de lecture pCloud, dans un champ que l'on peut copier mais pas modifier.
   - Un message clair s'affiche en cas de problème : lien supprimé ou expiré (installer la dernière version), dossier sans fiches, pas de connexion.
5. **Mes votes** (écran séparé des Paramètres) : exporter ses votes dans un fichier JSON enregistré sur l'appareil, à l'endroit choisi, et importer un tel fichier. Rien n'est envoyé sur le réseau. Le lien pCloud n'est jamais dans ce fichier.
6. **Définitions** (à venir) : une page qui explique simplement les principaux mots de l'Assemblée.
   - Par exemple : loi, projet et proposition de loi, amendement, sous-amendement, article, scrutin public, première et nouvelle lecture, commission, groupe politique, abstention, motion de censure.
   - Une ou deux phrases neutres par mot. Les textes sont dans l'application : lisibles hors ligne, sans appel à l'IA.
7. **Prompts** (à venir) : tous les prompts envoyés à Claude (rédaction, relecture, correction) sont lisibles dans l'application, modifiables, et réinitialisables au texte d'origine.
   - Un prompt modifié ne vaut que pour les fiches suivantes. Les contrôles automatiques de neutralité restent actifs.
8. **Détail des votes**. Visible seulement après son propre vote.
   - **Hémicycle** : le dessin des sièges, comme sur le site de l'Assemblée, chaque siège coloré selon le vote.
   - **Liste nominative** : le vote de chaque député (pour, contre, abstention, n'a pas voté).
   - **Recherche** par groupe ou par député : tous ses votes, parmi tous les scrutins de l'application.
   - Données vérifiées le 2026-12-23 : chaque scrutin donne, par groupe, les votants (`acteurRef`, `numPlace`, `parDelegation`) pour, contre, en abstention et `nonVotants` (cause `PAN` : préside l'Assemblée, `PSE` : préside la séance). Les 574 députés de l'archive AMO ont un `placeHemicycle`.
   - Abstention et absence sont différentes. Les absents ne sont pas listés : ils se déduisent des députés en fonction à la date du vote, et la source ne dit pas s'ils étaient absents ou présents sans voter. Libellé : « Non-votant ».
   - `miseAuPoint` : corrections déclarées après coup, sans effet sur le résultat. À signaler à part.
   - Le préparateur dépose ces données (fichier séparé de la fiche, une liste commune des députés avec nom, groupe et siège). Aucun appel à l'IA, donc sans coût.
   - Présences vérifiées le 2026-12-23 dans l'agenda officiel (`vp/reunions/Agenda.json.zip`) : 3 755 réunions de commission ont une liste de présents, aucune des 1 241 séances publiques. L'application affiche donc seulement « Non-votant ».
   - Position des sièges : relevée sur le plan officiel du site (`/dyn/vos-deputes/hemicycle`), dont les numéros sont ceux de `numPlace`. Les 574 députés y ont une place.
   - Une page par député et par groupe : taux d'accord, votes identiques et différents par catégorie, nombre de pour, de contre et d'abstentions ou non-votes, puis les listes de votes.
9. **Charte graphique** : thème sombre « cyber supervision », sérieux mais pas neutre.
   - Code couleur à la place du texte : vert pour, rouge contre, gris abstention. Une description reste disponible pour les lecteurs d'écran. Avant le vote, les trois boutons gardent la même couleur, pour n'en favoriser aucun.
   - Listes de votes et positions des groupes en menus déroulants, fermés par défaut. Une ligne de vote ne montre que son intitulé et sa date (JJ/MM/AA).
10. **Téléchargement** : le README donne un lien vers le dernier APK, publié dans les « Releases » du dépôt et mis à jour à chaque version.
11. **Évolution des partis** (à venir) :
   - Un député peut changer de groupe : chaque vote garde le groupe du jour (déjà en place), sa page suit la personne.
   - Un groupe qui change seulement de nom reste le même : nouveau nom affiché, historique conservé (comme le FN devenu RN).
   - Un groupe sans prédécesseur est un nouveau groupe. Un groupe disparu n'est plus affiché, sauf si une case « Afficher les partis disparus » est cochée.
   - Constat : l'Assemblée donne un nouvel identifiant à un groupe renommé ou recréé, et le champ `organePrecedentRef` est vide. Exemple : `PO847173` (jusqu'au 2025-07-10) puis `PO872880` (UDR, depuis le 2025-09-08), 15 députés communs sur 16.
12. **Images** : la photo officielle sur la page d'un député, prise à la volée sur le site de l'Assemblée (`/dyn/static/tribun/17/photos/carre/NUMERO.jpg`) et jamais enregistrée. Aucun logo de groupe n'y est publié : la page d'un parti montre seulement son nom.
13. **Hémicycle en 3D** : les vraies places, vues de trois quarts à l'ouverture, sièges colorés selon le vote. Un doigt fait tourner la salle, deux doigts l'agrandissent. C'est la salle réelle (colonnes, balcon, galeries, tapisserie, tribune) d’après de vraies photos libres ; les murs disparaissent vus de dessus ou de dos ; les non-votants gardent le velours rouge sombre.
14. **Statistiques** : des sous-onglets dans le tableau de bord. « Moi » reprend l'accord avec les partis, au total ou par catégorie (un graphique chacune, du parti le plus proche au plus éloigné) ; d'autres classent partis et députés : le plus d'abstentions et de non-votes, les votes contre leur propre groupe, la cohésion des groupes. Les pages d’un parti et d’un député et la recherche portent elles aussi sur tous les votes de l’application ; un texte pas encore voté y figure sans le choix du parti ou du député, et chaque ligne de classement écrit son calcul en toutes lettres.
   - Les classements portent sur tous les scrutins présents dans l'application, que l'utilisateur y ait voté ou non. Le calcul se fait sur le téléphone.
   - Les non-inscrits ne forment pas un groupe : ni cohésion, ni « vote différent de leur groupe ». Présider l'Assemblée ou la séance n'est pas compté comme un non-vote.
15. **Annuler un vote** : le scrutin redevient « à voter » ; résultat et positions se cachent de nouveau.
16. **Lire le débat** : le compte rendu officiel, mis en forme, avec les orateurs à la couleur de leur groupe. Il s'ouvre sur le débat du vote ; « Toute la séance » montre le reste. Il est téléchargé à l'ouverture ; la fiche et le vote des députés, eux, restent sur le téléphone. Visible seulement après le vote, car il nomme élus et groupes et donne le résultat.

**Partage de l'APK** : l'APK peut être donné à d'autres personnes.
- L'APK contient le lien de lecture des fiches, mais ni lien de dépôt, ni clé, ni donnée personnelle.
- Ce lien ne permet que de lire : l'application n'écrit jamais sur pCloud et n'a pas de fonction pour le faire. Le lien de dépôt reste dans les secrets GitHub.
- Chacun garde ses votes sur son propre téléphone. Personne ne voit les votes des autres, pas même celui qui a partagé l'application.
- L'APK partagé est une version « release » signée avec une clé conservée hors du dépôt, pour que les mises à jour s'installent sans perdre les votes.

**Calcul du taux d'accord :**
- Pour chaque groupe : le nombre de scrutins où le vote de l'utilisateur est égal au choix du groupe, divisé par le nombre de scrutins où l'utilisateur a voté.
- Dans toutes les statistiques, s'abstenir et ne pas voter comptent pour la même chose : « Abstention / non-vote ». Un groupe dont aucun député n'a voté a donc cette position, et l'abstention de l'utilisateur lui correspond.
- La majorité d'un groupe se calcule sur ses seuls votants : compter les absents la mettrait presque toujours en abstention.
- Une motion de censure ne recense que les « pour » : ne pas la voter compte aussi comme « Abstention / non-vote ».
- Une abstention qui rencontre une abstention compte comme un accord.
- À égalité avec l'abstention, le pour ou le contre l'emporte. Une égalité entre pour et contre rejoint le même ensemble, « Abstention / non-vote / égalité » : aucun scrutin n'est laissé de côté pour un groupe.
- Tous les scrutins ont le même poids.
- On affiche le nombre de votes communs.

**Vos votes :**
- Ils sont stockés dans une table Room (`scrutinUid`, choix, date) et ne sont jamais envoyés sur le réseau.
- La sauvegarde automatique Android (Google Drive) est **désactivée**.
- Un bouton **Exporter / Importer mes votes** passe par un fichier JSON local, pour changer de téléphone.
