# Composer design

Score Forge's Composer generates editable Android score notes locally. The generator consumes a frozen request and returns scored candidates. The editor owns the current project, auditions and undo history.

## Engine and score boundary

| File | Responsibility |
| --- | --- |
| `composition/CompositionModels.kt` | Settings, seeded search budgets, scales, instrument roles, measures, section and phrase plans, motifs, harmonic frames and scored candidates. |
| `composition/CompositionContext.kt` | Reference pitch profiles, candidate tonal centers, chord and inversion hypotheses, motif extraction, dynamics, register and density. |
| `composition/CompositionPlanner.kt` | Formal templates, recurring theme identity, energy shaping and cadence placement. |
| `composition/CompositionHarmony.kt` | Chord symbols, functional and modal vocabulary, tension targets, weighted harmonic search, borrowed colors, passing dominants and occasional relative-key modulation. |
| `composition/CompositionMelody.kt` | Modal and scale-constrained pitch search, compound-meter onsets, syncopated motifs, rests, motif transformations, ornamental motion and phrase expression. |
| `composition/CompositionArrangement.kt` | Voiced chords, bass, arpeggios, rhythmic accompaniment, pads, textures, drones, counterlines, accents and percussion. Entry and exit weights follow the form. |
| `composition/ProceduralComposer.kt` | Candidate orchestration, phrase search and revisions, musical metrics, progress and cancellation checkpoints. |
| `composition/ComposerScore.kt` | Measure mapping, declared key signatures, protected edits, stale snapshot checks, selective application and rebased audition data. |
| `ui/ComposerWorkspace.kt` | Touch-friendly settings and candidate workspace, active SoundFont picker, playback and application controls. |
| `ui/ComposerPresetStorage.kt` | Named, portable versioned presets. Project references, track IDs and device-specific SoundFont paths are session inputs. |

## Generation

1. The adapter expands a 1–160-measure range using the score's meter map. It marks editable windows per part. Declared key changes and explicit generation keys take precedence over heuristic inference. The engine uses a local pitch profile and extraction of recurring interval shapes when score context is available.
2. The planner divides the range into sections and phrases. A motif represents a sequence of scale-relative movement targets and rhythmic tendencies. Returning sections share motif identity. Paired questions and answers share an opening rhythmic idea and have different tonal goals and arrival durations. Variation can transpose, invert, fragment or reverse the shape and adjust rhythmic density.
3. Harmony fits weighted transitions to phrase cadence targets, style, context evidence and a tension curve. The beam tracks the most promising states and limits repeats according to the chord change control. Absolute chord overrides are fixed by measure. In written-melody contexts, accented and longer tones have more influence, while stepwise passing tones and prepared suspensions are considered in context. A second chord can enter on a metrical pivot with strong melodic support. Explicit chord locks and closing cadences take precedence. The independent passing-dominant rule applies to unpinned measures without reference notes or a cadence ending.
4. Melody realization considers motif direction, metrical position, chord membership, non-chord-tone resolution, pitch register, leap recovery and neighboring phrase transitions. Higher quality levels widen search and spend additional passes on weak phrases. Each part realizes compatible pitches and timings within its playable window. Accompaniment voicing favors common tones, makes room for the sounding lead, and can tie a pad across chord changes.
5. Candidate evaluation reports harmonic fit, pitch-class voice motion, motif retention, rhythmic contrast, structural cadence fit, register crowding and optional reference fit. These are heuristic measurements. The composer can compare ranked candidates by ear.

## Editor and playback

New parts can use any enumerated preset in the active SoundFont. Score Forge stores bank and program on each track. The preview uses a separate FluidSynth instance loaded from the same local SoundFont path and a transport-free instance of the existing audio engine. It warns if an explicitly assigned bank/program is unavailable. Preview rebases tempo and meter changes to its start beat. The built-in synth uses an excerpt of up to eight measures or 30 seconds to bound its PCM allocation.

Replace and fill require a target track. Continuation starts at the next measure boundary after all written events. Locks apply within the workspace session. A protected note or tie conservatively protects the affected measure or measures. Written rests count as content for fill. The transaction validates the original project snapshot, editable measures, ranges, and track capacity, then records one history entry. Project serialization and MIDI use the existing score representation and conductor maps.

Presets store musical settings, lengths, chord overrides and role ranges in a portable text format. Saving a loaded preset under another name creates a copy. Candidate sets are remembered during the workspace session and a generation can be kept while exploring new seeds.

## Limits

- The engine writes ordinary and dotted values, ties and articulation. Swing offsets, rubato curves, tuplets, and sustain-pedal generation need separate performance and notation data.
- Reference analysis reports approximate keys and chords. It uses local pitch and timing evidence and can confuse relative keys, sequential arpeggios and harmonically ambiguous lines.
- Loop form shapes the last-to-first musical transition. Audition and MIDI use the score audio engine's normal tails. Sample-accurate repeated rendering and a fixed MIDI loop endpoint require dedicated loop metadata and transport.
- The app activates one SoundFont at a time. Custom non-GM instruments use assigned pitch ranges. Percussion uses conventional kick, snare and hi-hat pitches within its configured range.
- Per-role pitch ranges and arrangement behavior are available. Per-section overrides, phrase-specific parameter automation, multi-candidate comping, and dedicated reharmonization and score-transformation tools are follow-up work.
