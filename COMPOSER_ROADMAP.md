# Score Forge Composer roadmap

## Original baseline

The initial Android checkout used `narmanb/score-forge` at `622f0b5884350ff666ba5e18b49abf36814b58e5`. The README describes an earlier release. The checked-out 0.2.55 code supports staff and piano-roll editing, tempo, meter and key maps, articulation, MIDI import and export, and WAV export.

| Existing system | Integration |
| --- | --- |
| `ScoreModels`, `ScoreTracks`, `ScoreMeasureEdits` | Use quarter-note beats, the meter map, written note values, ties and the 16-track limit. |
| `ComposerScreen`, `ScoreEditHistory` | Add a separate workspace. Apply accepted material as one multi-track history entry. |
| `ScoreProjectCodec`, `MidiImporter`, `MidiExporter` | Use existing native notes and tracks. Run project and MIDI regression fixtures on generated examples. |
| `SoundFontControls`, `SoundFontRepository`, `SoundFontEngine` | Read the currently loaded library and discover its bank/program pairs. The project model stores bank/program and the app activates one SoundFont at a time. |
| `ScorePlaybackEngine`, `ScoreForgeAudioSession` | Reuse audio rendering with isolated preview transport. Preserve the foreground service for live project playback. |
| Staff and piano-roll editors | The notation editor supports ordinary and dotted values, ties and articulation. Tuplets and independent performance offsets require broader model and rendering changes. |

Run the existing Android CI unit target against the clean checkout. Use the CI SDK versions and verified starter bank. Track the build and fixture results in [COMPOSER_TEST_RESULTS.md](COMPOSER_TEST_RESULTS.md).

The 0.2.59 integration uses upstream commit `3d7e8ca`, which adds the timestamp seek bar and selected MIDI track transfer. See [current progress](COMPOSER_PROGRESS.md).

## First vertical slice

1. Implement deterministic form, section, phrase and motif representations in a pure Kotlin engine. Derive measures through the score adapter. Generate functional or modal harmony with phrase endpoints, place melodic anchors by motif and meter, and arrange a small set of complementary roles.
2. Add bounded search for chord transitions and phrase realizations. Score distinct alternatives and refine weak phrases with stable seeded budgets. Expose metric components and uncertainty.
3. Fit chord choices and motifs to selected reference tracks. Support a new arrangement, new parts, continuation, empty measures and targeted replacement. Guard existing material at measure boundaries and apply a candidate against the score snapshot used to generate it.
4. Provide a mobile Compose workspace for setup, advanced controls, progress, cancellation, audio audition and selective acceptance. Validate preset availability from the loaded SoundFont. Keep accepted material editable and compatible with save, MIDI and undo.
5. Run automated musical and regression fixtures, compare bounded quality settings and record timing. Save representative score and MIDI examples. Report subjective listening evidence independently.

## Follow-up work

- Add section-level and instrument-level parameter overrides and improve repeated-section recognition across different tonal centers.
- Extend counterpoint, harmonic analysis and rhythmic inference using annotated context fixtures. Compare rule weights with listening tests.
- Design score-level tuplets and a versioned performance map for swing, rubato and sustain. Verify notation, native playback and exports together.
- Add stable multi-SoundFont identity to project tracks and test independent library availability across devices.
- Extend workflows for reorchestration, reharmonization, complexity transforms and seamless audio tails once their score transactions and musical criteria are specified.
