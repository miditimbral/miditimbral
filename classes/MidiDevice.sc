/*
Structure for holding data associated with a MIDI device.

Merge this with MidiListener?
*/
MidiDevice {

	/* Constructor parameters */
	var <function, <params, verbose;

	// Constructor
	*new { |function, params = #[], verbose = false|
		^super.newCopyArgs(function, params, verbose).init()
	}

	init {
		params = Dictionary.with(params);

		if (verbose == true) {
			("[Patch] init function: " ++ function ++ " params " ++ params).postln;
		}
	}

	// ----------------------------------------------------------------
	/* Convenience methods */

	// Returns the normalized input value in the range [min,max].
	normalize { |value, min = 0, max = 1, verbose = false|
		var normalizedValue = ((value / 127) * (max - min)) + min;

		if (verbose == true) {
			("[MidiDevice] normalize " ++ value ++ " [0,127] to " ++ normalizedValue ++ " [" ++ min ++ "," ++ max ++ "]").postln;
		};

		^normalizedValue
	}
	// ----------------------------------------------------------------
}