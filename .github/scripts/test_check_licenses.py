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

import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import check_licenses


class LicenseCheckTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name).resolve()
        (self.root / ".github").mkdir()
        (self.root / ".github/dependency-licenses.json").write_text(
            '{"licenses": [], "excludes": []}'
        )

    def pom(self, path, modules=()):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(
            '<project xmlns="http://maven.apache.org/POM/4.0.0"><modules>'
            + "".join(f"<module>{module}</module>" for module in modules)
            + "</modules></project>"
        )

    def test_independent_and_nested_projects_are_all_covered(self):
        self.pom("pom.xml", ["child"])
        self.pom("child/pom.xml")
        self.pom("examples/independent/pom.xml")
        groups = check_licenses.reactors(self.root, [
            "pom.xml", "child/pom.xml", "examples/independent/pom.xml",
        ])
        self.assertEqual(groups, {
            "pom.xml": ["child/pom.xml", "pom.xml"],
            "examples/independent/pom.xml": ["examples/independent/pom.xml"],
        })

    def test_missing_module_is_an_error(self):
        self.pom("pom.xml", ["missing"])
        with self.assertRaises(ValueError):
            check_licenses.reactors(self.root, ["pom.xml"])

    def test_cycle_is_an_error(self):
        self.pom("pom.xml", ["child"])
        self.pom("child/pom.xml", [".."])
        with self.assertRaises(ValueError):
            check_licenses.reactors(self.root, ["pom.xml", "child/pom.xml"])

    def test_checker_failures_are_propagated(self):
        for status in (1, 2):
            with self.subTest(status=status), patch(
                "check_licenses.shutil.which", return_value="/usr/bin/mvn"
            ), patch("check_licenses.subprocess.run") as run:
                run.side_effect = subprocess.CalledProcessError(status, ["license-eye"])
                with self.assertRaises(subprocess.CalledProcessError) as error:
                    check_licenses.check(self.root, "pom.xml", ["pom.xml"], "license-eye")
                self.assertEqual(error.exception.returncode, status)

    def test_install_failure_stops_before_license_check(self):
        with patch("check_licenses.shutil.which", return_value="/usr/bin/mvn"), patch(
            "check_licenses.subprocess.run"
        ) as run:
            run.side_effect = subprocess.CalledProcessError(1, ["mvn"])
            with self.assertRaises(subprocess.CalledProcessError):
                check_licenses.check(self.root, "pom.xml", ["pom.xml", "child/pom.xml"], "license-eye")
            self.assertEqual(run.call_count, 1)

    def test_every_pom_uses_non_recursive_maven(self):
        maven = self.root / "real-maven"
        maven.write_text('#!/bin/sh\nprintf "%s\\n" "$@"\n')
        maven.chmod(0o755)
        real_run = subprocess.run

        def run_checker(command, **kwargs):
            config = json.loads(Path(command[2]).read_text())
            self.assertEqual(config["dependency"]["files"], [str(self.root / "pom.xml")])
            self.assertTrue(kwargs["check"])
            result = real_run(
                ["mvn", "dependency:tree"], env=kwargs["env"],
                check=True, capture_output=True, text=True,
            )
            self.assertEqual(result.stdout.splitlines(), ["--non-recursive", "dependency:tree"])
            result = real_run(
                ["mvn", "help:evaluate", "-Dexpression=settings.localRepository", "-q", "-DforceStdout"],
                env=kwargs["env"], check=True, capture_output=True, text=True,
            )
            self.assertEqual(result.stdout.splitlines(), [
                "--non-recursive", "org.apache.maven.plugins:maven-help-plugin:3.5.1:evaluate",
                "-Dexpression=settings.localRepository", "-q", "-DforceStdout",
            ])

        with patch("check_licenses.shutil.which", return_value=str(maven)), patch(
            "check_licenses.subprocess.run", side_effect=run_checker
        ):
            check_licenses.check(self.root, "pom.xml", ["pom.xml"], "license-eye")


if __name__ == "__main__":
    unittest.main()
