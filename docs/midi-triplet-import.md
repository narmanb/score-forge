# Eighth-note and quarter-note triplets on MIDI import

Score Forge detects groups of three eighth-note attacks in one beat and groups of three quarter-note attacks in two beats. For groups with two attacks, the importer checks both their timing and note lengths before treating the empty slot as a triplet rest. The staff draws a **3** bracket above or below the group and uses a rest of the corresponding written duration. Straight subdivisions and ordinary swing keep their existing import behavior.

Triplet slots use the existing optional field in the Score Forge note record. The written duration tells Score Forge the length of each slot. Earlier eighth-note triplets still open. Tests cover exact playback duration, project save and reopen, MIDI export and reimport, measure copy and paste, and moving a note in the staff or piano roll.

## Verified with The Landing

- The submitted MIDI imported all 858 attacks. The opening eight measures contain 23 complete triplet groups, with 69 notes recognized by the importer.
- The opening positions are 0, ⅓ and ⅔ beats. The original importer placed them at 0, ¼ and ¾ beats.
- The Score Forge project round trip preserved the note data. Exporting and reimporting MIDI kept all 858 attacks and 69 triplet notes.

To apply the expanded detection to a score imported before this update, open the original MIDI again.
