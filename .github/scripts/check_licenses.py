# Licensed to the Apache Software Foundation (ASF) under one or more
# contributor license agreements.  See the NOTICE file distributed with
# this work for additional information regarding copyright ownership.
# The ASF licenses this file to You under the Apache License, Version 2.0
# (the "License"); you may not use this file except in compliance with
# the License.  You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Check every tracked Maven POM, including modules outside the root reactor."""

import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

NS = {"m": "http://maven.apache.org/POM/4.0.0"}


def reactors(root, poms):
    """Partition all tracked POMs; reject missing modules and cycles."""
    poms = set(poms)
    children = {}
    for pom in sorted(poms):
        children[pom] = []
        for module in ET.parse(root / pom).findall(".//m:modules/m:module", NS):
            child = ((root / pom).parent / module.text.strip() / "pom.xml").resolve()
            child = child.relative_to(root.resolve()).as_posix()
            if child not in poms:
                raise ValueError(f"{pom} references an untracked/missing POM: {child}")
            children[pom].append(child)
    nested = {child for values in children.values() for child in values}
    groups = {}

    def visit(pom, active, group):
        if pom in active:
            raise ValueError(f"Cyclic Maven modules: {pom}")
        if pom in group:
            return
        group.add(pom)
        for child in children[pom]:
            visit(child, active | {pom}, group)

    for pom in sorted(poms - nested):
        group = set()
        visit(pom, set(), group)
        groups[pom] = sorted(group)
    covered = {pom for group in groups.values() for pom in group}
    if covered != poms:
        raise ValueError(f"POMs not covered by a reactor: {sorted(poms - covered)}")
    return groups


def check(root, pom, poms, license_eye):
    reviewed = json.loads((root / ".github/dependency-licenses.json").read_text())
    for entry in reviewed["licenses"] + reviewed["excludes"]:
        if not entry.get("version") or not entry.get("source") or "*" in entry["name"]:
            raise ValueError("License reviews must identify an exact dependency, versions and source")
    maven = shutil.which("mvn")
    if not maven:
        raise RuntimeError("Maven is required for dependency license checks")
    # Install reactor siblings so each module's dependencies resolve on its own.
    if len(poms) > 1:
        subprocess.run(
            [maven, "-B", "-ntp", "-f", str(root / pom),
             "install", "-Dmaven.test.skip=true"],
            cwd=root, check=True,
        )
    with tempfile.TemporaryDirectory(prefix="samples-licenses-") as directory:
        temporary = Path(directory)
        # License Eye writes dependency:tree to one file. Maven's recursive
        # reactor overwrites that file per module, so scan each POM with -N.
        wrapper = temporary / "mvn"
        # Old parent POMs pin help-plugin versions without forceStdout support.
        # License Eye otherwise treats an empty repository path as valid and
        # reports every dependency as Unknown. Pin only this diagnostic goal.
        wrapper.write_text(
            '#!/bin/sh\n'
            'if [ "$1" = "help:evaluate" ]; then\n'
            '  shift\n'
            '  set -- org.apache.maven.plugins:maven-help-plugin:3.5.1:evaluate "$@"\n'
            'fi\n'
            'exec "$SAMPLES_LICENSE_MAVEN" --non-recursive "$@"\n'
        )
        wrapper.chmod(0o755)
        env = dict(os.environ, SAMPLES_LICENSE_MAVEN=maven)
        env["PATH"] = str(temporary) + os.pathsep + env["PATH"]
        config = {
            "header": {"license": {"spdx-id": "Apache-2.0"}},
            "dependency": dict(reviewed, files=[str(root / item) for item in poms]),
        }
        config_path = temporary / "licenses.json"
        config_path.write_text(json.dumps(config))
        print(f"Checking {len(poms)} POMs: " + ", ".join(poms), flush=True)
        subprocess.run(
            [license_eye, "-c", str(config_path), "dependency", "check", "--weak-compatible"],
            cwd=root, env=env, check=True,
        )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--matrix", action="store_true")
    parser.add_argument("--pom")
    parser.add_argument("--license-eye", default="license-eye")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    tracked = subprocess.check_output(
        ["git", "ls-files", "-z"], cwd=root
    ).decode().split("\0")
    poms = [path for path in tracked if Path(path).name == "pom.xml"]
    if not poms:
        raise ValueError("No tracked Maven POMs found")
    groups = reactors(root, poms)
    if args.matrix:
        print(json.dumps({"pom": sorted(groups)}))
    elif args.pom in groups:
        check(root, args.pom, groups[args.pom], args.license_eye)
    else:
        parser.error("--pom must name a discovered reactor root")


if __name__ == "__main__":
    main()
