# Note iOS : règles et prototype (lot 0)

Sur iOS, VYLIA note **ce qu'une app a fait** pendant la période du rapport de confidentialité des apps (Réglages ›
Confidentialité et sécurité › Rapport de confidentialité des apps › Partager). Cette note ne se compare jamais à la note
Android, qui porte sur ce qu'une app **peut** faire.

| Fichier | Rôle |
|---|---|
| `vylia_rules_ios_v1.json` | Règles : poids des accès, contextes par catégorie, poids des traqueurs, couverture. **Généré**, ne pas modifier à la main |
| `ios_bundle_map.json` | Identifiant de bundle → nom, catégorie VYLIA, paquet Android équivalent, domaines de l'éditeur. Table de départ, à compléter |
| `../../tools/ios/build_ios_rules.py` | Régénère les règles à partir de `app/src/main/assets/vylia_rules_v3.json` |

Moteur : `scoring/src/commonMain/kotlin/com/vylia/privacy/domain/observed/` (analyse du NDJSON en flux, fusion des imports,
rattachement des domaines, note). Tests : `scoring/src/jvmTest/…/observed/` (cas détaillés) et `scoring/src/commonTest/…/observed/` (aussi exécuté sur
le simulateur iOS par l'intégration continue macOS), sur des rapports synthétiques uniquement.

Le module `:scoring` est en Kotlin multiplateforme : cible JVM pour Android et les outils, cibles iOS (framework
`VyliaShared`) compilées seulement sur macOS (`.github/workflows/ios-shared.yml`). Sous Linux,
`./gradlew :scoring:compileCommonMainKotlinMetadata` vérifie que le code commun n'utilise rien de propre à la JVM.

## Essayer sur de vrais rapports

Les rapports révèlent des habitudes et des sites visités : **ils ne vont jamais dans le dépôt** (par exemple dans
`~/Documents/vylia-ios-rapports/`).

```
# Facultatif : AdGuard companiesdb (CC BY-SA 4.0), pour les catégories des domaines qu'Exodus ne connaît pas
curl -sSLo /tmp/trackers.json https://raw.githubusercontent.com/AdguardTeam/companiesdb/main/dist/trackers.json

./gradlew :privacy-report-cli:run --args="--companies /tmp/trackers.json --details ~/Documents/vylia-ios-rapports/*.ndjson"
```

L'outil affiche le bilan de chaque import, les notes et leur explication en une phrase, puis les critères du point de
décision : discrimination, explication, rattachement des domaines, apps sans catégorie et, avec plusieurs rapports,
stabilité d'une semaine à l'autre.
