# Self-hosted runner for blocked sources

Some publishers refuse requests from GitHub's cloud runners (connection timeouts, HTTP 403 or a
redirect to a challenge page) while answering the same plain request from an ordinary address.
The **Blocked sources** workflow (`.github/workflows/blocked-sources.yml`) fetches those lists
on a machine of the maintainer's, registered as a self-hosted runner with the label
`sieve-fetch`. The nightly **Dashboard** run then takes a list from that run when its own fetch
of the list fails and the copy is under 36 hours old (`sieve snapshot --prefetched-from`).
When the runner was offline, the nightly run keeps the last published copy marked stale for up
to 14 days, as it does without a runner.

The runner sends the same plain requests the cloud runners send. It does not get past a captcha
or a sign-in, and it is not used for that.

## How it is kept safe on a public repository

A self-hosted runner on a public repository could be asked by a pull request to run that pull
request's code. Four things stop that:

1. The workflow has no `pull_request` trigger and its jobs run only for `main` of this
   repository, on schedule or by hand.
2. Nothing is checked out on the runner. The CLI is built on a GitHub runner and handed over as
   an artifact; the runner only runs Java with it.
3. The runner's job-started hook, [`job-started.sh`](job-started.sh), fails every job that is not
   this workflow from `main`, started on schedule or by hand. It sits on the machine, so a pull
   request cannot change it.
4. Fork pull requests need approval before any of their workflows run (setting below).

## Set up on a Mac

Needs: macOS, Homebrew. Java is installed by the workflow.

1. Install `jq` (the run summary uses it): `brew install jq`.
2. On GitHub, open the repository's **Settings > Actions > Runners > New self-hosted runner**,
   pick **macOS** and the Mac's architecture (ARM64 on Apple silicon), and run the **Download**
   commands it shows. They create `~/actions-runner`.
3. Register the runner with the token from that page and the `sieve-fetch` label:

   ```bash
   cd ~/actions-runner
   ./config.sh --url https://github.com/AbgarSim/sieve-aml --token <TOKEN> \
     --name sieve-fetch-mac --labels sieve-fetch --unattended
   ```

4. Install the job-started hook. Read it first; it is 30 lines.

   ```bash
   curl -fsSL https://raw.githubusercontent.com/AbgarSim/sieve-aml/main/.github/self-hosted-runner/job-started.sh \
     -o ~/actions-runner/job-started.sh
   chmod +x ~/actions-runner/job-started.sh
   echo "ACTIONS_RUNNER_HOOK_JOB_STARTED=$HOME/actions-runner/job-started.sh" >> ~/actions-runner/.env
   ```

5. Start the runner as a background service, so it runs whenever you are logged in:

   ```bash
   ./svc.sh install && ./svc.sh start
   ```

6. In **Settings > Actions > General > Approval for running fork pull request workflows from
   contributors**, choose **Require approval for all external contributors**.
7. Check it: **Actions > Blocked sources > Run workflow** on `main`. The `fetch` job should
   start on the Mac within a minute, print `Job allowed: ...` in its "Set up job" log, and end
   with a table of the lists it loaded.

The Mac only has to be awake and online for about half an hour at some point each day: a
scheduled run waits in the queue for up to 24 hours. If it sleeps through a whole day, that
night's site keeps the last copy of those lists, marked stale.

## Moving to a server later

Register a new runner the same way on the server (Linux: pick **Linux** in step 2 and install
`jq` with the system's package manager), with the same `sieve-fetch` label and hook, then remove
the Mac's runner: `cd ~/actions-runner && ./svc.sh stop && ./svc.sh uninstall && ./config.sh
remove --token <TOKEN>` (the removal token is on the runner's page under **Settings > Actions >
Runners**). A server in a data centre may be refused by the same publishers as GitHub's
runners; one on a home connection is not.

## Which lists it fetches

The workflow's `DEFAULT_SOURCES`: the lists that failed on GitHub's runners on most nights in
December 2026, plus three that fail on some nights. The repository variable
`SIEVE_SELF_HOSTED_SOURCES` (comma-separated `ListSource` names) replaces the set without a code
change, and a hand run can name its own set.
