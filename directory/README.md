# Classement public VYLIA

Les notes VYLIA des apps les plus téléchargées, calculées hors de l'appareil avec le même moteur que l'app (module
`:scoring`), à partir des rapports publics d'[Exodus Privacy](https://exodus-privacy.eu.org/). Tableau :
[`top-google-play.md`](top-google-play.md) ; page du site :
<https://guillaumechr.github.io/vylia-site/fr/classement.html>.

Un annuaire d'environ 100 apps, régénéré chaque semaine depuis l'API Exodus, était prévu. Il est abandonné : Exodus
Privacy n'a pas accordé de clé d'API pour cet usage. Il n'a jamais été publié.

## Conventions de calcul

- **Toutes les permissions déclarées sont considérées comme accordées** : note d'exposition maximale.
- SDK cible inconnu : l'accès historique au stockage est compté.
- Motifs de sécurité non évalués (ils demandent l'APK).
- Pas de rapport : « pas encore analysée ».

## Recalculer les notes

Quand la grille change, les notes se recalculent sans réseau, à rapports identiques : les permissions et les traqueurs
de chaque app sont dans les fichiers `*-google-play.json`.

1. `./gradlew :directory-cli:installDist` ;
2. remettre ces données dans un dossier de cache au format d'Exodus (`<paquet>.json`, `_trackers.json`) ;
3. `directory-cli generate --date AAAA-MM-JJ --offline --apps <liste>.apps.json --cache <dossier> --out <liste>.json`,
   avec la date des rapports et non celle du calcul ;
4. `tools/directory/top_table.py` pour le tableau, `tools/directory/top_page.py` pour la page du site.

## Licence

Les données d'Exodus Privacy sont sous [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/) (contenus sous
DbCL 1.0). Les fichiers du classement sont des bases dérivées : ils sont publiés sous ODbL 1.0, avec attribution à
Exodus Privacy. Le code de l'outil est sous GPL v3.
