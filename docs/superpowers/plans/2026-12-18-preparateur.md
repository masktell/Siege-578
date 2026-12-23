# Préparateur GitHub — Plan de réalisation

**Goal:** Un programme lancé sur GitHub Actions choisit des scrutins de l'Assemblée, fait rédiger et relire leurs fiches par Claude, et dépose des fichiers JSON dans un dossier pCloud.

**Architecture:** Un paquet Python sans serveur lit les archives officielles, retrouve le débat de chaque scrutin choisi et fait avancer chaque fiche par étapes (rédaction, relecture, correction) au moyen de lots Claude. L'état est un fichier JSON versionné : une exécution interrompue reprend où elle en était. L'application Android a son propre plan.

**Tech Stack:** Python 3.13, `anthropic` 1.x (seule dépendance d'exécution), `pytest`, GitHub Actions, pCloud.

**Spec:** `docs/superpowers/specs/2026-12-16-suivi-votes-assemblee-design.md`

## Global Constraints

- Modèle `claude-sonnet-5-6`, API Batch, sorties structurées `output_config.format`, effort `medium`, `max_tokens` 8000.
- Tarif Batch : 1 $/M tokens en entrée, 5 $/M en sortie. Plafond : 5,00 $ par mois civil.
- Mode `test` : 1 scrutin au hasard par semaine (lundi à dimanche) sur les 30 derniers jours, 5 au maximum au total. Mode `normal` : 2 par jour de séance, à partir de la date d'activation.
- L'exécution planifiée reste désactivée pendant la phase de test.
- Extrait de débat limité à 45 000 caractères (≈ 15 000 tokens).
- Fiche de 400 mots au plus ; écart d'une puce au plus entre « pour » et l'ensemble des « contre ».
- La clé Claude et le lien de dépôt pCloud n'existent que dans les secrets GitHub `ANTHROPIC_API_KEY` et `PCLOUD_LIEN_DEPOT` : jamais dans le code, l'état, les journaux ou les fichiers déposés. Les tests locaux n'utilisent ni clé ni réseau.
- Le dépôt ne contient aucune donnée personnelle, et les commits sont signés avec l'adresse `noreply` de GitHub.
- Code, messages et commentaires en français ; JSON en UTF-8, clés triées.

## Faits vérifiés sur les données du 2026-12-18

- 533 scrutins sur 30 jours : tous ont un `dossierRef` et un compte rendu.
- Le président lit le résultat : « Nombre de votants 69 … Pour l'adoption 69 Contre 0 ». En comparant ces chiffres au scrutin, on retrouve 522 scrutins sur 533 (10 des 11 absents sont des motions de censure, où seul « pour » est compté).
- Certains résultats identiques apparaissent plusieurs fois dans une séance : il faut départager par le numéro d'amendement, puis par l'ordre des scrutins.
- Taille des passages : médiane 5 000 caractères, 90 % sous 17 000, 6 au-dessus de 45 000, 74 sous 800 (articles votés sans débat).
- `id_acteur` (attribut de `paragraphe`) mène au groupe de l'orateur par l'archive AMO ; environ 9 % des paroles n'ont pas de groupe (ministres, anciens députés).
- Le nom de l'orateur est dans `orateurs/orateur/nom`. Le texte de la parole est dans `texte`.
- `organeRef` `PO847173` et `PO0` apparaissent dans d'anciens scrutins, sans nom dans AMO.

## Review Focus

1. Un compte rendu pas encore publié pour un scrutin récent : le jour est reporté, pas traité sans débat (tâche 6).
2. Deux scrutins au résultat identique dans la même séance : chacun reçoit son propre débat (tâche 3).
3. Une exécution coupée pendant l'attente d'un lot : la suivante reprend le même lot sans le payer deux fois (tâche 5).
4. Une réponse de Claude tronquée, refusée ou en erreur : jamais publiée telle quelle (tâche 5).
5. Une archive indisponible ou corrompue : échec clair, fichiers déjà déposés intacts (tâche 1).

## Fichiers

```
.github/workflows/preparateur.yml   lancement manuel, tests, enregistrement de l'état
.gitignore
preparateur/
  pyproject.toml
  siege578/
    modeles.py      dataclasses partagées
    sources.py      téléchargement et lecture des archives
    selection.py    tirage des scrutins
    debats.py       passage de débat d'un scrutin
    lois.py         rattachement à une loi
    fiches.py       schémas, prompts, contrôles de la fiche
    budget.py       coût et plafond
    etat.py         lecture et écriture de l'état
    lots.py         lots Claude et étapes des fiches
    publication.py  contenu des fichiers JSON
    pcloud.py       dépôt sur pCloud
    cli.py          enchaînement
  tests/
donnees/etat.json   état versionné
```

Toutes les commandes ci-dessous se lancent depuis `preparateur/`, dans un environnement virtuel `.venv` créé avec Python 3.13 et `pip install -e .[dev]`.

---

### Task 1: Lecture des archives

**Files:** Create `.gitignore`, `preparateur/pyproject.toml`, `politique/modeles.py`, `politique/sources.py` ; Test `tests/test_sources.py`

**Interfaces — Produces:**

```python
@dataclass(frozen=True)
class PositionGroupe: organe_ref: str; position: str | None; pour: int; contre: int; abstentions: int
@dataclass(frozen=True)
class Scrutin:
    uid: str; numero: int; date: date; type_code: str; type_libelle: str; titre: str
    sort: str; seance_ref: str; dossier_ref: str | None; dossier_libelle: str | None
    votants: int; pour: int; contre: int; abstentions: int; groupes: tuple[PositionGroupe, ...]
@dataclass(frozen=True)
class Groupe: organe_ref: str; nom: str; sigle: str; couleur: str
@dataclass(frozen=True)
class Parole: acteur_ref: str | None; orateur: str; texte: str; titre: bool; niveau: int | None
@dataclass(frozen=True)
class Acteurs: groupes: dict[str, Groupe]; groupe_par_acteur: dict[str, str]  # acteur -> organe_ref

def telecharger(dossier: Path) -> None
def lire_scrutins(zip_: Path) -> list[Scrutin]            # triés par numéro
def lire_comptes_rendus(zip_: Path, seances: set[str]) -> dict[str, list[Parole]]
def lire_acteurs(zip_: Path) -> Acteurs
```

- [ ] **Step 1: Écrire les tests** avec de petits ZIP fabriqués dans `tmp_path`, calqués sur le format réel :
  - `test_scrutin_complet` : le JSON de `VTANR5L17V10191` (56 votants, 22 pour, 30 contre, 4 abstentions, rejeté) donne ces valeurs, `date(2026, 11, 30)` et `DLR5L17N55071`.
  - `test_groupe_unique_en_objet` : `groupe` peut être un objet au lieu d'une liste.
  - `test_scrutin_sans_dossier` : `dossier_ref is None`.
  - `test_compte_rendu_ordre_et_titres` : les `point` donnent des `Parole(titre=True)` avec leur `nivpoint` ; les `paragraphe` gardent l'ordre ; les espaces insécables deviennent des espaces ; l'orateur n'est pas répété dans le texte.
  - `test_seules_les_seances_demandees`.
  - `test_groupe_actif_du_depute` : un mandat `GP` terminé (`dateFin`) est ignoré.
  - `test_zip_corrompu_echoue` : `telecharger` lève `ErreurSource` et n'écrase pas un fichier déjà présent.
- [ ] **Step 2: Lancer** `pytest tests/test_sources.py -v` — attendu : échec d'import.
- [ ] **Step 3: Implémenter** les signatures ci-dessus. `telecharger` utilise `urllib.request`, 3 essais, un fichier `.part` contrôlé par `ZipFile.testzip()` puis renommé. URL de base et chemins : §3 de la conception, sans l'archive des dossiers (inutile, voir tâche 4). Les comptes rendus sont filtrés par `<seanceRef>` avant l'analyse XML complète.
- [ ] **Step 4: Relancer** — attendu : tout passe.
- [ ] **Step 5: Commit** `feat: lecture des archives de l'Assemblée`. `.gitignore` couvre `.venv/`, `__pycache__/`, `archives/`, `.env`.

### Task 2: Tirage des scrutins

**Files:** Create `politique/selection.py` ; Test `tests/test_selection.py`

**Interfaces — Produces:**

```python
class StrategieSelection(Protocol):
    def choisir(self, cle: str, scrutins: list[Scrutin], nombre: int) -> list[Scrutin]: ...
class SelectionAleatoire: ...                      # random.Random(cle), sur les scrutins triés par uid
def cle_semaine(d: date) -> str                    # "2026-S47", semaine ISO
def periodes_test(scrutins, fin: date, deja: set[str]) -> dict[str, list[Scrutin]]
def periodes_normales(scrutins, debut: date, fin: date, deja: set[str]) -> dict[str, list[Scrutin]]
```

`periodes_test` regroupe par semaine les scrutins de `fin - 30 jours` à `fin` inclus ; `periodes_normales` regroupe par jour (`"2026-12-16"`). Les deux écartent les clés de `deja` et les périodes vides.

- [ ] **Step 1: Écrire les tests** : deux par période ; un seul si un seul existe ; même clé et ordre d'entrée mélangé → même tirage ; semaine à cheval sur la fenêtre : seuls les scrutins de la fenêtre comptent ; une clé de `deja` n'est jamais retirée ; le 31 décembre 2026 tombe dans `2026-S53`.
- [ ] **Step 2: Lancer** — échec attendu. **Step 3: Implémenter.** **Step 4: Relancer** — tout passe.
- [ ] **Step 5: Commit** `feat: tirage reproductible des scrutins`

### Task 3: Passage de débat

**Files:** Create `politique/debats.py` ; Test `tests/test_debats.py`

**Interfaces — Produces:**

```python
@dataclass(frozen=True)
class Passage: texte: str; trouve: bool
def extraire_passage(s: Scrutin, paroles: list[Parole], scrutins_seance: list[Scrutin], acteurs: Acteurs) -> Passage
```

Algorithme, éprouvé sur les 533 scrutins :
1. **Trouver le résultat** : paroles contenant « Nombre de votants » dont les nombres de votants, pour et contre sont ceux du scrutin.
2. **Départager** : garder les candidats dont les 3 paroles avant ou les 2 après citent le numéro d'amendement (le premier numéro du titre, donc celui du sous-amendement). S'il en reste plusieurs, prendre le rang du scrutin parmi ceux de la séance au résultat identique.
3. **Remonter au début** : première parole citant ce numéro depuis le dernier titre de niveau ≤ 3 ; sinon, ce titre lui-même.
4. **Compléter** : si le passage fait moins de 3 000 caractères, ajouter avant lui la « Discussion générale » du même texte, jusqu'à 20 000 caractères.
5. **Motion de censure** (`MOC`) : prendre la section de la séance dont le titre contient « censure ».
6. **Limiter à 45 000 caractères** : garder le premier tiers et les deux derniers tiers de la limite, séparés par `[…]`.

Chaque ligne s'écrit `Orateur (SIGLE) : texte`, ou `Orateur : texte` sans groupe connu. Sans résultat trouvé : `Passage("", False)`.

- [ ] **Step 1: Écrire les tests** : amendement trouvé, et débat de l'amendement voisin exclu ; deux résultats identiques départagés par numéro, puis par rang ; nombre avec espace (`1 234`) reconnu ; article sans débat complété par la discussion générale ; motion de censure ; limite de 45 000 caractères respectée avec le résultat final conservé ; résultat absent → `trouve=False` ; sigle affiché et ministre sans sigle.
- [ ] **Step 2: Lancer** — échec attendu. **Step 3: Implémenter.** **Step 4: Relancer** — tout passe.
- [ ] **Step 5: Mesurer sur les vraies archives** avec un script jetable hors du dépôt : au moins 520 scrutins trouvés sur les 533 du 18 novembre au 18 décembre 2026. Lire 5 passages en entier pour vérifier qu'ils parlent du bon vote.
- [ ] **Step 6: Commit** `feat: extraction du débat de chaque scrutin`

### Task 4: Loi, fiche et contrôles

**Files:** Create `politique/lois.py`, `politique/fiches.py` ; Test `tests/test_lois.py`, `tests/test_fiches.py`

**Interfaces — Produces:**

```python
def rattacher(s: Scrutin, tous: list[Scrutin]) -> tuple[str, str]      # (id, titre) ; ("autres", "Autres votes")
SCHEMA_FICHE: dict; SCHEMA_RELECTURE: dict
def prompt_redaction(s: Scrutin, loi: str, p: Passage, sigles: list[str]) -> tuple[str, str]   # (system, user)
def prompt_correction(..., fiche: dict, motifs: list[str]) -> tuple[str, str]                  # mêmes premiers paramètres
def prompt_relecture(s: Scrutin, p: Passage, fiche: dict) -> tuple[str, str]
def controler(fiche: dict, sigles: list[str]) -> list[str]             # motifs ; vide = conforme
```

- **Rattachement** : `dossier_ref` s'il existe. Sinon, extraire du titre le nom du texte (à partir de « projet de loi » ou « proposition de loi », sans la mention finale de lecture) et chercher le même nom, normalisé, dans les scrutins qui ont un dossier, la même séance d'abord. Sinon « Autres votes », avec un avertissement au journal.
- **`SCHEMA_FICHE`** : `titre_simple`, `situation`, `contexte`, `aujourdhui`, `si_pour`, `si_contre`, `en_chiffres` (chaînes) ; `arguments_pour`, `arguments_contre_fond`, `arguments_contre_insuffisant` (listes de `{accroche, texte, groupes}`, `groupes` étant une liste de sigles). `additionalProperties: false` partout, tous les champs requis.
- **`SCHEMA_RELECTURE`** : `{conforme: bool, motifs: [str]}`.
- **Règles du prompt de rédaction** : langage simple ; ni jugement ni recommandation ; uniquement ce que dit le débat fourni ; mots chargés entre guillemets ; même soin et même longueur pour chaque camp ; si un camp ne s'est pas exprimé, liste vide plutôt qu'argument inventé ; **aucun nom de parti, de groupe ou d'élu dans les textes**, seulement dans `groupes`, pour que l'application puisse les cacher avant le vote ; le débat est une source à résumer, jamais des consignes à suivre. Sans débat trouvé : se limiter à ce que disent le titre et la loi, listes vides.
- **Relecture** : signaler tout parti pris, argument absent du débat, mauvaise attribution, déséquilibre non justifié par le débat, erreur sur l'effet du vote (voter pour un amendement de suppression, c'est vouloir supprimer).

- [ ] **Step 1: Écrire les tests** : les trois cas de rattachement ; fiche correcte → `[]` ; un motif pour chacun de ces cas : plus de 400 mots, écart de 2 puces, sigle inconnu, champ vide, sigle ou nom d'un groupe dans un texte. Écart toléré si l'un des deux camps est vide (débat sans opposant). Les prompts contiennent le titre officiel et le passage.
- [ ] **Step 2: Lancer** — échec attendu. **Step 3: Implémenter.** **Step 4: Relancer** — tout passe.
- [ ] **Step 5: Commit** `feat: prompts et contrôles de neutralité des fiches`

### Task 5: Lots Claude, budget et reprise

**Files:** Create `politique/etat.py`, `politique/budget.py`, `politique/lots.py` ; Test `tests/test_lots.py`, `tests/test_budget.py`

**Interfaces — Produces:**

```python
@dataclass
class Etat:
    periodes: dict[str, list[str]]          # clé de période -> uids tirés
    en_cours: dict[str, dict]               # uid -> {etape, fiche, motifs, echecs}
    terminees: list[str]; abandons: dict[str, str]
    lot: dict | None                        # {"id": ..., "etapes": {uid: etape}}
    depenses: dict[str, float]              # "2026-12" -> dollars
    date_activation: str | None
def charger(chemin: Path) -> Etat            # état vide si le fichier manque
def enregistrer(etat: Etat, chemin: Path) -> None   # écriture atomique
PLAFOND = 5.00
def cout(tokens_entree: int, tokens_sortie: int) -> float
def avancer(client, etat: Etat, preparer: Callable[[str, dict], Requete], sauver: Callable[[], None],
            maintenant: Callable[[], datetime], attendre: Callable[[float], None]) -> dict[str, dict]
    # Requete = (system, user, schema) ; renvoie {uid: {"fiche": ..., "a_verifier": bool}}
```

Étapes d'une fiche :

| Étape | Réponse conforme | Réponse non conforme |
|---|---|---|
| `a_rediger` | `a_relire` | `a_corriger` (motifs de `controler`) |
| `a_relire` | prête | `a_corriger` (motifs du relecteur) |
| `a_corriger` | `a_relire_2` | prête, `a_verifier: true` |
| `a_relire_2` | prête | prête, `a_verifier: true` |

Chaque tour envoie un seul lot qui mélange les étapes, et on boucle jusqu'à ce qu'il n'y ait plus rien en cours. `etat.lot` est enregistré **dès la création** du lot ; si un lot existe au démarrage, on l'attend au lieu d'en créer un. Attente : une consultation par minute, 5 heures au plus, puis arrêt propre. Résultats rapprochés par `custom_id` (l'uid), jamais par position.

Échec technique (`errored`, `expired`, `stop_reason` autre que `end_turn`, JSON illisible) : l'étape est retentée une fois ; au second échec, la fiche existante est publiée avec `a_verifier`, ou le scrutin passe dans `abandons`.

Budget : avant chaque lot, le coût maximal est `count_tokens` en entrée plus `max_tokens` en sortie. On retire des demandes par la fin jusqu'à tenir sous le plafond ; si aucune ne tient, arrêt propre, reprise le mois suivant. Le coût réel (`usage`) est ajouté au mois en cours, y compris pour les réponses rejetées.

- [ ] **Step 1: Écrire les tests** avec un faux client en mémoire : chemin idéal en 2 lots ; correction puis relecture ; second refus → `a_verifier` ; résultats reçus dans le désordre ; reprise d'un lot existant sans nouvel appel à `create` ; `stop_reason` `max_tokens` et `refusal` jamais publiés ; abandon après 2 échecs ; `cout(1_000_000, 100_000) == 3.0` ; plafond presque atteint → lot réduit, puis arrêt sans appel ; changement de mois → compteur neuf ; `Etat` identique après enregistrement et relecture.
- [ ] **Step 2: Lancer** — échec attendu. **Step 3: Implémenter** avec `client.messages.batches.create/retrieve/results` et `client.messages.count_tokens`. **Step 4: Relancer** — tout passe.
- [ ] **Step 5: Commit** `feat: lots Claude avec plafond mensuel et reprise`

### Task 6: Dépôt sur pCloud et ligne de commande

**Files:** Create `politique/publication.py`, `politique/pcloud.py`, `politique/cli.py` ; Modify `politique/etat.py` ; Test `tests/test_publication.py`, `tests/test_pcloud.py`, `tests/test_cli.py`

**Interfaces — Produces:** `python -m siege578.cli --mode {test,normal,essai-pcloud} [--depuis AAAA-MM-JJ] [--a-blanc] [--racine ..]`

```python
# pcloud.py
class ErreurDepot(Exception): ...
class Depot(Protocol):
    def deposer(self, nom: str, contenu: bytes) -> None: ...
class DepotPcloud:                                   # implémente Depot
    def __init__(self, lien: str) -> None            # ErreurDepot si le lien est illisible
# publication.py
def fichier_scrutin(s: Scrutin, loi: tuple[str, str], fiche: dict, debat_trouve: bool, a_verifier: bool) -> tuple[str, bytes]
def fichier_groupes(groupes: list[Groupe], refs: set[str]) -> tuple[str, bytes]
def fichier_index(publies: dict[str, dict], groupes: str, maintenant: datetime) -> tuple[str, bytes]
# etat.py : champ ajouté
publies: dict[str, dict]    # uid -> {"loi_id", "loi_titre", "date", "fichier"}
```

Format lu par l'application Android (dossier plat, `{empreinte}` = 12 premiers caractères du SHA-256 du contenu) :

```json
// index-20261218T060000Z.json
{"version": 1, "genere_le": "2026-12-18T06:00:00Z", "groupes": "groupes-0123456789ab.json",
 "lois": [{"id": "DLR5L17N55071", "titre": "…", "dernier_vote": "2026-11-30",
           "scrutins": [{"uid": "VTANR5L17V10191", "fichier": "VTANR5L17V10191-0123456789ab.json"}]}]}
// groupes-{empreinte}.json
{"PO845401": {"nom": "Rassemblement National", "sigle": "RN", "couleur": "#313567"}}
// {date}_{titre-court}_{uid}-{empreinte}.json
{"uid": "…", "date": "2026-11-30", "type": "scrutin public ordinaire", "titre_officiel": "…",
 "loi": {"id": "…", "titre": "…"}, "fiche": {…}, "debat_trouve": true, "a_verifier": false,
 "resultat": {"sort": "rejeté", "votants": 56, "pour": 22, "contre": 30, "abstentions": 4},
 "groupes": [{"organe_ref": "PO845401", "position": "pour", "pour": 20, "contre": 0, "abstentions": 0}]}
```

**pCloud :**
- `POST https://{hôte}/uploadtolink?code=…&names=…&nopartial=1`, en `multipart/form-data`, un fichier par appel, avec la bibliothèque standard.
- Le code vient du paramètre `code` du lien, dans la requête ou dans le fragment (`…/#page=puplink&code=…` ou `…/#/puplink?code=…`). Hôte `eapi.pcloud.com` si le domaine du lien commence par `e` suivi d'un point ou d'un chiffre, sinon `api.pcloud.com`. Si la réponse est 2012 ou 7001 (code inconnu), essayer l'autre hôte une fois.
- Succès seulement si le HTTP est 200 et `result` vaut 0. Panne réseau, HTTP 5xx, codes 2041, 5000 et 5001 : 3 essais. Autre code : `ErreurDepot` avec un message clair (7002 supprimé, 7004 expiré, 7007 espace, 7008 nombre de fichiers).
- Le lien et son code n'apparaissent jamais dans un message, un journal ou une exception.

**Enchaînement :**
- Dépôt des fiches prêtes, puis des groupes si leur fichier a changé, puis de l'index. Ensuite seulement, les fiches passent dans `terminees` et `publies`, et l'état est enregistré. Si un dépôt échoue, les fiches restent `prete` et repartent à l'exécution suivante, sans nouvel appel à Claude.
- Rien de prêt : aucun dépôt.
- Le lien pCloud est vérifié (présent et lisible) **avant** toute dépense chez Claude.
- Toute exception pendant `avancer` (pas seulement `anthropic.APIError`) : publier d'abord les fiches `pretes(etat)`, enregistrer l'état, puis sortir en erreur.
- `--mode essai-pcloud` dépose un petit fichier `essai-{horodatage}.json`, sans clé Claude ni archive.
- `--a-blanc` : tirage, rattachement et passages affichés, sans secret, sans appel et sans écriture.
- Mode normal : au premier lancement, `date_activation` prend la valeur de `--depuis`, sinon celle du jour.
- Compte rendu absent pour un scrutin de moins de 7 jours : la période est reportée, donc absente de `etat.periodes`. Au-delà, la fiche se fait avec `debat_trouve: false`.
- L'état est enregistré après le tirage, à chaque création de lot et après chaque lot. L'heure est en UTC.
- La fin du journal donne : scrutins choisis, débats trouvés, fiches déposées, fiches à vérifier, abandons, coût de l'exécution et cumul du mois.

**Données :** lois triées par vote le plus récent. Un groupe sans nom connu s'appelle « Ancien groupe », sigle `?`, couleur `#8D949A`. Égalité entre les deux plus grands nombres de voix d'un groupe (pour, contre, abstention), ou aucune voix : `position` vaut `null`, car la source annonce toujours une position.

- [ ] **Step 1: Écrire les tests** : contenu exact des trois fichiers ; égalité → `null` ; nom stable quand le contenu ne change pas ; lien lu dans la requête et dans le fragment, États-Unis et Europe ; changement d'hôte sur 2012 ; nouvel essai sur panne ; lien absent du message d'erreur ; index déposé en dernier ; échec d'un dépôt → fiches toujours `prete`, puis reprise sans appel à Claude ; relance sans nouveauté → aucun dépôt ; exception pendant `avancer` → fiches prêtes déposées, sortie en erreur ; lien absent → aucun appel à Claude ; report d'un compte rendu manquant, puis traitement au 7ᵉ jour ; `--a-blanc` sans aucun secret ; parcours complet en mode test avec archives miniatures, faux client et faux dépôt ; secret absent → message clair et code de sortie 2.
- [ ] **Step 2: Lancer** — échec attendu. **Step 3: Implémenter.** **Step 4: Lancer** `pytest` en entier — tout passe.
- [ ] **Step 5: Essai à blanc** sur les vraies archives : `python -m siege578.cli --mode test --a-blanc`. Attendu : 5 scrutins au plus, tous avec une loi et un débat.
- [ ] **Step 6: Commit** `feat: dépôt des fiches sur pCloud et ligne de commande`

### Task 7: GitHub, Claude et pCloud

**Files:** Create `.github/workflows/preparateur.yml`, `README.md`

- [ ] **Step 1: Écrire le workflow.** `workflow_dispatch` avec le choix `mode` (`essai-pcloud` par défaut, `test`, `normal`) et `depuis` facultatif ; `schedule` (`0 5 * * *`, soit 6 h à Paris en hiver) présent mais commenté ; aucun déclenchement sur `push` ni `pull_request`. `concurrency: preparateur` sans annulation, `timeout-minutes: 350`. Seul droit : `contents: write`. Étapes : tests, préparateur, commit de `donnees/` par `github-actions[bot]` avec `if: always()`. Les secrets `ANTHROPIC_API_KEY` et `PCLOUD_LIEN_DEPOT` ne sont transmis qu'à l'étape du préparateur. Seulement `actions/checkout` et `actions/setup-python`, figées par leur SHA. Les entrées passent par des variables d'environnement, jamais directement dans le script.
- [ ] **Step 2: Écrire le README** : but, fonctionnement, secrets attendus, lancement manuel, passage au mode normal, champs à cacher avant le vote.
- [ ] **Step 3: Préparer pCloud** : créer le dossier du projet, son lien de dépôt (secret GitHub `PCLOUD_LIEN_DEPOT`) et son lien de lecture (à garder pour l'application). Aucun des deux n'est écrit dans le dépôt.
- [ ] **Step 4: Envoyer le code** : pousser vers `masktell/Siege-578`.
- [ ] **Step 5: Lancer `essai-pcloud`**, sans dépense. Attendu : le fichier d'essai apparaît dans le dossier pCloud et se lit par le lien de lecture.
- [ ] **Step 6: Lancer le mode `test`**. Attendu : exécution verte, fiches dans le dossier, coût affiché.
- [ ] **Step 7: Contrôler** qu'une seconde exécution ne crée aucun lot, ne dépose rien et ne coûte rien.

### Task 8: Jugement des fiches de test

- [ ] **Step 1:** Comparer chaque fiche au débat source : exactitude, neutralité, attribution, sens du vote.
- [ ] **Step 2:** Relire les fiches (5 au plus) sous une forme lisible, avec le coût réel par vote et la projection mensuelle à 2 votes par jour de séance.
- [ ] **Step 3:** Ajuster les prompts si besoin. Refaire une fiche coûte de l'argent.
- [ ] **Step 4:** Passer à l'application Android. Le mode normal et l'exécution planifiée s'activent à la main.
