# Composer progress

## Phrase and accompaniment

The `composer/phrase-and-accompaniment` branch builds on the 0.2.59 integration. It adds paired phrase openings with distinct cadences, passing-tone and suspension recognition in a written reference, evidence-based chord changes inside measures, quieter responses in sparse arrangements, and pad common-tone ties. [Research](MUSIC_THEORY_RESEARCH.md) · [Tests](COMPOSER_TEST_RESULTS.md) · [Editable comparisons](docs/composer-examples/phrase-and-accompaniment/README.md)

## 0.2.59 baseline

The Composer integration for Score Forge 0.2.59 is on `composer/procedural-workspace-0.2.59`. It uses the upstream `duplicate-track-and-midi-ties` branch at `3d7e8ca`, which puts the elapsed time, seek slider and **Go to time** control below the editor header. The original 0.2.55 integration remains on `composer/procedural-workspace` at `61b8933`.

- Generate an arrangement or new parts, replace or fill chosen measures, or continue an existing score. Accompaniment, melody over entered chords and other arranging tasks use the same modes with a reference track and role selection.
- Choose from nine functional style profiles, twelve moods, nine form choices, custom section patterns, and eleven named scales plus custom intervals. The composer can override or infer key, lock chords, and control density, harmony, variation, expression and context fit.
- Inspect and audition up to four candidates per run. Keep generations in the workspace, discard individual candidates and accept chosen measures or parts as one undoable edit.
- Save, load, duplicate, import and export musical presets. New instrument tracks use locally enumerated SoundFont presets and the existing score save and MIDI paths.
- The integrated suite includes 13 Composer tests covering batch generation, score protection and round trips. See [test results](COMPOSER_TEST_RESULTS.md).

## Continue development

Start with [Composer design](COMPOSER_DESIGN.md), [the research notes](MUSIC_THEORY_RESEARCH.md) and [the roadmap](COMPOSER_ROADMAP.md). Reproduce the current examples using the opt-in fixture in `ProceduralComposerTest`. Android SDK and NDK versions are in the existing CI workflow.

For the next evaluation, gather listening feedback across the matched examples and add more annotated melodies in compound meters and modes. Compare candidate rankings with audition preferences before broad changes to scoring or performance timing.
