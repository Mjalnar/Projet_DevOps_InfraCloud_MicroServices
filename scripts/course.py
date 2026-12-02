#!/usr/bin/env python3
"""Commandes locales portables (Windows / Linux / macOS) qui reproduisent les portes de la CI.

Usage : python scripts/course.py <commande>

  prerequisites   Vérifie la présence de Python, Java/Docker, Node.js
  test-java       Tests Maven des services Java (product-service, order-service)
  test-node       Tests du service Node.js (notification-service)
  test            test-java puis test-node
  lint-java       Checkstyle sur les services Java
  lint-node       ESLint + vérification Prettier sur le service Node.js
  lint            lint-java puis lint-node
  supply-chain-policy  Échoue si une action distante n'est pas épinglée par SHA complet
                       ou si un FROM n'a pas de digest sha256
  verify          supply-chain-policy, test puis lint : reproduit les portes locales de la CI
  compose-up      Construit et démarre la stack Docker Compose
  compose-down    Arrête la stack Docker Compose
  smoke           Vérifie les endpoints de la stack démarrée et un scénario métier de bout en bout

Les services Java nécessitent Java 21. Si Java 21 n'est pas installé localement, Maven est exécuté
dans un conteneur Docker (maven:3.9-eclipse-temurin-21) : seul Docker est alors nécessaire.

`verify` ne construit pas les images, ne lance pas Gitleaks et ne publie pas de rapports :
ces responsabilités restent dans les workflows GitHub Actions.
"""
from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
JAVA_SERVICES = ["product-service", "order-service"]
NODE_SERVICE = "notification-service"
WINDOWS = os.name == "nt"
MAVEN_IMAGE = "maven:3.9-eclipse-temurin-21"


class CommandFailed(Exception):
    pass


def run(cmd: list[str], cwd: Path = ROOT) -> None:
    print(f"\n$ {' '.join(cmd)}   (dans {cwd.relative_to(ROOT) if cwd != ROOT else '.'})", flush=True)
    if subprocess.call(cmd, cwd=cwd) != 0:
        raise CommandFailed(" ".join(cmd))


# --------------------------------------------------------------------------- Java

def local_java_major() -> int | None:
    if not shutil.which("java"):
        return None
    out = subprocess.run(["java", "-version"], capture_output=True, text=True).stderr
    match = re.search(r'version "(\d+)(?:\.(\d+))?', out)
    if not match:
        return None
    major = int(match.group(1))
    return int(match.group(2)) if major == 1 else major


def maven(service: str, goals: list[str]) -> None:
    if (local_java_major() or 0) >= 21:
        wrapper = "mvnw.cmd" if WINDOWS else "./mvnw"
        run([wrapper, "-B", *goals], cwd=ROOT / service)
    else:
        print(f"Java 21 absent en local : exécution de Maven dans le conteneur {MAVEN_IMAGE}")
        run([
            "docker", "run", "--rm",
            "-v", f"{ROOT}:/w", "-v", "shop-m2:/root/.m2", "-w", f"/w/{service}",
            MAVEN_IMAGE, "./mvnw", "-B", *goals,
        ])


def test_java() -> None:
    for service in JAVA_SERVICES:
        maven(service, ["test"])


def lint_java() -> None:
    for service in JAVA_SERVICES:
        maven(service, ["checkstyle:check"])


# --------------------------------------------------------------------------- Node.js

def npm(*args: str) -> None:
    cwd = ROOT / NODE_SERVICE
    executable = "npm.cmd" if WINDOWS else "npm"
    if not (cwd / "node_modules").exists():
        run([executable, "ci"], cwd=cwd)
    run([executable, *args], cwd=cwd)


def test_node() -> None:
    npm("test")


def lint_node() -> None:
    npm("run", "lint")
    npm("run", "format:check")


# --------------------------------------------------------------------------- Agrégats

def test() -> None:
    test_java()
    test_node()


def lint() -> None:
    lint_java()
    lint_node()


def verify() -> None:
    supply_chain_policy()
    test()
    lint()
    print("\nverify : toutes les portes tests et qualité sont vertes.")


# --------------------------------------------------------------------------- Politique supply chain

USES_RE = re.compile(r"^\s*-?\s*uses:\s*['\"]?([^\s'\"#]+)")
FULL_SHA_RE = re.compile(r"@[0-9a-f]{40}$")
DIGEST_RE = re.compile(r"@sha256:[0-9a-f]{64}$")


def check_action_ref(ref: str) -> str | None:
    """Renvoie la raison de la violation pour une référence `uses:`, ou None si elle est immuable."""
    if ref.startswith("./"):  # workflow ou action locale : versionnée avec le dépôt
        return None
    if ref.startswith("docker://"):
        return None if DIGEST_RE.search(ref) else "image docker:// sans digest"
    return None if FULL_SHA_RE.search(ref) else "action sans SHA complet"


def workflow_violations(workflow: Path) -> list[str]:
    violations = []
    for number, line in enumerate(workflow.read_text(encoding="utf-8").splitlines(), start=1):
        match = USES_RE.match(line)
        reason = check_action_ref(match.group(1)) if match else None
        if reason:
            violations.append(f"{workflow.relative_to(ROOT).as_posix()}:{number}: {reason} : {match.group(1)}")
    return violations


def parse_from(line: str) -> tuple[str, str | None] | None:
    """Découpe `FROM [--platform=...] image [AS alias]` sans expression régulière."""
    tokens = line.split()
    if not tokens or tokens[0].upper() != "FROM":
        return None
    args = [token for token in tokens[1:] if not token.startswith("--")]
    if not args:
        return None
    alias = args[2] if len(args) >= 3 and args[1].upper() == "AS" else None
    return args[0], alias


def dockerfile_violations(dockerfile: Path) -> list[str]:
    violations = []
    stages: set[str] = set()  # un FROM qui réutilise une étape précédente n'est pas une image distante
    for number, line in enumerate(dockerfile.read_text(encoding="utf-8").splitlines(), start=1):
        parsed = parse_from(line)
        if not parsed:
            continue
        image, alias = parsed
        if image.lower() not in stages and image != "scratch" and not DIGEST_RE.search(image):
            violations.append(f"{dockerfile.relative_to(ROOT).as_posix()}:{number}: FROM sans digest sha256 : {image}")
        if alias:
            stages.add(alias.lower())
    return violations


def policy_violations() -> list[str]:
    """Actions distantes sans SHA complet et images FROM sans digest SHA-256."""
    violations = []
    for workflow in sorted((ROOT / ".github" / "workflows").glob("*.y*ml")):
        violations += workflow_violations(workflow)
    for dockerfile in sorted(ROOT.glob("*/Dockerfile")):
        violations += dockerfile_violations(dockerfile)
    return violations


def supply_chain_policy() -> None:
    violations = policy_violations()
    for violation in violations:
        print(f"  [KO] {violation}")
    if violations:
        raise CommandFailed(f"{len(violations)} référence(s) mutable(s)")
    print("supply-chain-policy : toutes les actions et images de base sont épinglées.")


def prerequisites() -> None:
    java = local_java_major()
    checks = {
        "Python >= 3.10": sys.version_info >= (3, 10),
        "Docker": shutil.which("docker") is not None,
        "Java 21 (ou Docker en repli)": (java or 0) >= 21 or shutil.which("docker") is not None,
        "Node.js / npm": shutil.which("node") is not None and shutil.which("npm") is not None,
    }
    for name, ok in checks.items():
        print(f"  [{'OK' if ok else 'KO'}] {name}")
    print(f"  (Java local détecté : {java or 'aucun'})")
    if not all(checks.values()):
        raise CommandFailed("prérequis manquants")


# --------------------------------------------------------------------------- Docker Compose

def compose_up() -> None:
    run(["docker", "compose", "up", "-d", "--build"])


def compose_down() -> None:
    run(["docker", "compose", "down"])


# --------------------------------------------------------------------------- Smoke test

def http(method: str, url: str, body: dict | None = None) -> tuple[int, object]:
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(url, data=data, method=method, headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=5) as response:
            return response.status, json.loads(response.read() or b"null")
    except urllib.error.HTTPError as error:
        return error.code, None


def wait_until_up(url: str, timeout: int = 120) -> None:
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            if http("GET", url)[0] == 200:
                print(f"  [OK] {url}")
                return
        except (urllib.error.URLError, ConnectionError, TimeoutError):
            pass
        time.sleep(2)
    raise CommandFailed(f"{url} indisponible après {timeout} s")


def expect(condition: bool, message: str) -> None:
    print(f"  [{'OK' if condition else 'KO'}] {message}")
    if not condition:
        raise CommandFailed(message)


def smoke() -> None:
    print("Attente des services...")
    wait_until_up("http://localhost:8081/actuator/health")
    wait_until_up("http://localhost:8082/actuator/health")
    wait_until_up("http://localhost:8083/health/ready")

    status, products = http("GET", "http://localhost:8081/api/products")
    expect(status == 200 and len(products) >= 1, "GET /api/products renvoie le catalogue")

    status, order = http("POST", "http://localhost:8082/api/orders",
                         {"customerEmail": "smoke@example.com", "productId": 1, "quantity": 2})
    expect(status == 201, "POST /api/orders crée une commande")
    expect(float(order["total"]) == 179.80, f"2 claviers à 89.90 EUR coûtent 179.80 EUR (reçu {order['total']})")

    deadline = time.time() + 10
    received = False
    while time.time() < deadline and not received:
        _, notifications = http("GET", "http://localhost:8083/api/notifications?email=smoke@example.com")
        received = any(n["orderId"] == order["id"] for n in notifications or [])
        time.sleep(0.5)
    expect(received, f"notification reçue via RabbitMQ pour la commande #{order['id']}")

    http("POST", f"http://localhost:8082/api/orders/{order['id']}/cancel")
    print("\nsmoke : la stack répond correctement.")


COMMANDS = {
    "prerequisites": prerequisites,
    "test-java": test_java,
    "test-node": test_node,
    "test": test,
    "lint-java": lint_java,
    "lint-node": lint_node,
    "lint": lint,
    "supply-chain-policy": supply_chain_policy,
    "verify": verify,
    "compose-up": compose_up,
    "compose-down": compose_down,
    "smoke": smoke,
}


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8", errors="replace")
    if len(sys.argv) != 2 or sys.argv[1] not in COMMANDS:
        print(__doc__)
        return 2
    try:
        COMMANDS[sys.argv[1]]()
    except CommandFailed as failure:
        print(f"\nÉCHEC : {failure}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
