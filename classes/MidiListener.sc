/*
Responds to incomming MIDI events.
*/
MidiListener {

	/* Constructor parameters */
	var deviceName, clockSource, outBus, verbose;

	/* Instance variables */
	var deviceUid, clockDeviceUid;

	var notes;
	//var noteHistory; // Stores the order of notes being triggered
	// This is implemented as a stack that we push into @ noteOn and pop out @ noteOff.

	var retriggerBehavior;

	var monoPortamentoEnabled;
	var monoPriority;
	var monoNoteOnHistoryCounter;
	var monoNoteOnHistory;
	var monoKey;

	// MIDI touch values
	var touch, touchParams;
	// touchParams can be deprecated, as we only map a single "\touch" parameter.

	// MIDI CC values
	// ccParams can be deprecated, as we only map a single "\cc###" NamedControl to each cc number.
	var cc, ccParams; // Change to using 2D arrays for indexing by MIDI [channel][note] -> Already done?

	// MIDI NRPN values
	// nrpnParams can be deprecated, as we only map a single "\nrpn#####" NamedControl to each NRPN.
	var nrpnBank, nrpnSubBank, nrpnCoarseValue, nrpnFineValue, nrpnParams;

	// Bank and sub-bank selections for MIDI Program Change
	// Update to more verbose variable names:
	// var programBank, programSubBank
	var msb, lsb;

	var patchDb;

	// Currently loaded patches from patchDb
	var devicePatches;

	// Tempo follower
	var timingResolution;
	var pulseCount, lastPulseTime, timeDeltaBuffer;
	var <tempo; // BPM

	// Constructor. Note that the SuperCollider uses channel numbers 0-15 while most other MIDI devices use channel numbers 1-16.
	*new { |deviceName, clockSource = nil, outBus = 0, verbose = false|
		^super.newCopyArgs(deviceName, clockSource, outBus, verbose).init()
	}

	init {
		MIDIClient.init;
		MIDIIn.connectAll;
		//MIDIFunc.trace(true);

		/*
		MIDIClient.sources.do { |src, i|
		//MIDIIn.connect(i, src);
		(i.asString ++ " - " ++ src.uid.asString ++ " - " ++ src.device ++ " - " ++ src.name).postln;
		};
		*/

		// Set the MIDI device UID using the supplied device name
		deviceUid = MIDIClient.sources.detect { |endPoint|
			// endPoint.device.containsi(deviceName)
			endPoint.device == deviceName
		}.uid;

		// Set the MIDI device UID for the clock source using the supplied device name
		if (clockSource.notNil, {
			clockDeviceUid = MIDIClient.sources.detect { |endPoint|
				// endPoint.device.containsi(clockSource)
				endPoint.device == clockSource
			}.uid;
		}, {
			clockDeviceUid = deviceUid;
		});

		// Connect the MIDI device UID.
		// For some reason this causes any existing connections to be overwritten/ not respond to input, despite connecting without errors...
		// MIDIIn.connect(deviceUid, MIDIClient.sources.at(deviceUid));

		// Unfold these into a 16 x 128 matrix for channel addressing
		notes = Array.fillND([16, 128]); // Represents all 16 MIDI channels * 128 MIDI notes, initialized to nil. Each index is populated by a Synth instance when a note is triggered. -> Eventually each index can contain an array so that  same-note polyphony is possible!

		retriggerBehavior = Array.fill(16, { 0 }); // Represents all 16 MIDI channels, initialized to 0. Each index is populated by the polyphonic note retrigger behavior.

		monoPortamentoEnabled = Array.fill(16, { 0 }); // Represents all 16 MIDI channels, initialized to 0. Each index is populated by the monophonic protamento state.

		monoPriority = Array.fill(16, { 0 }); // Represents all 16 MIDI channels, initialized to 0. Each index is populated by the monophonic note priority selection which defines the behavior for closing the envelope gate for monophonic playback.

		monoNoteOnHistoryCounter = Array.fill(16, { 0 }); // Represents all 16 MIDI channels, initialized to 0. Supports a maximum signed integer value of 2147483647, and resets to 0 when there are no notes in the history.

		monoNoteOnHistory = Array.fillND([16, 128]); // Represents all 16 MIDI channels, initialized to an empty array. Each channel index is populated by a list containing all MIDI note numbers with their last-set [velocity, order].

		monoKey = nil;

		// touch and touchParams can be combined into a structure grouping the value and associated controls: Array.fill(16, { [0, []] });

		touch = Array.fill(16, { nil }); // Represents all 16 MIDI channels, initialized to nil.

		touchParams = Array.fill(16, { [] }); // Represents all 16 MIDI channels, initialized to an empty array. Each index is populated by an array of Synth controls that receive the MIDI channel's touch value.

		// cc and ccParams can be combined into a structure grouping the value and associated controls: Array.fillND([16, 128], { [0, []] });

		cc = Array.fillND([16, 128], { nil }); // Represents all 16 MIDI channels * 128 MIDI CC numbers, initialized to nil. Each index is populated by the latest value for the specific MIDI CC number.
		ccParams = Array.fillND([16, 128], { [] }); // Represents all 16 MIDI channels * 128 MIDI CC numbers, initialized to an empty array. Each index is populated by an array of Synth controls that receive the MIDI CC's value.
		// Moving forward this only performs a 1:1 mapping of CC number to CC control.

		nrpnBank = Array.fill(16, { 0 }); // Should really be starting with these valuses = nil
		nrpnSubBank = Array.fill(16, { 0 }); // Should really be starting with these valuses = nil
		nrpnCoarseValue = Array.fillND([16, 128, 128], { nil });
		nrpnFineValue = Array.fillND([16, 128, 128], { nil });
		nrpnParams = Array.fillND([16, 128 * 128], { [] }); // Change to a 3D array of [channel][bank][subBank]

		msb = Array.fill(16, { nil }); // Currently selected bank for each MIDI channel. Initialized to nil. -> Initialize to 0 (or some Synth that outputs silence, to prevent errors when indexing a patch that isn't used)?
		lsb = Array.fill(16, { nil }); // Currently selected sub-bank for each MIDI channel. Initialized to nil. -> Initialize to 0 (or some Synth that outputs silence, to prevent errors when indexing a patch that isn't used)?

		devicePatches = Array.fill(16, { [nil, []] }); // Currently selected patch from the pre-selected bank+sub-bank for each MIDI channel along with the associated default parameters passed in via the patchDB, initialized to nil and an empty array. -> Initialize to 0 (or some Synth that outputs silence, to prevent errors when indexing a patch that isn't used)?

		// Setup the tempo follower
		timingResolution = 24; // Assumes the MIDI standard of 24 PPQN
		pulseCount = 0;
		lastPulseTime = Main.elapsedTime;
		tempo = 120;
		timeDeltaBuffer = Array.fill(timingResolution, { (60/tempo)/timingResolution }); // Matches the tempo default

		// Register some universal MIDI events
		this.registerMidiStart(verbose);
		this.registerMidiStop(verbose);
		this.registerMidiClock(verbose); // Move this to the MIDI clock follower!

		// Register some channel-specific MIDI events
		16.do { arg deviceChannel;
			var reservedCCSymbols = this.getReservedCCSymbols();
			var reservedNrpnSymbols = this.getReservedNrpnSymbols();

			this.registerMidiNoteOn(deviceChannel, verbose);
			this.registerMidiNoteOff(deviceChannel, verbose);

			this.registerMidiPC(deviceChannel, verbose);
			this.registerMidiTouch(deviceChannel, [\touch], verbose); // Should this be reset when we load a new patch on a MIDI channel? I think yes, along with all other MIDI CC.

			this.registerMidiMonoPortamentoEnabled(deviceChannel, verbose);
			this.registerMidiMonoPriority(deviceChannel, verbose);
			this.registerMidiretriggerBehavior(deviceChannel, verbose);

			// Register all MIDI CC symbols for use as NamedControls in patches, ignoring any in the reserved list.
			128.do { arg index;
				var ccIndexSymbol = ("cc" ++ index).asSymbol;

				if (reservedCCSymbols.includes(ccIndexSymbol) == false) {
					this.registerMidiCC(deviceChannel, index, [ccIndexSymbol], verbose);
				};
			};

			// Register the MIDI NRPN event handlers
			this.registerMidiNrpn(deviceChannel, verbose);

			// Add all MIDI NRPN symbols for use as NamedControls in patches.
			(128*128).do { arg index;
				//128.do { arg index; // Only register 128 NRPN symbols.
				var nrpnIndexSymbol = ("nrpn" ++ index).asSymbol;

				if (reservedNrpnSymbols.includes(nrpnIndexSymbol) == false) {
					// Append to the list of synth parameters controlled by this NRPN
					nrpnParams[deviceChannel][index] = nrpnParams[deviceChannel][index] ++ [nrpnIndexSymbol];

					if (verbose == true) {
						//("Adding MIDI NRPN param: " ++ index ++ "->" ++ nrpnIndexSymbol).postln;
					};
				};
			};
		};
	}

	// ----------------------------------------------------------------
	/* Standard MIDI messages */

	// Responds to MIDI start messages
	registerMidiStart { |verbose = false|

		MIDIdef.start(deviceName ++ "Start", {
			// Reset counters for the clock follower in an attempt to align the pulses with the beat.
			pulseCount = 0;

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", message: start").postln;
			};
		}, srcID: clockDeviceUid)
	}

	// Responds to MIDI stop messages
	registerMidiStop { |verbose = false|

		MIDIdef.stop(deviceName ++ "Stop", {
			// Close the gate used to hold the envelope open if applicable, for every note on all channels.
			16.do { arg deviceChannel;
				128.do { arg note;
					if (notes[deviceChannel][note].isPlaying) {
						//notes[deviceChannel][note].closeGate; // This seems to revert to the first note on when mono portamento is off...
						notes[deviceChannel][note].free;
					};
				};

				// Reset the note history
				monoNoteOnHistoryCounter[deviceChannel] = 0;
				monoNoteOnHistory[deviceChannel] = Array.fill(128, { nil });
			};

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", message: stop").postln;
			};
		}, srcID: clockDeviceUid);

		// Register the MIDI "all notes off" message using CC 123
		16.do { arg deviceChannel;

			MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "All Notes Off (CC123)", { |val, num, chan, src|
				// Close the gate used to hold the envelope open if applicable, for every note on the current channel index.
				128.do { arg note;
					if (notes[deviceChannel][note].isPlaying) {
						notes[deviceChannel][note].closeGate;
					};
				};

				// Reset the note history
				monoNoteOnHistoryCounter[deviceChannel] = 0;
				monoNoteOnHistory[deviceChannel] = Array.fill(128, { nil });

				if (verbose == true) {
					("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: All Notes Off (CC123)").postln;
				};
			}, ccNum: 123, chan: deviceChannel, srcID: clockDeviceUid);
		};

		// Register the MIDI "all sound off" message using CC 120
		16.do { arg deviceChannel;

			MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "All Sound Off (CC120)", { |val, num, chan, src|
				// Free all synth nodes on all servers. No better way of handling this per. channel & MIDI device or per. server yet.
				Server.freeAll; // Could also use Server.hardFreeAll;

				// Reset the note history
				monoNoteOnHistoryCounter[deviceChannel] = 0;
				monoNoteOnHistory[deviceChannel] = Array.fill(128, { nil });

				if (verbose == true) {
					("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: All Sound Off (CC120)").postln;
				};
			}, ccNum: 120, chan: deviceChannel, srcID: clockDeviceUid);
		}
	}

	// Responds to MIDI clock pulses
	registerMidiClock { |verbose = false|

		MIDIdef.midiClock(deviceName ++ "<-" ++ clockSource ++ "Clock", {
			var now, delta, avgDelta, timeDeltaBufferIndex;

			now = Main.elapsedTime;
			delta = now - lastPulseTime;
			lastPulseTime = now;
			timeDeltaBufferIndex = pulseCount % timingResolution;

			timeDeltaBuffer[timeDeltaBufferIndex] = delta;

			// Update the TempoClock speed periodically
			if(pulseCount % (timingResolution / 4) == 0) {

				avgDelta = timeDeltaBuffer.mean;

				// if(avgDelta > 0) { // Can't be going backwards in time...
				tempo = 60 / (avgDelta * timingResolution);

				// Limit extreme values. Currently bounded by the HAPAX tempo range (is this really needed?)
				if(tempo >= 1 && tempo <= 280) {
					// Update SuperCollider's default TempoClock
					// Is this needed? There should be a better way to handle setting this in a single location.
					// TempoClock.default.tempo = tempo / 60; // Set as a multiple of 60BPM

					// Update the tempo parameter in each Synth node that cares to use it
					notes.do { |note|
						if (note.isPlaying, { // Used to use .notNil
							note.setTempo(tempo); // This seems to round in the synths for some reason. Can we set the precision?
						});
					};

					// Somewhat annoying, need a better way to print the tempo without flooding the Post window.
					if (verbose == true) {
						//("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", message: " ++ tempo ++ " bpm").postln;
					}
				};
				// };
			};

			pulseCount = pulseCount + 1;
		}, srcID: clockDeviceUid)
	}

	// Register the MIDI noteOn action
	registerMidiNoteOn { |deviceChannel, verbose = false|
		var noteOnEvent = deviceName ++ "Ch" ++ deviceChannel ++ "On";

		if (verbose == true) {
			("Registering MIDI noteOn event: " ++ noteOnEvent).postln;
		};

		MIDIdef.noteOn(noteOnEvent, { |val, num, chan, src|
			var channel = chan;
			var key = num;
			var velocity = val;
			var nodeIndex = num;
			var mono = false;

			switch(monoPriority[channel])
			{ 4 } {	mono = true	}
			{ 3 } {	mono = true	}
			{ 2 } {	mono = true	}
			{ 1 } {	mono = true	}
			{ mono = false };

			if (mono == true, {
				// Always create the Synth Node in index 0 of the MIDI note array
				nodeIndex = 0;

				// Force the noteOff of a playing monophonic Synth Node according to the portamento setting and retrigger behavior
				//if (notes[channel][nodeIndex].isPlaying, {

				if (devicePatches[channel].notNil) {
					// Add the note to the trigger history
					monoNoteOnHistory[channel][key] = [velocity, monoNoteOnHistoryCounter[channel]];
					monoNoteOnHistoryCounter[channel] = monoNoteOnHistoryCounter[channel] + 1;
				};

				switch(monoPriority[channel])
				{ 4 } {
					// Iterate through the list and update to the highest note
					monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
						if (historicalNote != nil) {
							key = noteIndex;
							velocity = historicalNote[0];
						};
					};
				}
				{ 3 } {
					// Iterate through the list and update to the lowest note
					monoNoteOnHistory[channel].reverseDo { arg historicalNote, noteIndex;
						if (historicalNote != nil) {
							key = 127 - noteIndex;
							velocity = historicalNote[0];
						};
					};
				}
				{ 2 } {
					// Update to the latest note (i.e. key = num)
				}
				{ 1 } {
					// Update to the earliest note
					var lowestHistoryValue = 2147483647;

					monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
						if (historicalNote != nil) {
							if (historicalNote[1] <= lowestHistoryValue) {
								lowestHistoryValue = historicalNote[1];
								key = noteIndex;
								velocity = historicalNote[0];
							};
						};
					};
				}
				{
					// Update to the latest note (i.e. key = num)
				};

				// If the new note will not replace the playing note (e.g. in low-note and high-note priorities) and the portamento is off, we should NOT retrigger the envelope. -> Essentially "ignore" the note until it gets priority. Need to know the key and velocity of the currently playing note.



				if (monoNoteOnHistoryCounter[channel] > 1, { // More than one note in the history, update the playing Synth Node to the correct one.

					// Only update the playing Synth Node if we send it a new key that will update the sound immediately according to the note priority.
					if (num == key) {
						monoKey = key;

						switch(monoPortamentoEnabled[channel])
						{ 0 } {
							switch(retriggerBehavior[channel])
							{ 1 } {
								//if (notes[channel][nodeIndex].isPlaying) {
									notes[channel][nodeIndex].free; // Forcefully remove the Synth Node from the server to silence it
								//};

								if (devicePatches[channel].notNil) {
									notes[channel][nodeIndex] = this.newSynthNode(channel, key, velocity, verbose);
								};
							}
							{
								//if (notes[channel][nodeIndex].isPlaying) {
									notes[channel][nodeIndex].closeGate; // Allow the Synth Node to naturally finish the Patch's envelope
								//};

								if (devicePatches[channel].notNil) {
									notes[channel][nodeIndex] = this.newSynthNode(channel, key, velocity, verbose);
								};
							};
						}
						{
							// Update the key and velocity for the running Synth Node
							if (notes[channel][nodeIndex].isPlaying) {
								notes[channel][nodeIndex].setKey(this.normalize(key));
								notes[channel][nodeIndex].setVelocity(this.normalize(velocity));
							};

							//}); // Allow the playing Synth Node to continue its envelope uninterruped
						};
					};
				}, { // First note played in the history, create a new Synth Node.
					monoKey = key;

					if (devicePatches[channel].notNil) {
						notes[channel][nodeIndex] = this.newSynthNode(channel, key, velocity, verbose);
					};
				});
			}, {
				// Controls how forcefully to silence a Synth Node already playing on the specified key in polyphonic mode. The following modes still apply if the gate has already been closed but the Synth Node is still creating sound.
				// Can expand on this idea to control cross-channel silencing on trigger or release from one channel to many. Simple example is silencing an open-hat on one channel by triggering a closed-hat on another channel!
				//if (notes[channel][nodeIndex].isPlaying) {
					switch(retriggerBehavior[channel])
					{ 1 } {
						notes[channel][nodeIndex].free // Forcefully remove the Synth Node from the server to silence it
					}
					{
						notes[channel][nodeIndex].closeGate // Allow the Synth Node to naturally finish the Patch's envelope
					};
				//};

				if (devicePatches[channel].notNil) {
					notes[channel][nodeIndex] = this.newSynthNode(channel, key, velocity, verbose);
				};
			});

			monoNoteOnHistory[channel].postln;

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: noteOn " ++ num).postln;
			};
		}, chan: deviceChannel, srcID: deviceUid);
	}

	// Register the MIDI noteOff action
	registerMidiNoteOff { |deviceChannel, verbose = false|
		var noteOffEvent = deviceName ++ "Ch" ++ deviceChannel ++ "Off";

		if (verbose == true) {
			("Registering MIDI noteOff event: " ++ noteOffEvent).postln;
		};

		MIDIdef.noteOff(noteOffEvent, { |val, num, chan, src|
			var channel = chan;
			var key = nil;
			var velocity = nil;
			var nodeIndex = num;
			var mono = false;

			switch(monoPriority[channel])
			{ 4 } {	mono = true }
			{ 3 } {	mono = true	}
			{ 2 } {	mono = true }
			{ 1 } {	mono = true	}
			{ mono = false };

			//if (notes[channel][nodeIndex].isPlaying) {
				if (mono == true, {

				nodeIndex = 0;

				monoNoteOnHistory[channel][num] = nil; // Clear the note from the history when it's released

					// If there are still keys in the history, update to the new one with/ without portamento
					switch(monoPriority[channel])
					{ 4 } {
						// Iterate through the list and update to the highest note
						monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								key = noteIndex;
								velocity = historicalNote[0];
							};
						};
					}
					{ 3 } {
						// Iterate through the list and update to the lowest note
						monoNoteOnHistory[channel].reverseDo { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								key = 127 - noteIndex;
								velocity = historicalNote[0];
							};
						};
					}
					{ 2 } {
						// Update to the latest note
						var highestHistoryValue = 0;

						monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								if (historicalNote[1] >= highestHistoryValue) {
									highestHistoryValue = historicalNote[1];
									key = noteIndex;
									velocity = historicalNote[0];
								};
							};
						};
					}
					{ 1 } {
						// Update to the earliest note
						var lowestHistoryValue = 2147483647;

						monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								if (historicalNote[1] <= lowestHistoryValue) {
									lowestHistoryValue = historicalNote[1];
									key = noteIndex;
									velocity = historicalNote[0];
								};
							};
						};
					}
					{
						// Update to the latest note
						var highestHistoryValue = 0;

						monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								if (historicalNote[1] >= highestHistoryValue) {
									highestHistoryValue = historicalNote[1];
									key = noteIndex;
									velocity = historicalNote[0];
								};
							};
						};
					};

				// If the note off is not the currently playing key and velocity, ignore it. We shouldn't retrigger the envelope or change portamento key and velocity!

				if ((key != nil) && (velocity != nil), {
					key.postln;
					monoKey.postln;
					if (key != monoKey) { // Only affect the Synth Node if the note off causes a change to a new key according to the note priority.
						monoKey = key;

						switch(monoPortamentoEnabled[channel])
						{ 0 } {
							switch(retriggerBehavior[channel])
							{ 1 } {
								//if (notes[channel][nodeIndex].isPlaying) {
									notes[channel][nodeIndex].free; // Forcefully remove the Synth Node from the server to silence it
								//};
							}
							{
								//if (notes[channel][nodeIndex].isPlaying) {
									notes[channel][nodeIndex].closeGate; // Allow the Synth Node to naturally finish the Patch's envelope
								//};
							};

							// Create a new Synth Node
							if (devicePatches[channel].notNil) {
								notes[channel][nodeIndex] = this.newSynthNode(channel, key, velocity, verbose);
							};
						}
						{
							// Update the key and velocity for the running Synth Node
							if (notes[channel][nodeIndex].isPlaying) {
								notes[channel][nodeIndex].setKey(this.normalize(key));
								notes[channel][nodeIndex].setVelocity(this.normalize(velocity));
							};
						};
					};
					}, {
						// No notes left in the history, close the gate used to hold the monophonic envelope open
						//if (notes[channel][nodeIndex].isPlaying) {
							notes[channel][nodeIndex].closeGate;
						//};

						// Reset the note history counter
						monoNoteOnHistoryCounter[channel] = 0;
						monoNoteOnHistory[channel] = Array.fill(128, { nil });
					});
				}, {
					// Close the gate used to hold the polyphonic envelope open
					//if (notes[channel][nodeIndex].isPlaying) {
						notes[channel][nodeIndex].closeGate;
					//};
				});
			//};

			monoNoteOnHistory[channel].postln;

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: noteOff " ++ num).postln;
			};
		}, chan: deviceChannel, srcID: deviceUid)
	}

	// This passes a MIDI (after)touch value into Synth controls for the currently running Synths on the specified MIDI channel. In this context, that maps to Synths who are still producing sound and therefore continue to exist in the server's node tree. It's up to the Synth to take the value which is pre-scaled [0,1] and use it accordingly.
	// Note that this should onle ever be called for the "\touch" patch parameter moving forward.
	registerMidiTouch { |deviceChannel, patchParams = #[], verbose = false|
		if (verbose == true) {
			("Registering MIDI Touch: channel " ++ deviceChannel ++ "->" ++ patchParams).postln;
		};

		// Append to the list of Synth controls that respond to MIDI touch
		touchParams[deviceChannel] = touchParams[deviceChannel] ++ patchParams;

		MIDIdef.touch(deviceName ++ "Ch" ++ deviceChannel ++ "Touch", { |val chan, src|
			// Store the touch value. All MIDI notes on a channel share the same MIDI touch parameter ("monotouch"). Note: the HAPAX doesn't support "polytouch" :(
			touch[chan] = val;

			// Iterate through each Synth control that responds to MIDI touch
			touchParams[chan].do { |param|
				// Set the touch value for every note with a playing Synth
				notes[chan][(0..127)].do { |note|
					if (note.isPlaying) { // Used to use .notNil
						note.setTouch(touch[chan] / 127); // Convert from MIDI CC [0,127]->[0,1]
					};
				};

				if (verbose == true) {
					//("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: Touch " ++ "value: " ++ param ++ "=" ++ touch[index]).postln; // This spams the post window. Need a better way to view the verbose output. To be useful, need to see the change over time.
				};
			};
		}, chan: deviceChannel, srcID: deviceUid)
	}

	// Responds to MIDI CC65 for setting monophonic portamento off/on.
	// 0 = retrigger the envelope (retrigger behavior defined by CC127)
	// 1 = continue the existing envelope and only update key and velocity
	registerMidiMonoPortamentoEnabled { |deviceChannel, verbose = false|
		if (verbose == true) {
			("Registering MIDI cc: 65->Monophonic Portamento Enabled").postln;
		};

		// Register MIDI CC action.
		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "CC65", { |val, num, chan, src|

			// Store the CC value
			// cc[chan][num] = val;
			monoPortamentoEnabled[deviceChannel] = val;

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: cc65 monophonic portamento enabled=" ++ monoPortamentoEnabled[deviceChannel]).postln;
			};
		}, ccNum: 65, chan: deviceChannel, srcID: deviceUid)
	}

	// Responds to MIDI CC126 for setting the monophonic note priority.
	// 4 = high note priority (highest note controls the envelope gate)
	// 3 = low note priority (lowest note controls the envelope gate)
	// 2 = last note priority (last note triggered controls envelope gate)
	// 1 = first note priority (first note triggered from silence controls the envelope gate)
	// 0 = disabled (ie. Polyphony)
	registerMidiMonoPriority { |deviceChannel, verbose = false|
		if (verbose == true) {
			("Registering MIDI cc: 126->Monophonic Note Priority").postln;
		};

		// Register MIDI CC action.
		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "CC126", { |val, num, chan, src|
			var channel = chan;
			var key = nil;
			var velocity = nil;
			var nodeIndex = 0;
			var mono = false;

			// Store the CC value
			// cc[chan][num] = val;
			monoPriority[deviceChannel] = val;

			switch(monoPriority[channel])
			{ 4 } {	mono = true }
			{ 3 } {	mono = true	}
			{ 2 } {	mono = true }
			{ 1 } {	mono = true	}
			{ mono = false };

			if (mono == true, {
				if (notes[channel][nodeIndex].isPlaying) {

					// If there are still keys in the history, update to the new one with/ without portamento
					switch(monoPriority[channel])
					{ 4 } {
						// Iterate through the list and update to the highest note
						monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								key = noteIndex;
								velocity = historicalNote[0];
							};
						};
					}
					{ 3 } {
						// Iterate through the list and update to the lowest note
						monoNoteOnHistory[channel].reverseDo { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								key = 127 - noteIndex;
								velocity = historicalNote[0];
							};
						};
					}
					{ 2 } {
						// Update to the latest note
						var highestHistoryValue = 0;

						monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								if (historicalNote[1] >= highestHistoryValue) {
									highestHistoryValue = historicalNote[1];
									key = noteIndex;
									velocity = historicalNote[0];
								};
							};
						};
					}
					{ 1 } {
						// Update to the earliest note
						var lowestHistoryValue = 2147483647;

						monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								if (historicalNote[1] <= lowestHistoryValue) {
									lowestHistoryValue = historicalNote[1];
									key = noteIndex;
									velocity = historicalNote[0];
								};
							};
						};
					}
					{
						// Update to the latest note
						var highestHistoryValue = 0;

						monoNoteOnHistory[channel].do { arg historicalNote, noteIndex;
							if (historicalNote != nil) {
								if (historicalNote[1] >= highestHistoryValue) {
									highestHistoryValue = historicalNote[1];
									key = noteIndex;
									velocity = historicalNote[0];
								};
							};
						};
					};

					if ((key != nil) && (velocity != nil), {
						switch(monoPortamentoEnabled[channel])
						{ 0 } {
							switch(retriggerBehavior[channel])
							{ 1 } {
								notes[channel][nodeIndex].free; // Forcefully remove the Synth Node from the server to silence it
							}
							{
								if (notes[channel][nodeIndex].isPlaying) {
									notes[channel][nodeIndex].closeGate; // Allow the Synth Node to naturally finish the Patch's envelope
								};
							};

							// Create a new Synth Node
							notes[channel][nodeIndex] = this.newSynthNode(channel, key, velocity, verbose);
						}
						{
							// Update the key and velocity for the running Synth Node
							notes[channel][nodeIndex].setKey(this.normalize(key));
							notes[channel][nodeIndex].setVelocity(this.normalize(velocity));
						};
					}, {
						// Reset the note history counter when there's no notes left in the history.
						monoNoteOnHistoryCounter[channel] = 0;
						monoNoteOnHistory[channel] = Array.fill(128, { nil });
					});
				};
			}, {
				// Reset the note history if we switch back to polyphonic mode
				monoNoteOnHistoryCounter[channel] = 0;
				monoNoteOnHistory[channel] = Array.fill(128, { nil });
			});

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: cc126 monophonic note priority=" ++ monoPriority[deviceChannel]).postln;
			};
		}, ccNum: 126, chan: deviceChannel, srcID: deviceUid)
	}

		// Responds to MIDI CC127 for setting the polyphonic behavior for silencing an already playing key if re-triggered.
	// Change this to a different CC and give it a more universal name, as it also applies to monophonic playback when portamento is disabled!
	// 0 = close the envelope's gate
	// 1 = force the envelope to silence
	registerMidiretriggerBehavior { |deviceChannel, verbose = false|
		if (verbose == true) {
			("Registering MIDI cc: 127->Polyphonic Retrigger Behavior").postln;
		};

		// Register MIDI CC action.
		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "CC127", { |val, num, chan, src|

			// Store the CC value
			// cc[chan][num] = val;
			retriggerBehavior[deviceChannel] = val;

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: cc127 polyphonic retrigger behavior=" ++ retriggerBehavior[deviceChannel]).postln;
			};
		}, ccNum: 127, chan: deviceChannel, srcID: deviceUid)
	}

	// This passes a midi CC value into a synth parameter for the currently running synth on the specified midi channel. In this context, that maps to synths who have triggered the note on but not yet note off (ie. are actively playing). It's up to the synth to take the value as [0,1] and use it accordingly.
	// Responds to MIDI control change messages
	registerMidiCC { |deviceChannel, ccNum, patchParams = #[], verbose = false|
		if (verbose == true) {
			//("Registering MIDI cc: " ++ ccNum ++ "->" ++ patchParams).postln;
		};

		// Append to the list of synth parameters controlled by this CC number
		ccParams[deviceChannel][ccNum] = ccParams[deviceChannel][ccNum] ++ patchParams;

		// Keep an additional list of which CC numbers are registered to minimize the looping required when checking all of them?

		// Register MIDI CC action. Send the CC value to each Synth control when the CC value changes
		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "CC" ++ ccNum, { |val, num, chan, src|

			// Store the CC value
			cc[chan][num] = val;

			// Iterate through each Synth control that responds to the MIDI CC number
			ccParams[chan][num].do { |param|
				// Set the CC value for every note with a playing Synth
				notes[chan][(0..127)].do { |note|
					if (note.isPlaying) { // Used to use .notNil
						note.setCC(num, cc[chan][num] / 127); // Convert from MIDI CC [0,127]->[0,1]
					};
				};

				if (verbose == true) {
					("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: cc " ++ "value: " ++ param ++ "=" ++ cc[chan][num]).postln;
				};
			};
		}, ccNum: ccNum, chan: deviceChannel, srcID: deviceUid)
	}

	// Respond to MIDI Non-Registred Parameter Number (NRPN) messages.
	// Allows for control of an expanded set of 16384 control parameters accessed via bank/sub-bank selection.
	// Control parameters have the option for 7-bit or 14-bit precision with a maximum resolution of 16384 unique values.
	// Control parameters are assigned to NamedControls accessible by patches with a fixed range of [0,1] regardless of the precision.
	// Note: MIDI throughput of ?kbps becomes the limitation for how many NRPNs can be utilized on a single channel/device.
	// Set the bank (MSB)
	// Set the sub-bank (LSB)
	// Set the coarse value
	// Set the fine value
	// nrpn[channel][bank][subBank] = ((coarse * 128) + fine) / 16383

	registerMidiNrpn { |deviceChannel, verbose = false|
		if (verbose == true) {
			//("Registering MIDI NRPN").postln;
		};

		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "NRPN MSB (CC99)", { |val, num, chan, src|
			nrpnBank[deviceChannel] = val; // Store the bank selection.

			if (verbose == true) {
				//("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: NRPN MSB (CC99) " ++ "value: " ++ nrpnBank[deviceChannel]).postln;
			};
		}, ccNum: 99, chan: deviceChannel, srcID: deviceUid);

		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "NRPN LSB (CC98)", { |val, num, chan, src|
			nrpnSubBank[deviceChannel] = val; // Store the sub-bank selection.

			if (verbose == true) {
				//("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: NRPN LSB (CC98) " ++ "value: " ++ nrpnSubBank[deviceChannel]).postln;
			};
		}, ccNum: 98, chan: deviceChannel, srcID: deviceUid);

		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "NRPN Coarse (CC6)", { |val, num, chan, src|
			var nrpnValue;
			var bank = nrpnBank[deviceChannel];
			var subBank = nrpnSubBank[deviceChannel];

			nrpnCoarseValue[deviceChannel][bank][subBank] = val;

			nrpnValue = this.calculateNrpnValue(deviceChannel, bank, subBank);

			if (verbose == true) {
				//("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: NRPN Coarse (CC6) " ++ "value: " ++ val).postln;
			};

			// Iterate through each Synth control that responds to the MIDI NRPN
			if (nrpnValue != nil) {
				nrpnParams[deviceChannel][(bank * 128) + subBank].do { |param|
					// Set the NRPN value for every note with a playing Synth
					notes[deviceChannel][(0..127)].do { |note|
						if (note.isPlaying) { // Used to use .notNil
							note.setNrpn((bank * 128) + subBank, this.normalize(nrpnValue, min: 0, max: 16383)); // Convert from MIDI NRPN [0,16383]->[0,1]
						};
					};

					if (verbose == true) {
						("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: NRPN " ++ ((bank * 128) + subBank) ++ " value: " ++ param ++ "=" ++ nrpnValue).postln;
					};
				};
			};
		}, ccNum: 6, chan: deviceChannel, srcID: deviceUid);

		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "NRPN Fine (CC38)", { |val, num, chan, src|
			var nrpnValue;
			var bank = nrpnBank[deviceChannel];
			var subBank = nrpnSubBank[deviceChannel];

			nrpnFineValue[deviceChannel][bank][subBank] = val;

			nrpnValue = this.calculateNrpnValue(chan, bank, subBank);

			if (verbose == true) {
				//("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: NRPN Fine (CC38) " ++ "value: " ++ val).postln;
			};

			// It's possible (although not good practice) to update the fine value after the coarse value. Protect against this by iterating through each Synth control that responds to the MIDI NRPN
			// In reality this causes a bow to the parameter, caused by the rollover in the fine value when changing between coarse values, when "properly implemented" on the MIDI device and sending fine followed by coarse.
			// The question is, does it matter? How fast will the fine update be followed by the coarse update?
			// Could always implement some timeout to wait for the bank/sub-bank null message (MSB and LSB = 127), reset by receiving either the fine or coarse value. If the timeout expires, send the value to the NamedControl in each Synth node...
			// Other option is to implement the update the "correct" way (fine followed by coarse), and rely on the coarse update to update the NamedControls.
			// If other MIDI devices don't follow this convention, then users must make use of MIDI message modifier software/ hardware.
			if (nrpnValue != nil) {
				nrpnParams[deviceChannel][(bank * 128) + subBank].do { |param|
					// Set the NRPN value for every note with a playing Synth
					notes[deviceChannel][(0..127)].do { |note|
						if (note.isPlaying) { // Used to use .notNil
							note.setNrpn((bank * 128) + subBank, this.normalize(nrpnValue, min: 0, max: 16383)); // Convert from MIDI NRPN [0,16383]->[0,1]
						};
					};

					if (verbose == true) {
						("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: NRPN " ++ ((bank * 128) + subBank) ++ " value: " ++ param ++ "=" ++ nrpnValue).postln;
					};
				};
			};
		}, ccNum: 38, chan: deviceChannel, srcID: deviceUid)
	}

	// Respond to Midi MSB/LSB/PC messages for switching patch assignment.
	// Sending MSB/LSB/PC on any of the 16 channels for the MIDI device causes the requested patch to be loaded.
	// This allows for strange multi-patch loading behavior, where sending the same MSB/LSB/PC value on an already assigned channel will cause multiple instances of the same patch being played in a latching state/ without a noteOff event handler!
	registerMidiPC { |deviceChannel, verbose = false|
		if (verbose == true) {
			("Registering MIDI PC").postln;
		};

		// Register MIDI MSB action. Set the currently selected patch bank.
		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "MSB (CC0)", { |val, num, chan, src|

			msb[deviceChannel] = val; // Store the bank selection.

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: MSB (CC0) " ++ "value: " ++ msb[deviceChannel]).postln;
			};
		}, ccNum: 0, chan: deviceChannel, srcID: deviceUid);

		// Register MIDI LSB action. Set the currently selected patch sub-bank.
		MIDIdef.cc(deviceName ++ "Ch" ++ deviceChannel ++ "LSB (CC32)", { |val, num, chan, src|

			lsb[deviceChannel] = val; // Store the sub-bank selection.

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: LSB (CC32) " ++ "value: " ++ lsb[deviceChannel]).postln;
			};
		}, ccNum: 32, chan: deviceChannel, srcID: deviceUid);

		// Register MIDI PC action. Unload the current patch and load the requested one in the selected bank/ sub-bank/ slot.
		MIDIdef.program(deviceName ++ "Ch" ++ deviceChannel ++ "PC", { |val, chan, src|

			// Deconstruct the patch data structure stored in the selected bank/sub-bank/slot
			var bank = msb[deviceChannel]; // Can replace this variable with the instance variable bank[deviceChannel]
			var subBank = lsb[deviceChannel];

			// Silence all synth nodes that are playing on the current channel.
			// The "soft" behavior will cause all Synth nodes to finish their envelope before freeing themselves, accomplished by setting the gate=0 for all notes.
			// The "hard" behavior will cause all Synth nodes to immeditaly free themselves.
			// The "hard" behavior is prefereable because we need to reset MIDI CC values to the new patch's defaults and may cause unpredictable output if the previous patch relies on any changed CC values.
			notes[chan][(0..127)].do { |note|
				// note.set(\gate, 0); // Close the gate used to hold the envelope open, if applicable. The "soft" approach.
				if (note.isPlaying) {
					note.free; // Immediately free the Synth node to silence it immediately. The "hard" approach.
				};
			};

			this.resetCC(deviceChannel);
			// Reset NRPN...

			// Assign the requested patch to the MIDI device channel
			//devicePatches[deviceChannel] = ~patchDb[bank][subBank][val]; // patchDb entry should contain a two-index array: [patchFn, patchParams]
			devicePatches[deviceChannel] = patchDb.getPatch(bank, subBank, val); // Eventually all Synth Node control can be moved to another class, such as MidiTimbral so that MidiListener only triggers events that call other functionality.

			if (verbose == true) {
				("deviceName: " ++ deviceName ++ ", deviceUID: " ++ deviceUid ++ ", deviceChannel: " ++ deviceChannel  ++ ", message: PC value: " ++ val).postln;
			};

		}, chan: deviceChannel, srcID: deviceUid)
	}
	// ----------------------------------------------------------------


	setPatchDb { |db|
		patchDb = db
	}

	// Normalizes the input value from the range [min,max] to [0,1].
	normalize { |value, min = 0, max = 127, verbose = false|
		var normalizedValue = (value - min) / (max - min);

		if (verbose == true) {
			("[MidiDevice] normalize " ++ value ++ " [" ++ min ++ "," ++ max ++ "] -> " ++ normalizedValue ++ " [0,1]").postln;
		};

		^normalizedValue
	}


	// ----------------------------------------------------------------
	/* Convenience methods */

	newSynthNode { |channel, key, velocity, verbose = false|
		var nodeHandler;

		if (devicePatches[channel].notNil) {
			// Create a new Synth Node
			nodeHandler = NodeHandler.new(patch: devicePatches[channel], outBus: outBus, verbose: verbose);

			nodeHandler.setTempo(tempo);
			nodeHandler.setKey(this.normalize(key));
			nodeHandler.setVelocity(this.normalize(velocity));

			// Set any optional synth parameters for a new Synth instance which are manually passed via the patch definition in patchDb
			/*
			(devicePatches[channel].params.asDict).keysValuesDo { |param, value|
			notes[channel][key].set(param, value);
			//(param ++ " " ++ value).postln; // Replace w/ verbose notation
			};
			*/

			// Set all Synth controls that are assigned to MIDI CC values for the currently triggered MIDI note. Uses the patch defaults if no value has been sent via MIDI since assigning the patch to the channel.
			ccParams[channel][(0..127)].do { |paramList, ccIndex|
				paramList.do { |param|
					if (cc[channel][ccIndex].notNil) {
						nodeHandler.setCC(ccIndex, cc[channel][ccIndex] / 127); // Convert from MIDI CC [0,127]->[0,1]
						//notes[channel][key].set(param, cc[channel][ccIndex] / 127); // Convert from MIDI CC [0,127]->[0,1]

						//(param ++ " " ++ cc[ccIndex * chan]).postln; // Replace w/ verbose notation
					};
				};
			};

			// Set all Synth controls that are assigned to MIDI NRPN values for the currently triggered MIDI note. Uses the patch defaults if no value has been sent via MIDI since assigning the patch to the channel.
			(0..127).do { |bank|
				(0..127).do { |subBank|
					var nrpnValue = this.calculateNrpnValue(channel, bank, subBank);
					if (nrpnValue != nil) {
						// Set the NRPN value for every note with a playing Synth
						nodeHandler.setNrpn((bank * 128) + subBank, this.normalize(nrpnValue, min: 0, max: 16383)); // Convert from MIDI NRPN [0,16383]->[0,1]
					};
				};
			};
		};

		^nodeHandler
	}

	resetTouch { |deviceChannel|
		touch[deviceChannel] = nil
	}

	// Loop from [0,127] and handle any reserved MIDI CC mappings in the template patch by NOT adding a named control? -> Need to start doing this, as reserved values are causing double-prints to the console due to having multiple event handlers. If a CC isn't registered here using registerMidiCC, there will be no way to use it in a patch.
	resetCC { |deviceChannel|
		128.do { arg index;
			//this.registerMidiCC(deviceChannel, index, [("cc" ++ index).asSymbol], verbose);

			cc[deviceChannel][index] = nil // Clear the existing CC value to use the patch default. Ignore the reserved CC list? Or use some default from the reserved CC list?
		}
	}

	resetNrpn { |deviceChannel|
		//todo
	}

	calculateNrpnValue { |channel, bank, subBank|
		var coarse = nrpnCoarseValue[channel][bank][subBank];
		var fine = nrpnFineValue[channel][bank][subBank];

		var value = nil;

		if (coarse != nil) {
			value = (coarse * 128);
		};

		if ((coarse != nil) && (fine != nil)) {
			value = (coarse * 128) + fine;
		};

		^value
	}

	// Returns a list of strings that correspond to MIDI CC reserved for use by the MidiListener whose values should not be passed from the controller to patches.
	// Contains the defaults for these MIDI CC?
	// Any way to capture the generally intended purpose of other MIDI CC?
	getReservedCCSymbols {
		var reservedCC = [
			\cc0, 0, // Reserved as MSB for PC bank selection
			\cc6, 0, // Reserved as MSB for NRPN coarse value selection
			\cc32, 0, // Reserved as LSB for PC sub-bank selection
			\cc38, 0, // Reserved as LSB for NRPN fine value selection
			\cc65, 0, // Reserved as monophonic portamento off/on. Update range to match MIDI standard so <=63=off, >=64=on
			\cc98, 0, // Reserved as LSB for NRPN sub-bank selection
			\cc99, 0, // Reserved as MSB for NRPN bank selection
			\cc120, nil, // Reserved as "All Sound Off" message
			\cc123, nil, // Reserved as "All Notes Off" message
			\cc126, 0, // Reserved as monophonic note priority
			\cc127, 0 // Reserved as retrigger behavior
		];

		^reservedCC
	}

	getReservedNrpnSymbols {
		var reservedNrpn = [
			\nrpn16383, 0 // Reserved for NRPB bank and sub-bank de-selection by setting MSB=127 and LSB=127 (future)
		];

		^reservedNrpn
	}
	// ----------------------------------------------------------------
}