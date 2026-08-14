/*

*/
SampleDb {

	/* Constructor parameters */
	var verbose;

	var samples;

	// Constructor
	*new { |verbose = false|
		^super.newCopyArgs(verbose).init()
	}

	init {
		samples = Dictionary.new;

		if (verbose == true) {
			("[SampleDb] init").postln;
		}
	}

	addSample { |sample|
		samples.put(sample.symbol, sample)
	}

	getSampleBufNum { |symbol|
		(samples.at(symbol)).getBufNum
	}

	// ----------------------------------------------------------------
	/* Convenience methods */

	// ----------------------------------------------------------------
}