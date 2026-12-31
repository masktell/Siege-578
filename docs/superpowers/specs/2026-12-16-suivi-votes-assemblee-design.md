# Siège 578 — Conception

Identité Android : `fr.siege578` ; base locale : `siege578.db` ; format d'export des votes : `siege578-votes`.

## 1. Intention

L'application permet de **voter soi-même, au fil de l'année, sur les mêmes lois que les députés**, puis de découvrir dans un tableau de bord **de quel groupe politique on est le plus proche**, d'après des votes réels plutôt que des discours.

Seuls comptent les votes qui ont **fixé pour de bon le sort d'un texte**. Chaque loi a une page vulgarisée, écrite par IA à partir de tout son historique officiel : ce qu'elle fait, ses principaux articles, les principaux changements demandés, et les arguments des deux camps face à face.

L'application tourne sur un téléphone Android. Chacun vote pour soi, sur son propre téléphone (§7).

## 2. Objectifs, non-objectifs, anti-objectifs

**Objectifs (v1)**
- Retenir **chaque vote final d'une loi, d'une proposition de loi ou d'une résolution** (17e législature) dont le sort est définitif.
- Pour chacun : une page IA, le texte de loi complet et tous les débats à l'Assemblée.
- Afficher ces votes **par catégorie**.
- Permettre à l'utilisateur de voter Pour, Contre ou Abstention. Le vote est stocké **uniquement sur le téléphone**.
- Après son vote, montrer le résultat et la position de chaque groupe politique.
- Un tableau de bord qui donne le taux d'accord avec chaque groupe.
- À l'ouverture, l'application compte les nouveaux votes ; un bouton ouvre un calendrier pour choisir les jours à importer.
- Un **plafond strict de 1 $ par jour et 7 $ par mois** pour l'IA.

**Non-objectifs (v1)**
- Pas d'affichage des votes non sélectionnés.
- Pas de compte, pas de synchronisation, pas de version web ou iOS.
- Pas de vote sur un texte encore en discussion, un amendement, un article isolé ou une motion.
- Pas de débats du Sénat.
- Pas de notifications.
- Pas de rattrapage de toute la législature.

**Anti-objectifs (échec même si « ça marche »)**
- **Des pages orientées.** Si les résumés penchent d'un côté, le tableau de bord est faussé. La neutralité prime sur l'élégance du texte.
- **Montrer les positions des partis avant que l'utilisateur ait voté.** Elles influenceraient son vote.
- **Des votes qui quittent le téléphone**, y compris par la sauvegarde Google.
- **Une facture IA qui dépasse le plafond.**
- **Une actualisation lente ou gourmande en données mobiles.**

## 3. Données sources (vérifiées le 2026-12-16)

Source : données ouvertes officielles, `https://data.assemblee-nationale.fr/static/openData/repository/17/…`. Ce sont des archives ZIP complètes, régénérées environ une fois par jour, sans téléchargement incrémental possible.

| Fichier | Taille ZIP | Contenu |
|---|---|---|
| `loi/scrutins/Scrutins.json.zip` | 32 Mo | 10 459 scrutins, un JSON par scrutin |
| `loi/dossiers_legislatifs/Dossiers_Legislatifs.json.zip` | 12 Mo | 3 535 dossiers et 8 039 documents |
| `loi/amendements_div_legis/Amendements.json.zip` | 390 Mo | Tous les amendements ; seules les parties utiles sont lues, à distance |
| `vp/syceronbrut/syseron.xml.zip` | 66 Mo | 702 comptes rendus de séance (XML) |
| `amo/deputes_actifs_mandats_actifs_organes/AMO10_….json.zip` | 5 Mo | Députés, groupes (`organeRef` → nom) |

Les textes et les rapports de commission se lisent sur `https://www.assemblee-nationale.fr/dyn/opendata/{uid}.html`. La page du dossier au Sénat donne le texte qu'il a voté.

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

Un **préparateur** automatique tourne sur GitHub Actions et fait tout le travail lourd : téléchargement, choix, pages IA. Il dépose des fichiers JSON légers dans un dossier pCloud, et l'application ne télécharge que ces fichiers.
- L'actualisation est rapide, la clé d'IA reste côté serveur (secret GitHub) et les votes restent sur le téléphone.
- Les données ont jusqu'à 24 h de retard, ce qui est sans conséquence puisque la source est elle-même quotidienne.
- Chaque page porte sur une loi et s'appuie sur tout son historique.
- Le dépôt GitHub ne contient aucune donnée personnelle.

## 5. Architecture

```
data.assemblee-nationale.fr ──(1×/jour)──▶ Préparateur (GitHub Actions, Python)
                                              │  télécharge, choisit les lois,
                                              │  réunit l'historique, écrit la page (Claude)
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
- Exécution toutes les heures, jour et nuit, lancée par un Worker Cloudflare (`declencheur/`) qui appelle GitHub (`workflow_dispatch`). Après une erreur, le passage suivant réessaie. Un lancement manuel est possible.
- **État versionné** dans le dépôt : lois publiées, pages en cours, abandons, cumul des dépenses IA du mois. Les archives source ne sont pas versionnées.
- L'état est mis à l'abri sur GitHub avant et après chaque demande payante (`outils/enregistrer-etat.sh`) ; sans cet envoi, aucune demande ne part.
- Un paramètre `--depuis AAAA-MM-JJ` permet de rattraper des lois plus anciennes.

### 6.2 Choix des votes
- Le vote porte sur l'ensemble du texte ou sur son article unique, et l'Assemblée en publie le détail nominatif.
- Son sort est définitif : résolution ; adoption dans les mêmes termes par les deux chambres ; texte de commission mixte paritaire voté par les deux ; lecture définitive ; proposition de loi rejetée en première lecture par l'Assemblée, première saisie.
- Les autres votes sont revus à chaque passage, jusqu'à ce que le sort du texte soit connu.

### 6.3 Historique
- Pour chaque loi : parcours, texte de départ et exposé des motifs, versions, amendements débattus et leur sort, rapport de la commission mixte paritaire, débats en commission et en séance, texte final.
- Le texte final est reconstitué en entier : les articles déjà votés, que l'Assemblée ne réimprime pas, viennent de la version précédente.
- Les débats de commission viennent des rapports, ceux de séance des comptes rendus. Dans une séance, seules les parties consacrées à la loi sont gardées.
- Un débat trop long garde pour l'IA son début, sa fin et ses passages les plus discutés. L'application, elle, le montre en entier.

### 6.4 La page
- **Modèle : Claude Sonnet 5.6** (`claude-sonnet-5-6`), via le SDK Python officiel `anthropic`, avec sorties structurées et **API Batch** (−50 % sur le prix). Un seul appel lit tout l'historique.
- **Connexion au compte Claude Console** : une clé d'API dédiée au projet, en secret GitHub (`ANTHROPIC_API_KEY`), jamais dans le code, l'application ou les journaux. Crédits prépayés, rechargement automatique désactivé.

**Contenu :**
- `titre_simple`, `resume`, `contexte`, `aujourdhui`, `si_pour`, `si_contre`, `en_chiffres`, `categorie` ;
- `articles` : les principaux articles, avec une accroche et une explication ;
- `modifications` : les principaux changements demandés, leur sort, sa raison et leurs auteurs ;
- `questions` : les points discutés, avec la réponse de chaque camp et les groupes qui la portent.

Dans les textes, `**…**` marque le gras et `==…==` un chiffre à mettre en avant.

**Neutralité :**
- Le prompt impose l'absence de jugement, de recommandation, de nom et de parti dans les textes. Auteurs et groupes sont dans des champs à part, que l'application cache avant le vote. Le résultat du vote final n'est jamais donné à l'IA.
- Le code contrôle chaque page : noms, partis, camps, champs vides, marques. En cas de défaut, une correction est demandée une fois. Un défaut mineur qui reste donne `a_verifier: true` ; un nom ou un parti qui reste fait abandonner la page, avec sa raison dans l'état.

**Coût :**
- Au tarif Batch de Sonnet 5.6 (1 $/M en entrée, 5 $/M en sortie) : environ 0,25 $ par loi en moyenne, selon la longueur des débats.
- **Plafonds : 1 $ par jour et 7 $ par mois**. Avant chaque lot, le préparateur compte les tokens et n'envoie que ce qui tient sous les deux plafonds ; le reste attend le lendemain ou le mois suivant, et l'application affiche une alerte avec la date de reprise. Le coût réel de chaque appel est enregistré dans l'état.
- **Crédits épuisés** : les lois gardent leur étape, sans compter d'échec, et l'index porte une alerte que l'application affiche. À la première exécution après la recharge, toutes les lois en attente sont préparées et l'alerte est retirée.

### 6.6 Stockage sur pCloud

```
GitHub Actions ──(lien de dépôt)──▶ pCloud / dossier du projet ──(lien public de lecture)──▶ application
```

**Deux liens limités à un dossier** : aucun ne donne accès au reste du compte.
- **Lien de dépôt** : secret GitHub `PCLOUD_LIEN_DEPOT`. Il permet seulement d'ajouter des fichiers dans ce dossier (`uploadtolink`, sans compte).
- **Lien de lecture** : lien public du dossier (`showpublink`, puis `getpublinkdownload`, sans compte). Il est inscrit dans le code de l'application (`LIEN_LECTURE`) et donc public. Tout le monde peut lire les fiches, jamais les votes des utilisateurs ni le reste du compte pCloud.
- Serveur selon la région du compte : `api.pcloud.com` (États-Unis) ou `eapi.pcloud.com` (Europe).

**Un dépôt n'écrase jamais un fichier** : pCloud renomme en cas de conflit. Chaque nom est donc unique et lié au contenu, dans un dossier plat :
- `{date}_{titre-court}_{uid}-{empreinte}.json` : la page, le titre officiel, le résultat, la position de chaque groupe et le vote de chaque député ;
- `{date}_texte-{uid}-{empreinte}.json` : le texte complet de la loi ;
- `{date}_debat-{uid}-{rang}-{empreinte}.json` : ses débats dans une réunion ou une séance ;
- `groupes-{empreinte}.json` : `organeRef` → nom, sigle, couleur ;
- `index-{AAAAMMJJTHHMMSSZ}.json` : déposé **en dernier**. Il liste les lois, leurs scrutins et le nom exact de chaque fichier.

L'application liste le dossier, prend l'index le plus récent, puis ne télécharge que les fichiers qu'elle n'a pas. Les anciennes versions restent dans le dossier ; elles sont très légères et l'utilisateur peut les supprimer.

GitHub ne garde que le code et l'état du préparateur : scrutins traités, dépenses, brouillons en cours et liste des fichiers déposés. Une fiche n'est marquée terminée qu'après le dépôt réussi de son index.

**Avant le vote**, l'application n'affiche ni le titre officiel (il nomme souvent des élus), ni les auteurs des changements, ni les groupes qui portent les arguments, ni les débats, ni le résultat.

## 7. L'application Android

**Technique :** Kotlin, Jetpack Compose, Room pour le stockage local et un client HTTP simple. On vise Android 8 ou plus (API 26). L’application s’installe à partir d’un APK signé (voir « Partage de l’APK »), sans passer par le Play Store. L’APK de debug ne sert qu’au développement.

**Actualisation :** à l'ouverture, l'application tient à jour les votes déjà importés et compte les nouveaux ; elle recommence au retour au premier plan, une fois par heure au plus. Une carte « 2 nouvelles lois », en haut de « À voter », les ajoute d'un geste. « Ajouter des lois », dans le menu, ouvre un calendrier : chaque jour porte le nombre de lois absentes de l'application, on touche les jours voulus (ils passent au vert), puis « Ajouter ». Si elle échoue, l'application reste utilisable hors ligne avec les dernières données. La carte ne compte que les votes manquants à partir du jour le plus récent déjà importé ; les plus anciens restent dans le calendrier.

**Écrans :**

```
┌ Siège 578 ─────────────────────── ☰ ┐   ┌ ‹ Retour ────────────────────────┐
│ 2 nouvelles lois          [Ajouter] │   │ [L’essentiel][La loi][Chang.][…] │
│ 10 lois vous attendent              │   │ Mariage : aucune obligation …    │
│ [Toutes 10] [Santé 2] [Justice 3]   │   │ 09/12/26 · 4 min de lecture      │
│ ■ Santé                             │   │ Si le pour gagne …               │
│   Titre de la loi                   │   │ Si le contre gagne …             │
│   14/12/26 · 5 min de lecture       │   │──────────────────────────────────│
│─────────────────────────────────────│   │ Et vous, que votez-vous ?        │
│ À voter·Mes votes·Bilan·Direct·Rech.│   │ [ Pour ] [ Contre ] [Abstention] │
└─────────────────────────────────────┘   └──────────────────────────────────┘
```

Les cinq pages principales sont dans une barre en bas : « À voter », « Mes votes », « Bilan », « Direct », « Rechercher ». Le menu contient « Ajouter des lois », « Sauvegarde », « Paramètres », « Aide » et « Crédits ». Retour, depuis une autre page principale, ramène à « À voter ».

1. **Listes** : « À voter » (les lois sans réponse, avec leur temps de lecture) et « Mes votes » (celles où l'utilisateur a voté, avec son choix), chacune rangée par catégorie, de la plus récente à la plus ancienne. Une rangée de boutons ne montre qu'une catégorie, ou, dans « Mes votes », que les favoris. Une étoile, dans « Mes votes » et sur la page d'une loi votée, ajoute la loi aux favoris ou l'en retire ; changer de vote la garde, annuler son vote l'enlève. Une barre de recherche, en haut de « Mes votes », retrouve un vote par un mot du titre ou par sa date. Une liste vide dit pourquoi et propose la suite.
2. **Vote** : la page de la loi en quatre parties (« L'essentiel », « La loi », « Changements », « Arguments »), avec une rangée de boutons qui montre la partie lue et mène aux autres. Les trois boutons de vote restent en bas de l'écran.
   - Voter ou annuler son vote n'affiche aucun message : la page change aussitôt. Un vote annulé rend la page là où on la lisait.
   - **Seulement après le vote** : la page reprend le titre de la loi en grand et la date, puis montre le résultat et l'hémicycle, puis la position de chaque groupe, les débats, et la loi à relire avec les auteurs des changements et les groupes des arguments. « Modifier » change ou annule le vote. « Loi suivante » ouvre la prochaine loi à voter, dans l'ordre de la liste ; ce bouton n'apparaît que si la loi a été ouverte depuis « À voter ».
3. **Bilan** : le taux d'accord avec chaque groupe.

4. **Paramètres** : le lien de lecture pCloud, dans un champ que l'on peut copier mais pas modifier.
   - Un message clair s'affiche en cas de problème : lien supprimé ou expiré (installer la dernière version), dossier sans fiches, pas de connexion.
5. **Mes votes** (écran séparé des Paramètres) : exporter ses votes et ses favoris dans un fichier JSON enregistré sur l'appareil, à l'endroit choisi, et importer un tel fichier. Rien n'est envoyé sur le réseau. Le lien pCloud n'est jamais dans ce fichier.
6. **Détail des votes**. Visible seulement après son propre vote.
   - **Hémicycle** : le dessin des sièges, comme sur le site de l'Assemblée, chaque siège coloré selon le vote.
   - **Liste nominative** : le vote de chaque député (pour, contre, abstention, n'a pas voté).
   - **Recherche** par loi, par groupe ou par député : tous ses votes, parmi tous les scrutins de l'application.
   - Données vérifiées le 2026-12-23 : chaque scrutin donne, par groupe, les votants (`acteurRef`, `numPlace`, `parDelegation`) pour, contre, en abstention et `nonVotants` (cause `PAN` : préside l'Assemblée, `PSE` : préside la séance). Les 574 députés de l'archive AMO ont un `placeHemicycle`.
   - Abstention et absence sont différentes. Les absents ne sont pas listés : ils se déduisent des députés en fonction à la date du vote, et la source ne dit pas s'ils étaient absents ou présents sans voter. Libellé : « Non-votant ».
   - `miseAuPoint` : corrections déclarées après coup, sans effet sur le résultat. À signaler à part.
   - Le préparateur dépose ces données (fichier séparé de la fiche, une liste commune des députés avec nom, groupe et siège). Aucun appel à l'IA, donc sans coût.
   - Présences vérifiées le 2026-12-23 dans l'agenda officiel (`vp/reunions/Agenda.json.zip`) : 3 755 réunions de commission ont une liste de présents, aucune des 1 241 séances publiques. L'application affiche donc seulement « Non-votant ».
   - Position des sièges : relevée sur le plan officiel du site (`/dyn/vos-deputes/hemicycle`), dont les numéros sont ceux de `numPlace`. Les 574 députés y ont une place.
   - Une page par député et par groupe : taux d'accord, votes identiques et différents par catégorie, nombre de pour, de contre et d'abstentions ou non-votes, puis les listes de votes.
7. **Charte graphique** : thème sombre « cyber supervision », sérieux mais pas neutre.
   - Un mode clair se choisit dans les Paramètres (« Apparence » : Sombre ou Clair) ; sombre par défaut. Il s'applique aussitôt et reste retenu sur le téléphone. Mêmes codes couleur, assombris pour rester lisibles ; la salle de l'hémicycle garde son fond de nuit.
   - Code couleur à la place du texte : vert pour, rouge contre, gris abstention. Une description reste disponible pour les lecteurs d'écran. Avant le vote, les trois boutons gardent la même couleur, pour n'en favoriser aucun.
   - Listes de votes et positions des groupes en menus déroulants, fermés par défaut. Sur la page d'un parti ou d'un député, une ligne de vote ne montre que son intitulé et sa date (JJ/MM/AA).
   - Tout ce qui se touche fait au moins 48 dp de haut. Le nom accompagne toujours l'icône d'une page.
8. **Téléchargement** : le README donne un lien vers le dernier APK, publié dans les « Releases » du dépôt et mis à jour à chaque version.
   - À chaque ouverture, l'application demande à GitHub le nom de la dernière version publiée. Si elle est plus récente, un bandeau orange la propose en haut de l'accueil ; « Télécharger » ouvre le lien de l'APK dans le navigateur.
   - La version trouvée est retenue sur le téléphone : le bandeau reste, même sans réseau, jusqu'à l'installation.
   - Un bandeau rouge, au même endroit, dit depuis quand le robot n'a plus de crédits. Il disparaît après la recharge.
9. **Évolution des partis** :
   - Un député peut changer de groupe : chaque vote garde le groupe du jour, sa page suit la personne.
   - Un groupe qui change seulement de nom reste le même : ses votes d'avant et d'après sont réunis sous le nom actuel.
   - L'Assemblée donne un nouvel identifiant à un groupe renommé, sans lien avec l'ancien. Le robot le reconnaît à ses membres : le nouveau groupe apparaît après le dernier vote de l'ancien, et plus de la moitié des membres de chacun ont appartenu aux deux. Exemple : `PO847173` (jusqu'au 10/07/25) puis `PO872880` (UDR, depuis le 08/09/25), 15 membres communs, sur 16 et 17.
   - Un groupe disparu que rien ne continue sort du bilan, des classements et de la recherche. La case « Afficher les partis disparus » des Paramètres le fait revenir ; elle n'apparaît que s'il en existe un. Le détail d'un vote le montre toujours.
10. **Images** : la photo officielle sur la page d'un député, prise à la volée sur le site de l'Assemblée (`/dyn/static/tribun/17/photos/carre/NUMERO.jpg`) et jamais enregistrée. Aucun logo de groupe n'y est publié : la page d'un parti montre seulement son nom.
11. **Hémicycle en 3D** : les vraies places, vues de trois quarts à l'ouverture, sièges colorés selon le vote. Un doigt fait tourner la salle, deux doigts l'agrandissent. C'est la salle réelle (colonnes, balcon, galeries, tapisserie, tribune) d’après de vraies photos libres ; les murs disparaissent vus de dessus ou de dos ; les non-votants gardent le velours rouge sombre.
   - Sur la page d'un parti, les sièges de tous ses députés sont à sa couleur, les autres en gris sombre ; toucher un siège coloré nomme son occupant et mène à sa page. Sur celle d'un député, seul son siège est coloré, et entouré. Les places sont celles du vote le plus récent ; un député qui ne siège plus n'en a pas.
12. **Statistiques** : trois vues dans le bilan. « Moi » montre les trois partis les plus proches et ceux à égalité, puis tous à la demande ; le calcul est expliqué dans un menu déroulant. « Domaine par domaine » donne la part de chaque catégorie dans les votes (un camembert) et, pour chacune, les partis du plus proche au plus éloigné ; « Partis » et « Députés » les classent : le plus d'abstentions et de non-votes, les votes contre leur propre groupe, la cohésion des groupes. Les pages d’un parti et d’un député et la recherche portent elles aussi sur tous les votes de l’application ; un texte pas encore voté y figure sans le choix du parti ou du député, et chaque ligne de classement écrit son calcul en toutes lettres.
   - Les classements portent sur tous les scrutins présents dans l'application, que l'utilisateur y ait voté ou non. Le calcul se fait sur le téléphone.
   - Les non-inscrits ne forment pas un groupe : ni cohésion, ni « vote différent de leur groupe ». Présider l'Assemblée ou la séance n'est pas compté comme un non-vote.
13. **Annuler un vote** : le scrutin redevient « à voter » ; résultat et positions se cachent de nouveau.
14. **Débats** : la liste datée des réunions de commission et des séances consacrées à la loi. Chacune s'ouvre en entier, mise en forme : orateurs à la couleur de leur groupe, amendements adoptés en vert, rejetés en rouge. Visible seulement après le vote. Lue en ligne.
   - Une séance filmée a un bouton « Voir la vidéo de ce débat » : la vidéo s'ouvre en haut, là où la loi commence à être débattue. Un repère de temps à côté des prises de parole y mène.
   - Téléphone couché, ou avec le bouton du lecteur, la vidéo prend tout l'écran. Elle ne démarre jamais seule, et reste en qualité légère sur un réseau mobile.
   - La vidéo est lue sur le site de l'Assemblée. Retirée du site, elle laisse un message ; le débat écrit reste.
15. **Aide** : une page de questions et réponses, dans le menu. Un tutoriel en cinq étapes s'ouvre au premier lancement, tant qu'il n'a pas été terminé ou passé ; « Revoir le tutoriel », dans les Paramètres, le relance. Ensuite, une page explique à quoi servent les notifications, juste avant qu'Android demande l'autorisation. Après un refus, la case des Paramètres repose la question, ou ouvre les réglages d'Android quand il ne la pose plus.
16. **Direct** : ce que l'Assemblée filme en ce moment, l'hémicycle d'abord, puis les commissions. « Regarder » ouvre la vidéo en haut de la page, avec le programme dessous ; le plein écran est celui des débats.
   - Sans direct, la page le dit, puis annonce la suite de la journée ou la prochaine séance dans l'hémicycle.
   - Sources, sur `videos.assemblee-nationale.fr` : `live/live.txt` (une ligne par caméra qui diffuse, `36` pour l'hémicycle ; vide sans direct), `php/getedito.php` (programme du jour en XML : heure, caméra, sujet), `live/liveNN/playlistNN.m3u8` (la vidéo). La vidéo d'une séance finie répond encore : seul `live.txt` dit si un direct est en cours. Prochaines séances : page `dyn/seance-publique` du site de l'Assemblée.
   - La liste est relue toutes les minutes tant que la page est à l'écran. Rien n'est enregistré sur le téléphone.
17. **Texte de loi** : le texte complet, noir sur une page blanche, comme un document imprimé, avec un menu pour aller à un article. Visible avant le vote. Lu en ligne.

**Partage de l'APK** : l'APK peut être donné à d'autres personnes.
- L'APK contient le lien de lecture des fiches, mais ni lien de dépôt, ni clé, ni donnée personnelle.
- Ce lien ne permet que de lire : l'application n'écrit jamais sur pCloud et n'a pas de fonction pour le faire. Le lien de dépôt reste dans les secrets GitHub.
- Chacun garde ses votes sur son propre téléphone. Personne ne voit les votes des autres, pas même celui qui a partagé l'application.
- L'APK partagé est une version « release » signée avec une clé conservée hors du dépôt, pour que les mises à jour s'installent sans perdre les votes.

**Calcul du taux d'accord :**
- Seuls comptent les scrutins où l'utilisateur a voté pour ou contre. S'abstenir, pour lui, c'est ne pas prendre position : ses abstentions n'entrent dans aucun taux, ni par parti, ni par député, ni par domaine.
- Pour chaque groupe : le nombre de ces scrutins où le vote de l'utilisateur est égal au choix du groupe, divisé par leur nombre. Même calcul pour un député.
- Pour un groupe ou un député, s'abstenir et ne pas voter comptent pour la même chose : « Abstention / non-vote ». Un groupe dont aucun député n'a voté a donc cette position, toujours différente d'un pour ou d'un contre.
- La majorité d'un groupe se calcule sur ses seuls votants : compter les absents la mettrait presque toujours en abstention.
- Une motion de censure ne recense que les « pour » : ne pas la voter compte aussi comme « Abstention / non-vote ».
- Les lois où l'utilisateur s'est abstenu restent visibles sur la page d'un parti ou d'un député, dans une liste à part.
- À égalité avec l'abstention, le pour ou le contre l'emporte. Une égalité entre pour et contre n'est ni une abstention ni un non-vote : elle n'entre pas dans « Abstention / non-vote », mais reste dans le total des votes, et compte comme un choix différent de celui de l'utilisateur.
- Tous les scrutins ont le même poids.
- On affiche le nombre de votes communs.

**Vos votes :**
- Ils sont stockés dans une table Room (`scrutinUid`, choix, date) et ne sont jamais envoyés sur le réseau.
- La sauvegarde automatique Android (Google Drive) est **désactivée**.
- Un bouton **Exporter / Importer mes votes** passe par un fichier JSON local, pour changer de téléphone.
