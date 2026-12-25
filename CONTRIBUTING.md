# Contributing

Thanks for helping out. Small, focused pull requests get reviewed fastest. For
a larger change, open an issue first so we can agree on the approach.

## Workflow

1. Fork the repository, or create a branch if you have write access. Name it
   `feat/...`, `fix/...`, `refactor/...` or `ci/...`.
2. Set the project up locally: [README](README.md#%EF%B8%8F-configuration--setup).
3. Install the commit hook: `.github/scripts/install-hooks.sh`.
4. Make the change, with a test. Backend style: [backend/CONTRIBUTING.md](backend/CONTRIBUTING.md).
5. Rebase on the latest `main` and open a pull request.

Commit messages and the pull request title look like
`fix(bidding): reject late bids`. The scope is required, the subject starts in
lower case and has no period. Full rules: [docs/COMMIT_RULES.md](docs/COMMIT_RULES.md).

## Run the checks before you push

```bash
.github/scripts/validate-commit-msg.sh --range origin/main..HEAD
cd backend && mvn -f common_libs/pom.xml test                 # shared libraries
cd backend && mvn -pl products -am -DskipTests install && mvn -pl products test
cd frontend && npm ci --legacy-peer-deps && npm run lint && npm run build
```

The `*ApplicationTests` need MySQL, Redis and RabbitMQ: `docker compose up -d`.

## What has to pass

| Check | If it fails |
| --- | --- |
| `CI status` | open the run; the summary lists the stage that failed |
| `PR title` | edit the title, the check runs again by itself |
| `CodeQL` | read the finding on the pull request and fix it, or explain why it is wrong |
| Review | the owner approves every change; a new push needs a new approval |

`main` takes changes only through pull requests. If this is your first
contribution, a maintainer has to start the checks for you, so they may stay
pending for a while. Details: [.github/CI.md](.github/CI.md).

## Security

Never commit secrets. Found a vulnerability? See [SECURITY.md](SECURITY.md).
