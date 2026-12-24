# MusicWidget

Widget de bureau pour macOS qui affiche en grand, en direct, la cover du morceau en cours sur Apple Music. Il est posé sur le bureau comme les widgets Apple : les fenêtres passent devant.

Au survol de la souris apparaissent :
- les boutons précédent / lecture-pause / suivant ;
- un bouton paramètres (roue crantée) pour choisir le style **Liquid Glass** ou **Coloré**, la taille **Grand** ou **Petit** (tailles des widgets Apple), et quitter. Le même menu s'ouvre aussi par clic droit.

Le widget se déplace en le faisant glisser ; sa position, sa taille et son style sont mémorisés. Pour le fixer : roue crantée → **Verrouiller la position**. S'il ne bouge plus, c'est que cette option est cochée : décoche-la.

## Tuto d'installation

Ouvre l'app **Terminal** (Cmd + Espace, tape « Terminal », Entrée), puis colle les commandes une par une.

**1. Installer les outils de compilation** (une seule fois, environ 5 minutes)

```bash
xcode-select --install
```

Une fenêtre s'ouvre : clique « Installer » et attends la fin. Si le Terminal répond « already installed », passe à l'étape 2.

**2. Télécharger le widget**

```bash
cd ~ && git clone -b claude/intelligent-edison-yrlmsl https://github.com/Paulleb08/widget-music.git
```

**3. Compiler et lancer**

```bash
cd ~/widget-music && ./build.sh
```

Le widget apparaît au milieu de l'écran. Lance un morceau dans Music : macOS demande si MusicWidget peut contrôler Music, clique **Autoriser**. (Si tu as cliqué « Refuser » : Réglages Système → Confidentialité et sécurité → Automatisation → MusicWidget → coche Music.)

**4. (Optionnel) Le garder dans Applications et le lancer au démarrage du Mac**

```bash
cp -R ~/widget-music/MusicWidget.app /Applications/
```

Puis Réglages Système → Général → Ouverture → « Ouvrir à l'ouverture de session » → **+** → choisis MusicWidget dans Applications.

## Mettre à jour

```bash
cd ~/widget-music && git pull && ./build.sh
```

## Utilisation

- **Déplacer** : clique-glisse le widget.
- **Contrôles et réglages** : passe la souris sur la cover.
- **Changer de style ou de taille** : roue crantée ou clic droit → Liquid Glass / Coloré, Grand / Petit.
- **Playlists** : quand Music est fermé, le widget montre jusqu'à 4 playlists (tes favorites par défaut) ; un clic en lance une en aléatoire. Pour choisir lesquelles : roue crantée → **Playlists affichées** (ouvre Music une fois pour charger la liste). Music ne laisse lire ni les éléments épinglés ni les images de playlist personnalisées : l'image est une mosaïque des pochettes de 4 albums, comme dans Music.
- **Icônes du bureau** : comme avec les widgets Apple, un fichier posé sous le widget est déplacé juste à côté (macOS demande une fois l'autorisation de contrôler Finder).
- **Résolution** : si tu changes la résolution de l'écran, le widget garde sa place et la même proportion de l'écran. La référence (taille Apple) est la résolution au premier lancement ; pour la refaire : `defaults delete local.musicwidget "reference NOM_DE_L_ÉCRAN"` puis relance le widget.
- **Quitter** : roue crantée → Quitter.

En Liquid Glass, la pochette est dessinée comme dans le widget Photos d'Apple : ses parties claires en blanc, ses parties sombres transparentes, pour voir le fond d'écran à travers.

## Android (Android 12 ou plus récent)

Le même widget pour l'écran d'accueil Android : le morceau en cours dans Apple Music, en direct. Trois styles : **Nothing** (par défaut, comme le widget musique des téléphones Nothing : la cover en grand, et une deuxième page avec titre, artiste et progression), **Liquid Glass** et **Coloré** (la cover seule).

1. Sur le téléphone, télécharge l'APK : https://github.com/Paulleb08/widget-music/releases/download/android-latest/MusicWidget.apk
2. Ouvre le fichier téléchargé et autorise l'installation (« Autoriser cette source » pour ton navigateur).
3. Ouvre l'app **Music Widget** → **Autoriser l'accès aux notifications** → active **Music Widget**.
   Si Android refuse (« paramètre restreint ») : Paramètres → Applications → Music Widget → ⋮ en haut à droite → **Autoriser les paramètres restreints**, puis recommence.
4. Dans l'app, touche **Activer le glissement** → **Music Widget : gestes** (parfois sous « Applications téléchargées ») → active. Cette autorisation « Accessibilité » sert à poser une zone tactile sur le widget : Android ne laisse pas un widget normal suivre le doigt. L'app cherche seulement son widget sur l'écran d'accueil, n'enregistre rien et n'a pas accès à Internet.
5. Touche **Ne pas couper l'app en arrière-plan** et, sur Xiaomi, **Activer le démarrage automatique** : sinon le téléphone fige le widget.
6. Touche **Ajouter à l'écran d'accueil** et confirme : le widget se place tout seul (taille modifiable).
   Rien ne se passe (Xiaomi/HyperOS) ? Infos de l'app → Autres autorisations → active **Raccourcis sur l'écran d'accueil**, ou ajoute-le à la main : appui long sur l'écran d'accueil → Widgets → Music Widget.

Utilisation, comme sur Nothing : touche le widget pour mettre en pause ou relancer, glisse à gauche pour le morceau suivant, à droite pour le précédent, vers le haut ou le bas pour passer de la cover aux infos.
Pour déplacer ou supprimer le widget : appuie longtemps dessus jusqu'à la vibration, relâche, puis déplace-le (les gestes se mettent en pause 10 secondes).
Réglages (style, transparence) : ouvre l'app **Music Widget**.
Liquid Glass imite le widget Photos d'Apple en mode clair : le fond d'écran se voit au travers, la cover est imprimée en lumière. Transparence 100 % = comme Apple ; plus bas, le fond s'efface derrière la cover. Touche **Autoriser le fond d'écran** dans l'app pour que les bords du verre courbent ton vrai fond d'écran (pas possible avec un fond d'écran animé). Android demande pour cela « l'accès à tous les fichiers », et jusqu'à Android 15 l'accès à toutes les photos en plus ; l'app ne lit que le fond d'écran et n'a pas accès à Internet. Le verre se recale tout seul quand tu déplaces le widget (sans le glissement activé, touche-le une fois). Si ton fond d'écran glisse d'une page à l'autre, choisis aussi dans l'app la page où est le widget.
Sans musique en cours, toucher le widget ouvre Apple Music.

Mettre à jour : retélécharge l'APK et installe-le par-dessus, les réglages sont gardés.
