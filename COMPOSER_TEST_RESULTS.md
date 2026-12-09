# Composer test results

Run on 2026-12-09 using JDK 17, Gradle 9.5.0, Android API 36 and the repository's NDK and CMake versions.

| Check | Result |
| --- | --- |
| Clean checkout `622f0b5`, `:app:testDebugUnitTest` | 228 passed across 63 suites. |
| Composer branch, `gradle --offline :app:testDebugUnitTest :app:assembleDebug` | 241 passed across 64 suites. Native debug APK built for arm64-v8a, armeabi-v7a, x86 and x86_64. |
| Debug APK signature | Verified with `apksigner` using the repository's development certificate. The packaged manifest has foreground playback, notification and wake-lock permissions. |
| Batch generation | 216 seeds across nine styles, six meters, eleven named scales and 13 roles. Generated and checked 15,639 written notes. The batch took 410 ms in the warmed JVM. |
| Maximum quality | Two 160-measure candidates took 158 ms in the same JVM. |
| Native score and MIDI | Generated material passed project save/reload and MIDI export/import checks. MIDI channel/pitch attacks ended with balanced releases. |
| Editor state | Covered cancellation, selected measures and tracks, changing meter, key and tempo, locked tracks and notes, cross-bar ties, written rests, selective application, undo and redo. |

The fixtures also check out-of-range pitches, duration and velocity, overlap-based polyphony limits, accidental changes to reference tracks, reproducible seeds, chord locks, preset serialization, and audition ranges and tempo rebasing. The APK was verified as a build artifact. The Cloud Android emulator stopped at its disk-capacity check, so interactive device validation and device memory measurements remain open.

## Score Forge 0.2.59 integration

The Composer was applied to upstream `3d7e8ca` on `duplicate-track-and-midi-ties`. The offline debug build passed all 261 tests across 66 suites, including the upstream timestamp parsing and variable-tempo seeking tests and all 13 Composer tests. The score editor includes the upstream playback slider and **Go to time** control below its header. Interactive device testing remains open.

## Quality experiment

Eight 16-measure exploration loop seeds at each budget, with the same configuration apart from the quality selection. Wall times include JVM effects and should be treated as host observations.

| Quality | Mean heuristic score | Total | Accepted phrase revisions |
| --- | ---: | ---: | ---: |
| Quick | 0.9282 | 176 ms | 0 |
| Balanced | 0.9400 | 132 ms | 0 |
| High | 0.9378 | 140 ms | 2 |
| Maximum | 0.9359 | 158 ms | 2 |

Higher search budgets changed phrase options and accepted revisions. Balanced had the highest mean on this fixture. The numerical score is an approximation of the measured properties. Compare the candidates by ear before using these scores to tune the default.

## Audio renders

Both Standard MIDI files were rendered with desktop FluidSynth and the repository's verified GeneralUser GS starter bank. Peak sample, RMS, clipping and end-of-file release were measured in the stereo PCM renders.

| Example | Render length | Peak | RMS | Clipped samples | Peak in final 0.5 s |
| --- | ---: | ---: | ---: | ---: | ---: |
| Stillwater | 54.14 s | −27.7 dBFS | −48.1 dBFS | 0 | 1 of 32,768 |
| Lantern Route | 31.30 s | −19.9 dBFS | −37.1 dBFS | 0 | 1 of 32,768 |

Subjective listening quality remains unverified. The editable projects and MIDI files are in [Composer examples](docs/composer-examples/README.md).
