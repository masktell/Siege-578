# Notification des nouvelles lois et bilan plus clair (3.9)

**But :** les lois arrivent de façon irrégulière ; le téléphone prévient quand il y en a de nouvelles. Le bilan dit clairement quelles statistiques sont générales et lesquelles viennent des votes de l'utilisateur.

## Notification

- L'application regarde le dossier pCloud à 5 h 30, 10 h, 12 h, 16 h et 20 h, avec WorkManager, seulement avec une connexion. Android peut retarder une vérification quand le téléphone est en veille.
- Dès qu'une nouveauté est annoncée, plus aucune vérification jusqu'au lendemain 5 h 30.
- Une loi déjà annoncée, ou déjà vue dans l'application, n'est pas annoncée de nouveau.
- Texte : « 3 nouvelles lois à découvrir », le même nombre que le bandeau de « À voter ». Ni titre ni résultat : ils pourraient influencer le vote.
- Toucher la notification ouvre « À voter » et relance la recherche.
- La vérification lit seulement l'index : rien n'entre dans l'application sans « Ajouter ».
- Autorisation Android demandée une fois ; une case « M'avertir des nouvelles lois » dans les paramètres. Sans autorisation, aucune vérification.

## Bilan

- Onglets Partis et Députés : titre « Statistiques générales », puis le nombre de lois et « Vos votes personnels ne comptent pas ici. »
- Page d'un parti ou d'un député : « Accord avec vous » (vos votes) séparé de « Ses votes en général », qui donne seulement le nombre d'abstentions et de non-votes et le nombre total de votes.
- Une phrase courte et simple sous chaque menu déroulant.

## Fichiers

- `donnees/Veille.kt` : quand vérifier, quoi annoncer (sans Android, testé seul).
- `Annonces.kt` : WorkManager, notification, autorisation.
- `Actualisation.attente` : lois à signaler, en lecture seule.
