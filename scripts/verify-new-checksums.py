#!/usr/bin/env python3
"""Compares the checksums that a regenerated gradle/verification-metadata.xml adds with the ones the repositories publish.

Usage: verify-new-checksums.py OLD.xml NEW.xml

Every SHA-256 that NEW has and OLD has not must match the .sha256 file of the artifact in one of the build's
repositories (settings.gradle.kts). Where a repository publishes only a .sha1, the artifact is downloaded: its SHA-256
must be the recorded one and its SHA-1 the published one. This is the check the README asks for after regenerating;
renovate-artifacts.yml runs it before it pushes the file to a Renovate branch.

Before that it checks the shape of NEW, so that a regenerated file can only add or drop SHA-256 checksums: the root and
its <configuration> (verify-metadata, verify-signatures, trusted artifacts and keys) must be the same as in OLD, and
<components> may hold nothing but components, artifacts, <sha256> and <also-trust> with their usual attributes. A
<sha512>, <sha1>, <md5>, <pgp> or <ignored-keys> element, a changed configuration or any other element fails the check.
"""

import hashlib
import http.client
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor

NS = "{https://schema.gradle.org/dependency-verification}"
# In the order of pluginManagement: a plugin marker can differ between the Plugin Portal and Maven Central.
REPOSITORIES = [
    "https://plugins.gradle.org/m2",
    "https://dl.google.com/dl/android/maven2",
    "https://repo.maven.apache.org/maven2",
]


# The children each element of <components> may have, and the attributes it may carry.
ALLOWED = {
    "components": ({"component"}, set()),
    "component": ({"artifact"}, {"group", "name", "version"}),
    "artifact": ({"sha256"}, {"name"}),
    "sha256": ({"also-trust"}, {"value", "origin", "reason"}),
    "also-trust": (set(), {"value"}),
}
SHA256 = re.compile(r"[0-9a-f]{64}")


def canonical(element):
    """The element as a comparable tuple: tag, attributes, text and children, without the whitespace between them."""
    return (
        element.tag,
        tuple(sorted(element.attrib.items())),
        (element.text or "").strip(),
        tuple(canonical(child) for child in element),
    )


def structure_errors(old, new):
    """What NEW changes besides its SHA-256 checksums; empty if nothing."""
    errors = []
    if (old.tag, old.attrib) != (new.tag, new.attrib):
        errors.append("the root element changed")
    if [child.tag for child in new] != [child.tag for child in old]:
        errors.append(f"the top-level elements changed: {[c.tag.removeprefix(NS) for c in new]}")
    old_config, new_config = old.find(NS + "configuration"), new.find(NS + "configuration")
    if (old_config is None) != (new_config is None) or (
        old_config is not None and canonical(old_config) != canonical(new_config)
    ):
        errors.append("<configuration> changed")
    components = new.find(NS + "components")
    if components is None:
        return errors + ["<components> is missing"]

    def walk(element, path):
        tag = element.tag.removeprefix(NS)
        children, attributes = ALLOWED[tag]
        extra = set(element.attrib) - attributes
        if extra:
            errors.append(f"{path}: unexpected attributes {sorted(extra)}")
        if (element.text or "").strip():
            errors.append(f"{path}: unexpected text")
        if tag in ("sha256", "also-trust") and not SHA256.fullmatch(element.get("value") or ""):
            errors.append(f"{path}: not a SHA-256: {element.get('value')!r}")
        for child in element:
            child_tag = child.tag.removeprefix(NS)
            if (child.tail or "").strip():
                errors.append(f"{path}: unexpected text after <{child_tag}>")
            if child_tag not in children or not child.tag.startswith(NS):
                errors.append(f"{path}: unexpected <{child_tag}>")
                continue
            walk(child, f"{path}/{child_tag}[{child.get('name') or child.get('value') or ''}]")

    walk(components, "components")
    return errors


def entries(path):
    found = set()
    for component in ET.parse(path).getroot().iter(NS + "component"):
        coordinates = (component.get("group"), component.get("name"), component.get("version"))
        for artifact in component.findall(NS + "artifact"):
            for sha in artifact.findall(NS + "sha256"):
                values = [sha.get("value")] + [t.get("value") for t in sha.findall(NS + "also-trust")]
                for value in values:
                    found.add((*coordinates, artifact.get("name"), value.lower()))
    return found


def fetch(url):
    """The body, or None if the repository does not have the file."""
    for attempt in range(5):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "openframe-verify-new-checksums"})
            with urllib.request.urlopen(request, timeout=60) as response:
                return response.read()
        except urllib.error.HTTPError as e:
            if e.code in (403, 404):
                return None
            if e.code not in (429, 500, 502, 503, 504):
                raise
        except (OSError, http.client.HTTPException):
            pass  # no connection (URLError), or one that stalled or broke off while the body was read
        time.sleep(2**attempt)
    raise RuntimeError(f"{url}: no answer after 5 attempts")


def published(url):
    body = fetch(url)
    return body.decode().split()[0].lower() if body and body.strip() else None


def locations(repository, group, name, version, file):
    """The artifact's URL in the repository; Gradle module metadata can place a file elsewhere (Guava's -android jar
    of the -jre version lies in the -android version's folder)."""
    folder = f"{repository}/{group.replace('.', '/')}/{name}/{version}"
    yield f"{folder}/{file}"
    if file.endswith(".module"):
        return
    module_url = f"{folder}/{name}-{version}.module"
    module = fetch(module_url)
    if module is None:
        return
    urls = {
        f["url"]
        for variant in json.loads(module).get("variants", [])
        for f in variant.get("files", [])
        if f.get("name") == file and f.get("url") != file
    }
    for url in sorted(urls):
        yield urllib.parse.urljoin(module_url, url)


def check(entry):
    group, name, version, file, sha256 = entry
    seen = []
    for repository in REPOSITORIES:
        for url in locations(repository, group, name, version, file):
            expected = published(url + ".sha256")
            if expected is not None:
                if expected == sha256:
                    return entry, f"ok ({url}.sha256)"
                seen.append(f"{url}.sha256 says {expected}")
                continue
            sha1 = published(url + ".sha1")
            if sha1 is None:
                continue
            body = fetch(url)
            if body is None:
                continue
            actual = hashlib.sha256(body).hexdigest()
            if actual == sha256 and hashlib.sha1(body).hexdigest() == sha1:
                return entry, f"ok ({url}.sha1)"
            seen.append(f"{url} has SHA-256 {actual}")
    return entry, "MISMATCH: " + ("; ".join(seen) if seen else "in none of the repositories")


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__.strip().splitlines()[2])
    errors = structure_errors(ET.parse(sys.argv[1]).getroot(), ET.parse(sys.argv[2]).getroot())
    if errors:
        print("\n".join(errors))
        sys.exit(f"{sys.argv[2]} changes more than its SHA-256 checksums")
    new = sorted(entries(sys.argv[2]) - entries(sys.argv[1]))
    print(f"{len(new)} new checksums")
    with ThreadPoolExecutor(8) as pool:
        results = list(pool.map(check, new))
    failed = 0
    for (group, name, version, file, sha256), result in results:
        print(f"{group}:{name}:{version} {file} {sha256[:12]}… {result}")
        failed += not result.startswith("ok")
    if failed:
        sys.exit(f"{failed} of {len(new)} new checksums do not match what the repositories publish")


if __name__ == "__main__":
    main()
