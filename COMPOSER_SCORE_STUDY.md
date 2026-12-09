# Score study for Composer

This pass examined seven works in classical editions, published game-music piano arrangements, and a journal's notated game-music example. Each observation is tied to a passage so it can be checked against the notation. The experiments below turn those observations into behaviors for original Score Forge music.

## Classical scores

### Mozart, Piano Sonata in A major, K. 331, first movement theme

In measures 1–8, the question and answer each have a two-measure opening and a two-measure ending. I compared the digital note events with dynamics excluded. Measures 1 and 5 match, and measures 2 and 6 match. The first phrase lands on the dominant over E in measure 4. The answer reshapes the continuation in measures 7–8 and completes its cadence on A with a written rest. An exact two-measure return can sound purposeful when the ending does the developmental work. [Sapp, digital score of the theme](https://github.com/craigsapp/mozart-piano-sonatas/blob/main/kern/sonata11-1a.krn)

Score Forge's current pairing gives the first measure a shared rhythmic and melodic target. An experiment should let a pair share the full opening idea, including its written rhythm and salient intervals, and leave the latter part elastic. A held-out original eight-bar theme can check the span of the return, different cadence functions, and the length and placement of the final rest.

### Mozart, Piano Sonata in C major, K. 545, first movement

The left hand has eight eighth-note attacks per measure in measures 1–4. The broken-chord pattern carries on across the half-measure change of harmony in measures 2–4, while the right hand uses longer notes, short decorative runs and rests. The number of accompaniment attacks, the rate of chord change and the foreground melody's pace are three distinct variables. [Sapp, digital score of the Allegro](https://github.com/craigsapp/mozart-piano-sonatas/blob/main/kern/sonata15-1.krn)

An original fixture can keep an accompaniment cell running over a chord boundary at the same pulse. Vary the chord-change rate while holding the number of attacks fixed, then vary the accompaniment pulse while holding the chord changes fixed. Render both controls against the same melody to make the difference audible.

### Satie, Gnossienne No. 1

On the opening page, low sustained notes and separated upper chord attacks give the accompaniment a recognizable weight and spacing. The lead enters after rests, uses grace notes and slurs, and at times reaches across several of the accompaniment's events. Repeated support can leave space for considerable freedom in the foreground. [Mutopia score, Knute Snortum edition](https://www.mutopiaproject.org/ftp/SatieE/Gnossienne/no_1/no_1-a4.pdf)

For the exploration style, test a sustained bass with sparse chords voiced in a separate register. Measure how much of the lead's silence remains audible in the overall arrangement, and how much harmonic movement occurs during each melodic phrase.

## Video game scores

### Nobuo Uematsu, “The Prelude,” Final Fantasy

On the publicly displayed Hal Leonard piano page, several systems keep the sixteenth-note subdivision and the upward-and-downward arpeggio shape while changing harmony and spanning multiple octaves. The figure passes between the hands. Near the bottom of the page, sustained upper notes appear over the movement. The recurring figure creates motion inside a harmony, and register and sustained tones provide development at a different pace. [Licensed piano score and preview](https://www.sheetmusicplus.com/en/product/the-prelude-from-final-fantasy-20174771.html)

Test a multi-measure register contour with a separately chosen pulse and chord duration. Keep every note playable in the assigned range. Compare the same original harmony with the arpeggio restarting at each bar versus following a longer register arc.

### Nobuo Uematsu, “To Zanarkand,” Final Fantasy X

In Jonathan Gonzalez's published piano arrangement, the preview covering measures 33 onward alternates flowing left-hand broken chords with quieter, longer support. In measures 46–57, the upper line moves between sustained notes, short gestures and occasional two-note voicings, while the accompanying texture changes beneath it. The pedal markings in this particular piano arrangement are evidence about that arrangement's phrasing. [Piano arrangement and preview](https://www.sheetmusicplus.com/en/product/to-zanarkand-final-fantasy-x-23607292.html)

Build one original melody-and-chords fixture where a held note can carry a change of texture. Compare adding a supporting voice or thinning the accompaniment with changing the harmony under the same phrase. Keep notation-level voicing separate from a future playback-pedal feature.

### Koji Kondo, “Serenade of Water,” The Legend of Zelda: Ocarina of Time

I examined Example 6 on printed page 37 of Nicholas Gervais's article. In its piano transcription, the opening two-measure melodic idea repeats, and the low D stays present through changes in the upper harmony. The final approach has smooth local voice motion and arrives on a major tonic after the modal opening. Gervais interprets the opening as Dorian and discusses the weaker cadential function. [Gervais, *Harmonic Language in The Legend of Zelda: Ocarina of Time*, Examples 6–7](https://ojs.lib.uwo.ca/index.php/notabene/article/download/6599/5323)

Test a bass pedal independently of the upper chords, then check whether individual voices can signal arrival without requiring the standard dominant-to-tonic approach. Use original modal themes in multiple keys and meters so the test does not encode the game's progression.

### Lena Raine, “First Steps,” Celeste

Trevor Alan Gomes's published piano arrangement begins with a repeated upper figure and a silent lower staff in measures 1–4. The lower figure enters at measure 5. Around measure 9, the upper part takes on a more sustained, expressive melody while the lower pulse continues. Later, the repeated motion shifts register again, and measures 41–49 use a quiet passage and crescendo into thicker voicing. The score shows how handing a pulse between layers can organize a transition. [Materia Editions piano arrangement and preview](https://www.sheetmusicplus.com/en/product/first-steps-celeste-piano-collections-21147306.html)

Test entry and release of parts on an independent arrangement timeline. Hold the same original harmonic plan while changing which part carries the repeating rhythm, how many parts sound, and where each sits in register.

## Order of experiments

1. Extend question and answer to carry a longer opening idea and compose two distinct endings. Check how much of the opening is heard again, how each cadence resolves, and where the phrase breathes.
2. Let bass pedals, arpeggio motion and chord changes run on independent timelines. Use held-bass and moving-bass fixtures, with manual chord locks still authoritative.
3. Compare texture changes with harmonic changes using level-matched audio. Keep melody and chords fixed for the texture comparison. Use original test music in each style, alongside listening feedback on the rendered candidates.

The game references above are published arrangements or analytical transcriptions and provide evidence about the passages shown. The actual in-game timing, synth envelopes, loop points and interactive transitions would require separate study of the game audio and its playback context.

## Follow-up score supplied by the user

### Nobuo Uematsu, “J-E-N-O-V-A,” Final Fantasy VII

I read all three PDF pages, covering measures 1–58 of Commander6's piano arrangement, and checked the notation against the supplied Standard MIDI File. The PDF marks Presto at quarter note = 180 and shows optional chord voicings at several attacks. The MIDI has one sounding piano track and a separate metadata track. The `.mus` starts with the Finale Enigma binary signature. The musical data comparisons use the PDF and MIDI.

- **Measures 1–12.** Four measures establish a repeating upper figure with the lower staff resting. The same opening pitch and eighth-note placement recur across those four measures in the MIDI. At measure 5, the low register takes over the eighth-note motion and the upper register alternates sustained chords, brief tremolo figures and rests. The score's tremolo shorthand appears in the MIDI as extra attacks.
- **Measures 13–44.** A long-lined melody sits above the continuing lower pulse, with written ties and rests. The PDF and MIDI agree on key-signature changes at measures 21, 29 and 37. The lower register fills the eight eighth-note slots of every measure from 5 through 56, including those boundaries.
- **Measures 45–58.** The bass reduces to one repeated pitch for measures 45–52. The MIDI contains 64 equal-pitch bass attacks in this span. After that, a moving bass and descending upper figures restore more activity before the closing attacks.

The arrangement gains and releases energy through register, note length and which part carries the movement. In an original Score Forge experiment, keep an underlying pulse in place through melodic rests and changes in harmony. Then compare a moving bass and a repeated pedal in otherwise identical sections. Measure distinct bass pitches and attack regularity separately. For a sustained upper voice, count both sounding time and new attacks so ties are represented in the texture measurement.
