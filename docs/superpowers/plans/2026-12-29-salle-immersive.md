# Salle immersive : plan de réalisation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**But :** derrière les 5 onglets, la salle de l'Assemblée vue d'un siège du milieu, qui tourne comme le téléphone, à l'échelle 1:1.

**Architecture :** un script Blender construit la salle et calcule les six faces d'un cube depuis le siège. L'application charge ces images dans une texture cube OpenGL ES et l'oriente avec le capteur de rotation. Le calcul d'orientation est à part, sans dépendance à Android.

**Outils :** Blender 5.3 (Cycles, sur processeur), Python, Kotlin, Compose, OpenGL ES 3.0, `SensorManager`. MPFB (corps et vêtements), ffmpeg, ExoPlayer déjà présent. Aucune bibliothèque ajoutée.

**Conception :** `docs/superpowers/specs/2026-12-29-salle-immersive-design.md`

## Contraintes communes

- `minSdk` 26 ; code, commentaires et textes en français, dans le style du projet.
- 1° réel = 1° dans la salle, sur trois axes et 360°.
- La verticale de la salle reste la verticale réelle des mouvements.
- Fond sur les 5 onglets seulement ; capteurs et dessin arrêtés ailleurs et hors écran.
- Photos sous licence libre seulement, toutes créditées ; elles restent hors du dépôt.
- Compiler et tester dans une copie du dépôt hors du Bureau (dossier temporaire), une seule compilation à la fois.
- Rien n'est publié avant l'essai sur un vrai téléphone.

## Points à surveiller

1. Téléphone à plat sur une table ou tenu au-dessus de soi à l'ouverture : le sol ou le plafond, l'estrade devant soi, sans valeur invalide (tâche 3).
2. Écran tourné en paysage : la salle reste droite (tâche 3).
3. Retour d'une autre page ou d'une autre application : pas de saut vers une direction quelconque, l'estrade revient devant soi (tâches 3 et 5).
4. Téléphone sans capteur, sans OpenGL ES 3.0 ou à court de mémoire : image fixe ou fond habituel, jamais d'arrêt de l'application (tâche 4).
5. Partie très claire de la salle derrière un texte, dans les deux modes : contraste d'au moins 4,5 (tâche 5).

## Fichiers

| Fichier | Rôle |
|---|---|
| `outils/salle/salle.py` | Construit la scène Blender et calcule les images |
| `outils/salle/matieres.py` | Matières et textures |
| `outils/salle/photos.md` | Photos utilisées : titre, auteur, licence, adresse |
| `android/app/src/main/assets/salle/{px,nx,py,ny,pz,nz}.webp` | Les six faces, 2048 × 2048 |
| `android/app/src/main/java/fr/siege578/ui/Regard.kt` | Calcul d'orientation |
| `android/app/src/main/java/fr/siege578/ui/Salle.kt` | Capteur, dessin OpenGL, composant `FondSalle` |
| `Application.kt`, `Theme.kt`, `EcransReglages.kt`, `MainActivity.kt` | Mise en place, ombre des textes, réglage, crédits |

---

### Tâche 1 : la salle dans Blender

**Produit :** `blender -b --factory-startup -P outils/salle/salle.py -- PHOTOS SORTIE [--apercu]`, qui écrit `salle.blend` et des vues de contrôle dans `SORTIE`.

- [ ] Réunir les photos libres de Wikimedia Commons sous plusieurs angles (tribune, gradins, fauteuils, colonnes, galeries, verrière) et remplir `photos.md`.
- [ ] Relever sur ces photos les proportions, couleurs et détails de chaque élément.
- [ ] Construire la salle en mètres. Sièges placés d'après `assets/sieges.json` (1 unité = 0,038 m, centre 422 ; 420), hauteurs de départ reprises de `Decor.kt`, corrigées d'après les photos.
  - Gradins, allées et marches, tapis ; fauteuils de velours rouge capitonnés avec accoudoirs ; pupitres en bois avec boîtier de vote et micro.
  - Tribune de l'orateur et son bas-relief, bureau et fauteuil du président, bancs des secrétaires, table des comptes rendus, escaliers, drapeaux.
  - Mur du fond : tapisserie, statues dans leurs niches, bas-relief, fronton, portes.
  - Colonnes cannelées à base et chapiteau, balcons, galeries du public avec leurs sièges, corniches, coupole à caissons, verrière.
- [ ] Donner une matière à chaque objet : velours, bois verni, marbre veiné, dorure, tapis, tissu. Relief par déplacement ou carte de normales ; photos redressées pour la tapisserie, les bas-reliefs et les peintures.
- [ ] Éclairer : jour doux par la verrière, appliques et éclairage des galeries.
- [ ] Contrôler dans le script : un fauteuil par siège de `sieges.json`, aucun objet sans matière ; sinon, arrêt avec une erreur.
- [ ] Calculer des vues aux mêmes angles que trois photos, comparer côte à côte et corriger les écarts visibles.
- [ ] Enregistrer : `feat: la salle de l'Assemblée en modèle Blender`.

### Tâche 2 : l'image à 360°

**Produit :** les six fichiers `assets/salle/*.webp`. Repère de la salle : x à droite, y en haut, −z vers l'estrade ; faces nommées et orientées selon la convention des textures cube d'OpenGL.

- [ ] Placer l'œil au siège de la 6e rangée le plus proche de l'axe, 1,20 m au-dessus de son gradin ; retirer ce qui toucherait l'œil.
- [ ] Calculer les six faces (caméras de 90°, 2048 × 2048, débruitage), puis les convertir en WebP qualité 85.
- [ ] Contrôler les raccords : le long des 12 arêtes, écart moyen entre pixels voisins de deux faces inférieur à 6 sur 255.
- [ ] Reconstituer depuis les six faces ce que verra le téléphone : face, gauche, droite, arrière, haut, bas.
- [ ] **Montrer ces vues à l'utilisateur et attendre son accord** ; reprendre la tâche 1 au besoin.
- [ ] Enregistrer : `feat: la vue à 360° depuis un siège du milieu`.

### Tâche 2 bis : les personnes

**Produit :** `outils/salle/personnes.py`, `animer.py` et `monter.py` ; `salle/personnes.mp4` et `salle/personnes.json` dans les ressources de l'application.

- [ ] 22 personnes habillées, chacune animée sur une boucle de 80 images (10 s) ; début et fin identiques.
- [ ] Les asseoir dans la salle avant le calcul des six faces.
- [ ] Calculer toutes les vignettes d'un même instant en une seule image, depuis le siège, avec le même grain à chaque instant.
- [ ] Vérifier que les couleurs et la géométrie des vignettes sont celles de l'image à 360°.
- [ ] Monter la vidéo en 24 images par seconde et ranger la place de chaque vignette.
- [ ] Enregistrer : `feat: des personnes en mouvement dans la salle`.

### Tâche 3 : le calcul d'orientation

**Produit :** dans `Regard.kt`, matrices 3 × 3 rangées par lignes :

```kotlin
class Regard {
    /** `ecran` : passage du repère de l'écran au monde réel (z vers le haut). Rend le passage de l'écran à la salle. */
    fun suivre(ecran: FloatArray): FloatArray
    /** À la prochaine mesure, l'estrade sera de nouveau devant soi. */
    fun recentrer()
}
/** Tient compte de l'écran tourné ; `quarts` : valeur de `Display.rotation`. */
fun tournerEcran(telephone: FloatArray, quarts: Int): FloatArray
```

Calcul : à la première mesure, `A` passe du monde à la salle, sa verticale devenant y et la direction horizontale du regard devenant −z ; téléphone à moins de 17° de l'horizontale, cette direction est celle du haut de l'écran, à l'équerre de son bord horizontal. Le résultat est `A · R`.

- [ ] Écrire `RegardTest` :
  - la première mesure donne l'identité, téléphone droit, incliné de 45°, à plat, au-dessus de soi, ou penché ;
  - tourner de 1°, 30°, 90° et 180° autour de la verticale réelle tourne d'autant autour de y, même téléphone incliné de 45° ; vers la droite, le regard va vers +x ;
  - lever de 30° lève le regard de 30° ; pencher de 20° penche l'image de 20° ;
  - 360 pas de 1° ramènent au départ à 0,01° près ;
  - après `recentrer()`, la mesure suivante redonne l'identité ;
  - passage en paysage : l'horizon reste droit.
- [ ] Constater l'échec : `./gradlew :app:testDebugUnitTest --tests '*RegardTest'`.
- [ ] Écrire `Regard.kt`, puis constater la réussite.
- [ ] Enregistrer : `feat: orientation de la salle à l'échelle réelle`.

### Tâche 4 : l'affichage de la salle

**Utilise :** `Regard`, `tournerEcran`, les six images.
**Produit :** `@Composable fun FondSalle(visible: Boolean, modifier: Modifier = Modifier)` dans `FondSalle.kt`.

- [ ] Écrire les tests :
  - `champ(largeur, hauteur)` donne 75° sur le grand côté de l'écran, avec des pixels carrés ;
  - les six images existent, carrées, de 2048 pixels ;
  - sans capteur, la vue est l'identité ;
  - le capteur est écouté quand `visible` est vrai, et ne l'est plus quand il passe à faux ou que l'activité s'arrête.
  - chaque vignette a sa place dans la vidéo, garde son angle et reste droite.
- [ ] Constater l'échec, puis écrire :
  - `GLSurfaceView` en OpenGL ES 3.0, contexte gardé en pause, une image dessinée par mesure reçue (`RENDERMODE_WHEN_DIRTY`) ;
  - `TYPE_GAME_ROTATION_VECTOR` à `SENSOR_DELAY_GAME`, recentré à chaque reprise ;
  - images lues hors du fil principal, à demi-taille si `isLowRamDevice` ; apparition en fondu ;
  - la vidéo des personnes posée sur la salle, bords fondus ; illisible, elle laisse les personnes immobiles ;
  - toute erreur d'OpenGL, de lecture ou de mémoire laisse le fond habituel.
- [ ] Constater la réussite et enregistrer : `feat: la salle dessinée derrière les pages`.

### Tâche 5 : les 5 onglets, l'ombre des textes et le réglage

**Utilise :** `FondSalle`.
**Produit :** `Application(..., salle: Boolean = false, onSalle: (Boolean) -> Unit = {})` et `EcranParametres(..., salle: Boolean = false, onSalle: (Boolean) -> Unit = {})`, placés avant `onRetour` ; dans `Theme.kt`, `OMBRE = 0.72f` ; dans `Composants.kt`, `LocalSalle`, `Modifier.surSalle()` et `Modifier.hautSurSalle()`.

- [ ] Écrire les tests :
  - la salle est visible sur chacun des 5 onglets, pas sur une page ouverte ni pendant le tutoriel ;
  - changer d'onglet ne recentre pas ; revenir d'une autre page recentre ;
  - la case « Salle en fond » prévient du changement, et l'effet coupé rend le fond habituel ;
  - `onBackground` garde un contraste d'au moins 4,5 dans l'ombre, sur du blanc (mode sombre) comme sur du noir (mode clair).
- [ ] Constater l'échec, puis mettre en place : `FondSalle` une seule fois dans `Application`, ombre à la couleur `background` derrière les textes posés sur la salle, préférence `salle` dans `reglages` (vraie par défaut) lue par `MainActivity`.
- [ ] Sur les 5 pages, passer à `onBackground` ou dans un `panneau()` les textes posés directement sur le fond.
- [ ] Ajouter les auteurs des photos dans `EcranCredits` et le README ; décrire la salle et `outils/salle` dans le README et `docs/technique.md`.
- [ ] Lancer tous les tests : `./gradlew :app:testDebugUnitTest`.
- [ ] Enregistrer : `feat: les 5 onglets depuis un siège de l'Assemblée`.

### Tâche 6 : contrôle en conditions réelles

- [ ] Sur l'émulateur `Medium_Phone`, régler les capteurs simulés : départ, puis 30° et 90° à droite, 30° vers le haut. Vérifier par capture que le repère visé dans la salle tombe au centre de l'écran.
- [ ] Capturer les 5 onglets en modes sombre et clair ; vérifier la lisibilité.
- [ ] Vérifier avec `dumpsys sensorservice` que le capteur s'arrête sur une page ouverte et hors écran.
- [ ] Relever la taille de l'APK et la mémoire utilisée.
- [ ] Relire toutes les modifications de la branche, corriger, relancer les tests.
- [ ] Remettre un APK d'essai pour contrôler la sensation de mouvement et la fluidité sur le téléphone.
- [ ] Après cet essai : version 3.16 (`versionCode` 42), images du README, publication avec `outils/publier-apk.sh`.
