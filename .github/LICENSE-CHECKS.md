<!--
Licensed to the Apache Software Foundation (ASF) under one or more
contributor license agreements.  See the NOTICE file distributed with
this work for additional information regarding copyright ownership.
The ASF licenses this file to You under the Apache License, Version 2.0
(the "License"); you may not use this file except in compliance with
the License.  You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
-->

# Source license checks

Apache Seata is undergoing incubation at the ASF. See [DISCLAIMER](../DISCLAIMER).

The workflow checks ASF headers across the repository and separately checks the
GitHub template's MIT attribution. It uses the Apache License Eye 0.9.0 release
(commit a196742f472feaffafea537ce5a2a4c3c53a8de4), whose dependency checker propagates
resolution errors. The release binary archive is verified with a pinned SHA-512.
Its Linux executable is ARM64, so the license jobs use native ARM64 runners.

## Workflow provenance

- `workflows/CI.yml` originated in project contribution
  [#396 / 6e70060](https://github.com/apache/incubator-seata-samples/commit/6e70060f8930c7ee6c04542f249fc44096c059fd).
  Its Maven/JDK matrix was subsequently adapted for this repository.
- `workflows/E2E.yml` originated in project contribution
  [#654 / a7b0abd](https://github.com/apache/incubator-seata-samples/commit/a7b0abd2237095918a03547a138a6fa1389031f4).
  It initially contained unused CodeQL template comments. Those comments were
  removed and the workflow substantially rewritten in
  [#727 / b280579](https://github.com/apache/incubator-seata-samples/commit/b28057970d43df5050971713dd6143892062f32a).
  The current file implements this project's test preparation and execution.
- `workflows/codeql-analysis.yml`, introduced in
  [#462 / faa905b](https://github.com/apache/incubator-seata-samples/commit/faa905b64dcc008f8753eb0ab7ade70172485b01),
  retains the structure and comments of GitHub's
  [CodeQL starter workflow](https://github.com/actions/starter-workflows/blob/042eac38589af8f0329cea45533e79e4b75eb8ba/code-scanning/codeql.yml).
  The contemporaneous [upstream license](https://github.com/actions/starter-workflows/blob/042eac38589af8f0329cea45533e79e4b75eb8ba/LICENSE)
  is MIT, Copyright (c) 2020 GitHub. Preserve that attribution instead of adding
  an ASF contribution header. The complete license is in the root LICENSE.
- Issue and PR templates originated in project contribution
  [#633 / 1ebc895](https://github.com/apache/incubator-seata-samples/commit/1ebc89596e2b392739bf0ec782e11366ea410b1e).
  Their ASF headers follow the issue templates' YAML front matter so GitHub can
  still parse it.

## Dependency coverage and review

`scripts/check_licenses.py --matrix` reads all tracked POMs, partitions their
module graphs into independent reactors, and rejects missing modules or cycles.
Every POM is checked separately, with Maven's non-recursive option. This avoids
License Eye's shared dependency-tree output being overwritten by later reactor
modules. Reactor siblings are installed first to make their artifacts available.
New tracked POMs are included automatically.

The Maven wrapper pins the help plugin used to locate the local repository:
older parent POMs select versions without `forceStdout` support, which otherwise
makes License Eye search an empty path and report every dependency as unknown.

Run locally with Maven, Java 8 and License Eye 0.9.0 on PATH:

```sh
python3 .github/scripts/check_licenses.py --matrix
python3 .github/scripts/check_licenses.py --pom at-sample/at-api/pom.xml
python3 -m unittest discover -s .github/scripts -p 'test_*.py' -v
```

The version-specific reviews in `dependency-licenses.json` record sources for
license metadata that the tool cannot identify, including inherited POM licenses
and dual licenses incorrectly interpreted as AND. Unknown or incompatible new
dependencies still fail the check. Public-domain AOP Alliance 1.0 is recorded as
a manual review rather than relabeled with a different license.

The SOFARPC sample excludes the obsolete `javax.xml.bind:jsr173_api:1.0`
transitive dependency, whose published artifact contains no license information.
Its StAX API classes are already provided by the supported Java 8 runtime.

This is a source-repository dependency check, not approval to distribute generated
JARs or Docker images. The repository does not bundle downloaded dependencies.
Category B licenses are allowed by this check because their source is not bundled;
any binary distribution still needs the required license notices and conditions.
In particular, SOFARPC downloads JCIP annotations 1.0, Copyright (c) 2005 Brian
Goetz and Tim Peierls, under CC-BY-2.5 ([project](https://jcip.net/)). This is
manually reviewed under the [ASF CC-BY conditions](https://www.apache.org/legal/resolved.html#cc-by),
which License Eye does not model. Its source is not bundled; binary distributions
must preserve attribution and prominently label its CC-BY licensing.

MySQL Connector/J is downloaded externally for the optional MySQL examples.
Its exact coordinates and versions are excluded from compatibility checks, with
transitive dependencies still checked. Other samples (for example the H2-backed
Saga example) do not need it. This follows the
[ASF optional-dependency conditions](https://www.apache.org/legal/resolved.html#optional):
the driver is not part of an ASF source distribution, and its GPL licensing is
explicitly called out here. Do not publish a fat JAR or image containing the
driver as an ASF distribution. Review actual bundled contents and remove
Category X components before any binary release.

Only the GitHub template is bundled third-party content added to root LICENSE.
Downloaded Maven dependencies must not be added to that source LICENSE merely
because they appear in a dependency tree.
