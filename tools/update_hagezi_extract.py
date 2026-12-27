#!/usr/bin/env python3
"""Génère app/src/main/assets/hagezi_extract.json : ce que le Bouclier peut bloquer en option, tiré des listes HaGeZi.

Source : https://github.com/hagezi/dns-blocklists (GPL v3). Trois parties, chacune désactivée d'office dans l'app :

  - brands : la télémétrie des constructeurs (listes « native » par marque), proposée pour la seule marque du
    téléphone dans Gérer › Préinstallées ;
  - apps : le pistage intégré de quelques apps (listes « native » TikTok et Amazon), proposé dans Filtrer quand l'une
    de ces apps est installée ;
  - doh : les serveurs de DNS chiffré (liste « doh ») par lesquels une app ou un navigateur peut contourner le
    Bouclier ; bloqués, ils obligent l'app à repasser par le DNS du téléphone (Filtrer).

Les listes « native » bloquent tout ce que le constructeur ou l'app contacte, y compris des services utiles : mises à
jour, boutiques, comptes, notifications, configuration. VYLIA n'en garde qu'un extrait prudent :

  - un domaine n'est retenu que s'il porte un mot de la mesure ou du pistage (KEEP : metrics, stat, log, collect,
    report, tracking, crash, demdex… ; pour les apps aussi APP_KEEP : mon, mcs, unagi, fls…) ;
  - il est écarté s'il porte aussi un mot de service (DROP : ota, update, account, push, store, download, pay, sync,
    gestion de l'appareil samsungdm, rapports de bug envoyés par l'utilisateur… ; pour les apps aussi APP_DROP :
    configuration réseau, connexion permanente, localisation, tests A/B) ou s'il touche à la publicité, même pour la
    mesurer (DROP_ADS) : le Bouclier bloque des traqueurs, pas des pubs (règle Google Play) ;
  - pour une app, le domaine doit appartenir à l'éditeur (APPS : suffixes), ce qui écarte les alias CNAME
    (edgesuite.net, akadns.net…) que le téléphone ne demande jamais ;
  - MANUAL_DROP retire à la main ce que les filtres laissent passer à tort.

La liste DoH est reprise entière, sauf les serveurs du catalogue DNS privé de VYLIA (private_dns.json), qu'elle
couperait chez ceux qui l'ont suivi ; s'y ajoute use-application-dns.net, le domaine témoin par lequel Firefox
renonce de lui-même à son DNS chiffré.

Le fichier est livré avec l'app et publié dans le dépôt : l'app le met à jour depuis Paramètres › Bases de données.

    python3 tools/update_hagezi_extract.py                 # télécharge les listes HaGeZi
    python3 tools/update_hagezi_extract.py --from DOSSIER  # native.<nom>.txt et doh.txt déjà téléchargés
"""
import argparse
import json
import re
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "app/src/main/assets/hagezi_extract.json"
PRIVATE_DNS = ROOT / "app/src/main/assets/private_dns.json"
URL = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/{}.txt"

# Marque : nom affiché, valeurs de Build.MANUFACTURER / Build.BRAND reconnues (en minuscules), liste HaGeZi.
BRANDS = [
    ("samsung", "Samsung", ["samsung"], "samsung"),
    ("xiaomi", "Xiaomi", ["xiaomi", "redmi", "poco"], "xiaomi"),
    ("huawei", "Huawei", ["huawei"], "huawei"),
    ("oppo", "OPPO", ["oppo", "realme", "oneplus"], "oppo-realme"),
    ("vivo", "vivo", ["vivo", "iqoo"], "vivo"),
]

# App : nom affiché (et nommé dans les derniers blocages), paquets qui la font proposer, liste HaGeZi, domaines de
# l'éditeur (le domaine retenu doit en être un, ou un de leurs sous-domaines).
APPS = [
    ("bytedance", "TikTok, CapCut",
     ["com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go", "com.lemon.lvoverseas"],
     "tiktok",
     r"tiktok\.com|tiktokv\.(com|eu|us)|tiktokw\.(eu|us)|tiktokv-us\.com|tiktokcdn-us\.com|byteoversea\.com|"
     r"snssdk\.com|capcutapi\.(com|us)"),
    ("amazon", "Amazon",
     ["com.amazon.mShop.android.shopping", "com.amazon.avod.thirdpartyclient", "com.amazon.mp3", "com.amazon.dee.app",
      "com.amazon.kindle", "com.audible.application"],
     "amazon",
     r"amazon\.[a-z]{2,3}(\.[a-z]{2})?|amazon\.dev|a2z\.com|media-amazon\.com"),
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
# Apps : surveillance de l'app (mon, mcs de ByteDance), mesure d'Amazon (unagi, fls, device-metrics).
APP_KEEP = re.compile(r"(?<![a-z])mon(?:\d|-|\.)|(?<![a-z])mcs(?![a-z])|rtc-logger|unagi|(?<![a-z])fls-|device-metrics|insights\.", re.I)
# Apps : configuration réseau (tnc), connexion permanente des messages (frontier), localisation, tests A/B, pubs.
APP_DROP = re.compile(r"tnc|frontier|location|abtest|ad-instantpage|adsystem|advertis|assoc-|(?<![a-z])aax", re.I)
# Domaines d'autres éditeurs glissés dans une liste de marque (ddxq : une app d'épicerie chinoise).
MANUAL_DROP = {"trackercollect.ddxq.mobi", "trackerfeed.ddxq.mobi"}
# Firefox renonce à son DNS chiffré si ce domaine ne se résout pas (« canary domain »).
DOH_ADD = {"use-application-dns.net"}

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


def keep_app(domain: str, owner: re.Pattern) -> bool:
    if not owner.search(domain) or APP_DROP.search(domain):
        return False
    return bool(KEEP.search(domain) or APP_KEEP.search(domain)) and not DROP.search(domain) and not DROP_ADS.search(domain)


def covers(listed: str, host: str) -> bool:
    return host == listed or host.endswith("." + listed)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--from", dest="src", type=Path, help="dossier des listes HaGeZi déjà téléchargées")
    args = parser.parse_args()

    def fetch(name: str) -> str:
        if args.src:
            return (args.src / f"{name}.txt").read_text(encoding="utf-8")
        with urllib.request.urlopen(URL.format(name), timeout=60) as r:
            return r.read().decode("utf-8")

    versions = []

    brands = []
    for brand_id, name, makers, hagezi in BRANDS:
        text = fetch(f"native.{hagezi}")
        listed = domains(text)
        kept = sorted(set(filter(keep, listed)))
        if len(listed) < 50 or len(kept) < 3:
            sys.exit(f"{hagezi} : liste inattendue ({len(listed)} domaines, {len(kept)} retenus)")
        versions.append(version(text))
        brands.append({"id": brand_id, "name": name, "manufacturers": makers, "domains": kept})
        print(f"{name} : {len(kept)} domaines retenus sur {len(listed)}")

    apps = []
    for app_id, name, packages, hagezi, owner in APPS:
        text = fetch(f"native.{hagezi}")
        listed = domains(text)
        pattern = re.compile(rf"(^|\.)({owner})$")
        kept = sorted({d for d in listed if keep_app(d, pattern)})
        if len(listed) < 50 or len(kept) < 10:
            sys.exit(f"{hagezi} : liste inattendue ({len(listed)} domaines, {len(kept)} retenus)")
        versions.append(version(text))
        apps.append({"id": app_id, "name": name, "packages": packages, "domains": kept})
        print(f"{name} : {len(kept)} domaines retenus sur {len(listed)}")

    text = fetch("doh")
    listed = domains(text)
    catalogue = [r["hostname"] for r in json.loads(PRIVATE_DNS.read_text(encoding="utf-8"))["resolvers"] if r.get("hostname")]
    doh = sorted({d for d in listed if not any(covers(d, host) for host in catalogue)} | DOH_ADD)
    if len(listed) < 1000:
        sys.exit(f"doh : liste inattendue ({len(listed)} domaines)")
    versions.append(version(text))
    print(f"DNS chiffré : {len(doh)} domaines ({len(listed)} dans la liste, catalogue DNS privé épargné : {', '.join(catalogue)})")

    data = {
        "source": "HaGeZi DNS blocklists (https://github.com/hagezi/dns-blocklists): native trackers and DoH, extract by VYLIA",
        "license": "GPL-3.0",
        "version": max(versions),
        "brands": brands,
        "apps": apps,
        "doh": doh,
    }
    OUT.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print("écrit", OUT.relative_to(ROOT))


if __name__ == "__main__":
    main()
