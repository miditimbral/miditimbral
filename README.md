# MidiTimbral

MidiTimbral exposes a streamlined workflow for synthesizer definition in SuperCollider by assembling reusable modules into larger patches.

Multitimbral sound generation is controlled via MIDI and supports a variety of software & hardware interfaces that conform to the MIDI standard.

#### Core features:
- Modular patch assembly with re-use of parameterized functions.
- Pre-defined routing destination for audio output triggered by each MIDI input device.
- Up to 16384 pre-defined patches per-channel, selectable via MIDI PC without stopping playback.
- Switch between monophonic or 128-note polyphonic keyboard modes per-channel, selectable via MIDI CC without stopping playback.
- 128-note monophonic history with last-note, low-note, and high-note keyboard priorities, selectable via MIDI CC without stopping playback.
- Monophonic portamento switch, selectable via MIDI CC without stopping playback.
- Hard and soft note retrigger modes to immediately silence or release sound envelopes, selectable via MIDI CC without stopping playback.
- Control patches using MIDI CC.
- Control patches using MIDI NRPN (7-bit or 14-bit for each index).

#### Other useful features:
- Automatic loading of audio files accessible via buffer playback patches.
- Patches can be shared between MidiTimbral environments.

## Integration
#### Digital Audio Workstations:
MIDI data can be routed into MidiTimbral to allow for sequencing and automation of patches from within conventional DAWs.

#### Squarp Hapax:
The Hapax serves as a good hardware solution for controlling MidiTimbral thanks to its deep sequencing and automation capabilities.

The Hapax is a 16-track MIDI sequencer, but thanks to its two-project architecture and large number of MIDI outputs can be used to control up to 32 unique MIDI channels simultaneously.

When used to control MidiTimbral, this setup becomes an incredibly flexible 32-part multitimbral synthesizer.
