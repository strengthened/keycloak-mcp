<!-- Title: a Conventional Commits header, for example `feat(users): add a tool to list user consents`. -->

## Summary

<!-- What the change does and why. -->

Closes #

## How it was tested

<!-- Tests added or changed, and any manual run: transport, Keycloak version, MCP client. -->

## Checklist

- [ ] `./mvnw verify` passes.
- [ ] New functionality has tests, and a bug fix has a test that fails without the fix.
- [ ] Every commit has a `Signed-off-by` line ([DCO](https://github.com/strengthened/keycloak-mcp/blob/main/CONTRIBUTING.md#developer-certificate-of-origin)).
- [ ] Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/).
- [ ] `CHANGELOG.md` has an entry under `[Unreleased]`, or the change is not user-visible.
- [ ] The docs in `docs/` match the change.

If the change adds or changes a write tool:

- [ ] Destructive or realm-level actions ask for confirmation, in both elicitation and `MCP_CONFIRM_MODE=flag` mode.
- [ ] The tool refuses the `master` realm.
- [ ] `docs/risks.md` describes the new risk.

If the change touches `charts/`:

- [ ] The chart version in `Chart.yaml` is bumped.
