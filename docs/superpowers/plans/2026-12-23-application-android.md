# Application Android — Plan de réalisation

**Goal:** une application Android qui lit les fiches sur pCloud, laisse voter, puis montre le résultat et le taux d'accord avec chaque groupe.

**Architecture:** un seul module `android/app`. La logique (lien, client pCloud, accord, export) est en Kotlin pur, testée sur la JVM. Room garde les fiches et les votes. L'interface Compose lit la base, jamais le réseau directement.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), Room + KSP, kotlinx.serialization, `HttpURLConnection`, JUnit 4, Robolectric.

**Spec:** `docs/superpowers/specs/2026-12-16-suivi-votes-assemblee-design.md` (§7, §6.6) ; format des fichiers : `docs/technique.md`, « Les fichiers pour l'application ».

## Global Constraints

- `minSdk` 26 (Android 8) ; paquet `fr.siege578` ; textes de l'interface en français.
- Avant le vote, ne jamais afficher : `titre_officiel`, `groupes` des arguments, `resultat`, `groupes` du scrutin.
- Aucun vote ne quitte le téléphone : pas d'écriture réseau, sauvegarde Google désactivée (`allowBackup="false"` et règles d'extraction qui excluent tout).
- Le lien de lecture est modifiable, hors sauvegarde, hors export, jamais journalisé, jamais dans l'APK.
- Changer de lien ou actualiser ne supprime jamais un vote.
- Seule permission : `INTERNET`. HTTPS seulement.
- Les noms de fichiers qui ne suivent pas exactement les formats du guide technique sont ignorés.

## Review Focus

1. Lien de **dépôt** collé à la place du lien de lecture → message qui le dit. (tâche 1)
2. Réseau coupé au milieu d'une actualisation → les fiches déjà en base restent, l'ancien index aussi. (tâche 3)
3. Copie renommée par pCloud, « index-… (2).json » → ignorée. (tâche 2)
4. Fiche qui disparaît de l'index alors que l'utilisateur a voté → elle reste, comme son vote. (tâche 3)
5. Import d'un fichier quelconque ou abîmé → refus en bloc, votes inchangés. (tâche 4)

## Fichiers

Sous `android/app/src/main/java/fr/siege578/` ; tests aux mêmes noms sous `src/test/`.

| Fichier | Rôle |
|---|---|
| `donnees/Modeles.kt` | types JSON et `Choix` |
| `donnees/LienPcloud.kt` | lecture du lien |
| `donnees/ClientPcloud.kt` | liste et téléchargement |
| `donnees/Base.kt` | tables et requêtes Room |
| `donnees/Actualisation.kt` | index → base |
| `donnees/Reglages.kt` | lien enregistré |
| `domaine/Accord.kt` | taux d'accord |
| `domaine/ExportVotes.kt` | export et import |
| `ui/*.kt`, `MainActivity.kt` | écrans |

---

### Task 1: Projet, modèles et lien

**Interfaces — Produces:**
- `enum class Choix(val code: String) { POUR("pour"), CONTRE("contre"), ABSTENTION("abstention") }`
- `Index(version, genereLe, groupes, lois)`, `LoiIndex(id, titre, dernierVote, scrutins)`, `ScrutinIndex(uid, fichier)`, `GroupeInfo(nom, sigle, couleur)`, `Scrutin(uid, date, type, titreOfficiel, loi, fiche, debatTrouve, aVerifier, resultat, groupes)`, `Fiche`, `Argument(texte, groupes)`, `Resultat`, `PositionGroupe(organeRef, position: String?, pour, contre, abstentions)` ; `val FORMAT: Json` (`ignoreUnknownKeys`).
- `data class LienPcloud(val hote: String, val code: String)` ; `fun lireLien(texte: String): LienPcloud`, qui lève `ErreurLien(message)`.

- [ ] **Step 1:** Créer le projet Gradle (wrapper, catalogue de versions, manifeste). `./gradlew assembleDebug` réussit.
- [ ] **Step 2: Tests de `lireLien`** (`C` = code) :
  - `https://e.pcloud.com/#/publink?code=C`, `https://e.pcloud.link/publink/show?code=C`, `https://e1.pcloud.link/#page=publink&code=C` → (`eapi.pcloud.com`, `C`) ;
  - `https://u.pcloud.link/publink/show?code=C` → `api.pcloud.com` ;
  - lien court `https://e.pc.cd/C` → (`eapi.pcloud.com`, `C`), `https://u.pc.cd/C` → `api.pcloud.com` ;
  - espaces et retour à la ligne autour : acceptés ;
  - lien contenant `puplink` → `ErreurLien` dont le message contient « lien de dépôt » ;
  - vide, `bonjour`, `https://exemple.fr/?code=C`, `http://…` → `ErreurLien`.
- [ ] **Step 3: Test des modèles** : l'exemple du guide technique se lit ; `position: null` donne `null` ; un champ inconnu est ignoré.
- [ ] **Step 4:** Implémenter, `./gradlew testDebugUnitTest` passe. **Commit** `feat(android): projet, modèles et lecture du lien`.

### Task 2: Client pCloud

**Interfaces — Produces:**
- `fun interface Http { fun lire(url: String): ByteArray }` (lève `IOException`) ; `HttpReel` : HTTPS, délais de 15 s et 30 s, 2 Mo au plus par réponse.
- `class ClientPcloud(lien: LienPcloud, http: Http)` ; `fun lister(): Map<String, Long>` (nom → `fileid`) ; `fun telecharger(fileid: Long): ByteArray`.
- `class ErreurPcloud(message, val cause_: Raison)` avec `Raison { LIEN, DOSSIER_VIDE, RESEAU, SERVICE, VERSION }`.

- [ ] **Step 1: Tests** avec un faux `Http` :
  - `lister` appelle `https://{hote}/showpublink?code=C` et ne garde que les fichiers du premier niveau aux noms valides ; `index-20261223T080000Z (2).json` et `essai-….json` sont ignorés ;
  - `telecharger` appelle `getpublinkdownload?code=C&fileid=N`, puis `https://{hosts[0]}{path}` ; si le premier hôte échoue, essaie le suivant ;
  - 7001 et 2012 → essai de l'autre région, puis `LIEN` ; 7002 « supprimé », 7004 « expiré » ; 7005 et 7006 → `SERVICE` ; `IOException` → `RESEAU` ; lien vers un fichier seul → `LIEN` ;
  - aucun message d'erreur ne contient le code.
- [ ] **Step 2:** Implémenter, tests verts. **Commit** `feat(android): lecture du dossier pCloud`.

### Task 3: Base et actualisation

**Interfaces — Produces:**
- Tables `ScrutinEntite(uid, loiId, loiTitre, date, fichier, json)`, `GroupeEntite(organeRef, nom, sigle, couleur)`, `VoteEntite(scrutinUid, choix, date)`. Pas de clé étrangère entre vote et scrutin : un vote survit à sa fiche.
- `VotesDao` : `scrutins(): Flow<List<ScrutinEntite>>`, `groupes(): Flow<…>`, `votes(): Flow<…>`, `voter(VoteEntite)`, `importer(List<VoteEntite>)`, `appliquer(scrutins, groupes, uidsIndex)` en une transaction.
- `class Actualisation(dao)` ; `suspend fun lancer(client): Bilan(nouveaux: Int, manquants: Int)` ; `suspend fun verifier(client)` : lien et index seulement.

- [ ] **Step 1: Tests** (Robolectric, base en mémoire) :
  - l'index au nom le plus récent est pris ; seuls les fichiers absents de la base sont téléchargés ; une seconde actualisation n'en télécharge aucun ;
  - nouvelle empreinte pour un `uid` → fiche remplacée, vote gardé ;
  - panne au 2ᵉ fichier → base inchangée ;
  - fichier cité mais absent du dossier, ou illisible → compté dans `manquants`, les autres sont enregistrés ;
  - scrutin retiré de l'index : supprimé sans vote, gardé avec vote ;
  - aucun index → `DOSSIER_VIDE` ; `version` ≠ 1 → `VERSION`.
- [ ] **Step 2:** Implémenter, tests verts. **Commit** `feat(android): base locale et actualisation`.

### Task 4: Accord et export

**Interfaces — Produces:**
- `data class Accord(val organeRef: String, val accords: Int, val communs: Int)` avec `val taux: Int` (pour cent, arrondi) ; `fun calculerAccords(votes: Map<String, Choix>, scrutins: List<Scrutin>): List<Accord>`, triée par taux décroissant, puis `communs` décroissant.
- `fun exporter(votes: List<VoteEntite>): String` ; `fun importer(texte: String): List<VoteEntite>`, qui lève `ErreurImport`. Format : `{"format": "siege578-votes", "version": 1, "votes": [{"scrutin", "choix", "date"}]}`.

- [ ] **Step 1: Tests** : même choix = accord ; abstention et abstention = accord ; `position` nulle → exclu pour ce groupe seulement ; scrutin sans vote ignoré ; groupe sans vote commun absent ; 2 sur 3 → 67. Export puis import → identiques ; l'export ne contient ni lien ni code ; fichier quelconque, autre `format`, choix inconnu ou `uid` mal formé → `ErreurImport`.
- [ ] **Step 2:** Implémenter, tests verts. **Commit** `feat(android): taux d'accord et export des votes`.

Import : les votes du fichier remplacent ceux des mêmes scrutins, les autres restent.

### Task 5: Écrans

**Interfaces — Produces:** `class VotesViewModel(dao, reglages, actualisation)` avec un `StateFlow<EtatApp>` ; écrans `EcranListe`, `EcranVote`, `EcranTableau`, `EcranParametres`, `EcranMesVotes`.

- [ ] **Step 1: Test Compose (Robolectric)** : avant le vote, ni titre officiel, ni sigle, ni résultat, ni position n'est à l'écran ; après « Pour », les quatre y sont ; un nouveau choix remplace l'ancien. Sans lien, la liste invite à ouvrir les Paramètres.
- [ ] **Step 2:** Implémenter les écrans du §7. Actualisation à l'ouverture et par le bouton ; en échec, message et données locales conservées. `a_verifier` n'est pas affiché ; `debat_trouve: false` est signalé sur la fiche.
- [ ] **Step 3:** Paramètres : « Tester et enregistrer » appelle `verifier`, puis enregistre et actualise. Mes votes : export et import par le sélecteur de fichiers Android.
- [ ] **Step 4:** Tests verts, puis essai sur l'émulateur avec captures. **Commit** `feat(android): écrans`.

### Task 5 bis: Page « Définitions » (après les écrans principaux)

Liste des mots : conception §7, point 6.

- [ ] **Step 1: Test Compose** : la page s'ouvre depuis la liste et depuis une fiche, hors ligne ; « Amendement » et « Loi » y sont, par ordre alphabétique.
- [ ] **Step 2:** Implémenter `EcranDefinitions` (textes dans `ui/Definitions.kt`), tests verts, textes relus. **Commit** `feat(android): page des définitions`.

### Task 6: APK signé et mode d'emploi

- [ ] **Step 1:** Signature `release` lue dans `android/signature.properties`, ignoré par Git ; sans ce fichier, `assembleDebug` marche toujours.
- [ ] **Step 2:** README : construire l'APK, l'installer, coller le lien, créer et sauvegarder la clé.
- [ ] **Step 3:** Créer la clé et son mot de passe, puis essayer avec un vrai lien de lecture sur un téléphone.
