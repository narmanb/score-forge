# Composer examples

Both pieces are original seeded outputs. Open the `.sfp` in Score Forge for the written notes and track assignments. The MIDI files play with a General MIDI sound bank.

| Piece | Settings | Files |
| --- | --- | --- |
| Stillwater | Nostalgic exploration, 16 measures, A–B–A, 76 BPM, piano melody and arpeggios with bass | [Score Forge project](stillwater.sfp) · [Standard MIDI](stillwater.mid) |
| Lantern Route | Hopeful chiptune, 16 measures, loop form, 136 BPM, lead, bass and percussion | [Score Forge project](lantern-route.sfp) · [Standard MIDI](lantern-route.mid) |

To regenerate the files, point the `SCOREFORGE_COMPOSER_EXAMPLES` environment variable at an output directory and run the `writeRepresentativeExamplesWhenRequested` test in `ProceduralComposerTest`. The fixture accepts the highest-ranked candidate for each settings set.

[Phrase and accompaniment comparisons](phrase-and-accompaniment/README.md) contains matching scores and MIDI files from the prior and revised Composer.
