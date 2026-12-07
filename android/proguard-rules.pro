# R8 keep rules for the release (and minifiedTest, the same build signed with the debug key for CI's smoke check).
#
# Empty on purpose: the libraries ship their own consumer rules. A rule is added here only for a class the shrunk
# release is shown to break (the smoke check, tools/ci-smoke-release.sh, or a walk on the release build), with that run
# named beside it. The instrumented suite runs on the debug build and cannot show it (plan 2026-12-07, PR 1).
