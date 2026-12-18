# Claude Code instructions

@AGENTS.md

## Claude Code specifics

- Project skills live in `.claude/skills/`: `add-data-source` (a new list end to end),
  `check-before-pr` (the checks CI runs, plus Spotless and the changelog) and `run-locally`
  (start the CLI, a server or the dashboard and see a change working). Use them when the task
  matches; they hold the commands so you do not have to rediscover them.
- Run one module with `-am` rather than the whole build while you iterate; run
  `mvn -B -ntp verify` once before you push.
- In a sandbox without access to government sites, provider tests still pass because they read
  samples from `src/test/resources`. Do not switch a provider test to the live URL to get data;
  ask for a sample of the real file instead, or say in the pull request that the format was not
  checked against a live download.
