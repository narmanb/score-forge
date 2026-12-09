# Phrase and accompaniment comparisons

| Example | Prior Composer | Revised Composer | Listen for |
| --- | --- | --- | --- |
| Evening Steps | [Score](exploration-before.sfp) · [MIDI](exploration-before.mid) | [Score](exploration-after.sfp) · [MIDI](exploration-after.mid) | The piano's opening idea at measure 5 and the longer tonic arrival in measure 8. |
| Window Melody | [Score](written-melody-before.sfp) · [MIDI](written-melody-before.mid) | [Score](written-melody-after.sfp) · [MIDI](written-melody-after.mid) | The same written melody in both files. Listen for the accompaniment changing from F to G halfway through measures 2 and 6. |

Evening Steps uses the same eight-bar exploration settings and seed 5531 for both revisions. Window Melody uses the same original reference melody and seed. The revised options keep both scores editable in Score Forge.

To regenerate a pair, set `SCOREFORGE_LISTENING_FIXTURES` to a writable directory and run `ComposerListeningTest` against the desired engine revision. The fixture uses only APIs available on the 0.2.59 baseline and this version.
