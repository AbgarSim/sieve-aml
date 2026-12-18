---
name: check-before-pr
description: Run the checks Sieve's CI runs (Maven verify, dashboard build and tests) plus Spotless and the changelog, then write the pull request description in the repository's Before/After/How format.
---

# Check a change before opening a pull request

## 1. See what changed

```bash
git status
git diff --stat origin/main...HEAD
```

Note which Maven modules and whether `dashboard/` changed.

## 2. Java

```bash
# While iterating: only the modules you touched, with their dependencies
mvn -q test -pl <module>[,<module>] -am

# Format the modules you touched (CI does not run Spotless)
mvn -q spotless:apply -pl <module>[,<module>] -am

# Once before pushing: exactly what the "Build and test" CI job runs
mvn -B -ntp verify
```

`PersistentEntityIndexIT` is skipped unless `SIEVE_TEST_DB_URL` is set; to run it, start
`docker compose up postgres` and see CONTRIBUTING.md, "Integration tests".

If a test fails, fix the cause. Never disable, skip or loosen a test to get green. Re-run only
the failing test (`-Dtest=Name -Dsurefire.failIfNoSpecifiedTests=false`) while fixing, then the
full verify once.

## 3. Dashboard (when `dashboard/` changed)

```bash
cd dashboard
npm ci
npm run build    # tsc -b and vite build, as CI
npm test         # node --test over scripts/, as CI
```

Open the changed page with `npm run dev` and look at it at desktop and phone width.

## 4. Text

- `CHANGELOG.md`: one line under `[Unreleased]` in the right section.
- README and `docs/`: updated where they mention a command, flag, list or number you changed.
- `ROADMAP.md`: box ticked if the change completes a milestone.

## 5. Pull request description

Follow `.github/pull_request_template.md`:

```
Before: what happened or was missing, concretely.

After: what happens now.

How: the approach in a few sentences, and anything a reviewer should look at first.

<checklist from the template, ticked only for what you actually did>
```

State the commands you ran and their results. Say that an AI tool helped and with what. Every
commit is signed off (`git commit -s`) by the person submitting it.
