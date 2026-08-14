/*
Configures the MidiTimbral environment and starts the SuperCollider server.
*/
MidiTimbral {

	/* Constructor parameters */
	var patchDb, sampleDb, verbose;

	var midiListeners;

	/* Constructor and initialization */
	*new { |patchDb, sampleDb = nil, verbose = false| // Add server as constructor param
		^super.newCopyArgs(patchDb, sampleDb, verbose).init()
	}

	init {
		midiListeners = []
	}

	// ----------------------------------------------------------------
	/* Start/ stop methods */

	start { |outDevice = nil, outputChannels = 2|
		if (outDevice != nil) {
			Server.default.options.outDevice_(outDevice); // Use a device other than the system default
		};
		// Server.default.options.inDevice_(inDevice);
		Server.default.options.numOutputBusChannels = outputChannels;
		Server.default.latency = 0.05; // Some fixed latency to make the output response predictable
		Server.default.boot;

		Server.default.waitForBoot {
			Routine({
				// Load samples in the SampleDb into buffers on the server
				if (sampleDb != nil) {
					sampleDb.samples.keysValuesDo({ |symbol, sample|
						sample.load(Server.default);

						Server.default.sync; // Wait for the current sample to be loaded before continuing
					});
				};


					/*
					// ----------------------------------------------------------------
					// Collect module files from the default location
					PathName(~moduleDir).filesDo { |moduleFilePath|
					if (moduleFilePath.extension == "scd") {
					//moduleFilePaths = moduleFilePaths.add(moduleFilePath.fullPath);
					(moduleFilePath.fullPath).load;
					};
					};

					// Execute all module files
					//moduleFilePaths.do { |moduleFilePath, i|
					//(moduleFilePath).load;
					//};
					// ----------------------------------------------------------------
					*/


				// Add all patches in the PatchDb to the server
				patchDb.addToServer;


				// Pass the PatchDb into the MidiListener



				// ----------------------------------------------------------------
				// Final cleanup
				Server.default.sync;
				"Server ready.".postln;
				// ----------------------------------------------------------------
			}).play;
		}
	}


	stop {
		MIDIIn.disconnectAll;
		MIDIdef.freeAll;

		Server.default.freeAll;
		Server.default.quit;

		0.exit
	}
	// ----------------------------------------------------------------

	register { |midiListener|
		midiListener.setPatchDb(patchDb); // Give the MidiListener knowledge of the PatchDb
		midiListeners.add(midiListener)
	}



	// ----------------------------------------------------------------
	/* Convenience methods */

	// ----------------------------------------------------------------
}