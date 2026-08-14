/*
Structure for holding a synthesizer patch.
*/
Patch {

	/* Constructor parameters */
	var <name, <function, params, verbose; // Params can be moved to patch function parameters? How to return a function with user-configurable values?

	var <symbolOnServer;

	// Constructor
	*new { |name, function, params = #[], verbose = false| // How to move params out from the Patch and into the calling of the patch? Only necessary for samples, but we can always create a new patch for each sample to be loaded... Removes the need for Sample and SampleDb classes as the loading of audio samples into buffers can be done by a bufferAudio module called in the Patch function.
		^super.newCopyArgs(name, function, params, verbose).init()
	}

	init {
		if (verbose == true) {
			("[Patch] init " ++ name ++ " params " ++ params).postln;
		}
	}

	addToServer { |symbol = nil|
		// Note: This is the only location that SynthDef needs to be (automatically) called thanks to the Synth.wrap syntax used in module and patch files.

		if (symbol != nil, {
			symbolOnServer = symbol;
		}, {
			symbolOnServer = name.asSymbol; // Change the name of the patch to match what's on the server?
		});

		SynthDef(symbolOnServer, { |out = 0, level = 0.125|

			var sig = SynthDef.wrap(function, prependArgs: params);

			Out.ar(out, sig * level);
		}).add;

		if (verbose == true) {
			("[Patch] addToServer \\" ++ symbolOnServer).postln;
		}
	}

	// ----------------------------------------------------------------
	/* Convenience methods */

	/*
	// Deprecated Dictionary-based params
	addParam { |symbol, value, verbose = false|
		params.put(symbol, value);

		if (verbose == true) {
			("[Patch] addParam " ++ symbol ++ " -> " ++ value).postln;
		}
	}
	*/
	// ----------------------------------------------------------------
}