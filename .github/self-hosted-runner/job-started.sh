#!/usr/bin/env bash
# Job-started hook for Sieve's self-hosted runner (ACTIONS_RUNNER_HOOK_JOB_STARTED).
#
# The runner runs this before every job it picks up; a non-zero exit fails the job before any
# of its steps run. It lets through only the Blocked sources workflow from main, started on
# schedule or by hand, so that a pull request (from a fork or not) that asks for the runner's
# label cannot run its own code on this machine. The check lives on the machine, where a pull
# request cannot change it.
set -u

repo="AbgarSim/sieve-aml"
allowed="$repo/.github/workflows/blocked-sources.yml@refs/heads/main"

refuse() {
    echo "Refused by the self-hosted runner's job-started hook: $1" >&2
    exit 1
}

[ "${GITHUB_REPOSITORY:-}" = "$repo" ] || refuse "repository '${GITHUB_REPOSITORY:-}'"
[ "${GITHUB_WORKFLOW_REF:-}" = "$allowed" ] || refuse "workflow '${GITHUB_WORKFLOW_REF:-}'"
[ "${GITHUB_REF:-}" = "refs/heads/main" ] || refuse "ref '${GITHUB_REF:-}'"
case "${GITHUB_EVENT_NAME:-}" in
    schedule | workflow_dispatch) ;;
    *) refuse "event '${GITHUB_EVENT_NAME:-}'" ;;
esac
echo "Job allowed: ${GITHUB_WORKFLOW_REF} (${GITHUB_EVENT_NAME})"
