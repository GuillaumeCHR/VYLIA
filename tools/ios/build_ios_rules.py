#!/usr/bin/env python3
"""Génère rules/ios/vylia_rules_ios_v1.json à partir des règles Android (app/src/main/assets/vylia_rules_v3.json).

    python3 tools/ios/build_ios_rules.py

Les catégories d'apps, les multiplicateurs de contexte, les lettres et les poids des traqueurs viennent des règles
Android : les deux grilles restent alignées. Chaque ressource du rapport de confidentialité d'iOS reprend le statut
(autorisé, toléré, interdit) de la permission Android équivalente. Le rapport ne dit pas si la localisation était
précise ou approximative : quand Android leur donne deux statuts, le plus clément est retenu, et la raison est notée.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ANDROID = ROOT / "app/src/main/assets/vylia_rules_v3.json"
OUT = ROOT / "rules/ios/vylia_rules_ios_v1.json"

# Ressource iOS -> permissions Android équivalentes.
RESOURCES = {
    "contacts": ["READ_CONTACTS"],
    "microphone": ["RECORD_AUDIO"],
    "location": ["ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"],
    "camera": ["CAMERA"],
    "photos": ["READ_MEDIA_IMAGES"],
    "mediaLibrary": ["READ_MEDIA_AUDIO"],
    "screenRecording": ["FOREGROUND_SERVICE_MEDIA_PROJECTION"],
}
# Poids des accès observés. screenRecording : un enregistrement d'écran constaté capte tout ce qui s'affiche.
WEIGHTS = {"contacts": 10, "microphone": 10, "screenRecording": 10, "location": 8, "camera": 4, "photos": 3, "mediaLibrary": 2}
STATUS_LABEL = {"allowed": "autorisée", "tolerated": "tolérée", "unexpected": "inattendue", "forbidden": "interdite"}
FR = {"ACCESS_FINE_LOCATION": "précise", "ACCESS_COARSE_LOCATION": "approximative"}

# Catégories d'AdGuard companiesdb qui désignent un pistage, et leur équivalent Exodus. Les autres (CDN, hébergement,
# lecteur vidéo, consentement…) ne comptent que si Apple classe le domaine comme pistage.
COMPANIESDB = {
    "advertising": "Advertisement",
    "pornvertising": "Advertisement",
    "site_analytics": "Analytics",
    "mobile_analytics": "Analytics",
    "telemetry": "Analytics",
    "social_media": "Profiling",
}


def main():
    android = json.loads(ANDROID.read_text())
    sets = android["permission_sets"]
    multipliers = android["scoring"]["context_multipliers"]

    def expand(names):
        out = set()
        for name in names:
            out |= set(sets.get(name, [name])) if name.startswith("@") else {name}
        return out

    def status(category, permission):
        for key in ("allowed", "forbidden", "tolerated"):
            if permission in expand(category[key]):
                return key
        return "unexpected"

    categories = {}
    for cid, category in android["categories"].items():
        out = {"display_name": category.get("display_name", cid), "allowed": [], "tolerated": [], "forbidden": []}
        notes = {}
        for resource, permissions in RESOURCES.items():
            statuses = {p: status(category, p) for p in permissions}
            chosen = min(statuses.values(), key=lambda s: multipliers[s])
            if len(set(statuses.values())) > 1:
                notes[resource] = "Sur Android : " + ", ".join(f"{FR.get(p, p)} {STATUS_LABEL[s]}" for p, s in statuses.items()) + \
                    ". Le rapport ne dit pas laquelle : statut le plus clément retenu."
            if chosen != "unexpected":
                out[chosen].append(resource)
        if notes:
            out["notes"] = notes
        categories[cid] = out

    rules = {
        "version": "ios-1.0",
        "platform": "ios",
        "generated_from": f"vylia_rules_v3.json {android.get('version', '')}".strip(),
        "scoring": {
            "base": android["scoring"]["base"],
            "access_cap": android["scoring"]["permission_cap"],
            "tracker_cap": android["scoring"]["tracker_cap"],
            "context_multipliers": multipliers,
            "grades": android["scoring"]["grades"],
            "low_coverage_suffix": android["scoring"]["unanalyzed_policy"]["grade_suffix"],
        },
        "access_weights": WEIGHTS,
        "tracker_rules": {
            "category_weights": android["tracker_rules"]["category_weights"],
            "default_weight": android["tracker_rules"]["default_weight"],
            "companiesdb_categories": COMPANIESDB,
        },
        # Note fondée sur 30 jours ; « ? » sous 5 jours de rapport ou 3 jours d'activité de l'app.
        "coverage": {"window_days": 30, "min_report_days": 5, "min_active_days": 3},
        "categories": categories,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(rules, ensure_ascii=False, indent=1) + "\n")
    print(f"écrit {OUT.relative_to(ROOT)} : {len(categories)} catégories, {sum('notes' in c for c in categories.values())} avec une note de conversion")


if __name__ == "__main__":
    main()
