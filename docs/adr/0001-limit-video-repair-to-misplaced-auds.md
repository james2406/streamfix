# Limit video repair to misplaced H.264 access unit delimiters

StreamFix corrects [misplaced AUDs](../../GLOSSARY.md) that cause playback failures in TiviMate on affected Fire TV devices. Other stream defects remain outside the scope of video repair, even when a test reproduces them on the same hardware.

Apply the same evidence standard to existing repairs, including v1.0, and proposed extensions. Document the observed playback failure, show that the misplaced AUD caused it and verify that the correction resolves it.

## Reviewing safeguards

First establish which guarantees the repair needs. Keep safeguards that enforce those guarantees. For any additional check, identify the problem it prevents and the evidence for it. [ADR 0002](0002-match-headers-without-requiring-payload-data.md) explains the purpose of each repair check.

When StreamFix breaks a required guarantee, a test that reproduces the violation is sufficient evidence for a correction. For example, a packet test can show that a repair crosses the [declared video payload boundary](../../REVIEW.md#spec) without a playback failure.
