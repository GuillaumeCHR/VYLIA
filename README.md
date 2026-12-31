# VYLIA : privacy score & manager

**Notez, réduisez et filtrez ce que vos applications Android savent de vous, 100 % sur le téléphone.** Une
application de [Yogi Studio](#crédits) qui note chaque app installée de 0 à 100 selon les permissions qu'elle demande
et les traqueurs qu'elle embarque, explique pourquoi, aide à faire le ménage et bloque les traqueurs sur
tout l'appareil avec un VPN anti-traqueurs local.

**L'idée de départ : être le Yuka de la vie privée.** Comme on scanne un produit pour savoir ce qu'il contient, VYLIA
scanne vos applications pour savoir ce qu'elles font de vos données. Le but est de mettre à la portée de tous une
compréhension simple des enjeux de vie privée : une note lisible, des explications sans jargon, des bonnes pratiques
mises en avant autant que les dérives, et des gestes concrets pour reprendre la main.

**Comprendre avant d'agir.** C'est ce qui distingue VYLIA : elle explique, avec des mots simples et accessibles à tous,
comment fonctionnent les apps derrière l'écran : ce qu'une permission donne vraiment, ce qu'est un traqueur, comment
vos données partent chez des entreprises que vous ne connaissez pas. Chaque score est justifié, chaque permission et
chaque traqueur a sa fiche sans jargon : on apprend à juger une app par soi-même, sans avoir peur.

> Version actuelle : **0.11.5**, sur [Google Play](https://play.google.com/store/apps/details?id=com.vylia.privacy)
> ou en [APK](https://github.com/GuillaumeCHR/VYLIA/releases/latest) ·
> site : [guillaumechr.github.io/vylia-site](https://guillaumechr.github.io/vylia-site/).
> Identifiant : `com.vylia.privacy`. Android 8.0 (API 26) et plus, essayé sur Android 8.0 et 16 avant chaque version. Anglais par défaut, français disponible dans
> Paramètres › Langue.

## Aperçu

| | | | |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/aide-fonctionnement.png" width="200" alt="Aide, onglet Fonctionnement : votre surface d'exposition et les étapes Identifier, Réduire, Filtrer"> | <img src="docs/screenshots/filtrer.png" width="200" alt="Filtrer, onglet Filtrage DNS : bouclier VYLIA et DNS privé, deux façons de réduire le traçage"> | <img src="docs/screenshots/alternatives.png" width="200" alt="Gérer, onglet Alternatives : apps plus respectueuses par catégorie, avec leur note Google Play"> | <img src="docs/screenshots/celebrer.png" width="200" alt="Célébrer et partager : score des apps, points de confidentialité et badges"> |
| Comment fonctionne VYLIA | Filtrer | Alternatives | Célébrer et partager |

VYLIA est gratuite et le restera. Si elle vous rend service, vous pouvez aider à payer les frais :

<a href="https://ko-fi.com/yogistudioapps"><img src="docs/bouton-cafe-fr.png" width="212" alt="Offrir un café sur Ko-fi"></a>

## Comment ça marche

Chaque app installée peut accéder à une partie de votre vie : position, contacts, micro, photos, et beaucoup
embarquent des traqueurs. L'ensemble forme votre **surface d'exposition**. VYLIA la traite en cinq écrans,
dans l'ordre de la barre du bas :

1. **Scanner** : un score par app, de 0 à 100, et une note de A à E. On part de 100, on retire les permissions
   (60 points au plus) et les traqueurs (60 points au plus). Bouclier actif, le score compte ce qui sort encore du
   téléphone : un traqueur bloqué ne pèse plus que pour une part de son poids (voir [plus bas](#une-grille-de-score-transparente)).
   Trois vues : par risque, par catégorie, par badge ; des cartes compactes ou détaillées ; un toucher sur l'icône
   ouvre la fiche Android de l'app. En mode Avancé, trois filtres : vos apps, les apps **préinstallées** (par niveau de
   risque à les désactiver) et les **composants d'Android**.
2. **Analyser** : les zones de risque, les anomalies et les traqueurs les plus répandus sur le téléphone ; le **Suivi**
   avec la courbe du score dans le temps, l'historique des installations, suppressions et autorisations, et une
   **alerte de seuil** si votre exposition augmente.
3. **Gérer** : réduire l'exposition.
   - **Permissions** : une carte par app, les scores les plus bas d'abord, avec les permissions dont elle se sert sans
     en avoir besoin, le gain de chacune et le score qu'elle atteindrait sans elles.
   - **Apps** : les apps intrusives et celles que vous n'ouvrez plus.
   - **Traqueurs** : les apps dont des traqueurs passent malgré le bouclier (serveur partagé avec un service
     essentiel, aucun serveur connu…), la plus exposée d'abord : seules la désinstallation ou une alternative les
     retirent.
   - **Alternatives** : des apps plus respectueuses par catégorie du Play Store, avec leur note Google Play. Aucune ne
     rend exactement le même service : c'est à vous de choisir. Et quand elle est mieux notée que l'app installée, sa
     **version allégée** (TikTok Lite, Galerie…), avec ce qu'on y perd et le lien vers son rapport Exodus.
   - **Préinstallées** (mode Avancé) : les apps livrées avec le téléphone (constructeur, Google, opérateur,
     partenaires), qu'on ne peut pas désinstaller sans root mais qu'on peut désactiver. Pour chacune, son origine et le
     risque à la désactiver (sans risque, à vos risques), d'après la liste d'Universal Android Debloater ; un lien vers
     sa fiche Android et la commande ADB à copier (`pm disable-user`, réversible), avec un guide pas à pas. La fiche
     d'une app système dit aussi si c'est une app préinstallée ou un composant d'Android à ne pas toucher.
4. **Filtrer** : réduire l'exposition sans modifier vos apps.
   - **Filtrage DNS** : le **bouclier VYLIA**, un VPN local qui répond « introuvable » aux domaines des traqueurs, sur tout
     l'appareil et y compris dans les apps que vous gardez (pause, compteur en direct, tuile des réglages rapides, exceptions à ajouter depuis les blocages
     récents si un domaine bloqué vous manque). Il
     bloque les traqueurs, pas les publicités qu'affichent les apps. Ou le **DNS privé** d'Android, avec un guide pas à pas (NextDNS
     pour bloquer les traqueurs, Quad9 sans compte).
   - **WebAPK** : remplacer une app par la version web du même service, installée par le navigateur comme une app.
     L'app native, ses permissions et les traqueurs de son code disparaissent. VYLIA repère vos apps qui ont un site
     d'après les adresses web qu'elles déclarent à Android, dans les catégories où un site peut les remplacer.
5. **Célébrer et partager**, en deux onglets, Récompenses et Partager : le score du téléphone, vos progrès, des points et des badges pour chaque app intrusive
   supprimée, et une image à partager (score, progrès, traqueurs, bouclier, trophées) qui ne montre jamais le nom d'une
   app.

Et aussi :

- **Des permissions jugées selon la finalité de l'app** : le GPS ne coûte rien à une app de navigation, il coûte cher à
  un jeu. Chacune des 29 catégories (navigation, messagerie, banque, jeux, santé…) dit ce qu'elle justifie, tolère ou
  interdit.
- **Des traqueurs détectés localement** : VYLIA cherche dans le code de chaque app les signatures de la base publique
  [Exodus Privacy](https://exodus-privacy.eu.org/), sans rien envoyer.
- **Un VPN anti-traqueurs** : le bouclier VYLIA est un VPN local, sur le téléphone, qui ne transporte que les requêtes
  DNS. Il refuse celles des serveurs de traçage connus (plus de 40 000 domaines, d'après Exodus Privacy et
  EasyPrivacy), pour toutes les apps à la fois, sans serveur distant ni journal des sites
  visités. Les domaines bloqués sont nommés quand c'est possible (« Criteo · ciblage »). Facultatif, il s'active d'un
  interrupteur ou depuis les réglages rapides, et se met en pause quand une app en a besoin. Son effet se voit dans le
  score : chaque fiche dit quels traqueurs il bloque, en entier, en partie ou pas du tout.
- **Des logiciels espions repérés** : la base publique de l'association [Echap](https://echap.eu.org/) (stalkerwares,
  pour espionner un proche) et les indicateurs de [MVT](https://github.com/mvt-project/mvt-indicators) (logiciels
  espions de surveillance ciblée comme Pegasus, Predator ou NoviSpy) sont intégrés ; une app reconnue tombe à 0 et
  déclenche une alerte discrète, qui ne nomme jamais l'app. L'écran **Que faire ?** met la sécurité de la personne en
  premier : ne pas désinstaller dans la précipitation, garder des traces, chercher de l'aide depuis un autre appareil,
  puis le bon interlocuteur selon qui pourrait être à l'origine de la surveillance. Le bouclier bloque aussi les
  domaines de ces campagnes.
- **Des capacités d'espionnage repérées** : clavier ou service d'accessibilité capable de lire la saisie, icône cachée
  avec accès sensibles, lecture d'écran avec superposition. Elles plafonnent le score. Pas pour les apps système
  (composants d'Android et apps préinstallées) : installées avec le téléphone, ces capacités sont les siennes ; seule une
  app reconnue par les bases d'Echap ou de MVT y reste signalée.
- **Des badges qui qualifient, sans alarmer** : bonnes pratiques (« Poids plume », « Bio », « Sait se faire oublier »)
  autant que points d'attention (« Fouineuse », « Réseau de pistage », « Moteur, ça tourne ! »).
- **Une aide pédagogique**, la même depuis chaque écran, avec des mots simples et accessibles à tous : comment
  fonctionnent les apps et le pistage, comment VYLIA calcule le score (jusqu'au calcul détaillé en formules), l'effet
  du bouclier, les badges, le lexique des traqueurs et celui des permissions.
- **Des bases toujours à jour** : Paramètres › Bases de données réunit les signatures Exodus, les bases Echap et MVT,
  les listes du bouclier et les données de VYLIA, avec leur état et un bouton **Tout mettre à jour**. Une base
  inchangée n'est pas retéléchargée, une base en échec garde sa version en service, et un traqueur apparu avec une
  mise à jour des bases n'est pas imputé à une app qui n'a pas changé.
- **Automatisations** (désactivées par défaut) : une notification à l'installation d'une app avec son score, une
  autre quand une mise à jour ajoute ou retire des traqueurs ou des permissions qui coûtent des points (« ajoute 2
  traqueurs : 72 → 58 », par rapport à la dernière analyse de l'app), et des scans de fond hebdomadaires ou mensuels qui alimentent le Suivi, précédés d'une mise à jour des bases (une fois par
  semaine au plus, en Wi-Fi par défaut).
- **Un widget d'écran d'accueil** : le score du téléphone et sa note ; en plus large, l'état du bouclier, les requêtes
  bloquées aujourd'hui et un bouton pour le mettre en pause, le reprendre ou l'activer. Jamais de nom d'app, clair ou
  sombre selon le téléphone, aux couleurs Material You à partir d'Android 12.
- **Vos données, à vous** : exporter tout ce que VYLIA conserve dans un fichier lisible, l'importer sur un autre
  téléphone sans rien écraser, ou tout supprimer.

## Une grille de score transparente

La grille complète (poids de chaque permission, groupes, contexte par catégorie, permissions volontairement non
comptées) est consultable dans l'app, **Aide › Score › La grille, catégorie par catégorie**, et dans
[`app/src/main/assets/vylia_rules_v3.json`](app/src/main/assets/vylia_rules_v3.json). Quelques principes :

- une capacité d'arrière-plan (micro, caméra, position) ne compte entièrement que si l'accès dont elle dépend est
  accordé ; la capture d'écran, soumise à votre accord à chaque fois, compte comme seulement déclarée ;
- les permissions de ciblage ne sont pas comptées : le ciblage est déjà sanctionné par les traqueurs ;
- des permissions proches ne comptent qu'une fois (position précise et approximative, paliers de santé…) ;
- bouclier actif, un traqueur bloqué compte encore pour 30 % de son poids, un traqueur bloqué en partie pour 70 % : le
  SDK reste dans l'app et collecte toujours sur le téléphone, envoie plus tard ce qu'il a gardé, et certaines apps
  contournent le DNS. La pénalité des traqueurs, déjà plafonnée, baisse d'autant. Le score sans bouclier, celui de
  l'app elle-même, reste affiché sur sa fiche ;
- un traqueur n'est compté comme bloqué que si ses serveurs sont connus (base Exodus, complétée dans
  `ExodusShieldDomains.kt`) et bloqués par les listes du bouclier : VYLIA le repère par son code, le bouclier par ses
  serveurs.

**VYLIA se note elle-même**, avec la même grille et sans exception. Elle a besoin de la liste de vos apps
(`QUERY_ALL_PACKAGES`) pour les analyser : elle l'assume, et cette permission lui coûte des points comme à n'importe
quelle app.

Les règles peuvent être remplacées par un fichier importé (Paramètres › Règles de score), qui est vérifié avant usage
et ne peut exclure aucune app de l'audit. Leur évolution est documentée dans [`docs/scoring/`](docs/scoring/).

## Vie privée

**Aucune donnée collectée. Vos applications sont analysées sur votre téléphone, et nulle part ailleurs.**
Politique complète : [confidentialité](https://guillaumechr.github.io/vylia-site/fr/confidentialite.html) ·
[conditions d'utilisation](https://guillaumechr.github.io/vylia-site/fr/conditions.html).

- Aucun traqueur, aucun outil de mesure d'audience, aucune donnée revendue.
- Internet ne sert qu'à mettre à jour les bases, à votre demande ou avant le scan de fond si vous l'avez activé : Exodus
  Privacy, Echap, MVT, les listes du bouclier (EasyPrivacy, traqueurs CNAME d'AdGuard si vous l'ajoutez), AdGuard companiesdb, la liste des apps préinstallées
  d'UAD-ng et les fichiers publiés dans ce dépôt (règles, alternatives, DNS privés, ressources d'aide). Ce sont des fichiers publics, téléchargés
  en HTTPS depuis leur source officielle : rien n'est envoyé sur vous ni sur vos applications.
- Le bouclier filtre sur le téléphone. Les requêtes qu'il laisse passer vont directement au DNS de votre réseau, comme
  sans lui : aucun serveur de VYLIA, aucun journal des sites visités.
- Les résultats, badges et points restent sur le téléphone et sont exclus des sauvegardes Android. L'export, l'import
  et le partage du bilan ne se font qu'à votre demande.
- Les alertes d'installation et les scans de fond, désactivés par défaut, s'exécutent sur le téléphone uniquement.
- Tout ce qui vient de l'extérieur (sauvegarde importée, règles importées, bases téléchargées) est vérifié avant
  usage : voir [`docs/security/donnees-externes.md`](docs/security/donnees-externes.md).

## Installer

VYLIA est sur [Google Play](https://play.google.com/store/apps/details?id=com.vylia.privacy) : c'est le plus simple,
et les mises à jour arrivent toutes seules.

Sans le Play Store, téléchargez le fichier `vylia-X.Y.Z.apk` de la dernière version depuis la [page des versions](https://github.com/GuillaumeCHR/VYLIA/releases/latest),
puis ouvrez-le sur le téléphone (Android demande d'autoriser l'installation depuis cette source). Empreinte SHA-256 du
certificat de signature, pour vérifier l'APK avec `apksigner verify --print-certs` :

```
7f62c73f7ba255eb7de02e40beb22640fd8e9c6f22375d3663d70f6271516c89
```

## Construire et lancer

Prérequis : JDK 17 ou plus récent et le SDK Android avec la plateforme `android-37` (`sdk.dir` dans
`local.properties`). Le wrapper Gradle télécharge le reste.

```bash
./gradlew :app:assembleDebug        # APK : app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest    # tests unitaires (score, badges, lexiques, analyse des traqueurs…)
./gradlew :app:lintDebug            # lint Android
./gradlew :app:assembleRelease      # APK release minifié, signé si la clé locale est présente
python3 tools/release/android_smoke.py   # avant chaque release : essai de cet APK sur Android 8 et Android 16
```

La clé de signature release n'est jamais dans le dépôt : ses coordonnées sont lues dans
`~/.config/vylia/release-key.properties` (ou le fichier désigné par `VYLIA_RELEASE_KEY_PROPERTIES`). Sans elle, la
release est construite sans signature. Pour essayer une release sur un téléphone qui a déjà la version de
développement : `./gradlew :app:assembleRelease -Pvylia.idSuffix=.releasetest`.

La version de développement écrit le score de chaque app dans le journal, pour comparer deux versions des règles sur
un vrai téléphone : `adb logcat -s VyliaScores`, et chaque app sans et avec le bouclier, avec le score de l'appareil
dans les deux cas : `adb logcat -s VyliaShieldSim`.

## Architecture

Application en Kotlin et Jetpack Compose (Material 3), sans framework d'injection (conteneur manuel dans
`di/AppContainer.kt`), en quatre modules :

- `:app`, l'application ;
- `:scoring`, le moteur de score (Kotlin multiplateforme, sans Android), partagé avec le classement public et la future
  app iOS ; `:scoring-fixtures`, ses apps de référence ;
- `:shield`, le bouclier (VPN local de filtrage DNS, voir [`docs/shield.md`](docs/shield.md)). Sans lui
  (`SHIELD_ENABLED` à `false`), Filtrer garde le DNS privé et le WebAPK, et les scores sont ceux sans bouclier ;
- `:directory-cli`, l'outil qui note les apps du classement public ([`directory/`](directory/)) avec le même moteur.

```
app/src/main/java/com/vylia/privacy/
├── data/         apps installées et signaux de sécurité (apps/), analyse DEX des traqueurs (trackers/),
│                 règles de score (rules/), suivi (history/), tâches de fond (automation/),
│                 sauvegarde (backup/), sites des apps (web/), préférences, récompenses, export CSV
├── domain/       moteur de score et badges (scoring/), lexiques (learn/), gérer et alternatives (act/),
│                 versions web (web/), analyse de l'appareil, suivi, contrôles des données externes
└── ui/           scan/, analysis/, act/ (Gérer, Filtrer, Célébrer), help/ et understand/ (aide), settings/,
                  detail/, share/, search/, shield/ ; main/ (navigation), splash/ (intro), components/, theme/
```

- **Score** : `scoring/…/PrivacyScorer.kt` applique les règles JSON, et le bouclier s'il filtre (`withShield`) ;
  `BadgeEngine.kt` attribue les badges ; `SecurityPatternDetector.kt` évalue les motifs de capacités d'espionnage.
- **Bouclier dans le score** : `shield/…/TrackerCoverage.kt` dit ce que la liste bloque de chaque traqueur ;
  `data/shield/ShieldExposureRepository.kt` le recalcule quand la liste ou les filtrages changent.
- **Traqueurs** : `data/trackers/` lit les noms de classes des fichiers DEX en flux et les compare aux signatures
  Exodus (`assets/exodus_trackers.json`), avec un cache par version d'app.
- **Textes** : anglais par défaut, français dans `values-fr`, générés par [`tools/strings/`](tools/README.md).

Outils du dépôt : voir [`tools/README.md`](tools/README.md). Feuille de route : [`docs/roadmap.md`](docs/roadmap.md).

## Crédits

- **Édition, conception et développement** : Yogi Studio. Le générique complet, avec un peu d'humour, est à la fin
  de l'écran À propos.
- **Programmation en binôme** : Claude (Anthropic), via Claude Code.
- **Stalkerwares connus** : [Echap](https://echap.eu.org/), base
  [stalkerware-indicators](https://github.com/AssoEchap/stalkerware-indicators) sous licence
  [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) (extrait adapté : noms, paquets et certificats).
- **Logiciels espions de surveillance ciblée** : [MVT, mvt-indicators](https://github.com/mvt-project/mvt-indicators)
  (licence MIT), avec les indicateurs publiés par Amnesty International, Citizen Lab, Google, Lookout et d'autres
  chercheurs (extrait : noms de paquet, certificats et domaines, voir [`tools/update_mvt_iocs.py`](tools/update_mvt_iocs.py)).
- **Listes du bouclier** : [EasyPrivacy](https://easylist.to/) (GPL v3), liste des
  [traqueurs CNAME](https://github.com/AdguardTeam/cname-trackers) d'AdGuard (MIT, à ajouter dans l'app) ; noms des domaines bloqués d'après [AdGuard companiesdb](https://github.com/AdguardTeam/companiesdb)
  (CC BY-SA 4.0, téléchargée seulement). VYLIA n'est affiliée à aucun de ces projets.
- **Apps préinstallées** : [Universal Android Debloater Next Generation](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation)
  (UAD-ng, GPL v3), fichier `uad_lists.json` embarqué tel quel (voir [`tools/update_uad_list.py`](tools/update_uad_list.py))
  et mis à jour depuis l'app ; marque des apps de constructeur déduite du nom du paquet par VYLIA. Descriptions
  traduites en français par VYLIA (`uad_descriptions_fr.json`, GPL v3, voir [`tools/translate_uad.py`](tools/translate_uad.py)).
- **Alternatives** : classement d'après les recommandations de la communauté [AlternativeTo](https://alternativeto.net/),
  notes relevées sur Google Play.
- **Signatures de traqueurs** : [Exodus Privacy](https://exodus-privacy.eu.org/), base sous
  [Open Database License (ODbL 1.0)](https://opendatacommons.org/licenses/odbl/1-0/), contenus sous Database Contents
  License (DbCL 1.0). Logo Exodus Privacy repris de [exodus-android-app](https://github.com/Exodus-Privacy/exodus-android-app)
  (GPL v3). VYLIA est une application indépendante, ni affiliée à Exodus Privacy ni approuvée par elle.
- **Police du nom VYLIA** : [Unbounded](https://github.com/googlefonts/unbounded), The Unbounded Project Authors,
  SIL Open Font License 1.1.

## Licence

VYLIA est un logiciel libre, sous licence [GNU GPL v3](LICENSE) ou toute version ultérieure : vous pouvez l'étudier,
le modifier et le redistribuer selon ses termes. Il est fourni sans aucune garantie.

Une autorisation complémentaire ([LICENSE-EXCEPTION.md](LICENSE-EXCEPTION.md), article 7 de la GPL v3) permet de le
diffuser par un magasin d'applications, comme l'App Store d'Apple, dont les conditions ajoutent des restrictions que
la GPL interdirait sinon. Elle impose que le code source de la version diffusée reste accessible à tous. Elle ne
s'applique pas aux composants et données de tiers, qui gardent leur licence.

Contribuer, c'est accepter que sa contribution soit diffusée sous la GPL v3 ou ultérieure **et** sous cette
autorisation.

Les noms VYLIA et Yogi Studio, leurs logos et l'icône de l'application ne sont pas couverts par la licence.

## Contact

Un bug, une idée, une question : yogistudiofr@gmail.com. Une faille de sécurité : voir [`SECURITY.md`](SECURITY.md).
