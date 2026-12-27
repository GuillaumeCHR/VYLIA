#!/usr/bin/env python3
"""Essai de l'APK release sur le plus ancien Android pris en charge et sur un récent, avant chaque publication.

    python3 tools/release/android_smoke.py                       # APK release construit, AVD par défaut
    python3 tools/release/android_smoke.py --apk f.apk --avd Cesson_API26 --out dossier

Chaque émulateur démarre sans fenêtre et en lecture seule : rien n'est gardé, l'AVD reste intact. Le script installe
l'APK, lance l'app, ouvre les cinq onglets et les paramètres, allume le bouclier, vérifie qu'un nom normal se résout
et qu'un domaine pisteur est bloqué (sans bloquer une régie publicitaire), réinstalle l'APK comme une mise à jour et
attend que le bouclier se rallume seul (ou, si Android le refuse, la notification qui le propose), puis cherche un plantage ou un blocage. Code de sortie 1 si un appareil échoue.
Les téléphones branchés ne sont jamais touchés.
"""
import argparse
import html
import os
import re
import subprocess
import sys
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Android/Sdk"))
PACKAGE = "com.vylia.privacy"
AVDS = ["Cesson_API26", "Pixel_API36"]
# Onglet -> texte attendu, propre à cet écran (interface en anglais, langue par défaut).
TABS = {
    "Analyze": "Exposure risk score",
    "Manage": "Alternatives",
    "Filter": "DNS filtering",
    "Celebrate": "Rewards",
    "Scan": "By risk",
}
SHIELD_OFF, SHIELD_ON = "Shield off. Turn on", "Shield on. Turn off"
# Un traqueur de la liste (groupe web), et une régie publicitaire que le bouclier laisse passer (règles Google Play).
NORMAL_HOST, TRACKER_HOST, AD_HOST = "example.com", "app-measurement.com", "doubleclick.net"


class Failure(Exception):
    pass


class Device:
    def __init__(self, avd, port, out):
        self.avd, self.port, self.out = avd, port, out
        self.serial = f"emulator-{port}"
        self.process = None

    def log(self, message):
        print(f"[{self.avd}] {message}", flush=True)

    def adb(self, *args, timeout=90):
        return subprocess.run(["adb", "-s", self.serial, *args], capture_output=True, timeout=timeout)

    def shell(self, command):
        return self.adb("shell", command).stdout.decode(errors="replace").strip()

    def wait(self, what, check, seconds):
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            if self.process.poll() is not None:
                raise Failure("l'émulateur s'est arrêté")
            value = check()
            if value:
                return value
            time.sleep(0.5)
        self.shot("echec")
        raise Failure(f"délai dépassé : {what}")

    def start(self):
        log = open(self.out / f"{self.avd}-emulator.log", "w")
        self.process = subprocess.Popen(
            [str(SDK / "emulator/emulator"), "-avd", self.avd, "-port", str(self.port), "-read-only", "-no-snapshot",
             "-no-window", "-no-audio", "-no-boot-anim", "-gpu", "swiftshader_indirect"],
            stdout=log, stderr=subprocess.STDOUT)
        self.wait("démarrage d'Android", lambda: self.shell("getprop sys.boot_completed") == "1", 300)
        self.shell("settings put system accelerometer_rotation 0; settings put system user_rotation 0")
        self.log(f"Android {self.shell('getprop ro.build.version.release')} démarré")

    def stop(self):
        if self.process and self.process.poll() is None:
            self.process.terminate()
            try:
                self.process.wait(30)
            except subprocess.TimeoutExpired:
                self.process.kill()

    def nodes(self):
        self.shell("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml")
        xml = self.adb("exec-out", "cat /sdcard/u.xml").stdout.decode(errors="replace")
        found = {}
        for node in re.findall(r"<node [^>]*>", xml):
            get = lambda key: html.unescape((re.search(f' {key}="([^"]*)"', node) or ["", ""])[1])
            label, bounds = get("text") or get("content-desc"), re.findall(r"\d+", get("bounds"))
            if label and len(bounds) == 4:
                found.setdefault(label, tuple(map(int, bounds)))
        if any("isn't responding" in label or "keeps stopping" in label for label in found):
            self.shot("echec")
            self.save_anr()
            raise Failure(f"« {next(iter(found))} », voir {self.avd}-anr.txt")
        return found

    def save_anr(self):
        """Pile d'appels et charge du processeur au moment du blocage, gardées par Android."""
        report = self.shell("dumpsys dropbox --print data_app_anr") + "\n" + self.shell(
            "logcat -d -b system,main | grep -A 40 'ANR in'")
        (self.out / f"{self.avd}-anr.txt").write_text(report)

    def tap(self, label, seconds=30):
        x1, y1, x2, y2 = self.wait(f"« {label} » à l'écran", lambda: self.nodes().get(label), seconds)
        self.shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")

    def see(self, label, seconds=30):
        self.wait(f"« {label} » affiché", lambda: label in self.nodes(), seconds)

    def shot(self, name):
        (self.out / f"{self.avd}-{name}.png").write_bytes(self.adb("exec-out", "screencap -p").stdout)

    def ping(self, host):
        """Adresse obtenue pour [host], ou None si le nom ne se résout pas."""
        found = re.search(r"PING \S+ \(([^)]+)\)", self.shell(f"ping -c 1 -W 2 {host} 2>&1"))
        return found[1] if found else None

    def check_alive(self):
        crash = self.adb("logcat", "-d", "-b", "crash").stdout.decode(errors="replace")
        if PACKAGE in crash:
            (self.out / f"{self.avd}-crash.txt").write_text(crash)
            raise Failure(f"plantage, voir {self.avd}-crash.txt")
        if not self.shell(f"pidof {PACKAGE}"):
            raise Failure("l'app ne tourne plus")

    def run(self, apk):
        install = self.adb("install", "-r", str(apk), timeout=240)
        if install.returncode:
            raise Failure("installation refusée : " + (install.stdout + install.stderr).decode(errors="replace").strip())
        self.adb("logcat", "-b", "crash", "-c")
        started = self.shell(f"am start -W -n {PACKAGE}/.MainActivity")
        if "Status: ok" not in started:
            raise Failure(f"lancement : {started}")

        def ready():
            # Premier lancement : animation, demande de notifications (Android 13+), fiche d'aide.
            nodes = self.nodes()
            for label in ("Intro animation. Tap to skip.", "Don’t allow", "Don't allow"):
                if label in nodes:
                    x1, y1, x2, y2 = nodes[label]
                    self.shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
                    return False
            if "How it works" in nodes and "By risk" not in nodes:
                self.shell("input keyevent 4")
                return False
            return "By risk" in nodes and SHIELD_OFF in nodes
        self.wait("premier scan terminé", ready, 120)

        for tab, expected in TABS.items():
            self.tap(tab)
            self.see(expected)
            self.shot(tab.lower())
            self.check_alive()
        self.tap("Settings")
        self.see("Scoring rules")
        self.shot("settings")
        self.tap("Back")
        self.check_alive()
        self.log("cinq onglets et paramètres : OK")

        before = self.ping(TRACKER_HOST)
        self.tap(SHIELD_OFF)

        def shield_on():
            nodes = self.nodes()
            if SHIELD_ON in nodes:
                return True
            if "OK" in nodes:  # accord VPN demandé par Android
                x1, y1, x2, y2 = nodes["OK"]
                self.shell(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
            return False
        self.wait("bouclier allumé", shield_on, 60)
        self.shot("shield")
        normal, tracker, ads = self.ping(NORMAL_HOST), self.ping(TRACKER_HOST), self.ping(AD_HOST)
        self.log(f"bouclier allumé : {NORMAL_HOST} -> {normal}, {TRACKER_HOST} -> {tracker} "
                 f"(avant : {before}), {AD_HOST} -> {ads}")
        if not before:
            raise Failure("pas de réseau dans l'émulateur : le blocage n'a pas pu être vérifié")
        if not normal:
            raise Failure("le bouclier coupe aussi les noms normaux")
        if tracker and tracker not in ("0.0.0.0", "127.0.0.1"):
            raise Failure("le domaine pisteur n'est pas bloqué")
        if not ads:
            raise Failure("le bouclier bloque une régie publicitaire")
        self.check_alive()

        # Mise à jour de VYLIA, app en arrière-plan : Android arrête l'app, et le bouclier avec. Il doit se rallumer seul ;
        # là où Android refuse de démarrer le service depuis l'arrière-plan (Android 8 par exemple), une notification le
        # propose.
        if not self.vpn():
            raise Failure("bouclier allumé, mais Android ne montre pas de VPN")
        old_pid = self.shell(f"pidof {PACKAGE}")
        self.shell("input keyevent 3")
        install = self.adb("install", "-r", str(apk), timeout=240)
        if install.returncode:
            raise Failure("réinstallation refusée : " + (install.stdout + install.stderr).decode(errors="replace").strip())
        outcome = {}

        def back():
            pid = self.shell(f"pidof {PACKAGE}")
            if not pid or pid == old_pid:
                return False
            if self.vpn():
                outcome["how"] = "bouclier rallumé"
            elif self.restore_notification():
                outcome["how"] = "notification pour le rallumer (démarrage refusé en arrière-plan)"
            return bool(outcome)
        self.wait("bouclier rallumé ou notification après la mise à jour", back, 60)
        if PACKAGE in self.shell("dumpsys window | grep mCurrentFocus"):
            raise Failure("l'app s'est ouverte : le bouclier doit se rallumer sans elle")
        self.log(f"après une mise à jour : {outcome['how']}")
        self.check_alive()

    def vpn(self):
        """Un VPN connecté : le bouclier est le seul de l'émulateur."""
        agents = [line for line in self.shell("dumpsys connectivity").splitlines() if "NetworkAgentInfo" in line]
        return any(re.search(r"\bVPN\b.*CONNECTED", line) for line in agents)

    def restore_notification(self):
        return f"pkg={PACKAGE} user=UserHandle{{0}} id=5 " in self.shell("dumpsys notification --noredact")


def test(device, apk):
    try:
        device.start()
        device.run(apk)
        device.log("RÉUSSI")
        return True
    except (Failure, subprocess.TimeoutExpired) as error:
        device.log(f"ÉCHEC : {error}")
        return False
    finally:
        device.stop()


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--apk", type=Path, default=ROOT / "app/build/outputs/apk/release/app-release.apk")
    parser.add_argument("--avd", action="append", help=f"AVD à essayer, répétable (défaut : {', '.join(AVDS)})")
    parser.add_argument("--out", type=Path, default=ROOT / "app/build/android-smoke", help="captures et journaux")
    args = parser.parse_args()
    if not args.apk.is_file():
        sys.exit(f"APK absent : {args.apk} (./gradlew :app:assembleRelease)")
    args.out.mkdir(parents=True, exist_ok=True)
    busy = subprocess.run(["adb", "devices"], capture_output=True, text=True).stdout
    ports = [port for port in range(5580, 5600, 2) if f"emulator-{port}" not in busy]
    devices = [Device(avd, port, args.out) for avd, port in zip(args.avd or AVDS, ports)]
    with ThreadPoolExecutor(len(devices)) as pool:
        results = list(pool.map(lambda device: test(device, args.apk), devices))
    sys.exit(0 if all(results) else 1)


if __name__ == "__main__":
    main()
