# Photos de la salle

Les textures viennent de ces photos de Wikimedia Commons, découpées, redressées et corrigées en lumière. L'image calculée est donc sous licence CC BY-SA 4.0.

Pour refaire les textures, enregistrer chaque photo dans un dossier sous le nom indiqué. « Largeur » : celle à télécharger au minimum.

| Fichier | Photo | Auteur | Licence | Largeur | Sert à |
|---|---|---|---|---|---|
| `perchoir.jpg` | [Perchoir de l'Assemblée nationale (2025)](https://commons.wikimedia.org/wiki/File:Perchoir_de_l'Assemblée_nationale_(2025).jpg) | Louis Barret | CC0 | 1920 | Tapisserie, bas-relief |
| `o9.jpg` | [Hemicycle of the French National Assembly at the Palais Bourbon in Paris, July 2026 01](https://commons.wikimedia.org/wiki/File:Hemicycle_of_the_French_National_Assembly_at_the_Palais_Bourbon_in_Paris,_July_2026_01.jpg) | Dev Jadiya | CC BY-SA 4.0 | 4000 | Niches, attique, centre du bas-relief |
| `o2.jpg` | [Tribune hemicycle palais bourbon](https://commons.wikimedia.org/wiki/File:Tribune_hemicycle_palais_bourbon.jpg) | NonOmnisMoriar | CC BY-SA 3.0 | 3840 | Tribune, bureau du président, marbre blanc |
| `o0.jpg` | [Hemicycle palais bourbon](https://commons.wikimedia.org/wiki/File:Hemicycle_palais_bourbon.jpg) | NonOmnisMoriar | CC BY-SA 3.0 | 4718 | Fresques, balcon, galeries |
| `plaf3.jpg` | [Hémicycle plafond 3 Palais Bourbon](https://commons.wikimedia.org/wiki/File:Hémicycle_plafond_3_Palais_Bourbon.jpg) | Chatsam | CC BY-SA 3.0 | 1920 | Voûte, attique |
| `h3.jpg` | [Hémicycle 3 Palais Bourbon](https://commons.wikimedia.org/wiki/File:Hémicycle_3_Palais_Bourbon.jpg) | Chatsam | CC BY-SA 3.0 | 1920 | Tentures, marbre rouge, rinceaux |
| `decor1.jpg` | [Hémicycle decor 1 Palais Bourbon](https://commons.wikimedia.org/wiki/File:Hémicycle_decor_1_Palais_Bourbon.jpg) | Chatsam | CC BY-SA 3.0 | 1920 | Couronnes de l'estrade |
| `micro.jpg` | [Micro à l'Assemblée nationale française](https://commons.wikimedia.org/wiki/File:Micro_à_l'Assemblée_nationale_française.jpg) | Clément Baillon | CC BY-SA 4.0 | 1920 | Marbre jaune |

# Personnes

Corps, vêtements, peaux et coiffures viennent de [MakeHuman](https://static.makehumancommunity.org/), par l'extension Blender [MPFB](https://extensions.blender.org/add-ons/mpfb/) 2.0.18. Tous les contenus sont sous licence CC0. Leurs auteurs : l'équipe de MakeHuman, MargaretToigo, Mindfront et kwnet_at. Les visages sont inventés.

Lots à installer dans MPFB : `makehuman_system_assets`, `suits01`, `hair01`, `skins02` et `glasses01`.

# Refaire la salle

```
python textures.py PHOTOS TEXTURES
blender -b -P personnes.py -- PERSONNES orateur presidente …     (tous les noms de ROLES)
blender -b -P salle.py -- TEXTURES RENDUS px nx py ny pz nz --taille 2048 --echantillons 32 --personnes PERSONNES
python faces.py RENDUS SALLE
blender -b RENDUS/salle.blend -P animer.py -- IMAGES
python monter.py IMAGES SALLE
```

`SALLE` : `android/app/src/main/assets/salle`.
