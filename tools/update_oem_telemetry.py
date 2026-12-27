#!/usr/bin/env python3
"""Génère app/src/main/assets/oem_telemetry.json : la télémétrie des constructeurs que le Bouclier peut bloquer.

Source : les listes « native tracker » de HaGeZi (https://github.com/hagezi/dns-blocklists, GPL v3), une par marque.
Elles bloquent tout ce que le système du constructeur contacte, y compris des services utiles : mises à jour système
(ota.foreign.coloros.com), boutiques, comptes, notifications, synchronisation de l'heure. VYLIA n'en garde qu'un
extrait prudent :

  - un domaine n'est retenu que s'il porte un mot de la mesure ou du pistage (KEEP : metrics, stat, log, collect,
    report, tracking, crash, demdex…) ;
  - il est écarté s'il porte aussi un mot de service (DROP : ota, update, account, push, store, download, pay, sync,
    gestion de l'appareil samsungdm, rapports de bug envoyés par l'utilisateur…) ou s'il touche à la publicité, même
    pour la mesurer (DROP_ADS : adlog, adnet…) : le Bouclier bloque des traqueurs, pas des pubs (règle Google Play) ;
  - MANUAL_DROP retire à la main ce que les deux filtres laissent passer à tort.

Le fichier est livré avec l'app et publié dans le dépôt : l'app le met à jour depuis Paramètres › Bases de données.
L'option est désactivée d'office et ne s'applique qu'à la marque du téléphone (Gérer › Préinstallées).

    python3 tools/update_oem_telemetry.py                 # télécharge les listes HaGeZi
    python3 tools/update_oem_telemetry.py --from DOSSIER  # native.<marque>.txt déjà téléchargés
"""
import argparse
import json
import re
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "app/src/main/assets/oem_telemetry.json"
URL = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/native.{}.txt"

# Marque : nom affiché, valeurs de Build.MANUFACTURER / Build.BRAND reconnues (en minuscules), liste HaGeZi.
BRANDS = [
    ("samsung", "Samsung", ["samsung"], "samsung"),
    ("xiaomi", "Xiaomi", ["xiaomi", "redmi", "poco"], "xiaomi"),
    ("huawei", "Huawei", ["huawei"], "huawei"),
    ("oppo", "OPPO", ["oppo", "realme", "oneplus"], "oppo-realme"),
    ("vivo", "vivo", ["vivo", "iqoo"], "vivo"),
]

KEEP = re.compile(
    r"metric|analytic|(?<![a-z])stats?(?![a-z])|statistic|mistat|gstat|wwstat|tracking|tracker|track[-.]|collect|report|bigdata|"
    r"log[-.\d]|logs\b|logservice|^log|[-.]log|adlog|adxlog|dsplog|telemetry|beacon|crash|bugly|uba|"
    r"demdex|omtrdc|2o7\.net|adobedc|sensorsdata|abtest",
    re.I,
)
DROP = re.compile(
    r"ota|update|upgrade|account|login|auth|push|store|download|dl\d|cdn-?dl|timesync|ntp|calendar|weather|"
    r"find|theme|wallpaper|backup|sync|pay|wallet|cloud-?drive|album|config|captcha|security|safe|secure|"
    r"samsungdm|bugreport|feedback",
    re.I,
)
DROP_ADS = re.compile(r"ads-marketing|adserver|ads-api|ad-?sdk|^ads?[-.]|[-.]ads?[-.]|adx|adlog|dsplog|adnet|mediation|appnext", re.I)
# Domaines d'autres éditeurs glissés dans une liste de marque (ddxq : une app d'épicerie chinoise).
MANUAL_DROP = {"trackercollect.ddxq.mobi", "trackerfeed.ddxq.mobi"}

DOMAIN = re.compile(r"^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$")


def domains(text: str) -> list[str]:
    out = []
    for line in text.splitlines():
        line = line.strip()
        if line.startswith("||") and line.endswith("^"):
            d = line[2:-1].lower()
            if DOMAIN.match(d):
                out.append(d)
    return out


def version(text: str) -> str:
    m = re.search(r"^! Version: (\S+)", text, re.M)
    return m.group(1) if m else ""


def keep(domain: str) -> bool:
    return bool(KEEP.search(domain)) and not DROP.search(domain) and not DROP_ADS.search(domain) and domain not in MANUAL_DROP


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--from", dest="src", type=Path, help="dossier des native.<marque>.txt déjà téléchargés")
    args = parser.parse_args()

    brands, versions = [], []
    for brand_id, name, makers, hagezi in BRANDS:
        if args.src:
            text = (args.src / f"native.{hagezi}.txt").read_text(encoding="utf-8")
        else:
            with urllib.request.urlopen(URL.format(hagezi), timeout=60) as r:
                text = r.read().decode("utf-8")
        listed = domains(text)
        kept = sorted(set(filter(keep, listed)))
        if len(listed) < 50 or len(kept) < 3:
            sys.exit(f"{hagezi} : liste inattendue ({len(listed)} domaines, {len(kept)} retenus)")
        versions.append(version(text))
        brands.append({"id": brand_id, "name": name, "manufacturers": makers, "domains": kept})
        print(f"{name} : {len(kept)} domaines retenus sur {len(listed)}")

    data = {
        "source": "HaGeZi native tracker lists (https://github.com/hagezi/dns-blocklists), extract by VYLIA",
        "license": "GPL-3.0",
        "version": max(versions),
        "brands": brands,
    }
    OUT.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print("écrit", OUT.relative_to(ROOT))


if __name__ == "__main__":
    main()
