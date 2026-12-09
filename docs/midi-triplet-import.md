# Eighth-note triplets on MIDI import

Score Forge recognizes complete eighth-note triplet groups when three attacks in the same track and channel fit thirds of a beat substantially better than the straight grid. Each recognized note occupies a third of a quarter-note beat. The staff groups the written eighth notes under a bracket marked **3**. Straight subdivisions and two-note swing figures keep their existing import behavior.

Triplet slots are written as an optional field in the Score Forge note record. Older projects still open, and newly imported triplets survive save and reopen, measure copy and paste, MIDI export and reimport. The staff and piano-roll editors move imported triplet notes in thirds of a beat.

## Verified with The Landing

- The submitted MIDI imported all 858 attacks. Its first eight measures contain 23 complete groups in the PDF and 69 recognized triplet notes in the imported score.
- The opening positions in the importer are 0, ⅓ and ⅔ beats. The original importer placed them at 0, ¼ and ¾ beats.
- Score Forge project round trip preserves the note data. Exporting and reimporting MIDI keeps all 858 attacks and 69 triplet notes.
- The Android debug build and all 274 unit tests passed. The tests exercise mixed voices, swing, straight sixteenths, compound meter, overlap detection, edit placement and persisted timing. Interactive Android display and listening remain to be checked.

To hear the updated timing from an older import, import the original MIDI again. Earlier Score Forge projects retain the written timing they were saved with. The importer currently detects complete groups of three written eighths. General tuplet entry and other tuplet ratios are separate notation features.
