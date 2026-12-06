# Repository Guidelines

## Project structure

This is a NightLegion 2.0 worktree on dev/plugin-2.0. Read HANDOVER.md and the
existing docs directory before changing behavior. The sibling
NightLegion-Web-plugin-2.0 worktree contains the canonical cross-project
HANDOVER.md, TASKS.md and TESTING.md. Update those records when evidence changes.

## Development and testing

For the Java plugin, source and tests are under src/main/java and src/test/java.
Use gradlew.bat test and gradlew.bat build on Windows. Set GRADLE_USER_HOME to
C:/Users/dania/.gradle if the wrapper otherwise attempts to write C:/.gradle.
The runClient task includes developer and safe modes to exclude the published
Plugin Hub copy. Real gameplay requires the owner to sign in.

For the Python relay, runelite_companion contains relay/platform integration,
ranks contains scoring and persistence, and tests contains isolated fixtures.
Use an isolated Python environment and python -m pytest -q tests. Run the
local relay fixture and both new-client and published-client compatibility
tests before releasing relay changes. Never use production data for fixtures.

## Style and contributions

Follow neighboring Java or Python formatting and naming conventions. Keep
changes focused and use descriptive fix:, feat: or docs: commit subjects,
as in the existing history. Include behavioral evidence and remaining gaps
in review descriptions; passing compilation is not gameplay acceptance.

## Production boundaries

Do not modify TaskUp, nightlegion-preview, original website worktrees or the
published plugin. Keep credentials out of source, logs and handovers. Preserve
uncommitted changes. Check deployment triggers before pushing. Plugin Hub
submission needs owner approval. The approved relay activity-feed fix is
already deployed; inspect live state before considering another release.
