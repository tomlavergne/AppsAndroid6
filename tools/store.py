#!/usr/bin/env python3
"""Publication des apps de la suite dans le Store (GitHub Releases + index.json).

    python3 tools/store.py publish [apps…] [--beta] [--dry-run]
    python3 tools/store.py promote <app> <versionCode>
    python3 tools/store.py withdraw <app> <versionCode>
    python3 tools/store.py bundle [apps…]
    python3 tools/store.py list
    python3 tools/store.py sync [--dry-run]

<app> = nom du dossier dans apps/ (contacts, phone…) ou nom de paquet (fr.contacts).
Seules les apps qui ont un fichier apps/<app>/store.properties sont publiées.

Réglages (variables d'environnement) :
    SUITE_STORE_REPO  clone local du dépôt du catalogue (défaut : ../suite-store)
    SUITE_STORE_GH    dépôt GitHub « propriétaire/nom » (défaut : tiré du remote du clone)
"""

import argparse
import datetime
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
STORE_REPO = Path(os.environ.get("SUITE_STORE_REPO", ROOT.parent / "suite-store")).resolve()
JAVA_HOME = os.environ.get("JAVA_HOME") or "/opt/homebrew/opt/openjdk@21"

# Empreinte SHA-256 du certificat de la clé de production (~/.android-suite/suite-release.jks).
# Tout APK publié doit être signé avec elle : c'est elle qui permet les mises à jour.
SUITE_CERT = "fbc4c00203aac1dd000b8d4728c649e8131ffa1eef542db825b88fd7cef28204"

# Fichiers dont dépend chaque app : une modification non commitée empêche de publier.
SHARED = ["core", "build-logic", "gradle", "settings.gradle.kts", "build.gradle.kts", "gradle.properties"]

# Catégories du Store, dans l'ordre d'affichage (clé « category » de store.properties).
CATEGORIES = ["Communication", "Organisation", "Outils", "Multimédia", "Internet et cartes", "Sport et plein air", "Système"]

# Permissions « dangereuses » qu'un intégrateur peut accorder d'avance aux apps système.
DANGEROUS = {
    "android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS", "android.permission.GET_ACCOUNTS",
    "android.permission.READ_CALL_LOG", "android.permission.WRITE_CALL_LOG", "android.permission.CALL_PHONE",
    "android.permission.READ_PHONE_STATE", "android.permission.READ_PHONE_NUMBERS", "android.permission.ANSWER_PHONE_CALLS",
    "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS", "android.permission.READ_SMS",
    "android.permission.RECEIVE_MMS", "android.permission.RECEIVE_WAP_PUSH",
    "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE",
    "android.permission.READ_MEDIA_AUDIO", "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO",
    "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.CAMERA", "android.permission.RECORD_AUDIO", "android.permission.POST_NOTIFICATIONS",
}

# Permissions privilégiées (/system/priv-app) par paquet. Réglages y va aussi, sans permission
# particulière : les Paramètres d'Android n'affichent son entrée que pour une app système.
PRIVILEGED = {
    "fr.store": ["android.permission.INSTALL_PACKAGES", "android.permission.DELETE_PACKAGES"],
    "fr.reglages": [],
}


def die(msg):
    print(f"✗ {msg}", file=sys.stderr)
    sys.exit(1)


def run(cmd, cwd=ROOT, capture=True, check=True):
    env = dict(os.environ, JAVA_HOME=JAVA_HOME)
    r = subprocess.run(cmd, cwd=cwd, env=env, text=True, capture_output=capture)
    if check and r.returncode != 0:
        die(f"Échec de : {' '.join(map(str, cmd))}\n{(r.stderr or '') if capture else ''}")
    return (r.stdout or "").strip() if capture else ""


# --- SDK Android ---

def build_tools():
    sdk = os.environ.get("ANDROID_HOME")
    lp = ROOT / "local.properties"
    if not sdk and lp.exists():
        m = re.search(r"^sdk\.dir=(.*)$", lp.read_text(), re.M)
        sdk = m and m.group(1).strip()
    if not sdk:
        die("SDK Android introuvable (local.properties ou ANDROID_HOME)")
    bt = Path(sdk) / "build-tools"
    versions = sorted((p for p in bt.iterdir() if p.is_dir()), key=lambda p: [int(x) if x.isdigit() else 0 for x in re.split(r"[.-]", p.name)])
    if not versions:
        die("Aucun build-tools dans le SDK")
    return versions[-1]


def badging(apk):
    out = run([build_tools() / "aapt2", "dump", "badging", apk])
    head = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", out)
    sdk = re.search(r"sdkVersion:'(\d+)'", out) or re.search(r"minSdkVersion:'(\d+)'", out)
    if not head:
        die(f"APK illisible : {apk}")
    return {"package": head.group(1), "versionCode": int(head.group(2)), "versionName": head.group(3),
            "minSdk": int(sdk.group(1)) if sdk else 1}


def permissions(apk):
    out = run([build_tools() / "aapt2", "dump", "permissions", apk])
    return sorted(set(re.findall(r"uses-permission: name='([^']+)'", out)))


def cert(apk):
    out = run([build_tools() / "apksigner", "verify", "--print-certs", apk])
    m = re.search(r"certificate SHA-256 digest: ([0-9a-f]+)", out)
    return m and m.group(1)


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


# --- Apps publiables ---

def read_props(path):
    """Fichier .properties simple : clé=valeur, # commentaires, \\n pour un retour à la ligne."""
    props = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        props[k.strip()] = v.strip().replace("\\n", "\n")
    return props


def apps():
    """{dossier: propriétés} des apps qui ont un store.properties."""
    out = {}
    for d in sorted((ROOT / "apps").iterdir()):
        f = d / "store.properties"
        if f.exists():
            out[d.name] = read_props(f)
    return out


def select(names):
    all_apps = apps()
    if not names:
        return list(all_apps)
    chosen = []
    for n in names:
        match = [d for d, p in all_apps.items() if n in (d, p.get("package"))]
        if not match:
            die(f"App inconnue ou sans store.properties : {n}")
        chosen += match
    return chosen


def apks(app):
    """[(variante ou None, chemin)] — variante = « abi » ou « saveur/abi » : un seul APK, ou un par processeur (Prévisions, à cause de MapLibre),
    voire un par moteur et par processeur (Navigateur : saveurs legacy et current, dans apk/<saveur>/release)."""
    out_dir = ROOT / "apps" / app / "build/outputs/apk"
    found = sorted([*out_dir.glob("release/*.apk"), *out_dir.glob("*/release/*.apk")])
    if not found:
        die(f"APK release introuvable pour {app}")
    if len(found) == 1:
        return [(None, found[0])]
    out = []
    for f in found:
        m = re.search(r"native-code: '([^']+)'\s*$", run([build_tools() / "aapt2", "dump", "badging", f]), re.M)
        if not m:
            die(f"Plusieurs APK pour {app}, mais l'architecture de {f.name} est illisible")
        flavor = f.parent.parent.name if f.parent.parent != out_dir else None
        out.append((f"{flavor}/{m.group(1)}" if flavor else m.group(1), f))
    return out


def build(selected):
    print(f"→ Build release : {', '.join(selected)}")
    run(["./gradlew", "-q", *[f":apps:{a}:assembleRelease" for a in selected]], capture=False)


def dirty(app):
    return run(["git", "status", "--porcelain", "--", f"apps/{app}", *SHARED])


# --- Catalogue ---

def index_path():
    return STORE_REPO / "index.json"


def load_index():
    p = index_path()
    if p.exists():
        return json.loads(p.read_text(encoding="utf-8"))
    return {"schema": 1, "crashUrl": "", "apps": []}


def save_index(index):
    index["categories"] = CATEGORIES
    for a in index["apps"]:
        a["releases"].sort(key=lambda r: r["versionCode"], reverse=True)
    index["apps"].sort(key=lambda a: a["name"].lower())
    index_path().write_text(json.dumps(index, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def gh_repo():
    if os.environ.get("SUITE_STORE_GH"):
        return os.environ["SUITE_STORE_GH"]
    url = run(["git", "remote", "get-url", "origin"], cwd=STORE_REPO)
    m = re.search(r"github\.com[:/](.+?)(?:\.git)?$", url)
    if not m:
        die(f"Remote GitHub du catalogue illisible : {url}")
    return m.group(1)


def commit_index(message):
    run(["git", "add", "index.json"], cwd=STORE_REPO)
    run(["git", "commit", "-m", message], cwd=STORE_REPO)
    run(["git", "push"], cwd=STORE_REPO)


def fiche(app, props):
    """Champs de la fiche d'une app (store.properties), sans ses versions."""
    category = props.get("category", "")
    if category and category not in CATEGORIES:
        die(f"Catégorie inconnue pour {app} : {category} (voir CATEGORIES dans tools/store.py)")
    return dict(name=props.get("name", app), summary=props.get("summary", ""),
                description=props.get("description", ""), category=category,
                removable=props.get("removable", "true").lower() != "false")


def find_app(index, pkg):
    return next((a for a in index["apps"] if a["package"] == pkg), None)


def changes_since(app, commit):
    rng = [f"{commit}..HEAD"] if commit else ["-n", "10"]
    out = run(["git", "log", "--format=%s", *rng, "--", f"apps/{app}"], check=False)
    return [l for l in out.splitlines() if l.strip()][:20]


# --- Commandes ---

def cmd_publish(args):
    selected = select(args.apps)
    if not args.dry_run and not STORE_REPO.joinpath(".git").exists():
        die(f"Clone du catalogue introuvable : {STORE_REPO} (git clone du dépôt suite-store à côté de AndroidSuite)")
    for a in selected:
        d = dirty(a)
        if d:
            msg = f"{a} a des modifications non commitées : la version publiée doit correspondre à un commit.\n{d}"
            if args.dry_run:
                print(f"! {msg}")
            else:
                die(msg)
    build(selected)
    index = load_index()
    head = run(["git", "rev-parse", "HEAD"])
    repo = gh_repo() if not args.dry_run else os.environ.get("SUITE_STORE_GH", "<propriétaire>/suite-store")
    published = []
    for a in selected:
        props = apps()[a]
        files = apks(a)
        infos = [badging(f) for _, f in files]
        info = infos[0]
        for (_, f), i in zip(files, infos):
            c = cert(f)
            if c != SUITE_CERT:
                die(f"{f.name} n'est pas signé avec la clé de la suite ({c})")
            if i["package"] != info["package"]:
                die(f"Les APK de {a} n'ont pas le même paquet")
        pkg = info["package"]
        if props.get("package") and props["package"] != pkg:
            die(f"store.properties de {a} annonce {props['package']}, l'APK est {pkg}")
        entry = find_app(index, pkg)
        prev_commit = next((r.get("commit") for r in sorted(entry["releases"], key=lambda r: -r["versionCode"])), None) if entry else None
        # Un groupe par versionCode : une seule version d'ordinaire, deux pour Navigateur (une par moteur,
        # avec un minSdk différent). Le Store prend la plus haute que le téléphone accepte.
        groups = {}
        for (variant, f), i in zip(files, infos):
            groups.setdefault(i["versionCode"], []).append((variant, f, i))
        fresh = {}
        for code, group in sorted(groups.items()):
            min_sdk = group[0][2]["minSdk"]
            if any(i["minSdk"] != min_sdk for _, _, i in group):
                die(f"Les APK {code} de {a} n'ont pas le même minSdk")
            # Déjà publiée ? On compare aux versions de même minSdk : celles d'un autre moteur ne comptent pas.
            same = [r["versionCode"] for r in entry["releases"] if r["minSdk"] == min_sdk] if entry else []
            if code <= max(same, default=0):
                print(f"= {props.get('name', a)} : version {code} (Android API {min_sdk}+) déjà publiée, ignorée")
            else:
                fresh[code] = group
        if not fresh:
            continue
        tag = f"{pkg}-{min(fresh)}"  # versionCode de base = nombre de commits : un tag par commit
        changes = changes_since(a, prev_commit)
        assets = []
        if entry is None:
            entry = {"package": pkg, "releases": []}
            index["apps"].append(entry)
        entry.update(fiche(a, props))
        for code, group in fresh.items():
            for variant, f, i in group:
                abi = variant.split("/")[-1] if variant else None
                asset = f"{pkg}-{code}" + (f"-{abi}" if abi else "") + ".apk"
                release = {
                    "versionCode": code,
                    "versionName": i["versionName"],
                    "channel": "beta" if args.beta else "stable",
                    "minSdk": i["minSdk"],
                    "url": f"https://github.com/{repo}/releases/download/{tag}/{asset}",
                    "size": f.stat().st_size,
                    "sha256": sha256(f),
                    "date": datetime.date.today().isoformat(),
                    "commit": head,
                    "changes": changes,
                    "withdrawn": False,
                }
                if abi:
                    release["abi"] = abi
                entry["releases"].append(release)
                assets.append((asset, f))
        published.append((props.get("name", a), info["versionName"], tag, assets, changes, args.beta))

    if not published:
        print("Rien de nouveau à publier.")
        return
    if args.dry_run:
        save_preview = json.dumps(index, ensure_ascii=False, indent=2)
        print(save_preview)
        print(f"\n(essai : {len(published)} app(s) prête(s), rien n'a été envoyé)")
        return
    if not shutil.which("gh"):
        die("La CLI GitHub est nécessaire : brew install gh, puis gh auth login")
    for name, version, tag, assets, changes, beta in published:
        print(f"→ Release {tag}")
        with tempfile.TemporaryDirectory() as tmp:
            targets = []
            for asset, f in assets:
                target = Path(tmp) / asset
                shutil.copy(f, target)
                targets.append(str(target))
            notes = "\n".join(f"- {c}" for c in changes) or "-"
            cmd = ["gh", "release", "create", tag, *targets, "--repo", repo, "--title", f"{name} {version}", "--notes", notes]
            if beta:
                cmd.append("--prerelease")
            run(cmd, cwd=STORE_REPO)
    save_index(index)
    commit_index("Publication : " + ", ".join(f"{n} {v}" for n, v, *_ in published))
    print(f"✓ {len(published)} app(s) publiée(s)")


def change_release(args, what):
    index = load_index()
    sel = select([args.app])[0]
    pkg = apps()[sel]["package"]
    entry = find_app(index, pkg)
    rels = [r for r in entry["releases"] if r["versionCode"] == args.versionCode] if entry else []
    if not rels:
        die(f"Version {args.versionCode} de {pkg} absente du catalogue")
    rel = rels[0]
    for r in rels:  # toutes les variantes par processeur
        if what == "promote":
            r["channel"] = "stable"
        else:
            r["withdrawn"] = True
    save_index(index)
    label = "Passage en stable" if what == "promote" else "Retrait"
    commit_index(f"{label} : {entry['name']} {rel['versionName']}")
    print(f"✓ {label} de {entry['name']} {rel['versionName']}")
    if what == "withdraw":
        print("  Pour corriger : commite un revert (ou le correctif), puis publie : le versionCode sera plus élevé.")


def cmd_sync(args):
    """Met à jour les fiches (nom, résumé, description, catégorie) du catalogue sans publier de version."""
    if not STORE_REPO.joinpath(".git").exists():
        die(f"Clone du catalogue introuvable : {STORE_REPO}")
    run(["git", "pull", "--ff-only"], cwd=STORE_REPO)
    index = load_index()
    changed = []
    for a, props in apps().items():
        entry = find_app(index, props.get("package"))
        if entry is None:
            continue
        new = fiche(a, props)
        if any(entry.get(k) != v for k, v in new.items()):
            entry.update(new)
            changed.append(new["name"])
    if not changed and index.get("categories") == CATEGORIES:
        print("Fiches déjà à jour.")
        return
    if args.dry_run:
        print(f"(essai : {', '.join(changed) or 'catégories'} à mettre à jour, rien d'envoyé)")
        return
    save_index(index)
    commit_index("Fiches : " + (", ".join(changed) or "catégories"))
    print(f"✓ Fiches mises à jour : {', '.join(changed) or 'catégories'}")


def cmd_list(_args):
    index = load_index()
    for a in index["apps"]:
        print(a["name"], f"({a['package']})")
        for r in a["releases"][:6]:
            flags = [r["channel"]] + ([r["abi"]] if r.get("abi") else []) + (["RETIRÉE"] if r.get("withdrawn") else [])
            print(f"   {r['versionCode']:>6}  {r['versionName']:<20} {r['date']}  {' '.join(flags)}")


def cmd_bundle(args):
    selected = select(args.apps)
    build(selected)
    date = datetime.date.today().isoformat()
    dist = ROOT / "dist"
    dist.mkdir(exist_ok=True)
    out = dist / f"suite-{date}.zip"
    priv, defaults, rows = [], [], []
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        for a in selected:
            props = apps()[a]
            files = apks(a)
            apk = files[0][1]
            info = badging(apk)
            for _, f in files:
                if cert(f) != SUITE_CERT:
                    die(f"{f.name} n'est pas signé avec la clé de la suite")
            pkg = info["package"]
            folder = "priv-app" if pkg in PRIVILEGED else "app"
            name = a[:1].upper() + a[1:]  # nom du dossier : SuiteContacts, SuitePhone…
            for abi, f in files:
                # Un APK par processeur : l'intégrateur garde celui de son architecture.
                prefix = f"variants/{abi}/" if abi else ""
                z.write(f, f"{prefix}system/{folder}/Suite{name}/Suite{name}.apk")
            where = f"`/system/{folder}/Suite{name}/`" + (" (choisir dans `variants/<variante>/`)" if files[0][0] else "")
            rows.append(f"| {props.get('name', a)} | `{pkg}` | {info['versionName']} ({info['versionCode']}) | {where} |")
            if PRIVILEGED.get(pkg):
                perms = "\n".join(f'        <permission name="{p}" />' for p in PRIVILEGED[pkg])
                priv.append(f'    <privapp-permissions package="{pkg}">\n{perms}\n    </privapp-permissions>')
            dangerous = [p for p in permissions(apk) if p in DANGEROUS]
            if dangerous:
                perms = "\n".join(f'        <permission name="{p}" fixed="false" />' for p in dangerous)
                defaults.append(f'    <exception package="{pkg}">\n{perms}\n    </exception>')
        z.writestr("system/etc/permissions/privapp-permissions-suite.xml",
                   '<?xml version="1.0" encoding="utf-8"?>\n<permissions>\n' + "\n".join(priv) + "\n</permissions>\n")
        z.writestr("system/etc/default-permissions/default-permissions-suite.xml",
                   '<?xml version="1.0" encoding="utf-8"?>\n<exceptions>\n' + "\n".join(defaults) + "\n</exceptions>\n")
        z.writestr("INTEGRATION.md", integration(date, rows))
    print(f"✓ {out}")


def integration(date, rows):
    fp = ":".join(SUITE_CERT[i:i + 2] for i in range(0, len(SUITE_CERT), 2)).upper()
    return f"""# Intégration de la suite — {date}

## Contenu
| App | Paquet | Version | Emplacement |
|---|---|---|---|
{chr(10).join(rows)}

Tous les APK sont signés avec la clé de la suite :
`SHA-256 {fp}`

Les mises à jour arrivent ensuite par le Store, signées avec la même clé. Ne pas re-signer les APK
avec la clé de la plateforme : le Store ne pourrait plus les mettre à jour.

## Installation dans l'image système
1. Copier `system/priv-app/…` et `system/app/…` dans la partition système (ou les déclarer comme
   modules préconstruits : `LOCAL_CERTIFICATE := PRESIGNED`, ou `presigned: true` en Android.bp).
2. Copier `system/etc/permissions/privapp-permissions-suite.xml` : permissions privilégiées du
   Store (installation et désinstallation sans confirmation). Obligatoire à partir d'Android 8,
   sans effet mais sans danger avant.
3. Copier `system/etc/default-permissions/default-permissions-suite.xml` : accès accordés d'avance
   (contacts, SMS, téléphone…), pris en compte à partir d'Android 7. Sous Android 6, l'utilisateur
   les accorde au premier lancement.
4. Les apps qui contiennent des bibliothèques natives doivent avoir leurs `.so` extraites selon
   les règles de l'image (dossier `lib/` à côté de l'APK, ou `LOCAL_PREBUILT_JNI_LIBS`).

## Apps par défaut (selon la version d'Android de l'image)
- SMS : `fr.messages` (overlay `config_defaultSms` à partir d'Android 10 ; avant, réglage
  `sms_default_application` de Settings.Secure au premier démarrage).
- Téléphone : `fr.telephone` (overlay `config_defaultDialer`).
- Écran d'accueil : `fr.epure.launcher`, si l'app est intégrée.

## Réglages de la suite dans les Paramètres d'Android
Installé dans `/system/priv-app`, Réglages (`fr.reglages`) ajoute l'entrée « Réglages de la suite »
aux Paramètres d'Android : écran d'accueil à partir d'Android 8, section « Appareil » avant.
C'est le seul endroit où se règlent le thème et la couleur de toutes les apps de la suite.

## Vérification
- `adb shell dumpsys package fr.store | grep INSTALL_PACKAGES` doit indiquer `granted=true`.
- L'entrée « Réglages de la suite » apparaît dans les Paramètres d'Android.
"""


def main():
    p = argparse.ArgumentParser(description="Publication des apps de la suite")
    sub = p.add_subparsers(dest="cmd", required=True)
    pub = sub.add_parser("publish", help="construit et publie les nouvelles versions")
    pub.add_argument("apps", nargs="*")
    pub.add_argument("--beta", action="store_true", help="publier sur le canal bêta")
    pub.add_argument("--dry-run", action="store_true", help="construire et afficher le catalogue sans rien envoyer")
    for name in ("promote", "withdraw"):
        s = sub.add_parser(name, help="passer une bêta en stable" if name == "promote" else "retirer une version")
        s.add_argument("app")
        s.add_argument("versionCode", type=int)
    b = sub.add_parser("bundle", help="paquet pour l'intégrateur (dist/)")
    b.add_argument("apps", nargs="*")
    sub.add_parser("list", help="versions publiées")
    sy = sub.add_parser("sync", help="mettre à jour les fiches (nom, résumé, catégorie) sans nouvelle version")
    sy.add_argument("--dry-run", action="store_true")
    args = p.parse_args()
    if args.cmd == "publish":
        cmd_publish(args)
    elif args.cmd in ("promote", "withdraw"):
        change_release(args, args.cmd)
    elif args.cmd == "bundle":
        cmd_bundle(args)
    elif args.cmd == "sync":
        cmd_sync(args)
    else:
        cmd_list(args)


if __name__ == "__main__":
    main()
