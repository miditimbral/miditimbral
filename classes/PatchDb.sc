/*

*/
// Pass a directory path into PatchDb for executing .scd files as functions? Then add the patches one-by-one using .addPatch, which is already required to specify the index...
// Alternatively, keep the concept of function chaining as an "advanced" language-specific capability that the user must implement in their own style, with basic example(s) showing where to start.
PatchDb {

	/* Constructor parameters */
	var verbose;

	var <patches;

	// Constructor
	*new { |verbose = false|
		^super.newCopyArgs(verbose).init()
	}

	init {
		patches = Array.fillND([128, 128, 128]); // 3D array that allows for fast and easy indexing of [bank][subBank][program].

		if (verbose == true) {
			("[PatchDb] init").postln;
		}
	}

	addPatch { |patch, bank, subBank, program|
		if (patches[bank][subBank][program] == nil, {
			patches[bank][subBank][program] = patch;
		}, {
			if (verbose == true) {
				("[PatchDb addPatch " ++ patch ++ " failed: Duplicate entry at [" ++ bank ++ "][" ++ subBank ++ "][" ++ program ++ "]").postln;
			};
		})
	}

	getPatch { |bank, subBank, program|
		^patches[bank][subBank][program]
	}

	// Keep as a 3D array for naming and indexing purposes so PatchDb.patches doesn't need to be public?
	addToServer {
		(patches.flatten(2)).do({ |patch, index|
			if (patch != nil) {
				patch.addToServer(symbol: ("p" ++ index ++ "_" ++ patch.name).asSymbol); // Give the patch a name based on its unique index in the patchDb. Optional to make debugging PatchDb easier!
			};
		});
	}

	// ----------------------------------------------------------------
	/* Convenience methods */

	// ----------------------------------------------------------------
}