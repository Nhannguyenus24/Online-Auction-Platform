# CI and releases

| Workflow | Runs on | Purpose |
| --- | --- | --- |
| [`ci.yml`](workflows/ci.yml) | every push and pull request | validate the change |
| [`pr-title.yml`](workflows/pr-title.yml) | pull request opened or edited | title follows the commit rules |
| [`codeql.yml`](workflows/codeql.yml) | pull request, `main`, weekly | static security analysis |
| [`frontend-release.yml`](workflows/frontend-release.yml) | manual run, or a pushed `frontend-v*` tag | tag and release the frontend |
| [`backend-release.yml`](workflows/backend-release.yml) | manual run, or a pushed `backend-v*` tag | tag the backend and publish its images |
| [`frontend-build.yml`](workflows/frontend-build.yml) | called by `ci.yml` and `frontend-release.yml` | lint, test and build the SPA |

Validation and release share one build, so a release is produced by the same
steps that validated the change. To release, jump to
[Frontend releases](#frontend-releases) or [Backend releases](#backend-releases).

## Validation pipeline

`ci.yml` answers these questions before any code is merged:

| # | Stage | Question | Tool |
| - | ----- | -------- | ---- |
| 1 | `commit-lint` | Do the commit messages follow the convention? | [`validate-commit-msg.sh`](scripts/validate-commit-msg.sh) |
| 2 | `up-to-date` | Is the branch built on the latest base and conflict free? | [`check-up-to-date.sh`](scripts/check-up-to-date.sh) |
| 3 | `pipeline-lint` | Are the workflows and scripts valid and safe? | actionlint, zizmor, shellcheck, promtool |
| 4 | `security` | Any committed secret or vulnerable new dependency? | gitleaks, dependency review |
| 5 | `detect-changes` | Which components does the change touch? | [`detect-changes.sh`](scripts/detect-changes.sh) |
| 6 | `common-libs` | Do the shared libraries pass their unit tests? | maven |
| 7 | `backend` | Does the affected backend code compile and do its tests pass? | maven |
| 8 | `stack` | Does an auction work on the real images, set up like production? | [`smoke-test.sh`](../backend/deploy/smoke-test.sh) |
| 9 | `frontend` | Does the SPA lint, pass its tests and build? | npm, Vitest, Playwright |
| 10 | `ci-status` | Aggregated result, the only required check. | - |

Stages 1 to 5 start together, so one run shows every problem at once. The
project scripts are plain bash and can be run locally, exactly as CI runs them.

## Pull requests from strangers

The repository is public, so a pull request is untrusted code:

- Workflows use `pull_request`, never `pull_request_target`. A fork gets a
  read-only token and no secrets, and no check needs a secret.
- Actions are pinned to a commit SHA, tools to a checksum
  ([`install-tool.sh`](scripts/install-tool.sh)). Dependabot updates the actions.
- Values a contributor controls reach scripts through environment variables,
  never through `${{ }}` inside `run:`. zizmor fails the build otherwise.
- A pull request can change the pipeline that checks it. That is why the owner
  must approve workflow runs of outside contributors and review every change:
  **read changes under `.github/` before approving a run**.

## 1. Commit messages

The rules come from [`docs/COMMIT_RULES.md`](../docs/COMMIT_RULES.md) and
[`backend/CONTRIBUTING.md`](../backend/CONTRIBUTING.md):

```
<type>(<scope>): <subject>

<optional body, wrapped at 72 columns>

<optional footer, e.g. Closes #123>
```

Errors (the build fails):

- unknown or missing `type` — allowed: `feat fix docs chore refactor test ci perf style build revert`
- missing `scope`, or a scope that is not lowercase `[a-z0-9._/-]`
- subject longer than 72 characters, ending with a period, or starting with a capital letter
- a non-blank second line (subject and body must be separated)

Warnings (visible, but the build stays green):

- subject longer than the 50 characters the convention prefers
- a subject that is not in imperative mood ("added" instead of "add")
- body lines wider than 72 columns

Merge, revert, `fixup!` and `Bump …` commits are skipped.

Which commits are checked: on a pull request every commit in
`origin/<base>..HEAD`; on a push the commits the push actually added
(`github.event.before..HEAD`), falling back to the merge base with `main` for
new branches.

The very first push after the pipeline lands also carries whatever history
was not pushed yet, so older commits get checked once. That is a one-off:
each later push only sees the commits it actually adds.

Run it yourself:

```bash
.github/scripts/validate-commit-msg.sh --message "feat(gateway): add rate limit filter"
.github/scripts/validate-commit-msg.sh --range origin/main..HEAD
.github/scripts/validate-commit-msg.sh --rev HEAD
```

Install the same check as a local git hook so a bad message never reaches CI:

```bash
.github/scripts/install-hooks.sh    # sets core.hooksPath to .github/hooks
```

## 2. Branch freshness

`check-up-to-date.sh` fails when the branch is **behind** its base branch, when
it would **conflict** on merge, or when **conflict markers** were committed.

```bash
git fetch origin
.github/scripts/check-up-to-date.sh origin/main HEAD
```

To fix a "behind" failure: `git fetch origin && git rebase origin/main`.
Set `ALLOW_BEHIND=<n>` to tolerate a few commits of drift.

## 3. Affected components (stage 5)

`detect-changes.sh` maps changed paths to components and to the maven modules
that must be rebuilt, so a frontend-only change never waits for a backend build.

| Changed path | Effect |
| --- | --- |
| `backend/<service>/**` | build and test that service, run the full stack |
| `backend/common_libs/**` | shared code — test the libraries and build **all** services |
| `backend/pom.xml`, `backend/Dockerfile` | build and test **all** services |
| `.github/workflows/**`, `.github/scripts/**` | full backend and frontend build, to validate the pipeline itself |
| `frontend/**` | lint and build the SPA |
| `backend/deploy/**`, `monitoring/prometheus/**`, `monitoring/grafana/**` | run the full stack |
| `docs/**`, `*.md`, other `monitoring/**`, `docker-compose.yml` | no build |

```bash
.github/scripts/detect-changes.sh origin/main HEAD
```

## 4. Compile and test (stages 6 to 9)

The shared libraries under `backend/common_libs` are unit tested on their own,
without any infrastructure:

```bash
mvn -B -ntp -f common_libs/pom.xml test
```

That job runs whenever `common_libs` is touched, or whenever something forces a
full build. It is separate from the backend matrix because the matrix runs
`-pl <service> test`, which never reaches the library modules.

The backend job runs once per affected module, in parallel:

```bash
mvn -B -ntp -pl <module> -am -DskipTests clean install   # compile module + its dependencies
mvn -B -ntp -pl <module> verify                          # run its tests
```

`@SpringBootTest` context tests need real infrastructure, so the job starts
MySQL 8.0, Redis 7.2 and RabbitMQ 3.13 service containers with the same
credentials as [`docker-compose.yml`](../docker-compose.yml) and loads the
[migrations](../backend/products/src/main/resources/db/migration). The
`products` tests on bidding and the `notification` test on message delivery
start their own MySQL and RabbitMQ with Testcontainers, so they also run
locally with nothing but Docker. Surefire reports are uploaded
as artifacts and summarised in the job summary. `-Dsurefire.timeout=600` caps a
hung test at ten minutes instead of letting it burn the job timeout.

In `products`, `verify` also requires 80% line coverage of the bidding code; the
classes are listed in [its pom](../backend/products/pom.xml).

The full stack job catches what these tests cannot: a broken image, a setting
missing in the `prod` profile, a database account without a right it needs. Run
it locally with `backend/deploy/smoke-test.sh`. The job then runs the same script
with `drill`: RabbitMQ, Redis, `products` and MySQL fail during auctions, and a
backup is restored. `smoke-test.sh load` is a load test; its result depends on the
machine, so CI does not run it.

The frontend job runs `npm ci --legacy-peer-deps`, `npm run lint`, `npm test`,
`npm run test:e2e` and `npm run build`. The browser tests answer the API calls
themselves ([`e2e/api.js`](../frontend/e2e/api.js)), so they need no backend. `--legacy-peer-deps` is required because `react-helmet-async`
still declares a React 18 peer range while the app is on React 19.

`npm run lint` is a gate. The 35 errors that predate it are listed in
[`frontend/eslint-suppressions.json`](../frontend/eslint-suppressions.json), so
only new ones fail. After fixing old ones run `npx eslint . --prune-suppressions`;
do not add new entries. Warnings do not fail.

## Branch protection

The rules live in [`rulesets/`](rulesets) and are applied to the repository:

| Ruleset | Effect |
| --- | --- |
| [`main.json`](rulesets/main.json) | `main` changes only through a pull request with a green `CI status`, an approval from the [code owner](CODEOWNERS), resolved discussions and an up-to-date branch. No force push, no deletion |
| [`release-tags.json`](rulesets/release-tags.json) | a published `frontend-v*` or `backend-v*` tag cannot be moved or deleted |

Only the account owner, the one repository admin, can bypass them. Everyone
else, including collaborators with write access, cannot push to `main`.

GitHub does not read these files by itself. After changing one, apply it:

```bash
repo=Nhannguyenus24/Online-Auction-Platform
gh api "repos/$repo/rulesets" --jq '.[] | "\(.id) \(.name)"'
gh api -X PUT "repos/$repo/rulesets/<id>" --input .github/rulesets/main.json
```

`CI status` is the only check that always runs. It fails if any stage failed
and tolerates stages that had nothing to do.

## Frontend releases

The frontend is versioned on its own, independently from the backend services,
with git tags:

| Tag | Meaning |
| --- | --- |
| `frontend-v1.4.0` | stable release |
| `frontend-v1.4.0-rc.1` | release candidate, published as a GitHub pre-release |

The tag is the only source of truth. `package.json` stays at `0.0.0` on purpose,
so releasing never needs a version bump commit on `main`.

### Release from GitHub

**Actions → Frontend release → Run workflow**, on `main`. Or:

```bash
gh workflow run frontend-release.yml                              # automatic bump
gh workflow run frontend-release.yml -f bump=minor                # explicit bump
gh workflow run frontend-release.yml -f release-candidate=true    # -rc.N
gh workflow run frontend-release.yml -f dry-run=true              # build only, no tag
```

```
1 Version  ->  2 Build  ->  3 Tag and release
```

The tag is created last, so a broken build never leaves a tag behind.

`auto` reads the commits that touched `frontend/` since the last stable tag:

| Commits | Bump |
| --- | --- |
| `type(scope)!:` or a `BREAKING CHANGE:` footer | major (minor while on `0.x`) |
| at least one `feat` | minor |
| anything else | patch |
| nothing changed in `frontend/` | the run fails, there is nothing to release |

The first release is `frontend-v0.1.0`. Moving to `1.0.0` is always explicit:
`bump=major`.

### Release from a local tag

```bash
git fetch origin --tags && git switch main && git pull
tag=$(.github/scripts/release-version.sh frontend next)
git tag -a "$tag" -m "Release $tag" && git push origin "$tag"
```

The workflow rejects a malformed tag and a tag on a commit that is not on `main`.
The tag itself already exists at that point: delete it with
`git push origin --delete <tag>`.

### What a release contains

A GitHub release with notes generated from the commits, plus:

- `frontend-vX.Y.Z.tar.gz`: the content of `dist/`
- `frontend-vX.Y.Z.tar.gz.sha256`: its checksum

The build includes `/version.json` with the version and commit, so
`curl https://<host>/version.json` tells which release is deployed.

### Configuration

Vite inlines its configuration at build time. Set these under **Settings →
Secrets and variables → Actions → Variables**. They end up in the public bundle,
so never put a secret there.

| Variable | When missing |
| --- | --- |
| `VITE_API_URL`, `VITE_CHAT_API_URL`, `VITE_CHAT_WS_URL` | the bundle calls `localhost`; the release warns but continues |
| `VITE_GOOGLE_CLIENT_ID`, `VITE_RECAPTCHA_SITE_KEY`, `VITE_STRIPE_PUBLISHABLE_KEY` | Google login, reCAPTCHA or payment does not work |

One build therefore targets one environment.

### Changing the version rules

The logic lives in [`release-version.sh`](scripts/release-version.sh). CI runs
its tests on every change:

```bash
.github/scripts/test-release-version.sh
```

## Backend releases

**Actions → Backend release → Run workflow**, on `main`, or
`gh workflow run backend-release.yml` with the same options as the frontend. The
version works the same way, with `backend-vX.Y.Z` tags and the commits that
touched `backend/`. All five services get one version, because they share the
gRPC contract and the database schema.

```
1 Version  ->  2 Full stack      ->  4 Tag and release
           ->  3 Image (each)    ->
```

The images are pushed under their commit first. They only get the version, and the
commit its tag, when the full stack works and no image has a critical vulnerability
with a fix (Trivy). So there is no half-finished release.

A release lists its images with their digests: `ghcr.io/<owner>/auction-<service>`,
tagged `X.Y.Z`, and `latest` unless it is a release candidate. Every image carries
an SBOM and a record of the commit and workflow that built it:

```bash
docker buildx imagetools inspect ghcr.io/nhannguyenus24/auction-gateway:X.Y.Z --format '{{json .Provenance}}'
```

New packages on ghcr.io are private. To let a server pull them without a login,
make each one public once, in its package settings.

How to run a release: [`backend/DEPLOYMENT.md`](../backend/DEPLOYMENT.md).

## Next steps

Nothing is deployed automatically yet, because there is no server to deploy to.
What is left is in [`docs/IMPROVEMENT_PLAN.md`](../docs/IMPROVEMENT_PLAN.md).
