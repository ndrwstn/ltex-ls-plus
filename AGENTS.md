# AGENTS.md

## Repo

- `origin` is the fork `ndrwstn/ltex-ls-plus`; `upstream` is `ltex-plus/ltex-ls-plus` and is fetch-only.
- `dev` is the home branch for our work: fork-only guidance and tooling (this file, `flake.nix`, `flake.lock`,
  `.envrc`, fork `.gitignore` additions) live here and stay out of upstream PRs.
- `master` exists only on the fork and mirrors upstream's default branch, `develop`. There is no local `master`.
- Upstream PRs target `ltex-plus/ltex-ls-plus:develop`. Cut each PR branch fresh from `upstream/develop`, carry only
  that PR's commits, push it to `origin`, and open the PR against `develop`. Never base a PR branch on `dev` or
  `master`, and never include fork-only files in a PR.
- Keep `origin/master` equal to `upstream/develop` and keep `dev` a descendant of `origin/master`:
  `git fetch upstream && git push origin upstream/develop:master`, then `git merge origin/master` on `dev`.

## Dev shell

- `flake.nix` provides Java 21, Maven, and Python 3.13 with `xmlschema` and `semver`.
- With direnv: `direnv allow` once, then the shell loads automatically. Without direnv: `nix develop`.
- If flake inputs change, run `nix flake update` and commit the updated `flake.lock`.

## Commands

- `mvn -B -e verify` — mirrors the CI build: compile, tests, detekt, ktlint, JaCoCo line coverage gate, and packaging.
  Needs network access for Maven dependencies, LanguageTool, and `lsp-cli-plus` downloads.
- `python -u tools/checkSourceConsistency.py` — checks LaTeX command signature and `.properties` ordering. Run it when
  touching those sources.
- Validate XML files against the repository schemas when changing them:
  ```sh
  python -u -c 'import xmlschema; xmlschema.XMLSchema("schemas/assembly-2.1.0.xsd").validate(".assembly.xml")'
  python -u -c 'import xmlschema; xmlschema.XMLSchema("schemas/changes-1.0.0.xsd").validate("changelog.xml")'
  python -u -c 'import xmlschema; xmlschema.XMLSchema("schemas/maven-4.0.0.xsd").validate("pom.xml")'
  ```
- `python3 tools/checkCommitTrailers.py <base> <head>` — checks PR commits for AI agents named as author or co-author.

## PR requirements

- One topic per PR. Split unrelated changes. For a stack, base each PR on the branch below it, keep all branches in the
  same repository, and target `develop` from the bottom PR only.
- Follow the upstream commit format in `CONTRIBUTING.md` for PR commits: capitalized imperative subject of at most
  50 characters with no trailing period, a blank second line, then details; put `See #1234.` or `Fixes #1234.` as a
  separate final paragraph. Commit logically separate parts separately.
- Fork-only commits on `dev` use conventional prefixes such as `docs(agents):` or `chore:`, as in the other forks.
- AI tools: a person reviews the result and stands behind the PR. Never name an AI tool as author or `Co-Authored-By`
  with an email address. State AI assistance with an `Assisted-by: <tool>` trailer without an email address as the
  last line; `checkCommitTrailers.py` runs in CI and rejects violations.
- PR description: start with a short summary of what changes for the user. Explain the problem as users experience it,
  the cause in plain words, and the solution; put code references next to the explanation. Mark code-review-only
  sections as technical (for example `Technical details (for code review)`). Re-read the description before opening.
- Run `mvn -B -e verify` before opening or updating a PR; keep CI green.
- Style: Kotlin uses 2-space indentation, a 100-column limit, and trailing commas (`.editorconfig`). New Kotlin files
  need the MPL header from `.detekt.license-header`. ktlint and detekt run as part of `mvn verify`.
- Push to `origin` only; never push to `upstream` (its push URL is `no_push`).
