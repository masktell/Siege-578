# Salle immersive en fond des onglets

## But

Donner l'impression d'être assis dans l'hémicycle de l'Assemblée nationale quand on ouvre l'une des 5 pages principales (À voter, Mes votes, Bilan, Direct, Rechercher).

## La salle

- Modèle Blender complet et détaillé, construit par un script d'après des photos libres de la salle : fauteuils de velours, pupitres, gradins, tribune de l'orateur, bureau du président, tapisserie, statues, bas-relief, colonnes, galeries du public, coupole et verrière.
- Matières et textures sur toutes les surfaces ; les photos utilisées sont créditées dans l'application et le README.
- L'œil est celui d'un député assis, au milieu des gradins, à peu près dans l'axe de l'estrade.
- Blender calcule depuis ce point une image à 360° (six faces d'un cube), avec lumières et ombres. L'application n'embarque que cette image, pas le modèle.

## Les personnes

- 22 personnes fictives, aux visages inventés : l'orateur à la tribune, la présidente, deux secrétaires, deux sténographes, un huissier, deux ministres et des députés, devant, sur les côtés et derrière.
- Elles bougent sans arrêt et chacune à sa façon : parler, écrire, taper, consulter un téléphone, écouter, respirer, cligner des yeux, tourner la tête.
- Blender calcule leurs mouvements dans la salle, avec les mêmes lumières, en une vidéo muette de 10 secondes qui se répète sans coupure. L'application la pose sur l'image à 360°, à la place exacte de chaque personne, avec des bords fondus.
- Les personnes figurent aussi dans l'image à 360° : si la vidéo ne peut pas être lue, elles restent immobiles.

## Le mouvement

- À l'ouverture de l'application, l'estrade est toujours devant soi. L'inclinaison, elle, est la vraie : téléphone vers le bas, on voit le sol ; droit devant, l'estrade ; vers le haut, la coupole. L'horizon de la salle est celui du monde réel. Téléphone à plat à l'ouverture : l'estrade se remet devant soi, une seule fois, quand on le prend en main.
- Ensuite, 1° de rotation réelle donne 1° de rotation dans la salle, sur les trois axes et sur 360°.
- Le gyroscope et l'accéléromètre sont fusionnés par Android (`TYPE_GAME_ROTATION_VECTOR`, sans boussole). Les déplacements ne sont pas suivis.
- Passer d'un onglet à l'autre ne recentre pas la vue.

## L'affichage

- Fond placé derrière les 5 onglets seulement ; les autres pages gardent le leur.
- La salle garde sa lumière normale. Seuls les textes posés sur elle ont une ombre douce : sombre en mode sombre, claire en mode clair.
- Capteurs et dessin arrêtés hors des 5 onglets et quand l'application n'est plus à l'écran.
- Réglage « Salle en fond » dans les paramètres, actif par défaut.
- Sans capteur de rotation : image fixe, face à l'estrade. Sans OpenGL ES utilisable ou image illisible : fond habituel. Après deux lancements arrêtés avant le premier dessin, la salle ne se lance plus ; décocher puis recocher « Salle en fond » la relance.

## Hors du périmètre

L'hémicycle 3D des pages d'un parti, d'un député et d'un vote ne change pas.

## Vérification

- Comparer les rendus aux photos de la salle.
- Tests du calcul d'orientation : angle rendu égal à l'angle du téléphone, recentrage à l'ouverture, sens des trois axes.
- Contrôle sur l'émulateur avec des capteurs simulés ; sensation de mouvement et fluidité à contrôler sur un vrai téléphone.
